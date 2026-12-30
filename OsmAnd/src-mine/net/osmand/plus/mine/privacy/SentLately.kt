package net.osmand.plus.mine.privacy

import java.net.URI
import java.net.URL

/** One question that went out: when, and all of its address that follows the server's name. */
class SentQuestion(val at: Long, val text: String)

/** A server that was asked. [times]: how often, since the app was started. [questions]: the last ones, the newest first. */
class AskedServer(val name: String, val times: Int, val lastAt: Long, val questions: List<SentQuestion>)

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

		/** Connections that count as a question each, as nobody has said yet what they are for, and when the last of them was made. */
		var unknown = 0
		var seenAt = 0L
		val questions = ArrayDeque<SentQuestion>()
	}

	/** By their names. */
	private val servers = LinkedHashMap<String, Entry>()

	/** When all of that was last forgotten; 0 if never since the app was started. */
	@get:Synchronized
	var forgottenAt = 0L
		private set

	/** The server is asked for that. */
	@Synchronized
	fun note(url: URL) {
		val now = System.currentTimeMillis()
		val entry = entryOf(nameOf(url.host, url.port))
		// The connections that were made for it just now have been counted already
		entry.times += 1 - if (now - entry.seenAt < SAME_MILLIS) entry.unknown else 0
		entry.unknown = 0
		entry.lastAt = now
		entry.notedAt = now
		if (entry.questions.size >= MOST_QUESTIONS) {
			entry.questions.removeLast()
		}
		entry.questions.addFirst(SentQuestion(now, withoutKeys(url.file)))
	}

	/** What is not in the address, of the question that was asked last: a server that wants it sent along has it from there. */
	@Synchronized
	fun add(url: URL, more: String) {
		val questions = servers[nameOf(url.host, url.port)]?.questions ?: return
		val last = questions.removeFirstOrNull() ?: return
		questions.addFirst(SentQuestion(last.at, "${last.text} $more".take(LONGEST)))
	}

	/** A connection to the server is made. Some of OsmAnd's clients tell no more than that. Others tell a moment later what they ask, or have told by now. */
	@Synchronized
	fun see(uri: URI) {
		val now = System.currentTimeMillis()
		val entry = entryOf(nameOf(uri.host.orEmpty(), uri.port))
		if (now - entry.notedAt > SAME_MILLIS) {
			entry.unknown = if (now - entry.seenAt < SAME_MILLIS) entry.unknown + 1 else 1
			entry.seenAt = now
			entry.times++
			entry.lastAt = now
		}
	}

	@Synchronized
	fun servers(): List<AskedServer> = servers.map { (name, entry) -> AskedServer(name, entry.times, entry.lastAt, entry.questions.toList()) }

	@Synchronized
	fun forget() {
		servers.clear()
		forgottenAt = System.currentTimeMillis()
	}

	private fun entryOf(name: String) = servers.getOrPut(name) { Entry() }

	private fun withoutKeys(text: String): String = (if (text.contains("key=", true) || text.contains("token=", true)) KEYS.replace(text, "$1…") else text).take(LONGEST)

	companion object {
		/** The map alone asks for some twenty pieces with each look elsewhere. */
		private const val MOST_QUESTIONS = 40
		private const val LONGEST = 1500
		private const val SAME_MILLIS = 60_000L
		private val KEYS = Regex("((?:key|token)=)[^&]*", RegexOption.IGNORE_CASE)
		private val USUAL_PORTS = setOf(-1, 80, 443)

		/** What a server goes by here: "tiles.openfreemap.org", or "maps.example:8080". */
		fun nameOf(host: String, port: Int): String = host.lowercase() + if (port in USUAL_PORTS) "" else ":$port"
	}
}
