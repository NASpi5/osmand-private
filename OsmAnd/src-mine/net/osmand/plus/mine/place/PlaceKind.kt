package net.osmand.plus.mine.place

import net.osmand.data.Amenity

/**
 * What a place is, as its sheet says it. The map lists a place's kinds by letter and OsmAnd shows the first,
 * which made the British Museum a historic building: that a place is in one is said only if it is nothing else.
 */
fun placeKind(place: Amenity): String {
	saidKind(place)?.let { return it }
	if (isJustArticle(place)) {
		return ""
	}
	val kinds = place.subType.orEmpty().split(';')
	if (kinds.first() != HISTORIC_BUILDING) {
		return place.mainSubtype
	}
	return kinds.firstNotNullOfOrNull { kind ->
		if (kind == HISTORIC_BUILDING) null else place.type?.getPoiTypeByKeyName(kind)?.translation
	} ?: place.mainSubtype
}

/**
 * What Wikipedia or OpenStreetMap said of a place from online, if that is no kind of OsmAnd's: it would write "Tower in
 * paris, france". Its own kinds have no spaces.
 */
fun saidKind(place: Amenity): String? = place.subType?.takeIf { ' ' in it }

/**
 * The map has the place only for the article that Wikipedia has on it, and does not know what it is: "Wikipedia", which OsmAnd
 * says then, is no kind of place.
 */
fun isJustArticle(place: Amenity): Boolean = place.subType == WIKI_PLACE

private const val WIKI_PLACE = "wiki_place"

/** The map's key for historic=building. */
internal const val HISTORIC_BUILDING = "historic_building"
