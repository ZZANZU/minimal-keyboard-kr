package io.github.rickybrent.minimal_symlayer_keyboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat

/**
 * Finds a verification code (인증번호) in recent text messages so it can be typed with one key.
 * Everything stays on the phone: the app has no internet permission.
 */
object SmsOtp {
	const val PREF_ENABLED = "pref_sms_otp"
	const val MAX_AGE_MS = 10 * 60 * 1000L

	private val KEYWORDS = listOf(
		"인증", "확인번호", "확인 번호", "승인번호", "보안코드", "보안 코드", "코드", "비밀번호", "otp", "code", "verif", "passcode", "pin"
	)

	// 4–8 digits standing alone: not part of a longer number, a phone number (1588-1234),
	// an amount (1,000원) or a time (10:30). "G-123456" is still fine.
	private val CANDIDATE = Regex("""(?<![\d,.:])(?<!\d-)(\d{4,8})(?![\d,:])(?!-\d)(?!\.\d)""")
	private val NOT_A_CODE_AFTER = Regex("""^\s*(원|년|월|일|시|분|초|건|회|개|명|%|만|천)""")

	/** The code in one message, or null if it doesn't look like a verification message. */
	fun extract(body: String): String? {
		val lower = body.lowercase()
		val keywordAt = KEYWORDS.mapNotNull { k -> lower.indexOf(k).takeIf { it >= 0 } }.minOrNull() ?: return null
		val codes = CANDIDATE.findAll(body)
			.filter { !NOT_A_CODE_AFTER.containsMatchIn(body.substring(it.range.last + 1)) }
			.toList()
		if (codes.isEmpty()) return null
		// Prefer the number closest to the keyword ("인증번호 [123456]", "123456 is your code").
		return codes.minByOrNull { m ->
			val d = m.range.first - keywordAt
			if (d >= 0) d else -d * 2
		}?.value
	}

	fun hasPermission(context: Context): Boolean =
		ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

	/** The newest code from messages received in the last [MAX_AGE_MS], or null. */
	fun latestCode(context: Context, now: Long = System.currentTimeMillis()): String? {
		if (!hasPermission(context)) return null
		return try {
			context.contentResolver.query(
				Telephony.Sms.Inbox.CONTENT_URI,
				arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE),
				"${Telephony.Sms.DATE} > ?",
				arrayOf((now - MAX_AGE_MS).toString()),
				"${Telephony.Sms.DATE} DESC"
			)?.use { c ->
				val body = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
				var found: String? = null
				var checked = 0
				while (found == null && checked < 10 && c.moveToNext()) {
					found = c.getString(body)?.let { extract(it) }
					checked++
				}
				found
			}
		} catch (e: SecurityException) {
			null
		}
	}
}
