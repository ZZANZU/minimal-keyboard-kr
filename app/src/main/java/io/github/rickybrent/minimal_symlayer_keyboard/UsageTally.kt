package io.github.rickybrent.minimal_symlayer_keyboard

/**
 * Adds up how long each app was on screen from the system's activity events, for the 사용 시간
 * widget. Pure logic (no Android classes) so it can be tested on the JVM.
 */
object UsageTally {
	enum class Type { RESUMED, PAUSED, SCREEN_OFF }

	/** [screen] names one activity within [app]; an app is on screen while any of its activities is. */
	data class Event(val app: String, val screen: String, val time: Long, val type: Type)

	/** Milliseconds on screen per app between [from] and [now]; [events] in time order, all at or after [from]. */
	fun tally(events: List<Event>, from: Long, now: Long): Map<String, Long> {
		val total = HashMap<String, Long>()
		val open = HashMap<String, HashSet<String>>() // app -> its activities on screen
		val since = HashMap<String, Long>()           // app -> when it came on screen
		val seen = HashSet<String>()

		fun close(app: String, at: Long) {
			val start = since.remove(app) ?: return
			total[app] = (total[app] ?: 0) + maxOf(0, at - start)
		}

		for (e in events) {
			when (e.type) {
				Type.RESUMED -> {
					if (open.getOrPut(e.app) { HashSet() }.add(e.screen) && e.app !in since) since[e.app] = e.time
					seen.add(e.app)
				}
				Type.PAUSED -> {
					// Paused with no resume today: it was already on screen when the day began.
					if (e.app !in seen && e.app !in since) since[e.app] = from
					seen.add(e.app)
					val screens = open[e.app]
					screens?.remove(e.screen)
					if (screens.isNullOrEmpty()) close(e.app, e.time)
				}
				Type.SCREEN_OFF -> {
					for (app in since.keys.toList()) close(app, e.time)
					open.clear()
				}
			}
		}
		// Whatever is still on screen counts up to now.
		for (app in since.keys.toList()) close(app, now)
		return total
	}

	/** "1시간 21분", "22분"; under a minute is "1분 미만". */
	fun format(ms: Long): String {
		val minutes = ms / 60_000
		return when {
			minutes < 1 -> "1분 미만"
			minutes < 60 -> "${minutes}분"
			minutes % 60 == 0L -> "${minutes / 60}시간"
			else -> "${minutes / 60}시간 ${minutes % 60}분"
		}
	}
}
