package net.osmand.plus.mine.engine

import gnu.trove.list.array.TIntArrayList
import gnu.trove.list.array.TLongArrayList
import kotlin.math.max
import kotlin.math.min

/**
 * Lines by the rails they run on: points, the stretches from one point to the next, each once, and the lines that run over
 * each stretch, a bit for each. Where a point is, is one number ([spot]): a town has points by the ten thousand.
 */
internal class LineNet {

	val points = TLongArrayList()

	/** The stretches: the numbers of their two ends, the smaller first, and their lines. */
	val begins = TIntArrayList()
	val ends = TIntArrayList()
	val lines = TLongArrayList()

	private val pointNumbers = Places()
	private val stretchNumbers = Places()

	/** How many stretches there are. */
	val size: Int get() = begins.size()

	/** The number of the point at a [spot]. */
	fun point(spot: Long): Int {
		var number = pointNumbers[spot]
		if (number < 0) {
			number = points.size()
			points.add(spot)
			pointNumbers[spot] = number
		}
		return number
	}

	/** The number of the stretch between two points. */
	fun stretch(one: Int, other: Int): Int {
		val key = keyOf(one, other)
		var number = stretchNumbers[key]
		if (number < 0) {
			number = begins.size()
			begins.add(min(one, other))
			ends.add(max(one, other))
			lines.add(0L)
			stretchNumbers[key] = number
		}
		return number
	}

	/** The same, or -1 where there is none. */
	fun known(one: Int, other: Int): Int = stretchNumbers[keyOf(one, other)]

	private fun keyOf(one: Int, other: Int): Long = (min(one, other).toLong() shl 32) or max(one, other).toLong()

	fun clear() {
		points.clear()
		begins.clear()
		ends.clear()
		lines.clear()
		pointNumbers.clear()
		stretchNumbers.clear()
	}

	/** The stretches as they meet at the points. [shown] is what counts of the lines of each: none, and it is left out. */
	inner class Joints(private val shown: LongArray) {

		/** All in one list, in which those that meet at a point follow each other: where they begin. */
		private val firstAt = IntArray(points.size() + 1)
		private val meeting: IntArray

		init {
			for (stretch in shown.indices) {
				if (shown[stretch] != 0L) {
					firstAt[begins.getQuick(stretch) + 1]++
					firstAt[ends.getQuick(stretch) + 1]++
				}
			}
			for (point in 0 until points.size()) {
				firstAt[point + 1] += firstAt[point]
			}
			meeting = IntArray(firstAt[points.size()])
			val filled = IntArray(points.size())
			for (stretch in shown.indices) {
				if (shown[stretch] != 0L) {
					val begin = begins.getQuick(stretch)
					meeting[firstAt[begin] + filled[begin]++] = stretch
					val end = ends.getQuick(stretch)
					meeting[firstAt[end] + filled[end]++] = stretch
				}
			}
		}

		/** How many stretches with a line of [mask] meet at a point. */
		fun ways(point: Int, mask: Long): Int {
			var ways = 0
			for (i in firstAt[point] until firstAt[point + 1]) {
				if (shown[meeting[i]] and mask != 0L) {
					ways++
				}
			}
			return ways
		}

		/**
		 * The stretches joined end to end: each goes on for as long as one other with the same lines of [mask] begins where
		 * it ends, and only one. [onChain] gets the points of each such chain, in a list that is used again, and its lines.
		 */
		fun chains(mask: Long, onChain: (TIntArrayList, Long) -> Unit) {
			val done = BooleanArray(shown.size)
			val before = TIntArrayList()
			val chain = TIntArrayList()
			for (stretch in shown.indices) {
				val set = shown[stretch] and mask
				if (set == 0L || done[stretch]) {
					continue
				}
				done[stretch] = true
				before.resetQuick()
				follow(stretch, begins.getQuick(stretch), mask, done, before)
				chain.resetQuick()
				for (i in before.size() - 1 downTo 0) {
					chain.add(before.getQuick(i))
				}
				chain.add(begins.getQuick(stretch))
				chain.add(ends.getQuick(stretch))
				follow(stretch, ends.getQuick(stretch), mask, done, chain)
				onChain(chain, set)
			}
		}

		/** The points that come after [point], where [stretch] ends. */
		private fun follow(stretch: Int, point: Int, mask: Long, done: BooleanArray, into: TIntArrayList) {
			val set = shown[stretch] and mask
			var last = stretch
			var at = point
			while (true) {
				var next = -1
				var ways = 0
				for (i in firstAt[at] until firstAt[at + 1]) {
					val other = meeting[i]
					if (other != last && shown[other] and mask == set) {
						next = other
						ways++
					}
				}
				if (ways != 1 || done[next]) {
					return
				}
				done[next] = true
				at = if (begins.getQuick(next) == at) ends.getQuick(next) else begins.getQuick(next)
				into.add(at)
				last = next
			}
		}
	}

	/**
	 * The place in a list by a number, as a map from one to the other without an object for each: there are points and
	 * stretches by the ten thousand.
	 */
	class Places {
		private var keys = LongArray(FIRST_SIZE)
		// The place and one more: nothing is at 0
		private var values = IntArray(FIRST_SIZE)
		private var count = 0

		/** The place of [key], or -1. */
		operator fun get(key: Long): Int {
			val mask = keys.size - 1
			var slot = spread(key) and mask
			while (true) {
				val value = values[slot]
				if (value == 0) {
					return -1
				}
				if (keys[slot] == key) {
					return value - 1
				}
				slot = (slot + 1) and mask
			}
		}

		/** For a [key] that is not in yet. */
		operator fun set(key: Long, place: Int) {
			if ((count + 1) * 2 > keys.size) {
				val oldKeys = keys
				val oldValues = values
				keys = LongArray(oldKeys.size * 2)
				values = IntArray(oldValues.size * 2)
				for (i in oldKeys.indices) {
					if (oldValues[i] != 0) {
						put(oldKeys[i], oldValues[i])
					}
				}
			}
			put(key, place + 1)
			count++
		}

		fun clear() {
			keys = LongArray(FIRST_SIZE)
			values = IntArray(FIRST_SIZE)
			count = 0
		}

		private fun put(key: Long, value: Int) {
			val mask = keys.size - 1
			var slot = spread(key) and mask
			while (values[slot] != 0) {
				slot = (slot + 1) and mask
			}
			keys[slot] = key
			values[slot] = value
		}

		/** Spreads a number over all of an Int, so that numbers that are near each other fall far apart. */
		private fun spread(key: Long): Int {
			var z = key * -0x61c8864680b583ebL
			z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
			z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
			return (z xor (z ushr 31)).toInt() and Int.MAX_VALUE
		}

		private companion object {
			const val FIRST_SIZE = 1 shl 12
		}
	}

	companion object {
		/** A point is one number: its latitude in 0.00001 degrees from the south pole, times this, plus its longitude. */
		private const val ACROSS = 40_000_000L
		private const val SOUTH = 9_000_000L
		private const val WEST = 18_000_000L

		/** Where a point is, to the metre or so. */
		fun spot(latitude: Double, longitude: Double): Long =
			(Math.round(latitude * 1e5) + SOUTH) * ACROSS + (Math.round(longitude * 1e5) + WEST)

		fun latitude(spot: Long): Double = (spot / ACROSS - SOUTH) / 1e5

		fun longitude(spot: Long): Double = (spot % ACROSS - WEST) / 1e5
	}
}
