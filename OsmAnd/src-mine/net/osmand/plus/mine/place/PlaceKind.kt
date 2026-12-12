package net.osmand.plus.mine.place

import net.osmand.data.Amenity

/**
 * What a place is, as its sheet says it. The map lists a place's kinds by letter and OsmAnd shows the first,
 * which made the British Museum a historic building: that a place is in one is said only if it is nothing else.
 */
fun placeKind(place: Amenity): String {
	val kinds = place.subType.orEmpty().split(';')
	if (kinds.first() != HISTORIC_BUILDING) {
		return place.mainSubtype
	}
	return kinds.firstNotNullOfOrNull { kind ->
		if (kind == HISTORIC_BUILDING) null else place.type?.getPoiTypeByKeyName(kind)?.translation
	} ?: place.mainSubtype
}

/** The map's key for historic=building. */
internal const val HISTORIC_BUILDING = "historic_building"
