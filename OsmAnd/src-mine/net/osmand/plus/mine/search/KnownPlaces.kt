package net.osmand.plus.mine.search

import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapAddressReaderAdapter.CityBlocks
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.binary.BinaryMapIndexReader.SearchPoiTypeFilter
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.MapObject
import net.osmand.osm.PoiCategory

/**
 * What people look for most by its name, all of it in memory: towns and the parts of them, stations, airports, and what has an
 * article that is read, of a map on the phone. The list has these with the key that is pressed, where a search of the maps takes
 * some tenths of a second.
 */
internal class KnownPlaces {

	/** Reads through a whole map. */
	fun read(map: BinaryMapIndexReader, isCancelled: () -> Boolean = { false }): List<MapObject> {
		val known = ArrayList<MapObject>()
		if (map.containsAddressData()) {
			for (block in listOf(CityBlocks.CITY_TOWN_TYPE, CityBlocks.VILLAGES_TYPE)) {
				map.getCities(BinaryMapIndexReader.buildAddressRequest(object : ResultMatcher<City> {
					override fun publish(town: City): Boolean {
						if (town.type in TOWNS && !town.name.isNullOrEmpty()) {
							known.add(town)
						}
						return false
					}

					override fun isCancelled(): Boolean = isCancelled()
				}), block)
			}
		}
		if (map.containsPoiData()) {
			map.searchPoi(BinaryMapIndexReader.buildSearchPoiRequest(0, Int.MAX_VALUE, 0, Int.MAX_VALUE, -1, object : SearchPoiTypeFilter {
				override fun accept(type: PoiCategory, subcategory: String): Boolean = subcategory in TYPES

				override fun isEmpty(): Boolean = false
			}, object : ResultMatcher<Amenity> {
				override fun publish(place: Amenity): Boolean {
					if (!place.name.isNullOrEmpty() && place.location != null && (place.travelEloNumber >= LEAST_FAME || isStation(place))) {
						known.add(place)
					}
					return false
				}

				override fun isCancelled(): Boolean = isCancelled()
			}))
		}
		return known
	}

	private companion object {
		val TOWNS = setOf(CityType.CITY, CityType.TOWN, CityType.SUBURB, CityType.VILLAGE, CityType.BOROUGH, CityType.DISTRICT, CityType.NEIGHBOURHOOD)
		val TYPES = setOf("wiki_place", "railway_station", "public_transport_station", "aerodrome")
		const val LEAST_FAME = 901
	}
}
