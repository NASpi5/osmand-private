package net.osmand.plus.mine.engine

import net.osmand.binary.ObfConstants
import net.osmand.data.Amenity
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiType
import net.osmand.osm.edit.Entity.EntityType
import java.util.concurrent.ConcurrentHashMap

/** A place of the map that a finger is on, or near: [far] pixels from the middle of its sign. Nothing at all if it is on its name. */
internal class TappedPlace(val place: TilePlace, val far: Float)

/** A place as the tiles of the map tell of it. */
class TilePlace(
	/** Its number at OpenStreetMap times ten, plus 1 for a point, 2 for a line and 3 for an area. 0 where the tile does not tell. */
	val number: Long,
	/** What it is, in OpenStreetMap's word ("restaurant"), and in which group the tiles have that ("lodging"). */
	val word: String,
	val group: String,
	/** What it is called there, and that in Latin letters and in English where these are others. */
	val name: String,
	val latinName: String,
	val englishName: String,
	val latitude: Double,
	val longitude: Double
) {
	/** A town, a part of one, an island, a country. */
	val isTown: Boolean get() = group in TOWNS

	/**
	 * All its names, the one that the map shows first (mine-style/make_style.py, NAME and PLACE_NAME): the sheet of
	 * Deutschland opens as Germany, as its label says.
	 */
	val names: List<String>
		get() = (if (isTown) listOf(englishName, latinName, name) else listOf(latinName, name, englishName)).filter { it.isNotEmpty() }.distinct()

	private companion object {
		val TOWNS = setOf("continent", "country", "state", "province", "city", "town", "village", "hamlet", "suburb", "quarter",
			"neighbourhood", "isolated_dwelling", "island", "islet")
	}
}

/** A place that no map on the phone has: the tiles of the map tell what it is and what it is called, and no more than that. */
class TileAmenity(val from: TilePlace) : Amenity()

/** What the tiles of the map say of a place, in OsmAnd's terms. */
class TileWords(private val types: MapPoiTypes) {

	private val known = ConcurrentHashMap<String, PoiType>()

	/** OsmAnd's types by OpenStreetMap's words for them, where OsmAnd has a name of its own: "charging_station" is one. */
	private val byWord: Map<String, PoiType> by lazy {
		HashMap<String, PoiType>().apply {
			for (type in types.categories.flatMap { it.poiTypes }) {
				if (!type.isReference) {
					type.editOsmValue?.let { putIfAbsent(it, type) }
					type.osmValue?.let { putIfAbsent(it, type) }
				}
			}
		}
	}

	/** Null for what OsmAnd has no word for. */
	fun typeOf(place: TilePlace): PoiType? = typeOf(place.word) ?: typeOf(place.group)

	private fun typeOf(word: String): PoiType? = known[word]
		?: (types.getPoiTypeByKey(OWN_WORDS[word] ?: word) ?: byWord[word])?.also { known[word] = it }

	fun toAmenity(place: TilePlace, type: PoiType? = typeOf(place)): TileAmenity = TileAmenity(place).apply {
		this.type = type?.category ?: types.otherPoiCategory
		subType = type?.keyName ?: place.word
		name = place.names.firstOrNull().orEmpty()
		if (place.englishName.isNotEmpty()) {
			setName("en", place.englishName)
		}
		setLocation(place.latitude, place.longitude)
		val kind = when ((place.number % 10).toInt()) {
			1 -> EntityType.NODE
			2 -> EntityType.WAY
			3 -> EntityType.RELATION
			else -> null
		}
		if (kind != null && place.number > 10) {
			id = ObfConstants.createMapObjectIdFromCleanOsmId(place.number / 10, kind)
		}
		if (place.word == SUBWAY) {
			setAdditionalInfo("subway_station", SUBWAY)
		}
	}

	private companion object {
		const val SUBWAY = "subway"

		/** Where OsmAnd's name is another one, or the tiles tell something else: of a church only whose it is. */
		val OWN_WORDS = mapOf("station" to "railway_station", SUBWAY to "railway_station", "light_rail" to "railway_station",
			"christian" to "christian_church", "muslim" to "mosque", "jewish" to "synagogue", "hindu" to "hindu_temple",
			"buddhist" to "buddhist_temple", "coworking" to "coworking_space", "physician" to "doctors", "wine" to "alcohol",
			"cemetery" to "grave_yard", "diplomatic" to "office_diplomatic", "embassy" to "office_diplomatic")
	}
}
