package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import net.osmand.plus.mine.PLAIN_CLIENT_NAME
import net.osmand.plus.mine.patience
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A service answers, but not with what was asked for. [waitSeconds]: how long it wants to be left alone, if it says so. */
class RefusedException(val code: Int, val waitSeconds: Int?) : IOException("answer $code")

/**
 * Asks the services of the search online. What they answered is kept while the app runs, so that the same question does
 * not go out twice. [nameFor]: what the app calls itself to the service at a host.
 */
class OnlineAnswers(private val nameFor: (String) -> String = { PLAIN_CLIENT_NAME }) {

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
		val url = URL(address)
		val connection = url.openConnection() as HttpURLConnection
		try {
			connection.connectTimeout = patience(timeoutMillis)
			connection.readTimeout = patience(timeoutMillis)
			connection.setRequestProperty("Accept", "application/json")
			connection.setRequestProperty("User-Agent", nameFor(url.host))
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
