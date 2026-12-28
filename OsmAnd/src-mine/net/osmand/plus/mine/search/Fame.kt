package net.osmand.plus.mine.search

import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.log10
import net.osmand.data.Amenity
import net.osmand.osm.MapPoiTypes
import net.osmand.search.core.SearchResult

/** OsmAnd's type for what has an article of its own. */
internal const val ARTICLE = "wiki_place"

/** How well known a place of the phone is. A street that has an article comes as one with it. */
internal fun fameOf(place: SearchResult): Int =
	FAMES.getOrPut(place) { (place.`object` as? Amenity ?: place.spatialResult?.unitedObject?.syntheticAmenity)?.let { fameOf(it) } ?: 0 }

/**
 * By how often people read about it, and by how much they go to see it: a theatre that few know is on every traveller's list, and
 * Leicester is not. The article on a company is not one on the house that it is in, nor that on a poet on the poet's memorial: such a
 * place is known no better than as something to see. [types]: all that it is.
 */
internal fun fameOf(place: Amenity, types: Collection<String> = place.subType.orEmpty().split(';')): Int {
	// The maps know how often people read about BP as well, but the house where its offices are has no article. A town of the map of the
	// world has that number for itself
	val read = if (ARTICLE in types || types.any(::isTownType)) readingOf(place) else 0
	// And of a church they know nothing else
	val seen = if (place.travelElo.isNullOrEmpty()) maxOf(read, place.travelEloNumber) else place.travelEloNumber
	val kinds = types.filter { it.isNotEmpty() && it !in NO_KINDS }
	return when {
		read == 0 -> seen
		kinds.isEmpty() -> (read + seen) / 2
		kinds.all(::isOfOther) -> minOf(read, seen)
		else -> maxOf(read, (read + seen) / 2)
	}
}

/**
 * How often the articles on it are read in a year, in all languages together: 1500 for ten thousand times, and 700 more for each time that
 * this is ten times as often. So it goes with OsmAnd's own number for how much people go to see a place, from 900 to some 4000. 0 if the
 * map does not know.
 */
internal fun readingOf(place: Amenity): Int {
	val times = place.getAdditionalInfo(TIMES_READ)?.toLongOrNull() ?: 0
	return if (times < LEAST_TIMES) 0 else (KNOWN_WELL + log10(times / KNOWN_WELL_TIMES) * BY_TEN_TIMES).toInt()
}

/** Whether the article that something of this type has is on something else. */
private fun isOfOther(type: String): Boolean = OF_OTHER.getOrPut(type) {
	type in OF_OTHERS || type.startsWith("artwork") || type.startsWith("craft") || type.startsWith("traffic_calming")
		|| MapPoiTypes.getDefault().getPoiTypeByKey(type)?.category?.keyName in OFFICES && type !in PLACES
}

/** A list asks for that again and again. */
private val FAMES = Collections.synchronizedMap(WeakHashMap<SearchResult, Int>())
private val OF_OTHER = ConcurrentHashMap<String, Boolean>()

/** What OsmAnd's maps have that number under: the QRank of its item at Wikidata. */
private const val TIMES_READ = "qrank"
private const val LEAST_TIMES = 100
private const val KNOWN_WELL = 1500
private const val KNOWN_WELL_TIMES = 10_000.0
private const val BY_TEN_TIMES = 700

/** These do not tell what a place is. */
private val NO_KINDS = setOf(ARTICLE, "historic_building", "internet_access_yes")

/** What is in a house and has an article of its own, by OsmAnd's categories, but for what is a place to go to; and other kinds like that. */
private val OFFICES = setOf("office", "shop", "sustenance", "finance", "sport", "routes", "xmas")
private val PLACES = setOf("department_store", "mall", "marketplace", "pub", "studio", "stadium", "sports_centre", "golf_course", "equestrian")
private val OF_OTHERS = setOf("country", "state", "government", "club_sport", "club_freemasonry", "memorial", "grave", "tomb", "industrial",
	"mast", "construction", "brownfield", "clinic", "social_facility", "psychotherapist", "hairdresser")
