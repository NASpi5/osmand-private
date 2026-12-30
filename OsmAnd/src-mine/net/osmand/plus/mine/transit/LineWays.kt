package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.util.MapUtils

/** One of the ways that a line takes, from end to end. [via]: what tells it from another one between the same ends. */
internal class LineWay(val stops: List<Stop>, val via: String?, val streets: List<LatLon>)

/** A station of a line, or for a bus the stops on both sides of the road, which are often called by two names. [metres]: how far away it is. */
internal class LineStation(val name: String, val stops: List<Stop>, val metres: Double)

/** All that a line comes by, put in order from its [routes], those of the one direction before those of the other. */
internal class LineWays(routes: List<LineRoutes>, private val isBus: Boolean) {

	/** The longest first. What is no more than a part of another one is left out, and of trains the way back, for it has the same stations. */
	val all: List<LineWay>

	/** In which direction a bus calls at a stop, by the number of that. */
	private val directions = HashMap<String, Int>()

	init {
		val kept = ArrayList<Pair<List<String>, LineWay>>()
		val every = routes.flatMapIndexed { direction, one ->
			one.ways.mapIndexed { i, ids ->
				val stops = ids.mapNotNull { one.stops[it] }
				ids.forEach { directions.putIfAbsent(it, direction) }
				LineWay(stops, one.names.getOrNull(i)?.let { viaOf(it) }, if (isBus) one.streets(stops.mapNotNull { it.place }) else emptyList())
			}
		}
		for (way in every.filter { it.stops.size > 1 }.sortedByDescending { it.stops.size }) {
			val keys = way.stops.map(::keyOf)
			if (kept.none { (other, _) -> isPart(keys, other) || !isBus && isPart(keys.asReversed(), other) }) {
				kept.add(keys to way)
			}
		}
		all = kept.map { it.second }
	}

	/** The nearest ones to a spot, that one first. */
	fun near(spot: LatLon, most: Int): List<LineStation> {
		val stops = all.flatMap { it.stops }.distinctBy { it.id }.mapNotNull { stop -> stop.place?.let { stop to MapUtils.getDistance(spot, it) } }.sortedBy { it.second }.toMutableList()
		val found = ArrayList<LineStation>()
		while (found.size < most && stops.isNotEmpty()) {
			val (first, metres) = stops.first()
			val same = if (isBus) {
				// The bus that goes the other way
				val across = stops.filter { (stop, _) -> directions[stop.id] != directions[first.id] }.map { (stop, _) -> stop to MapUtils.getDistance(stop.place, first.place) }
					.minByOrNull { it.second }?.takeIf { it.second <= ACROSS_M }?.first
				listOfNotNull(first, across)
			} else {
				stops.map { it.first }.filter { keyOf(it) == keyOf(first) }
			}
			found.add(LineStation(first.name, same.take(MOST_STOPS), metres))
			stops.removeAll { (stop, _) -> stop in same || isBus && stop.name == first.name && MapUtils.getDistance(stop.place, first.place) <= ACROSS_M }
		}
		return found
	}

	/** Whether that is one of the stops of the station. */
	fun isAt(stop: Stop, station: LineStation): Boolean = station.stops.any { keyOf(it) == keyOf(stop) }

	/** The longest one that calls there. */
	fun wayBy(station: LineStation): LineWay? = all.firstOrNull { way -> way.stops.any { isAt(it, station) } }

	/** So many of the ways that have the most of what the line comes by. */
	fun main(most: Int): List<LineWay> {
		val left = all.toMutableList()
		val covered = HashSet<Set<String>>()
		val chosen = ArrayList<LineWay>()
		while (chosen.size < most) {
			val next = left.maxByOrNull { way -> stretches(way).count { it !in covered } } ?: break
			if (!covered.addAll(stretches(next))) {
				break
			}
			left.remove(next)
			chosen.add(next)
		}
		return chosen
	}

	/** The line on the map: each stretch from one station to the next once, on the [tracks] of the way if these are known, and straight else. */
	fun paths(tracks: Map<LineWay, List<LatLon>>): List<List<LatLon>> {
		if (isBus) {
			return all.map { it.streets }.filter { it.size > 1 }
		}
		val drawn = HashMap<Set<String>, MutableList<Pair<LatLon, LatLon>>>()
		return all.sortedBy { tracks[it].isNullOrEmpty() }.flatMap { way ->
			val stops = way.stops.filter { it.place != null }
			val places = stops.map { it.place!! }
			val track = tracks[way]?.takeIf { it.size > 1 }?.let(::LinePlaces)
			val at = track?.find(places)
			val paths = ArrayList<ArrayList<LatLon>>()
			var isGoingOn = false
			for (i in 0 until stops.lastIndex) {
				// The Circle line comes from Edgware Road to one station called Paddington, and ends there after it has called at another one of that name
				val same = drawn.getOrPut(setOf(keyOf(stops[i]), keyOf(stops[i + 1]))) { ArrayList() }
				if (same.any { (a, b) -> isNear(a, places[i]) && isNear(b, places[i + 1]) || isNear(b, places[i]) && isNear(a, places[i + 1]) }) {
					isGoingOn = false
					continue
				}
				same.add(places[i] to places[i + 1])
				val part = if (track != null && at != null && at[i].metres <= OFF_TRACK_M && at[i + 1].metres <= OFF_TRACK_M) track.part(at[i], at[i + 1])
					else listOf(places[i], places[i + 1])
				if (isGoingOn) paths.last().addAll(part) else paths.add(ArrayList(part))
				isGoingOn = true
			}
			paths
		}
	}

	private fun stretches(way: LineWay): Set<Set<String>> = way.stops.zipWithNext { a, b -> setOf(keyOf(a), keyOf(b)) }.toSet()

	/** The stops of buses share their names with those across the road, and a station can have a number for each of its platforms. */
	private fun keyOf(stop: Stop): String = if (isBus) stop.id.orEmpty() else stationKey(stop.name)

	private companion object {
		const val ACROSS_M = 200.0
		const val MOST_STOPS = 2
		const val OFF_TRACK_M = 400.0
		/** The two directions have a place each for a station, and these are no further apart. */
		const val SAME_PLACE_M = 200.0
		val VIA = Regex("\\bvia\\s+(.+)$")

		/** "Edgware &harr; Morden via Bank". */
		fun viaOf(name: String): String? = VIA.find(name.trim())?.let { Tfl.shortName(it.groupValues[1]) }

		fun isNear(a: LatLon, b: LatLon): Boolean = MapUtils.getDistance(a, b) <= SAME_PLACE_M

		fun isPart(way: List<String>, other: List<String>): Boolean = (0..other.size - way.size).any { other.subList(it, it + way.size) == way }
	}
}
