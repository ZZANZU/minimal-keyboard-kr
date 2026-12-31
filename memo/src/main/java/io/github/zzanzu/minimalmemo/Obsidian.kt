package io.github.zzanzu.minimalmemo

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 옵시디언 일간 노트에 넣기: each memo also becomes a line in that day's daily note of an
 * Obsidian vault on this phone.
 *
 * The user picks the vault's folder once. Where daily notes go, what they are called and which
 * template a new one starts from are read from the vault's own daily-notes settings, so the note
 * is the one Obsidian itself would open for that day. The line goes under a heading of the note
 * (오늘의 생각 unless changed); getting it to other devices is Obsidian's own syncing.
 */
object Obsidian {
	const val PREF_ON = "pref_obsidian"
	const val PREF_VAULT = "pref_obsidian_vault"
	const val PREF_RESULT = "pref_obsidian_result"
	private const val HEADING = "오늘의 생각"

	/** Marks a line as a memo written on the phone, so they can be gathered in Obsidian's tag pane. */
	const val TAG = "#미니멀폰"

	// One at a time, off the main thread: two memos must not rewrite the same note at once.
	private val worker = Executors.newSingleThreadExecutor()

	fun isOn(context: Context) = Settings.prefs(context).getBoolean(PREF_ON, false) && vault(context) != null

	private fun vault(context: Context): DocumentFile? {
		val uri = Settings.prefs(context).getString(PREF_VAULT, null) ?: return null
		return DocumentFile.fromTreeUri(context, Uri.parse(uri))?.takeIf { it.canWrite() }
	}

	/** Whether the folder is an Obsidian vault (it has Obsidian's settings folder in it). */
	fun isVault(context: Context, tree: Uri) = DocumentFile.fromTreeUri(context, tree)?.findFile(".obsidian")?.isDirectory == true

	/** For 설정: the vault and where in it the daily notes are, or what went wrong last time. */
	fun describe(context: Context): String? {
		val root = vault(context) ?: return null
		val plan = Plan.read(context, root)
		val where = listOf(root.name, plan.folder).filter { !it.isNullOrEmpty() }.joinToString("/")
		val last = Settings.prefs(context).getString(PREF_RESULT, null)
		return "$where 에, '${plan.format}' 이름의 노트로" + if (last != null) "\n마지막: $last" else ""
	}

	/**
	 * Put the memo in its day's note. [old] is the memo as it was before a change (a place found,
	 * the text edited): its line is replaced, so a memo never appears twice.
	 */
	fun put(context: Context, old: Memo?, memo: Memo) {
		if (memo.at <= 0) return
		val app = context.applicationContext
		worker.execute {
			if (!isOn(app)) return@execute
			val result = try {
				write(app, old, memo)
			} catch (e: Exception) {
				"넣지 못했어요 (${e.message ?: e.javaClass.simpleName})"
			}
			Settings.prefs(app).edit { putString(PREF_RESULT, result) }
		}
	}

	/** Every memo that has a time, oldest first; ones already in their note are left as they are. */
	fun putAll(context: Context, memos: List<Memo>) = memos.sortedBy { it.at }.forEach { put(context, null, it) }

	private fun write(context: Context, old: Memo?, memo: Memo): String {
		val root = vault(context) ?: return "보관함 폴더를 쓸 수 없어요"
		val plan = Plan.read(context, root)
		val day = Date(memo.at)
		val path = (if (plan.folder.isEmpty()) "" else plan.folder + "/") + MomentFormat.format(plan.format, day) + ".md"
		val parts = path.split("/").filter { it.isNotEmpty() }
		var dir = root
		for (name in parts.dropLast(1)) dir = dir.findFile(name) ?: dir.createDirectory(name) ?: return "폴더를 만들지 못했어요: $name"
		val fileName = parts.last()
		var file = dir.findFile(fileName)
		val before: String
		if (file == null) {
			// A plain byte stream, or the phone adds an extension of its own to the name.
			file = dir.createFile("application/octet-stream", fileName) ?: return "노트를 만들지 못했어요: $fileName"
			before = plan.newNote(context, root, fileName.removeSuffix(".md"), day)
		} else {
			before = context.contentResolver.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
				?: return "노트를 읽지 못했어요: $fileName"
		}
		val after = withMemo(before, old, memo)
		if (after != before || before.isEmpty()) {
			context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(after.toByteArray(Charsets.UTF_8)) }
				?: return "노트에 쓰지 못했어요: $fileName"
		}
		return "${SimpleDateFormat("M월 d일 HH:mm", Locale.KOREAN).format(Date())} · ${fileName.removeSuffix(".md")}"
	}

	/** "- 13:55 글 · 종로구 세종로 #미니멀폰"; further lines of the memo are indented under it. */
	private fun lines(memo: Memo, withPlace: Boolean): List<String> {
		val text = memo.text.trim().lines()
		val first = "- ${SimpleDateFormat("HH:mm", Locale.KOREAN).format(Date(memo.at))} ${text.first()}"
		val place = memo.place?.trim()?.takeIf { withPlace && it.isNotEmpty() }
			?.split(" ")?.let { if (it.size > 2) it.drop(1) else it }?.joinToString(" ")
		val body = listOf(first) + text.drop(1).map { "  $it" }
		if (!withPlace) return body
		return body.dropLast(1) + (body.last() + (if (place == null) "" else " · $place") + " $TAG")
	}

	/** The note with the memo's line added under the heading, or put in place of its earlier line. */
	internal fun withMemo(note: String, old: Memo?, memo: Memo): String {
		// A note written on Windows keeps its line endings; nothing but the memo's line may change.
		if (note.contains("\r\n")) return withMemo(note.replace("\r\n", "\n"), old, memo).replace("\n", "\r\n")
		val all = note.lines().toMutableList()
		val fresh = lines(memo, withPlace = true)

		// Already there (this memo, or it as it was)? Then that line is the one to rewrite.
		for (known in listOfNotNull(old, memo)) {
			val head = lines(known, withPlace = false).first()
			val at = all.indexOfFirst { it == head || it.startsWith("$head · ") || it == "$head $TAG" }
			if (at < 0) continue
			var end = at + 1
			while (end < all.size && all[end].startsWith("  ") && all[end].isNotBlank()) end++
			for (i in at until end) all.removeAt(at)
			all.addAll(at, fresh)
			return all.joinToString("\n")
		}

		val heading = all.indexOfFirst { it.startsWith("#") && it.contains(HEADING) }
		if (heading < 0) {
			while (all.isNotEmpty() && all.last().isBlank()) all.removeAt(all.lastIndex)
			if (all.isNotEmpty()) all += ""
			all += "### $HEADING"
			all += fresh
			return all.joinToString("\n") + "\n"
		}
		var end = heading + 1
		while (end < all.size && !all[end].startsWith("#")) end++
		var last = end - 1
		while (last > heading && all[last].isBlank()) last--
		if (last > heading && all[last].trim() == "-") {
			// The template's empty bullet, waiting to be written in.
			all.removeAt(last)
			all.addAll(last, fresh)
		} else {
			all.addAll(last + 1, fresh)
		}
		return all.joinToString("\n")
	}

	/** The vault's own daily-note settings (.obsidian/daily-notes.json). */
	private class Plan(val folder: String, val format: String, val template: String) {
		fun newNote(context: Context, root: DocumentFile, title: String, day: Date): String {
			if (template.isEmpty()) return ""
			var file: DocumentFile? = root
			val parts = (if (template.endsWith(".md")) template else "$template.md").split("/").filter { it.isNotEmpty() }
			for (name in parts) file = file?.findFile(name)
			val text = file?.let { f -> context.contentResolver.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } ?: return ""
			// The placeholders Obsidian's own daily notes fill in.
			return Regex("\\{\\{(date|time|title)(?::([^}]*))?\\}\\}").replace(text) { m ->
				when (m.groupValues[1]) {
					"title" -> title
					"time" -> MomentFormat.format(m.groupValues[2].ifEmpty { "HH:mm" }, day)
					else -> MomentFormat.format(m.groupValues[2].ifEmpty { "YYYY-MM-DD" }, day)
				}
			}
		}

		companion object {
			fun read(context: Context, root: DocumentFile): Plan {
				val json = try {
					root.findFile(".obsidian")?.findFile("daily-notes.json")?.let { f ->
						context.contentResolver.openInputStream(f.uri)?.use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) }
					}
				} catch (e: Exception) {
					null
				}
				return Plan(
					folder = json?.optString("folder").orEmpty().trim('/'),
					format = json?.optString("format").orEmpty().ifEmpty { "YYYY-MM-DD" },
					template = json?.optString("template").orEmpty().trim('/'),
				)
			}
		}
	}
}

/** Obsidian names notes with moment.js date formats ("YYYY-MM-DD (ddd)"); this reads the common ones. */
object MomentFormat {
	private val TOKENS = Regex("\\[([^\\]]*)]|YYYY|YY|MMMM|MMM|MM|M|DD|D|dddd|ddd|HH|H|mm|ss|.", RegexOption.DOT_MATCHES_ALL)

	fun format(pattern: String, date: Date): String {
		val java = StringBuilder()
		// Everything that is not a date part is written out as it stands, in one quoted run
		// (two quoted runs side by side would read as a quote mark).
		val literal = StringBuilder()
		fun flush() {
			if (literal.isNotEmpty()) java.append("'").append(literal.toString().replace("'", "''")).append("'")
			literal.clear()
		}
		for (m in TOKENS.findAll(pattern)) {
			val t = m.value
			val part = when {
				t.startsWith("[") && t.length > 1 -> { literal.append(m.groupValues[1]); continue }
				t == "YYYY" -> "yyyy"
				t == "YY" -> "yy"
				t == "DD" -> "dd"
				t == "D" -> "d"
				t == "dddd" -> "EEEE"
				t == "ddd" -> "EEE"
				t in setOf("MMMM", "MMM", "MM", "M", "HH", "H", "mm", "ss") -> t
				else -> { literal.append(t); continue }
			}
			flush()
			java.append(part)
		}
		flush()
		// Day and month names in English, as Obsidian writes them unless its language was changed.
		return SimpleDateFormat(java.toString(), Locale.ENGLISH).format(date)
	}
}
