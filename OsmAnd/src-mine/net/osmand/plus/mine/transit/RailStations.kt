package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import java.io.BufferedReader
import java.util.Locale
import kotlin.math.abs

/** A railway station in Great Britain. */
class RailStation(
	/** The three letters that National Rail knows it by: "KGX". */
	val code: String,
	val name: String,
	val place: LatLon
) {
	/** What tells its name from those of others. */
	val words: Set<String> by lazy { RailStations.words(name) }
}

/**
 * All railway stations of Great Britain, from a list that comes with the app: res-mine/raw/mine_rail_stations.txt, in which stands where it is
 * from and under which licence.
 */
class RailStations(open: () -> BufferedReader) {

	private val all: List<RailStation> = open().useLines { lines -> lines.filter { !it.startsWith("#") }.mapNotNull(::read).toList() }
	private val byCode = all.associateBy { it.code }

	private fun read(line: String): RailStation? {
		val parts = line.split('|')
		val latitude = parts.getOrNull(2)?.toDoubleOrNull() ?: return null
		val longitude = parts.getOrNull(3)?.toDoubleOrNull() ?: return null
		return RailStation(parts[0], parts[1], LatLon(latitude, longitude))
	}

	operator fun get(code: String?): RailStation? = byCode[code]

	/**
	 * The station of that name at that spot. More than one only where the name has those of all: "King's Cross St Pancras". None for a station
	 * of the Tube that is only near one: "Euston Square".
	 */
	fun at(place: LatLon, name: String): List<RailStation> {
		val near = all.filter { abs(it.place.latitude - place.latitude) < REACH_DEGREES && abs(it.place.longitude - place.longitude) < 2 * REACH_DEGREES }
			.map { it to MapUtils.getDistance(it.place, place) }.filter { it.second < REACH_M }.sortedBy { it.second }
		val wanted = words(name)
		near.firstOrNull { it.first.words == wanted }?.let { return listOf(it.first) }
		val parts = near.map { it.first }.filter { station -> (station.words - SOMETIMES).let { it.isNotEmpty() && wanted.containsAll(it) } }
		if (parts.flatMap { it.words }.containsAll(wanted) && parts.isNotEmpty()) {
			return parts.take(MOST)
		}
		// "Hayes" is Hayes (Kent), and "Burnham (Berks)" Burnham. But Clapham North is not Clapham High Street
		val alike = near.firstOrNull { (station, metres) -> metres < SIZE_M && (wanted.containsAll(station.words) || station.words.containsAll(wanted)) }
			?: near.firstOrNull { it.second < NEAREST_M }
		return listOfNotNull(alike?.first)
	}

	companion object {
		/** So far may the map and the list be apart, for a station that has the same name in both. */
		private const val REACH_M = 500.0
		private const val REACH_DEGREES = 0.005
		/** For one that has a part of the name: as far as from the middle of a large one to its end. */
		private const val SIZE_M = 200.0
		/** That near it is the same station whatever it is called. Embankment is a bit further from Charing Cross. */
		private const val NEAREST_M = 50.0
		private const val MOST = 2
		private val COMMON_WORDS = setOf("station", "stn", "rail", "railway", "train", "underground", "overground", "tube", "dlr", "london", "the", "and")
		/** A word that not everybody has in the name. */
		private const val SOMETIMES = "international"
		private val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")
		private val APOSTROPHES = Regex("['’`]")

		internal fun words(name: String): Set<String> = name.lowercase(Locale.UK).replace(APOSTROPHES, "").split(NOT_LETTERS)
			.filter { it.isNotEmpty() && it !in COMMON_WORDS }.map { if (it == "saint") "st" else it }.toSet()
	}
}
