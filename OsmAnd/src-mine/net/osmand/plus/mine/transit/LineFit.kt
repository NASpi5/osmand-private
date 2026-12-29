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
	fun isAt(id: String, routes: LineRoutes): Boolean = id in ids || !isBus && routes.keys[id] == key
}

/** Where a bus or a train ends, in the words of the service. */
internal class Goal(val id: String?, name: String?, private val isBus: Boolean) {
	private val key: String? = name?.let(::stationKey)?.ifEmpty { null }

	val isKnown: Boolean get() = id != null || key != null

	fun isAt(due: Due): Boolean = id != null && id in due.ids || !isBus && due.key == key

	/**
	 * Which of the stops of a way that is, from the one at [from] on; null if none of them is. A bus says so in other words than the
	 * stops do: for "Victoria" it goes to "Westminster Cathedral / Victoria".
	 */
	fun find(way: List<String>, routes: LineRoutes, from: Int): Int? {
		val rest = from until way.size
		rest.firstOrNull { way[it] == id }?.let { return it }
		val key = key ?: return null
		return if (isBus) rest.lastOrNull { at -> " ${plain(routes.keys[way[at]].orEmpty())} ".contains(" ${plain(key)} ") }
		else rest.firstOrNull { at -> routes.keys[way[at]] == key }
	}

	private fun plain(name: String): String = name.lowercase(Locale.UK).replace(NOT_LETTERS, " ").trim()

	private companion object {
		val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")
	}
}

/**
 * One of the ways that a line takes, with a bus or a train laid on it: which of its stops are ahead, and where it comes from and goes
 * to. TfL tells where one is due in the next half hour, and which ways its lines take. It does not say which of them this one is on.
 */
internal class LineFit private constructor(
	val routes: LineRoutes,
	/** The stops of that way, by their numbers. */
	val way: List<String>,
	/** What is known of the stops, and which stop of the way each is at: as much of it as is there in its turn, the own one among it. */
	val chain: List<Pair<Due, Int>>,
	/** What is known besides. Two stops close together can be told the wrong way round. */
	val astray: List<Due>,
	/** Which stop one looks from. */
	val own: Int,
	/** The last one that it goes to, as far as that is known. */
	val end: Int,
	/** That is where it says it goes. */
	val hasEnd: Boolean,
	/** It gets to where one wants to get off. */
	private val hasUntil: Boolean
) {
	/** The first one on which it is known to have been: ways that are one from here on can have come from several places. */
	var start = 0
		private set

	private val isMostOn: Boolean get() = chain.size > astray.size

	/** Most of what is known is on it, and it leads to the right place. */
	val isRight: Boolean get() = isMostOn && (hasEnd || hasUntil && chain.size > 1)

	/** At least it tells something of the way, or of its end. */
	val isUseful: Boolean get() = isMostOn && end > own

	fun stop(index: Int): Stop? = routes.stops[way[index]]

	private fun behind(): List<String> = way.subList(0, minOf(chain.first().second, own))

	companion object {
		private val AS_GOOD: Comparator<LineFit> = compareBy({ it.chain.size }, { it.hasEnd }, { it.hasUntil })
		val BEST: Comparator<LineFit> = AS_GOOD.thenByDescending { it.way.size }

		/**
		 * The best of those ways; null if none of them has the [own] stop. [dues]: all that is known of the stops, soonest first, among
		 * them the own one. [until]: where one wants to get off. [isCut]: there is more to come than is known.
		 */
		fun find(routes: LineRoutes, dues: List<Due>, own: Due, goal: Goal, until: Due?, isCut: Boolean): LineFit? {
			val trip = trip(dues, own, goal)
			val fits = routes.ways.mapNotNull { fit(routes, it, trip, own, goal, until, isCut) }
			val best = fits.maxWithOrNull(BEST) ?: return null
			val back = best.behind()
			best.start = back.size - fits.filter { AS_GOOD.compare(it, best) == 0 }.minOf { other ->
				back.asReversed().zip(other.behind().asReversed()).takeWhile { (a, b) -> a == b }.size
			}
			return best
		}

		/** Without what a train does before it sets out on that way and after it has got to its end. TfL tells that in one go. */
		private fun trip(dues: List<Due>, own: Due, goal: Goal): List<Due> {
			val turn = dues.indexOf(own)
			val from = (turn - 1 downTo 0).firstOrNull { goal.isAt(dues[it]) } ?: 0
			val to = (turn + 1..dues.lastIndex).firstOrNull { goal.isAt(dues[it]) } ?: dues.lastIndex
			return dues.subList(from, to + 1)
		}

		private fun fit(routes: LineRoutes, way: List<String>, dues: List<Due>, own: Due, goal: Goal, until: Due?, isCut: Boolean): LineFit? {
			fun isAt(index: Int, due: Due) = due.isAt(way[index], routes)
			val turn = dues.indexOf(own)
			// The Circle line passes the station where it ends once before
			val chain = way.indices.filter { isAt(it, own) }.map { at ->
				inTurn(dues.subList(0, turn), 0 until at, ::isAt) + (own to at) + inTurn(dues.subList(turn + 1, dues.size), at + 1 until way.size, ::isAt)
			}.maxByOrNull { it.size } ?: return null
			val ownAt = chain.first { it.first === own }.second
			val last = chain.last().second
			val end = goal.find(way, routes, last)
			val left = until?.let { due -> (ownAt until way.size).firstOrNull { isAt(it, due) } }
			// Where a bus goes does not always have a stop of that name: unless it is known to end before, it goes all the way
			val far = if (own.isBus && isCut) way.lastIndex else maxOf(last, left ?: 0)
			return LineFit(routes, way, chain, dues.filter { due -> chain.none { it.first === due } }, ownAt, end ?: far, end != null, until == null || left != null)
		}

		/** The most of the [dues] that come one after the other on that part of the way, each with its stop. */
		private fun inTurn(dues: List<Due>, part: IntRange, isAt: (Int, Due) -> Boolean): List<Pair<Due, Int>> {
			class Spot(val turn: Int, val at: Int) {
				var length = 1
				var before: Spot? = null
			}
			val spots = dues.flatMapIndexed { turn, due -> part.filter { isAt(it, due) }.map { Spot(turn, it) } }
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

/** One and the same for "London Paddington", "Paddington Underground Station" and "Paddington (H&C Line)-Underground". */
internal fun stationKey(name: String): String =
	Tfl.shortName(name).replace(IN_BRACKETS, "").trim().lowercase(Locale.UK).removeSuffix(" station").removePrefix("london ")
