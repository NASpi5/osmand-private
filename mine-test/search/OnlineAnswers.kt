package net.osmand.plus.mine.search

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.TreeSet

class RefusedException(val code: Int, val waitSeconds: Int?) : IOException("answer $code")

/**
 * What the services online say, from a file (answers.json): the lab asks nobody. It lists what is not in there, and answers.py
 * asks for that. Names are never asked of OpenStreetMap's service: the lab tells when the app would have.
 */
class OnlineAnswers(file: File = File("answers.json")) {

	private val answers = JSONObject(file.readText())
	private val missing = TreeSet<String>()

	/** Whether what is not in there is wanted. */
	@Volatile
	var isListing = true

	@Synchronized
	fun knows(address: String): Boolean = true

	@Synchronized
	fun ask(address: String, timeoutMillis: Int): String? {
		val key = keyOf(address)
		if (!answers.has(key)) {
			if (isListing) {
				missing.add(key)
			}
			return null
		}
		return if (answers.isNull(key)) null else answers.getJSONObject(key).toString()
	}

	@Synchronized
	fun missing(): List<String> = missing.toList()

	private fun keyOf(address: String): String = when {
		"wikipedia.org" in address -> "wikipedia " + valueOf(address, "gpssearch")
		"postcodes.io" in address -> "postcode " + address.substringAfterLast('/')
		// The same place can have another name in each language. Where the map was does not matter to the lab: it is London
		"photon." in address -> "photon " + valueOf(address, "lang") + " " + valueOf(address, "q")
		else -> "names " + valueOf(address, "q")
	}

	private fun valueOf(address: String, name: String): String =
		URLDecoder.decode(address.substringAfter("&$name=").substringBefore('&'), "UTF-8")
}
