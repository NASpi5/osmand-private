package net.osmand.plus.mine.directions

/** What speaks for a way by bicycle beside the others to the same place, however long it takes. */
enum class WayMark { LANES, MAIN_ROADS, FLATTER, STAIRS }

/**
 * What to say of each of some ways to one place, which are given by what their roads are like, and by how many metres they go up in all: one word at most, and only where it is better than
 * all the others by a good deal. Nothing where the map does not know the [roads] of each, and nothing of hills where it does not know the [climbs].
 */
internal fun marksOf(roads: List<WayRoads?>, climbs: List<Double?>): List<WayMark?> {
	val known = roads.filterNotNull()
	if (known.size < 2 || known.size < roads.size) {
		return roads.map { null }
	}
	val marks = arrayOfNulls<WayMark>(known.size)
	fun give(mark: WayMark, isBetter: (Int, Int) -> Boolean) {
		val best = known.indices.firstOrNull { way -> known.indices.all { it == way || isBetter(way, it) } }
		if (best != null && marks[best] == null) {
			marks[best] = mark
		}
	}
	give(WayMark.LANES) { way, other ->
		known[way].onLanesOrPaths >= known[other].onLanesOrPaths + LANES_METRES && known[way].shareOnLanesOrPaths >= known[other].shareOnLanesOrPaths + LANES_SHARE
	}
	give(WayMark.MAIN_ROADS) { way, other -> known[way].metres(Ride.MAIN_ROAD) <= known[other].metres(Ride.MAIN_ROAD) - ROADS_METRES }
	give(WayMark.FLATTER) { way, other ->
		val up = climbs[way]
		val more = climbs[other]
		up != null && more != null && up <= more - CLIMB_METRES && up <= more * CLIMB_SHARE
	}
	if (known.any { it.stairs > 0 }) {
		known.indices.filter { known[it].stairs == 0 && marks[it] == null }.forEach { marks[it] = WayMark.STAIRS }
	}
	return marks.toList()
}

private const val LANES_METRES = 400.0
private const val LANES_SHARE = 0.15
private const val ROADS_METRES = 400.0
/** A hill that one does not have to climb: a bridge over a railway is none. */
private const val CLIMB_METRES = 15.0
private const val CLIMB_SHARE = 0.7
