package net.osmand.plus.mine.search

import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapAddressReaderAdapter.CityBlocks
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.binary.BinaryMapIndexReader.SearchPoiTypeFilter
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiCategory
import net.osmand.osm.PoiType
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchCoreFactory
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchSettings

/** What a station has more than anything else that is read about as much: people go there. And who looks for a name mostly means a place to be in. */
internal const val OF_STATION = 400
private const val OF_TOWN = 300

/**
 * Reads what [KnownPlaces] keeps out of a map: what is so well known that somebody [around] there may think of it. The [settings]
 * have the languages that names are to be in.
 */
internal class KnownPlaceReader(private val types: MapPoiTypes, private val settings: SearchSettings, private val around: LatLon) {

	private val phrase = SearchPhrase.emptyPhrase(settings)

	/** The kind of places that a fact of a place stands for, or none. */
	private val kinds = HashMap<String, List<PoiType>>()

	/** Whether what is of this kind has an article that is on something else. */
	private val ofOthers = HashMap<String, Boolean>()

	/** Reads through a whole map. [file]: what the rows are to have for the map that they are from. */
	fun read(map: BinaryMapIndexReader, file: BinaryMapIndexReader = map, isCancelled: () -> Boolean = { false }): List<KnownPlace> {
		val known = ArrayList<KnownPlace>()
		if (map.containsAddressData()) {
			for (block in listOf(CityBlocks.CITY_TOWN_TYPE, CityBlocks.VILLAGES_TYPE)) {
				map.getCities(BinaryMapIndexReader.buildAddressRequest(object : ResultMatcher<City> {
					override fun publish(town: City): Boolean {
						val points = TOWN_POINTS[town.type]
						if (points != null && !town.name.isNullOrEmpty() && isKnown(town, points)) {
							known.add(rowOf(town, points, file))
						}
						return false
					}

					override fun isCancelled(): Boolean = isCancelled()
				}), block)
			}
		}
		if (map.containsPoiData()) {
			val wanted = if (map.isBasemap) TYPES_OF_WORLD else TYPES
			// The map has a place once for each of OsmAnd's categories. As an article it comes with all that is known of it
			val places = HashMap<Long, KnownPlace>()
			map.searchPoi(BinaryMapIndexReader.buildSearchPoiRequest(0, Int.MAX_VALUE, 0, Int.MAX_VALUE, -1, object : SearchPoiTypeFilter {
				override fun accept(type: PoiCategory, subcategory: String): Boolean = subcategory in wanted

				override fun isEmpty(): Boolean = false
			}, object : ResultMatcher<Amenity> {
				override fun publish(place: Amenity): Boolean {
					val id = place.id
					if (id != null && !place.name.isNullOrEmpty() && !place.isClosed && (place.subType == ARTICLE || id !in places)) {
						val kinds = kindsOf(place)
						val points = pointsOf(place, kinds)
						if (isKnown(place, points)) {
							places[id] = rowOf(place, kinds, points)
						}
					}
					return false
				}

				override fun isCancelled(): Boolean = isCancelled()
			}))
			known.addAll(places.values)
		}
		return known
	}

	private fun isKnown(place: MapObject, points: Int): Boolean =
		place.location != null && KnownPlace.pointsFrom(around, place.location, points) >= LEAST_POINTS

	/**
	 * By how often people read about it, and by how much they go to see it. The article on a company is not one on the house that it is in,
	 * nor that on a poet on the poet's memorial: such a place is known no better than as something to see.
	 */
	private fun pointsOf(place: Amenity, kinds: List<PoiType>): Int {
		val keys = (kinds.map { it.keyName } + place.subType.orEmpty().split(';')).filter { it.isNotEmpty() && it !in NO_KINDS }
		val read = readingOf(place)
		val seen = fameOf(place)
		val points = when {
			read == 0 -> seen
			keys.isEmpty() -> (read + seen) / 2
			keys.all(::isOfOther) -> minOf(read, seen)
			else -> maxOf(read, (read + seen) / 2)
		}
		return points + if (keys.any(::isStationType)) OF_STATION else if (keys.any(::isTownType)) OF_TOWN else 0
	}

	private fun isOfOther(key: String): Boolean = ofOthers.getOrPut(key) {
		key in OF_OTHERS || key.startsWith("artwork") || key.startsWith("craft") || key.startsWith("traffic_calming")
			|| types.getPoiTypeByKey(key)?.category?.keyName in OFFICES && key !in PLACES
	}

	private fun rowOf(town: City, points: Int, map: BinaryMapIndexReader): KnownPlace = row(town, points, true).apply {
		objectType = if (town.type == CityType.CITY || town.type == CityType.TOWN) ObjectType.CITY else ObjectType.VILLAGE
		preferredZoom = SearchCoreFactory.PREFERRED_CITY_ZOOM
		file = map
		relatedObject = map
		localeRelatedObjectName = map.regionName
	}

	private fun rowOf(place: Amenity, kinds: List<PoiType>, points: Int): KnownPlace =
		row(shortened(place, kinds), points, place.travelElo.isNullOrEmpty() && readingOf(place) == 0).apply {
			objectType = ObjectType.POI
			preferredZoom = SearchCoreFactory.PREFERRED_POI_ZOOM
			cityName = place.getCityFromTagGroups(settings.lang)
		}

	private fun row(place: MapObject, points: Int, isGuess: Boolean): KnownPlace = KnownPlace(phrase, points, isGuess).apply {
		`object` = place
		location = place.location
		localeName = place.getName(settings.lang, settings.isTransliterate)
		val others = when (place) {
			is Amenity -> NAME_KEYS.mapNotNull(place::getAdditionalInfo)
			else -> place.getNamesMap(false).filterKeys { it !in NO_NAMES && !LANGUAGE.matches(it) }.values
		}.flatMap { it.split(';') }.map { it.trim() }
		otherNames = (others + place.name + place.getEnName(false)).filter { it.isNotEmpty() && it != localeName }.distinct()
	}

	/** With no more than the rows and what is to be found by a name ask for: there are thousands of them. */
	private fun shortened(place: Amenity, kinds: List<PoiType>): Amenity = Amenity().also { short ->
		short.id = place.id
		short.name = place.name
		short.setEnName(place.getEnName(false))
		settings.lang?.takeIf { it.isNotEmpty() && it != "en" }?.let { language ->
			place.getNamesMap(false)[language]?.let { short.setName(language, it) }
		}
		short.setLocation(place.location)
		short.type = kinds.firstOrNull()?.category ?: place.type
		short.subType = (kinds.map { it.keyName } + place.subType.split(';')).distinct().joinToString(";")
		short.travelEloNumber = fameOf(place)
		for (key in KEPT) {
			place.getAdditionalInfo(key)?.let { short.setAdditionalInfo(key, it) }
		}
	}

	/** All that a place with an article is: its facts have each of its kinds, and tell which of them it is before all. */
	private fun kindsOf(place: Amenity): List<PoiType> {
		if (place.subType != ARTICLE) {
			return emptyList()
		}
		val first = place.getAdditionalInfo(Amenity.OSMAND_POI_KEY)
		return place.additionalInfoKeys.flatMap { key -> kinds.getOrPut(key) { listOfNotNull(types.getPoiTypeByKey(key)) } }
			.sortedByDescending { it.keyName == first }
	}

	private companion object {
		const val ARTICLE = "wiki_place"
		val TYPES = setOf(ARTICLE, "railway_station", "public_transport_station", "aerodrome")
		val TYPES_OF_WORLD = setOf("city", "town")
		const val LEAST_POINTS = 500.0

		/** What each kind of town is worth where the map does not say more. */
		val TOWN_POINTS = mapOf(CityType.CITY to 3000, CityType.TOWN to 2300, CityType.BOROUGH to 1900, CityType.DISTRICT to 1900,
			CityType.SUBURB to 1900, CityType.VILLAGE to 1600, CityType.NEIGHBOURHOOD to 1300)

		/** These do not tell what a place is. */
		val NO_KINDS = setOf(ARTICLE, "historic_building", "internet_access_yes")

		/** What is in a house and has an article of its own, by OsmAnd's categories, but for what is a place to go to; and other kinds like that. */
		val OFFICES = setOf("office", "shop", "sustenance", "finance", "sport", "routes", "xmas")
		val PLACES = setOf("department_store", "mall", "marketplace", "pub", "studio", "stadium", "sports_centre", "golf_course", "equestrian")
		val OF_OTHERS = setOf("country", "state", "government", "club_sport", "club_freemasonry", "memorial", "grave", "tomb", "industrial",
			"mast", "construction", "brownfield", "clinic", "social_facility", "psychotherapist", "hairdresser")

		val KEPT = NAME_KEYS + listOf(Amenity.BRAND, Amenity.OPERATOR, Amenity.WIKIDATA, Amenity.ADDR_STREET, Amenity.ADDR_HOUSENUMBER, "network")

		/** What the maps keep with the names of a town and is none. */
		val NO_NAMES = setOf(MapObject.NAME_REF_ATTR, MapObject.NAME_PLACE_ATTR, MapObject.NAME_ADMIN_LEVEL_ATTR, MapObject.NAME_WIKIDATA_ATTR,
			MapObject.NAME_ETYMOLOGY_ATTR)
	}
}
