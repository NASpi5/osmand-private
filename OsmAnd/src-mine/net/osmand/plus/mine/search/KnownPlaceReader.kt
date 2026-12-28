package net.osmand.plus.mine.search

import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapAddressReaderAdapter.CityBlocks
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.binary.BinaryMapIndexReader.SearchPoiTypeFilter
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.MapObject
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiCategory
import net.osmand.osm.PoiType
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchCoreFactory
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchSettings

/** Reads what [KnownPlaces] keeps out of a map. The [settings] have the languages that names are to be in. */
internal class KnownPlaceReader(private val types: MapPoiTypes, private val settings: SearchSettings) {

	private val phrase = SearchPhrase.emptyPhrase(settings)

	/** The kind of places that a fact of a place stands for, or none. */
	private val kinds = HashMap<String, List<PoiType>>()

	/** Reads through a whole map. [file]: what the rows are to have for the map that they are from. */
	fun read(map: BinaryMapIndexReader, file: BinaryMapIndexReader = map, isCancelled: () -> Boolean = { false }): List<KnownPlace> {
		val known = ArrayList<KnownPlace>()
		if (map.containsAddressData()) {
			for (block in listOf(CityBlocks.CITY_TOWN_TYPE, CityBlocks.VILLAGES_TYPE)) {
				map.getCities(BinaryMapIndexReader.buildAddressRequest(object : ResultMatcher<City> {
					override fun publish(town: City): Boolean {
						val fame = TOWNS[town.type]
						if (fame != null && !town.name.isNullOrEmpty() && town.location != null) {
							known.add(rowOf(town, fame, file))
						}
						return false
					}

					override fun isCancelled(): Boolean = isCancelled()
				}), block)
			}
		}
		if (map.containsPoiData()) {
			// The map has a place once for each of OsmAnd's categories. As an article it comes with all that is known of it
			val places = HashMap<Long, KnownPlace>()
			map.searchPoi(BinaryMapIndexReader.buildSearchPoiRequest(0, Int.MAX_VALUE, 0, Int.MAX_VALUE, -1, object : SearchPoiTypeFilter {
				override fun accept(type: PoiCategory, subcategory: String): Boolean = subcategory in TYPES

				override fun isEmpty(): Boolean = false
			}, object : ResultMatcher<Amenity> {
				override fun publish(place: Amenity): Boolean {
					val id = place.id
					if (id != null && place.location != null && !place.name.isNullOrEmpty() && !place.isClosed
						&& (place.travelEloNumber >= LEAST_FAME || isStation(place)) && (place.subType == ARTICLE || id !in places)) {
						places[id] = rowOf(place)
					}
					return false
				}

				override fun isCancelled(): Boolean = isCancelled()
			}))
			known.addAll(places.values)
		}
		return known
	}

	private fun rowOf(town: City, fame: Int, map: BinaryMapIndexReader): KnownPlace = row(town, fame).apply {
		objectType = if (town.type == CityType.CITY || town.type == CityType.TOWN) ObjectType.CITY else ObjectType.VILLAGE
		preferredZoom = SearchCoreFactory.PREFERRED_CITY_ZOOM
		file = map
		relatedObject = map
		localeRelatedObjectName = map.regionName
	}

	private fun rowOf(place: Amenity): KnownPlace = row(shortened(place), place.travelEloNumber).apply {
		objectType = ObjectType.POI
		preferredZoom = SearchCoreFactory.PREFERRED_POI_ZOOM
		cityName = place.getCityFromTagGroups(settings.lang)
	}

	private fun row(place: MapObject, fame: Int): KnownPlace = KnownPlace(phrase, fame).apply {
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
	private fun shortened(place: Amenity): Amenity = Amenity().also { short ->
		short.id = place.id
		short.name = place.name
		short.setEnName(place.getEnName(false))
		settings.lang?.takeIf { it.isNotEmpty() && it != "en" }?.let { language ->
			place.getNamesMap(false)[language]?.let { short.setName(language, it) }
		}
		short.setLocation(place.location)
		val kinds = kindsOf(place)
		short.type = kinds.firstOrNull()?.category ?: place.type
		short.subType = (kinds.map { it.keyName } + place.subType.split(';')).distinct().joinToString(";")
		short.travelEloNumber = place.travelEloNumber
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
		const val LEAST_FAME = 901

		/** What each kind of town is worth beside places that have a number for how much is read about them. */
		val TOWNS = mapOf(CityType.CITY to 3500, CityType.TOWN to 2300, CityType.BOROUGH to 1800, CityType.DISTRICT to 1700,
			CityType.SUBURB to 1700, CityType.VILLAGE to 1500, CityType.NEIGHBOURHOOD to 1200)
		val KEPT = NAME_KEYS + listOf(Amenity.BRAND, Amenity.OPERATOR, Amenity.WIKIDATA, Amenity.ADDR_STREET, Amenity.ADDR_HOUSENUMBER, "network")

		/** What the maps keep with the names of a town and is none. */
		val NO_NAMES = setOf(MapObject.NAME_REF_ATTR, MapObject.NAME_PLACE_ATTR, MapObject.NAME_ADMIN_LEVEL_ATTR, MapObject.NAME_WIKIDATA_ATTR,
			MapObject.NAME_ETYMOLOGY_ATTR)
	}
}
