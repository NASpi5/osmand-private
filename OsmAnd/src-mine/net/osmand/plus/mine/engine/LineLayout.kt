package net.osmand.plus.mine.engine

import gnu.trove.list.array.TIntArrayList
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lays lines out as a map of the Tube shows them, and Google Maps: a line is one line, not one for each direction, and the
 * lines of a corridor lie side by side on one track. OpenStreetMap has the rails of each direction by themselves, some metres
 * apart on the ground and some tens of metres in a tunnel: every line was a pair of lines, and three lines in one tunnel
 * a band of six.
 *
 * The lines are taken one after the other, those of a kind the longest first, and each is walked along from end to end. Where
 * a track lies beside it already, its own of the other direction or that of another line of its kind, the line goes onto that
 * one. Elsewhere it brings its own. It leaves a track and joins it at a shallow angle, as a train does.
 */
internal class LineLayout(private val rails: LineNet, private val kinds: IntArray) {

	/** The tracks laid so far, each with the lines that lie on it. */
	val tracks = LineNet()

	/** Where each point of the tracks is, in metres from the equator and from the line south through Greenwich. */
	private val xs = Metres()
	private val ys = Metres()

	/** The way that a track came with, by its number: a line stays on one track for as long as it can. */
	private val wayOf = TIntArrayList()

	// The tracks that meet at each point, in a list of their ends (two for a track: 2n and 2n + 1): the first of a point, and
	// the one after each
	private val firstEnd = TIntArrayList()
	private val nextEnd = TIntArrayList()

	// The tracks near a spot: squares by where they are, the first entry of each, and for each entry its track and the next one
	private val squares = LineNet.Places()
	private val firstIn = TIntArrayList()
	private val nextIn = TIntArrayList()
	private val trackIn = TIntArrayList()

	/** The lines of each group of kinds, by their bits. */
	private val groups = LongArray(GROUPS)

	private var ways = 0
	private val across: Double

	init {
		var south = 90.0
		var north = -90.0
		for (i in 0 until rails.points.size()) {
			val latitude = LineNet.latitude(rails.points.getQuick(i))
			south = min(south, latitude)
			north = max(north, latitude)
		}
		// One scale for all, so that a point is at one place whatever line it is of
		across = METRES * cos(Math.toRadians(if (south > north) 0.0 else (south + north) / 2))
		kinds.forEachIndexed { line, kind -> groups[groupOf(kind)] = groups[groupOf(kind)] or (1L shl line) }
	}

	fun latitude(point: Int): Double = ys[point] / METRES

	fun longitude(point: Int): Double = xs[point] / across

	/** Lays out all the lines: [tracks] has them then. */
	fun lay() {
		val shown = LongArray(rails.size) { rails.lines.getQuick(it) }
		val lengths = DoubleArray(kinds.size)
		for (stretch in shown.indices) {
			val begin = rails.points.getQuick(rails.begins.getQuick(stretch))
			val end = rails.points.getQuick(rails.ends.getQuick(stretch))
			val east = (LineNet.longitude(end) - LineNet.longitude(begin)) * across
			val north = (LineNet.latitude(end) - LineNet.latitude(begin)) * METRES
			val length = sqrt(east * east + north * north)
			for (line in kinds.indices) {
				if (shown[stretch] and (1L shl line) != 0L) {
					lengths[line] += length
				}
			}
		}
		val joints = rails.Joints(shown)
		for (line in kinds.indices.sortedWith(compareBy({ kinds[it] }, { -lengths[it] }))) {
			lay(line, joints)
		}
	}

	private fun lay(line: Int, joints: LineNet.Joints) {
		val bit = 1L shl line
		val group = groupOf(kinds[line])
		val walks = ArrayList<Walk>()
		joints.chains(bit) { chain, _ ->
			walks.add(walk(chain, joints.ways(chain.getQuick(0), bit) > 1, joints.ways(chain.getQuick(chain.size() - 1), bit) > 1))
		}
		walks.sortByDescending { it.length }
		val loose = TIntArrayList()
		for (walk in walks) {
			lay(walk, bit, group, ways++, loose)
		}
		for (i in 0 until loose.size()) {
			trim(loose.getQuick(i), bit)
		}
	}

	/** A chain of a line's stretches as points that are some [STEP] metres apart. */
	private fun walk(chain: TIntArrayList, isBegun: Boolean, goesOn: Boolean): Walk {
		val x = Metres()
		val y = Metres()
		for (i in 0 until chain.size()) {
			val spot = rails.points.getQuick(chain.getQuick(i))
			val toX = LineNet.longitude(spot) * across
			val toY = LineNet.latitude(spot) * METRES
			if (i == 0) {
				x.add(toX)
				y.add(toY)
				continue
			}
			val before = rails.points.getQuick(chain.getQuick(i - 1))
			val fromX = LineNet.longitude(before) * across
			val fromY = LineNet.latitude(before) * METRES
			val parts = (distance(fromX, fromY, toX, toY) / STEP).toInt() + 1
			for (part in 1..parts) {
				val nextX = fromX + (toX - fromX) * part / parts
				val nextY = fromY + (toY - fromY) * part / parts
				// Not the points that are near the one before, but for the last
				if (distance(nextX, nextY, x[x.size - 1], y[y.size - 1]) >= NEAR) {
					x.add(nextX)
					y.add(nextY)
				} else if (i == chain.size() - 1 && part == parts) {
					if (x.size > 1) {
						x.size--
						y.size--
					}
					x.add(nextX)
					y.add(nextY)
				}
			}
		}
		return Walk(x.toArray(), y.toArray(), isBegun, goesOn)
	}

	/** One walk along a line. Where it began or ended in the middle of its line goes into [loose]: see [trim]. */
	private fun lay(walk: Walk, bit: Long, group: Int, number: Int, loose: TIntArrayList) {
		val size = walk.size
		val beside = Beside(size)
		val turns = if (walk.length > 2 * TURNED) Turns(walk) else null
		var way = -1
		for (i in 0 until size) {
			val found = near(walk.x[i], walk.y[i], walk.wayX[i], walk.wayY[i], bit, group, way)
			if (found && foundOwn) {
				beside.set(i, foundOff, foundNear, true, foundPoint, -1)
				way = foundWay
				continue
			}
			val back = turns?.beside(i) ?: -1
			if (back >= 0) {
				beside.set(i, turns!!.off, turns.off <= SAME, true, -1, back)
				way = number
			} else if (found) {
				beside.set(i, foundOff, foundNear, false, foundPoint, -1)
				way = foundWay
			} else {
				way = -1
			}
		}
		val parts = beside.parts(walk.along)
		// The points that go onto a track, those that bring their own, and those that do neither
		val goes = IntArray(size) { OWN }
		for (k in parts.indices) {
			val part = parts[k]
			if (!part.isBeside) {
				continue
			}
			for (i in part.from until part.to) {
				goes[i] = if (beside.isKnown(i)) ONTO else NOT
			}
			var first = (part.from until part.to).firstOrNull { goes[it] == ONTO } ?: continue
			val last = (part.to - 1 downTo part.from).first { goes[it] == ONTO }
			// Onto the track and off it at a shallow angle: the farther it is, the longer the way. One point at least is on it
			if (k > 0) {
				for (i in part.from until last) {
					if (walk.along[i] - walk.along[part.from] < 2 * beside.off[first]) {
						goes[i] = NOT
					}
				}
				first = (part.from..last).first { goes[it] == ONTO }
			}
			if (k + 1 < parts.size) {
				for (i in part.to - 1 downTo first + 1) {
					if (walk.along[part.to - 1] - walk.along[i] < 2 * beside.off[last]) {
						goes[i] = NOT
					}
				}
			}
		}
		// The point of the tracks that each point of the walk has come to
		val at = IntArray(size) { -1 }
		var begun = -1
		var last = -1
		for (i in 0 until size) {
			if (goes[i] == NOT) {
				continue
			}
			val point = when {
				goes[i] == OWN -> point(walk.x[i], walk.y[i])
				beside.point[i] >= 0 -> beside.point[i]
				else -> at[beside.back[i]]
			}
			if (point < 0) {
				// The part of the walk beside this one was not laid itself
				continue
			}
			if (last >= 0 && at[last] != point) {
				val gone = walk.along[i] - walk.along[last]
				if (goes[i] == ONTO && goes[last] == ONTO) {
					if (!goAlong(at[last], point, max(LONGEST, 1.5 * gone), bit)) {
						// Onto a track that this one does not meet: at a shallow angle too
						val aside = abs((xs[point] - xs[at[last]]) * walk.wayY[i] - (ys[point] - ys[at[last]]) * walk.wayX[i])
						if (aside > ASIDE && gone < 2 * aside && i + 1 < size && goes[i + 1] == ONTO) {
							continue
						}
						join(at[last], point, bit, number)
					}
				} else {
					join(at[last], point, bit, number)
				}
			}
			at[i] = point
			last = i
			if (begun < 0) {
				begun = i
			}
		}
		if (begun >= 0) {
			if (walk.isBegun) {
				loose.add(at[begun])
			}
			if (walk.goesOn) {
				loose.add(at[last])
			}
		}
	}

	// What [near] found: how far off the track is, whether that is near enough to go onto it, the end of it that is nearer,
	// whether the line is on it already, and the way it came with
	private var foundOff = 0.0
	private var foundNear = false
	private var foundPoint = -1
	private var foundOwn = false
	private var foundWay = -1

	/** Whether a track lies beside a spot and runs the same way. Of several the line's own, or that of the [way] it is on. */
	private fun near(x: Double, y: Double, wayX: Double, wayY: Double, bit: Long, group: Int, way: Int): Boolean {
		val square = squares[squareAt(x, y)]
		if (square < 0) {
			return false
		}
		var least = Double.MAX_VALUE
		var entry = firstIn.getQuick(square)
		while (entry >= 0) {
			val track = trackIn.getQuick(entry)
			entry = nextIn.getQuick(entry)
			val on = tracks.lines.getQuick(track)
			if (on == 0L) {
				continue
			}
			val begin = tracks.begins.getQuick(track)
			val end = tracks.ends.getQuick(track)
			val east = xs[end] - xs[begin]
			val north = ys[end] - ys[begin]
			val length = sqrt(east * east + north * north)
			if (length < 0.5 || abs(east * wayX + north * wayY) < SAME_WAY * length) {
				continue
			}
			val share = (((x - xs[begin]) * east + (y - ys[begin]) * north) / (length * length)).coerceIn(0.0, 1.0)
			val off = distance(xs[begin] + east * share, ys[begin] + north * share, x, y)
			val isOwn = on and bit != 0L
			val isKind = on and groups[group] != 0L
			if (off > (if (isOwn) SAME_OUT else if (isKind) OTHER_OUT else SHARED_OUT)) {
				continue
			}
			val cost = off - (if (isOwn) 30 else 0) - (if (wayOf.getQuick(track) == way) 15 else 0)
			if (cost < least) {
				least = cost
				foundOff = off
				foundNear = off <= (if (isOwn) SAME else if (isKind) OTHER else SHARED)
				foundPoint = if (share < 0.5) begin else end
				foundOwn = isOwn
				foundWay = wayOf.getQuick(track)
			}
		}
		return least < Double.MAX_VALUE
	}

	/** The point of the tracks at a spot. */
	private fun point(x: Double, y: Double): Int {
		val point = tracks.point(LineNet.spot(y / METRES, x / across))
		if (point == xs.size) {
			xs.add(x)
			ys.add(y)
			firstEnd.add(-1)
		}
		return point
	}

	/** Puts a line on the track from one point straight to another. */
	private fun join(one: Int, other: Int, bit: Long, way: Int) {
		if (one == other) {
			return
		}
		val track = tracks.stretch(one, other)
		tracks.lines.setQuick(track, tracks.lines.getQuick(track) or bit)
		if (track < wayOf.size()) {
			return
		}
		wayOf.add(way)
		val begin = tracks.begins.getQuick(track)
		val end = tracks.ends.getQuick(track)
		nextEnd.add(firstEnd.getQuick(begin))
		firstEnd.setQuick(begin, 2 * track)
		nextEnd.add(firstEnd.getQuick(end))
		firstEnd.setQuick(end, 2 * track + 1)
		for (column in square(min(xs[begin], xs[end]) - SAME_OUT)..square(max(xs[begin], xs[end]) + SAME_OUT)) {
			for (row in square(min(ys[begin], ys[end]) - SAME_OUT)..square(max(ys[begin], ys[end]) + SAME_OUT)) {
				val key = keyOf(column, row)
				var square = squares[key]
				if (square < 0) {
					square = firstIn.size()
					squares[key] = square
					firstIn.add(-1)
				}
				trackIn.add(track)
				nextIn.add(firstIn.getQuick(square))
				firstIn.setQuick(square, trackIn.size() - 1)
			}
		}
	}

	// For [goAlong]: how far each point is from where it began, from which point that is, and in which search it was found
	private var far = DoubleArray(0)
	private var cameFrom = IntArray(0)
	private var foundIn = IntArray(0)
	private var search = 0
	private val waiting = TIntArrayList()

	/** Puts a line on the shortest way over the tracks from one point to another. False if there is none of at most [most] metres. */
	private fun goAlong(from: Int, to: Int, most: Double, bit: Long): Boolean {
		val straight = tracks.known(from, to)
		if (straight >= 0 && tracks.lines.getQuick(straight) != 0L) {
			tracks.lines.setQuick(straight, tracks.lines.getQuick(straight) or bit)
			return true
		}
		if (far.size < xs.size) {
			val room = max(1024, 2 * xs.size)
			far = far.copyOf(room)
			cameFrom = cameFrom.copyOf(room)
			foundIn = foundIn.copyOf(room)
		}
		search++
		far[from] = 0.0
		foundIn[from] = search
		waiting.resetQuick()
		waiting.add(from)
		var nearest = most
		var isFound = false
		var next = 0
		while (next < waiting.size()) {
			val point = waiting.getQuick(next++)
			var end = firstEnd.getQuick(point)
			while (end >= 0) {
				val track = end shr 1
				val other = if (end and 1 == 0) tracks.ends.getQuick(track) else tracks.begins.getQuick(track)
				end = nextEnd.getQuick(end)
				if (tracks.lines.getQuick(track) == 0L) {
					continue
				}
				val gone = far[point] + distance(xs[point], ys[point], xs[other], ys[other])
				if (gone > nearest || foundIn[other] == search && gone >= far[other]) {
					continue
				}
				far[other] = gone
				foundIn[other] = search
				cameFrom[other] = point
				if (other == to) {
					nearest = gone
					isFound = true
				} else {
					waiting.add(other)
				}
			}
		}
		if (isFound) {
			var point = to
			while (point != from) {
				val track = tracks.known(cameFrom[point], point)
				tracks.lines.setQuick(track, tracks.lines.getQuick(track) or bit)
				point = cameFrom[point]
			}
		}
		return isFound
	}

	/**
	 * Takes a line off a short track that it does not go on from, though it does so on the ground: the rails that it goes on by
	 * have been laid onto another track, which leaves this one an end in the middle of nowhere.
	 */
	private fun trim(end: Int, bit: Long) {
		val gone = TIntArrayList()
		var point = end
		var came = -1
		var length = 0.0
		while (true) {
			var next = -1
			var ways = 0
			var entry = firstEnd.getQuick(point)
			while (entry >= 0) {
				val track = entry shr 1
				if (track != came && tracks.lines.getQuick(track) and bit != 0L) {
					next = entry
					ways++
				}
				entry = nextEnd.getQuick(entry)
			}
			if (ways != 1) {
				if (came < 0 || ways == 0) {
					return
				}
				break
			}
			came = next shr 1
			gone.add(came)
			val other = if (next and 1 == 0) tracks.ends.getQuick(came) else tracks.begins.getQuick(came)
			length += distance(xs[point], ys[point], xs[other], ys[other])
			if (length > STUB) {
				return
			}
			point = other
		}
		for (i in 0 until gone.size()) {
			val track = gone.getQuick(i)
			tracks.lines.setQuick(track, tracks.lines.getQuick(track) and bit.inv())
		}
	}

	private fun squareAt(x: Double, y: Double): Long = keyOf(square(x), square(y))

	/** Numbers in a row that are not boxed. */
	private class Metres {
		private var values = DoubleArray(64)
		var size = 0

		fun add(value: Double) {
			if (size == values.size) {
				values = values.copyOf(2 * size)
			}
			values[size++] = value
		}

		operator fun get(index: Int): Double = values[index]

		fun toArray(): DoubleArray = values.copyOf(size)
	}

	/** Points along a line: where each is, the way it goes on there, and how far it is from the first. */
	private class Walk(val x: DoubleArray, val y: DoubleArray, val isBegun: Boolean, val goesOn: Boolean) {
		val size = x.size
		val wayX = DoubleArray(size)
		val wayY = DoubleArray(size)
		val along = DoubleArray(size)
		val length: Double get() = along[size - 1]

		init {
			for (i in 0 until size) {
				val from = max(0, i - 1)
				val to = min(size - 1, i + 1)
				val length = distance(x[from], y[from], x[to], y[to])
				if (length > 0) {
					wayX[i] = (x[to] - x[from]) / length
					wayY[i] = (y[to] - y[from]) / length
				}
				if (i > 0) {
					along[i] = along[i - 1] + distance(x[i - 1], y[i - 1], x[i], y[i])
				}
			}
		}
	}

	/** Where a walk comes back beside a part of its own: a line turns round at its end, and goes back on the other track. */
	private class Turns(private val walk: Walk) {
		private val squares = LineNet.Places()
		private val firstIn = TIntArrayList()
		private val nextIn = IntArray(walk.size)

		/** How far off the point is that was found last. */
		var off = 0.0
			private set

		init {
			for (i in 0 until walk.size) {
				val key = keyOf(square(walk.x[i]), square(walk.y[i]))
				var square = squares[key]
				if (square < 0) {
					square = firstIn.size()
					squares[key] = square
					firstIn.add(-1)
				}
				nextIn[i] = firstIn.getQuick(square)
				firstIn.setQuick(square, i)
			}
		}

		/** The point beside point [i] of those well before it, or -1. */
		fun beside(i: Int): Int {
			var found = -1
			off = Double.MAX_VALUE
			val column = square(walk.x[i])
			val row = square(walk.y[i])
			for (near in column - 1..column + 1) {
				for (above in row - 1..row + 1) {
					val square = squares[keyOf(near, above)]
					var other = if (square < 0) -1 else firstIn.getQuick(square)
					while (other >= 0) {
						if (walk.along[i] - walk.along[other] >= TURNED
							&& abs(walk.wayX[i] * walk.wayX[other] + walk.wayY[i] * walk.wayY[other]) >= SAME_WAY) {
							val east = walk.x[other] - walk.x[i]
							val north = walk.y[other] - walk.y[i]
							val aside = abs(east * walk.wayY[i] - north * walk.wayX[i])
							if (abs(east * walk.wayX[i] + north * walk.wayY[i]) <= STEP && aside <= SAME_OUT && aside < off) {
								off = aside
								found = other
							}
						}
						other = nextIn[other]
					}
				}
			}
			return found
		}
	}

	/** What lies beside each point of a walk: a [point] of the tracks, or one of the walk itself further [back]. */
	private class Beside(private val size: Int) {
		val off = DoubleArray(size)
		val point = IntArray(size) { -1 }
		val back = IntArray(size) { -1 }
		private val isNear = BooleanArray(size)
		private val isOwn = BooleanArray(size)

		fun set(i: Int, off: Double, isNear: Boolean, isOwn: Boolean, point: Int, back: Int) {
			this.off[i] = off
			this.isNear[i] = isNear
			this.isOwn[i] = isOwn
			this.point[i] = point
			this.back[i] = back
		}

		fun isKnown(i: Int): Boolean = point[i] >= 0 || back[i] >= 0

		/**
		 * The walk in parts, beside another track and by itself in turn. It is beside one from where it comes near enough, for
		 * as long as it does not go much farther off. Not for a moment only, where two lines cross, nor away from it and back.
		 */
		fun parts(along: DoubleArray): List<Part> {
			val flags = BooleanArray(size)
			var isBeside = false
			for (i in 0 until size) {
				isBeside = isKnown(i) && (isBeside || isNear[i])
				flags[i] = isBeside
			}
			isBeside = false
			for (i in size - 1 downTo 0) {
				isBeside = isKnown(i) && (isBeside || isNear[i])
				flags[i] = flags[i] || isBeside
			}
			// How many points up to each have the line's own track beside them
			val own = IntArray(size + 1)
			for (i in 0 until size) {
				own[i + 1] = own[i] + if (isOwn[i]) 1 else 0
			}
			val parts = ArrayList<Part>()
			for (i in 0 until size) {
				if (i == 0 || flags[i] != flags[i - 1]) {
					parts.add(Part(flags[i], i, i + 1))
				} else {
					parts[parts.size - 1].to = i + 1
				}
			}
			while (parts.size > 1) {
				var worst = -1
				var least = 1.0
				for (k in parts.indices) {
					val part = parts[k]
					val length = along[min(part.to, size - 1)] - along[part.from]
					val wanted = when {
						!part.isBeside -> if (k == 0 || k == parts.size - 1) LEAST_END else LEAST_OWN
						(own[part.to] - own[part.from]) * 2 >= part.to - part.from -> LEAST_SAME
						else -> LEAST_OTHER
					}
					if (length / wanted < least) {
						least = length / wanted
						worst = k
					}
				}
				if (worst < 0) {
					break
				}
				parts[worst].isBeside = !parts[worst].isBeside
				if (worst + 1 < parts.size) {
					parts[worst].to = parts.removeAt(worst + 1).to
				}
				if (worst > 0) {
					parts[worst - 1].to = parts.removeAt(worst).to
				}
			}
			return parts
		}
	}

	private class Part(var isBeside: Boolean, val from: Int, var to: Int)

	companion object {
		/** Kinds of lines, in the order they are laid in. Lines share a track with others of their group: a railway is one of the trains. */
		const val METRO = 0
		const val TRAM = 1
		const val TRAIN = 2
		const val RAILWAY = 3
		private const val GROUPS = 3

		private fun groupOf(kind: Int): Int = min(kind, TRAIN)

		/** A degree of latitude. */
		private const val METRES = 111_320.0

		private const val STEP = 30.0
		private const val NEAR = 10.0

		// How near a track has to be for a line to go onto it, and how far it may be then before the line leaves it: another
		// track of the same line, one of another line of its kind, and one of another kind, which is the same rails
		private const val SAME = 60.0
		private const val SAME_OUT = 80.0
		private const val OTHER = 26.0
		private const val OTHER_OUT = 42.0
		private const val SHARED = 8.0
		private const val SHARED_OUT = 14.0

		/** The cosine of the angle up to which two tracks run the same way. */
		private const val SAME_WAY = 0.848

		// How long a part of a line is at least: beside a track of the same line, beside another's, by itself, and at an end
		private const val LEAST_SAME = 90.0
		private const val LEAST_OTHER = 420.0
		private const val LEAST_OWN = 160.0
		private const val LEAST_END = 60.0

		/** A line that comes back beside itself has turned round if it has gone this far. */
		private const val TURNED = 160.0

		/** So far a line is followed over the tracks from one point to the next. */
		private const val LONGEST = 250.0
		private const val ASIDE = 20.0

		/** An end of a line where it has none is cut off up to this length. */
		private const val STUB = 200.0

		/** The side of the squares by which tracks are found. */
		private const val SQUARE = 100.0

		// What a point of a walk does
		private const val OWN = 0
		private const val ONTO = 1
		private const val NOT = 2

		private fun square(metres: Double): Int = floor(metres / SQUARE).toInt()

		private fun keyOf(column: Int, row: Int): Long = (column.toLong() shl 32) or (row.toLong() and 0xFFFFFFFFL)

		private fun distance(x0: Double, y0: Double, x1: Double, y1: Double): Double {
			val east = x1 - x0
			val north = y1 - y0
			return sqrt(east * east + north * north)
		}
	}
}
