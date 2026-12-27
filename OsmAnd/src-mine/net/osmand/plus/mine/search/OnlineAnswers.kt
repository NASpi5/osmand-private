package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A service answers, but not with what was asked for. [waitSeconds]: how long it wants to be left alone, if it says so. */
class RefusedException(val code: Int, val waitSeconds: Int?) : IOException("answer $code")

/**
 * Asks the services of the search online. What they answered is kept while the app runs, so that the same question does
 * not go out twice.
 */
class OnlineAnswers {

	/** The last ones, by what was asked. */
	private val answers = object : LinkedHashMap<String, String>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: Map.Entry<String, String>) = size > MOST
	}

	@Synchronized
	fun knows(address: String): Boolean = address in answers

	/** What the address answers; null when it knows nothing of the kind. Waits for it, and throws an IOException if none comes. */
	@WorkerThread
	fun ask(address: String, timeoutMillis: Int): String? {
		known(address)?.let { return it }
		val connection = URL(address).openConnection() as HttpURLConnection
		try {
			connection.connectTimeout = timeoutMillis
			connection.readTimeout = timeoutMillis
			connection.setRequestProperty("Accept", "application/json")
			// Which app asks, and the same for every phone
			connection.setRequestProperty("User-Agent", "Mapsand, a map app for Android")
			val code = connection.responseCode
			if (code == HttpURLConnection.HTTP_NOT_FOUND) {
				return null
			}
			if (code != HttpURLConnection.HTTP_OK) {
				throw RefusedException(code, connection.getHeaderField("Retry-After")?.trim()?.toIntOrNull())
			}
			return connection.inputStream.bufferedReader().use { it.readText() }.also { keep(address, it) }
		} finally {
			connection.disconnect()
		}
	}

	@Synchronized
	private fun known(address: String): String? = answers[address]

	@Synchronized
	private fun keep(address: String, answer: String) {
		answers[address] = answer
	}

	private companion object {
		const val MOST = 60
	}
}
