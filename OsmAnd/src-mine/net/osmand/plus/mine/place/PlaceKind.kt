package net.osmand.plus.mine.place

import net.osmand.data.Amenity
import net.osmand.plus.mine.search.isOnRoad

/**
 * What a place is, as its sheet says it. The map lists a place's kinds by letter and OsmAnd shows the first,
 * which made the British Museum a historic building: that a place is in one is said only if it is nothing else. The same with a
 * hump on the road that has the place's name.
 */
fun placeKind(place: Amenity): String {
	saidKind(place)?.let { return it }
	if (isJustArticle(place)) {
		return ""
	}
	val kinds = place.subType.orEmpty().split(';')
	fun isAside(kind: String) = kind == HISTORIC_BUILDING || isOnRoad(kind)
	if (!isAside(kinds.first())) {
		return place.mainSubtype
	}
	return kinds.firstNotNullOfOrNull { kind ->
		if (isAside(kind)) null else place.type?.getPoiTypeByKeyName(kind)?.translation
	} ?: place.mainSubtype
}

/**
 * What Wikipedia or OpenStreetMap said of a place from online, if that is no kind of OsmAnd's: it would write "Tower in
 * paris, france". Its own kinds have no spaces.
 */
fun saidKind(place: Amenity): String? = place.subType?.takeIf { ' ' in it }

/**
 * The map has the place only for the article that Wikipedia has on it, and does not know what it is: "Wikipedia", which OsmAnd
 * says then, is no kind of place. Nor is a street the speed table on it that has its name.
 */
fun isJustArticle(place: Amenity): Boolean = place.subType.orEmpty().split(';').let { kinds ->
	WIKI_PLACE in kinds && kinds.all { it == WIKI_PLACE || isOnRoad(it) } }

private const val WIKI_PLACE = "wiki_place"

/** The map's key for historic=building. */
internal const val HISTORIC_BUILDING = "historic_building"
