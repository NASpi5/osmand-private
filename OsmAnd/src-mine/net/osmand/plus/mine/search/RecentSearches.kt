package net.osmand.plus.mine.search

import android.content.Context
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Words that were searched before, and when: "pubs near King's Cross". */
class PastSearch(val text: String, val time: Long)

/**
 * The searches for more than one place, by their words: OsmAnd's history has places and its own types only. Google Maps
 * lists both together, the last ones first. They stay on the phone, and go when OsmAnd's history is cleared.
 */
class RecentSearches(private val app: OsmandApplication) {

	private val store = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)

	fun add(text: String) {
		if (text.isBlank() || !app.settings.SEARCH_HISTORY.get()) {
			return
		}
		val now = PastSearch(text.trim(), System.currentTimeMillis())
		write((listOf(now) + list().filter { !it.text.equals(now.text, ignoreCase = true) }).take(MOST))
	}

	fun remove(text: String) = write(list().filter { it.text != text })

	fun clear() = store.edit().clear().apply()

	/** The last ones first. */
	fun list(): List<PastSearch> {
		val text = store.getString(SEARCHES, null) ?: return emptyList()
		return try {
			val all = JSONArray(text)
			List(all.length()) { all.getJSONObject(it) }.map { PastSearch(it.getString(TEXT), it.getLong(TIME)) }
		} catch (e: JSONException) {
			LOG.error("The searches before cannot be read", e)
			emptyList()
		}
	}

	private fun write(searches: List<PastSearch>) {
		val all = JSONArray()
		searches.forEach { all.put(JSONObject().put(TEXT, it.text).put(TIME, it.time)) }
		store.edit().putString(SEARCHES, all.toString()).apply()
	}

	private companion object {
		val LOG = PlatformUtil.getLog(RecentSearches::class.java)
		const val FILE = "mapsand_searches"
		const val SEARCHES = "searches"
		const val TEXT = "text"
		const val TIME = "time"
		const val MOST = 300
	}
}
