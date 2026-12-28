package net.osmand.plus.mine.search

import kotlin.math.log10
import net.osmand.data.Amenity
import net.osmand.search.core.SearchResult

/** How well known a place of the phone is. A street that has an article comes as one with it. */
internal fun fameOf(place: SearchResult): Int =
	(place.`object` as? Amenity ?: place.spatialResult?.unitedObject?.syntheticAmenity)?.let(::fameOf) ?: 0

/**
 * OsmAnd's maps have a number from 900 to some 4000 for how much people go to see what has an article. Of a church they only know how
 * often its articles are read. They know that of BP as well, but the house where its offices are has none.
 */
internal fun fameOf(place: Amenity): Int =
	if (place.travelElo.isNullOrEmpty() && ARTICLE in place.subType.orEmpty()) maxOf(place.travelEloNumber, readingOf(place)) else place.travelEloNumber

/**
 * The same by how often the articles on a place are read in a year, in all languages together: 1500 for ten thousand times, and 700 more
 * for each time that this is ten times as often. 0 if the map does not know.
 */
internal fun readingOf(place: Amenity): Int {
	val times = place.getAdditionalInfo(TIMES_READ)?.toLongOrNull() ?: 0
	return if (times < LEAST_TIMES) 0 else (KNOWN_WELL + log10(times / KNOWN_WELL_TIMES) * BY_TEN_TIMES).toInt()
}

/** OsmAnd's type for what has an article of its own. */
internal const val ARTICLE = "wiki_place"

/** What OsmAnd's maps have that number under: the QRank of its item at Wikidata. */
private const val TIMES_READ = "qrank"
private const val LEAST_TIMES = 100
private const val KNOWN_WELL = 1500
private const val KNOWN_WELL_TIMES = 10_000.0
private const val BY_TEN_TIMES = 700
