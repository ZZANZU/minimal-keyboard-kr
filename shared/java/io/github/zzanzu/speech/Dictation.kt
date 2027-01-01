package io.github.zzanzu.speech

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.io.File

/**
 * 말하기: a memo spoken instead of typed. Shared by the memo app and the keyboard's memo picker.
 *
 * Only the phone's own on-device speech recognition is used, so the voice does not leave the
 * phone. (Android's ordinary recognizer may send the recording to its maker's servers.) If the
 * phone has no on-device Korean yet, the user is told and can have it downloaded.
 */
class Dictation(private val context: Context) {
	enum class Problem { NOT_ON_THIS_PHONE, NO_KOREAN, KOREAN_NOT_DOWNLOADED, DID_NOT_HEAR, FAILED }

	interface Listener {
		/** What has been heard so far of the sentence being spoken; replaces the previous call's text. */
		fun onHeard(text: String, final: Boolean)
		fun onEnded()
		fun onProblem(problem: Problem)
	}

	private var recognizer: SpeechRecognizer? = null
	var listening = false
		private set
	private var stopRequested = false

	private fun request() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
		putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
		putExtra(RecognizerIntent.EXTRA_LANGUAGE, KOREAN)
		putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
		putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
	}

	/** Must be called on the main thread, with the microphone permission already granted. */
	fun start(listener: Listener, audio: File? = null) {
		if (listening) return
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
			listener.onProblem(Problem.NOT_ON_THIS_PHONE)
			return
		}
		val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
		recognizer = r
		listening = true
		val intent = request()
		r.checkRecognitionSupport(intent, context.mainExecutor, object : RecognitionSupportCallback {
			override fun onSupportResult(support: RecognitionSupport) {
				Log.i(TAG, "on-device languages: installed ${support.installedOnDeviceLanguages}, pending ${support.pendingOnDeviceLanguages}, can download ${support.supportedOnDeviceLanguages}")
				fun has(list: List<String>) = list.any { it.equals(KOREAN, true) || it.equals("ko", true) }
				when {
					!listening -> end(listener, null) // stopped while the phone was being asked
					has(support.installedOnDeviceLanguages) -> listen(r, intent, listener, audio)
					has(support.supportedOnDeviceLanguages) || has(support.pendingOnDeviceLanguages) -> end(listener, Problem.KOREAN_NOT_DOWNLOADED)
					else -> end(listener, Problem.NO_KOREAN)
				}
			}

			override fun onError(error: Int) {
				// The phone would not say what it has; listening itself tells.
				Log.i(TAG, "support check error $error")
				if (listening) listen(r, intent, listener, audio) else end(listener, null)
			}
		})
	}

	/**
	 * Ask the phone to fetch its on-device Korean. [onState] is called on the main thread with
	 * how far it is (0..100), then with 100 when done or -1 when it could not be fetched.
	 */
	fun downloadKorean(onState: (Int) -> Unit) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return onState(-1)
		// Kept until the download is over: letting go of the recognizer drops the request.
		val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			r.triggerModelDownload(request())
			return
		}
		r.triggerModelDownload(request(), context.mainExecutor, object : ModelDownloadListener {
			override fun onProgress(completedPercent: Int) {
				Log.i(TAG, "download $completedPercent%")
				onState(completedPercent.coerceIn(0, 99))
			}

			override fun onSuccess() {
				Log.i(TAG, "download done")
				r.destroy()
				onState(100)
			}

			override fun onScheduled() { Log.i(TAG, "download scheduled") }

			override fun onError(error: Int) {
				Log.i(TAG, "download error $error")
				r.destroy()
				onState(-1)
			}
		})
	}

	/**
	 * The phone's recognizer ends a session at the first pause, which is sooner than a person
	 * thinking aloud is done. So the sessions are chained: when one ends, what it heard is kept
	 * and the next begins at once, until [stop] is called or a whole session passes in silence.
	 * [Listener.onHeard] always gets everything said since [start].
	 */
	private fun listen(r: SpeechRecognizer, intent: Intent, listener: Listener, audio: File?) {
		val began = SystemClock.elapsedRealtime()
		var source: ParcelFileDescriptor? = null
		if (audio != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			// A recording in place of the microphone (16 kHz mono 16-bit), for measuring the recognizer.
			source = ParcelFileDescriptor.open(audio, ParcelFileDescriptor.MODE_READ_ONLY)
			intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
			intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
			intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
			intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
		}
		// Asked for a longer pause before a session ends; recognizers are free to ignore it.
		intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
		intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
		stopRequested = false
		val handler = android.os.Handler(android.os.Looper.getMainLooper())
		// Everything heard in the sessions already over.
		var kept = ""
		fun joined(text: String) = if (kept.isEmpty()) text else if (text.isEmpty()) kept else "$kept $text"

		r.setRecognitionListener(object : RecognitionListener {
			private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

			// The on-device recognizer can end with an empty final result: what it last heard then stands.
			private var last = ""
			private var busyRetries = 0
			/** Whether this session heard any words at all (a stretch kept earlier leaves [last] empty). */
			private var heardInSession = false

			/** A session is over with [text] heard: go on listening, or finish. */
			private fun sessionOver(text: String) {
				val silent = !heardInSession
				heardInSession = false
				last = ""
				if (text.isNotEmpty()) {
					kept = joined(text)
					listener.onHeard(kept, true)
				}
				// A session that passes in silence means the speaker is done.
				if (stopRequested || !listening || silent) {
					source?.close()
					end(listener, if (kept.isEmpty() && !stopRequested) Problem.DID_NOT_HEAR else null)
				} else {
					Log.i(TAG, "next session at ${SystemClock.elapsedRealtime() - began} ms")
					r.startListening(intent)
				}
			}

			override fun onReadyForSpeech(params: Bundle?) { busyRetries = 0; Log.i(TAG, "ready after ${SystemClock.elapsedRealtime() - began} ms") }
			/**
			 * Within one session the recognizer starts its text over after each pause (seen on the
			 * MP01: 94 characters, a pause, then 1, 2, 4…), and its final result is only the last
			 * stretch. What was heard before the pause is kept here, or it would vanish from the line.
			 */
			private fun keepStretch() {
				if (last.isEmpty()) return
				kept = joined(last)
				last = ""
			}

			override fun onBeginningOfSpeech() {
				Log.i(TAG, "speech began at ${SystemClock.elapsedRealtime() - began} ms")
				keepStretch()
			}

			override fun onPartialResults(partial: Bundle?) {
				val text = best(partial)
				Log.i(TAG, "partial at ${SystemClock.elapsedRealtime() - began} ms: ${text.length} chars" + if (audio != null) " [$text]" else "")
				// The same start-over without a "speech began" in between: far shorter, and not the old text cut short.
				if (text.isNotEmpty() && text.length * 2 <= last.length && !last.startsWith(text)) keepStretch()
				if (text.isNotEmpty()) {
					heardInSession = true
					last = text
					listener.onHeard(joined(text), false)
				}
			}

			override fun onResults(results: Bundle?) {
				val text = best(results).ifEmpty { last }
				Log.i(TAG, "final at ${SystemClock.elapsedRealtime() - began} ms: ${text.length} chars" + if (audio != null) " [$text]" else "")
				sessionOver(text)
			}

			override fun onError(error: Int) {
				Log.i(TAG, "error $error at ${SystemClock.elapsedRealtime() - began} ms")
				when (error) {
					SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> sessionOver(last)
					// The session before is still being put away: try again shortly.
					SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> if (listening && !stopRequested && busyRetries++ < 5) {
						handler.postDelayed({ if (listening && !stopRequested) r.startListening(intent) }, 150)
					} else {
						source?.close()
						end(listener, if (kept.isEmpty()) Problem.FAILED else null)
					}
					else -> {
						source?.close()
						end(listener, when (error) {
							SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Problem.KOREAN_NOT_DOWNLOADED
							SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> Problem.NO_KOREAN
							SpeechRecognizer.ERROR_CLIENT -> null // stopped by the user
							else -> if (kept.isEmpty()) Problem.FAILED else null
						})
					}
				}
			}

			override fun onEndOfSpeech() { Log.i(TAG, "speech ended at ${SystemClock.elapsedRealtime() - began} ms") }
			override fun onRmsChanged(rmsdB: Float) {}
			override fun onBufferReceived(buffer: ByteArray?) {}
			override fun onEvent(eventType: Int, params: Bundle?) {}
		})
		r.startListening(intent)
	}

	/** Enough said: what has been heard so far is kept. */
	fun stop() {
		if (!listening) return
		stopRequested = true
		recognizer?.stopListening()
	}

	/** Leave at once, keeping nothing more (the screen is going away). */
	fun cancel() {
		listening = false
		recognizer?.destroy()
		recognizer = null
	}

	private fun end(listener: Listener, problem: Problem?) {
		listening = false
		recognizer?.destroy()
		recognizer = null
		if (problem != null) listener.onProblem(problem)
		listener.onEnded()
	}

	companion object {
		const val TAG = "MemoDictation"
		private const val KOREAN = "ko-KR"
		private const val PAUSE_MS = 4000
	}
}
