package net.osmand.plus.mine.search

import android.content.Context
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.MapObject
import net.osmand.plus.OsmandApplication
import net.osmand.plus.search.history.HistoryEntry
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/**
 * The places from online that were opened, told in the terms of the maps on the phone: so the sheet of one shows its
 * hours, its website and its photos as that of any other place does.
 *
 * They are kept on the phone for as long as the search history has them: a tap on one there finds it as it was.
 */
class OnlinePlaces(private val app: OsmandApplication) {

	private val store = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)

	/** The place as the maps on the phone would have it. */
	fun open(place: OnlinePlace): Amenity {
		val types = app.poiTypes
		// Wikipedia says both in one: "Tower in Paris, France". OsmAnd takes a semicolon for the end of a kind
		val kind = place.kind.ifEmpty { if (place.isFromWikipedia) place.detail.replace(';', ',') else "" }
		val type = types.getPoiTypeByKey(kind.lowercase(Locale.ROOT).replace(' ', '_'))
		val amenity = Amenity()
		amenity.type = type?.category ?: types.otherPoiCategory
		// A word that OsmAnd does not know is shown as it is
		amenity.subType = type?.keyName ?: kind
		amenity.name = place.name
		amenity.setLocation(place.location.latitude, place.location.longitude)
		amenity.id = place.id
		for ((key, value) in place.tags) {
			amenity.setAdditionalInfo(key, value)
		}
		if (place.address.isNotEmpty()) {
			amenity.setAdditionalInfo(ADDRESS, place.address)
		}
		amenity.setAdditionalInfo(ZOOM, place.zoom.toString())
		place.outline?.let { line ->
			amenity.x.add(line.x)
			amenity.y.add(line.y)
		}
		remember(amenity)
		return amenity
	}

	/** What is told of a place that no map on the phone has, for the search history. */
	fun remember(place: Amenity) {
		if (app.settings.SEARCH_HISTORY.get()) {
			val told = place.toJSON()
			if (place.x.size() > 0) {
				told.put(OUTLINE, JSONArray(place.x.toArray().zip(place.y.toArray()).flatMap { listOf(it.first, it.second) }))
			}
			store.edit().putString(key(place.id, place.location.latitude, place.location.longitude), told.toString()).apply()
		}
	}

	/** The place of the search history as it was when it was opened. Null for one that is not from online. */
	fun find(entry: HistoryEntry): Amenity? {
		val text = store.getString(key(entry), null) ?: return null
		return try {
			val told = JSONObject(text)
			Amenity.parseJSON(told).apply {
				told.optJSONArray(OUTLINE)?.let { line -> for (i in 0 until line.length()) (if (i % 2 == 0) x else y).add(line.getInt(i)) }
			}
		} catch (e: JSONException) {
			LOG.error("A place from online cannot be read", e)
			null
		}
	}

	/** Forgets all that have left the search history. */
	fun keep(history: List<HistoryEntry>) {
		val left = history.mapTo(HashSet()) { key(it) }
		val gone = store.all.keys.filter { it !in left }
		if (gone.isNotEmpty()) {
			store.edit().apply { gone.forEach { remove(it) } }.apply()
		}
	}

	private fun key(entry: HistoryEntry): String = key(entry.osmId, entry.lat, entry.lon)

	/** By its number at OpenStreetMap. A place that only Wikipedia has named has none: by where it is, to a metre. */
	private fun key(id: Long?, latitude: Double, longitude: Double): String =
		id?.toString() ?: String.format(Locale.ROOT, "%.5f %.5f", latitude, longitude)

	companion object {
		/** The key of a place's address in full, which only its sheet reads. */
		const val ADDRESS = "mapsand_address"

		/** The key of the zoom that shows a place of its size: the history opens Paris as a city again. */
		const val ZOOM = "mapsand_zoom"

		/** A town, a part of one or a country, also where its kind is a line of Wikipedia's: "District in London, England". */
		fun isTown(place: MapObject): Boolean = net.osmand.plus.mine.search.isTown(place)
			|| (place as? Amenity)?.getAdditionalInfo(ZOOM)?.toIntOrNull()?.let { it < OnlinePlace.SIGHT_ZOOM } == true

		/** The line around a place, x and y in turns, in what is kept of it. */
		private const val OUTLINE = "outline"

		private val LOG = PlatformUtil.getLog(OnlinePlaces::class.java)
		private const val FILE = "mapsand_online_places"
	}
}
