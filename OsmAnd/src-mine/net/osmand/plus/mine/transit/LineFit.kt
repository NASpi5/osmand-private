package net.osmand.plus.mine.transit

import java.util.Locale

/** When a bus or a train is at one of the stops ahead of it. */
internal class Due(
	/** A station can have a number for each of its platforms, and be told once for each of them. */
	val ids: MutableList<String>,
	val name: String,
	val isBus: Boolean,
	val at: Long,
	val direction: String? = null,
	/** Where it is meanwhile, as TfL puts it. */
	val whereabouts: String? = null,
	/** TfL says so of this very bus or train. */
	val isTold: Boolean = true
) {
	val key = stationKey(name)

	/** The stops of buses share their names with those across the road: only their numbers tell them apart. */
	fun isAt(id: String, stop: Stop?): Boolean = id in ids || !isBus && stop != null && stationKey(stop.name) == key
}

/**
 * One of the ways that a line takes, with a bus or a train laid on it: which of its stops are ahead, and where it comes from and goes
 * to. TfL tells where one is due in the next half hour, and which ways its lines take. It does not say which of them this one is on.
 */
internal class LineFit private constructor(
	val routes: LineRoutes,
	/** The stops of that way, by their numbers. */
	val way: List<String>,
	/** What is known of the stops, and which stop of the way each is at: as much of it as is there in its turn. */
	val chain: List<Pair<Due, Int>>,
	/** What is known besides. Two stops close together can be told the wrong way round. */
	val astray: List<Due>,
	/** Which stop one looks from. */
	val own: Int,
	/** The last one that it goes to. */
	val end: Int,
	/** That is where it says it goes. */
	private val hasEnd: Boolean,
	/** It gets to where one wants to get off. */
	private val hasUntil: Boolean,
	private val known: Int
) {
	/** The first one on which it is known to have been: ways that are one from here on can have come from several places. */
	var start = 0
		private set

	/** Most of what is known is on it, and it leads to the right place. */
	val isRight: Boolean get() = chain.size * 2 > known && (hasEnd || hasUntil && known > 1)

	/** At least it tells something of the way, or of its end. */
	val isUseful: Boolean get() = chain.size * 2 > known && end > own

	fun stop(index: Int): Stop? = routes.stops[way[index]]

	private fun behind(): List<String> = way.subList(0, minOf(chain.first().second, own))

	companion object {
		private val AS_GOOD: Comparator<LineFit> = compareBy({ it.chain.size }, { it.hasEnd }, { it.hasUntil })
		val BEST: Comparator<LineFit> = AS_GOOD.thenByDescending { it.way.size }

		/**
		 * The best of those ways; null if none of them has the [own] stop. [dues]: all that is known of the stops, soonest first, among
		 * them the own one. [destination]: where it goes, by its number or by its name. [until]: where one wants to get off.
		 */
		fun find(routes: LineRoutes, dues: List<Due>, own: Due, destinationId: String?, destination: String?, until: Due?): LineFit? {
			val fits = routes.ways.mapNotNull { fit(routes, it, dues, own, destinationId, destination?.let(::stationKey), until) }
			val best = fits.maxWithOrNull(BEST) ?: return null
			val back = best.behind()
			best.start = back.size - fits.filter { AS_GOOD.compare(it, best) == 0 }.minOf { other ->
				back.asReversed().zip(other.behind().asReversed()).takeWhile { (a, b) -> a == b }.size
			}
			return best
		}

		private fun fit(routes: LineRoutes, way: List<String>, dues: List<Due>, own: Due, destinationId: String?, destination: String?, until: Due?): LineFit? {
			fun isAt(index: Int, due: Due) = due.isAt(way[index], routes.stops[way[index]])
			val chain = inTurn(way.size, dues, ::isAt)
			val ownAt = chain.firstOrNull { it.first === own }?.second ?: way.indices.firstOrNull { isAt(it, own) } ?: return null
			val last = maxOf(chain.lastOrNull()?.second ?: 0, ownAt)
			val end = (last until way.size).firstOrNull { way[it] == destinationId }
				?: (last until way.size).firstOrNull { at -> destination != null && routes.stops[way[at]]?.let { stationKey(it.name) } == destination }
			val left = until?.let { due -> (ownAt until way.size).firstOrNull { isAt(it, due) } }
			return LineFit(routes, way, chain, dues.filter { due -> chain.none { it.first === due } }, ownAt, end ?: maxOf(last, left ?: 0), end != null,
				until == null || left != null, dues.size)
		}

		/** The most of the [dues] that come one after the other on the way, each with its stop. */
		private fun inTurn(size: Int, dues: List<Due>, isAt: (Int, Due) -> Boolean): List<Pair<Due, Int>> {
			class Spot(val turn: Int, val at: Int) {
				var length = 1
				var before: Spot? = null
			}
			val spots = dues.flatMapIndexed { turn, due -> (0 until size).filter { isAt(it, due) }.map { Spot(turn, it) } }
			for ((i, spot) in spots.withIndex()) {
				for (j in 0 until i) {
					val before = spots[j]
					if (before.turn < spot.turn && before.at < spot.at && before.length >= spot.length) {
						spot.length = before.length + 1
						spot.before = before
					}
				}
			}
			return generateSequence(spots.maxByOrNull { it.length }) { it.before }.map { dues[it.turn] to it.at }.toList().asReversed()
		}
	}
}

private val IN_BRACKETS = Regex("\\(.*?\\)")

/** One and the same for "London Paddington", "Paddington Underground Station" and "Paddington (H&C Line)". */
internal fun stationKey(name: String): String =
	Tfl.shortName(name).replace(IN_BRACKETS, "").trim().lowercase(Locale.UK).removePrefix("london ")
