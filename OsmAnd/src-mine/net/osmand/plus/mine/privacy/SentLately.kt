package net.osmand.plus.mine.privacy

/** One question that went out: when, and all of its address that follows the server's name. */
class SentQuestion(val at: Long, val text: String)

/** A server that was asked. [times]: how often, since the app was started. [questions]: the last ones, the newest first. */
class AskedServer(val host: String, val times: Int, val lastAt: Long, val questions: List<SentQuestion>)

/**
 * Who was asked since the app was started, how often, and what the last questions were. For the page on privacy, so that it shows what is so and not only what is meant to be so.
 *
 * It tells where somebody was and is going. So it is in the memory alone, with keys left out, and none of it goes into the log.
 */
class SentLately {

	private class Entry {
		var times = 0
		var lastAt = 0L
		var notedAt = 0L
		val questions = ArrayDeque<SentQuestion>()
	}

	/** By their names. */
	private val servers = LinkedHashMap<String, Entry>()

	/** The server is asked for that. */
	@Synchronized
	fun note(host: String, text: String) {
		val now = System.currentTimeMillis()
		val entry = entryOf(host)
		entry.times++
		entry.lastAt = now
		entry.notedAt = now
		if (entry.questions.size >= MOST_QUESTIONS) {
			entry.questions.removeLast()
		}
		entry.questions.addFirst(SentQuestion(now, withoutKeys(text)))
	}

	/** What is not in the address, of the question that was asked last: a server that wants it sent along has it from there. */
	@Synchronized
	fun add(host: String, more: String) {
		val questions = servers[host.lowercase()]?.questions ?: return
		val last = questions.removeFirstOrNull() ?: return
		questions.addFirst(SentQuestion(last.at, "${last.text} $more"))
	}

	/** A connection to the server is made. Some of OsmAnd's clients tell no more than that. Of all others it is known by now what they ask. */
	@Synchronized
	fun see(host: String) {
		val now = System.currentTimeMillis()
		val entry = entryOf(host)
		if (now - entry.notedAt > SAME_MILLIS) {
			entry.times++
			entry.lastAt = now
		}
	}

	@Synchronized
	fun servers(): List<AskedServer> = servers.map { (host, entry) -> AskedServer(host, entry.times, entry.lastAt, entry.questions.toList()) }

	@Synchronized
	fun forget() {
		servers.clear()
	}

	private fun entryOf(host: String) = servers.getOrPut(host.lowercase()) { Entry() }

	private fun withoutKeys(text: String): String = (if (text.contains("key=", true) || text.contains("token=", true)) KEYS.replace(text, "$1…") else text).take(LONGEST)

	private companion object {
		/** The map alone asks for some twenty pieces with each look elsewhere. */
		const val MOST_QUESTIONS = 40
		const val LONGEST = 1500
		const val SAME_MILLIS = 60_000L
		val KEYS = Regex("((?:key|token)=)[^&]*", RegexOption.IGNORE_CASE)
	}
}
