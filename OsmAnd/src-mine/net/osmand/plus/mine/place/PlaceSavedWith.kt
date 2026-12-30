package net.osmand.plus.mine.place

import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.gpx.GPXUtilities
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiType

/** What was known of a place when it was saved, for one that the maps on the phone do not have. Null for a mere spot. */
internal fun placeSavedWith(point: FavouritePoint): Amenity? {
	val saved = point.amenityExtensions
	val kind = saved[GPXUtilities.AMENITY_PREFIX + Amenity.SUBTYPE] ?: return null
	val types = MapPoiTypes.getDefault()
	val place = Amenity()
	place.type = saved[GPXUtilities.AMENITY_PREFIX + Amenity.TYPE]?.let { types.getPoiCategoryByName(it) } ?: types.otherPoiCategory
	place.subType = kind
	place.name = point.name
	place.setLocation(point.latitude, point.longitude)
	for ((key, value) in saved) {
		if (key.startsWith(Amenity.COLLAPSABLE_PREFIX)) {
			// "collapsable_cuisine: cuisine_italian;cuisine_pizza": OsmAnd has the marks of one sort in one line
			value.split(Amenity.SEPARATOR).filter { it.isNotEmpty() }.forEach { mark ->
				place.setAdditionalInfo(mark, (types.getAnyPoiAdditionalTypeByKey(mark) as? PoiType)?.osmValue?.ifEmpty { null } ?: YES)
			}
		} else if (!key.startsWith(GPXUtilities.AMENITY_PREFIX)) {
			place.setAdditionalInfo(key.removePrefix(GPXUtilities.OSM_PREFIX), value)
		}
	}
	saved[GPXUtilities.AMENITY_PREFIX + Amenity.OPENING_HOURS]?.let { place.setAdditionalInfo(Amenity.OPENING_HOURS, it) }
	return place
}

private const val YES = "yes"
