package net.osmand.plus.mine.search

import android.content.Context
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.plus.OsmandApplication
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
		val type = types.getPoiTypeByKey(place.kind.lowercase(Locale.ROOT).replace(' ', '_'))
		val amenity = Amenity()
		amenity.type = type?.category ?: types.otherPoiCategory
		// A word that OsmAnd does not know is shown as it is
		amenity.subType = type?.keyName ?: place.kind
		amenity.name = place.name
		amenity.setLocation(place.location.latitude, place.location.longitude)
		amenity.id = place.id
		for ((key, value) in place.tags) {
			amenity.setAdditionalInfo(key, value)
		}
		if (place.address.isNotEmpty()) {
			amenity.setAdditionalInfo(ADDRESS, place.address)
		}
		if (place.id != null && app.settings.SEARCH_HISTORY.get()) {
			store.edit().putString(place.id.toString(), amenity.toJSON().toString()).apply()
		}
		return amenity
	}

	/** The place of that number as it was when it was opened. Null for one that is not from online. */
	fun find(id: Long?): Amenity? {
		val text = store.getString((id ?: return null).toString(), null) ?: return null
		return try {
			Amenity.parseJSON(JSONObject(text))
		} catch (e: JSONException) {
			LOG.error("A place from online cannot be read", e)
			null
		}
	}

	/** Forgets all that have left the search history. */
	fun keep(ids: Set<Long>) {
		val gone = store.all.keys.filter { it.toLongOrNull() !in ids }
		if (gone.isNotEmpty()) {
			store.edit().apply { gone.forEach { remove(it) } }.apply()
		}
	}

	companion object {
		/** The key of a place's address in full, which only its sheet reads. */
		const val ADDRESS = "mapsand_address"

		private val LOG = PlatformUtil.getLog(OnlinePlaces::class.java)
		private const val FILE = "mapsand_online_places"
	}
}
