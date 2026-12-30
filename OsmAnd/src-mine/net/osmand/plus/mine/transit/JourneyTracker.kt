package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Follows somebody along a journey: by where the phone is, and where nobody knows that, as below the ground, by the times of the journey. It goes on to
 * the next part by itself, also to one that was begun unseen, and back to a ride if the clock was ahead of the train.
 */
internal class JourneyTracker(journey: Journey, private var index: Int = 0,
	/** One sits in it. */
	private var isAboard: Boolean = false
) {

	/** The same parts one after the other, at the times that are known by now. */
	var journey = journey
		set(value) {
			if (field.legs.getOrNull(index)?.stops?.size != value.legs.getOrNull(index)?.stops?.size) {
				// They are counted anew
				following = 0
			}
			field = value
			tracks.clear()
		}

	/** Who tells what leaves the stop does not have this one any more. */
	var hasLeft = false

	/** When the one before it should have left, if somebody waits for the next one by now. It can stand there longer than anybody says, and one can sit in it. */
	var leftBefore = Long.MAX_VALUE

	private val legs: List<Leg> get() = journey.legs

	/** The last part that there is something to do in. */
	private val last: Int get() = legs.indexOfLast { !it.isStep }
	private val tracks = HashMap<Int, Track>()

	/** How far along its part one was last, in metres, and when that was; 0 if nobody has seen it. */
	private var along = 0.0
	private var seenAt = 0L

	/** When this part began, as far as somebody noticed; 0 for the one that the trip began with. */
	private var begunAt = 0L

	/** Which of the stops of the ride came next when somebody saw it last. */
	private var following = 0

	/** The nearest one has been to the end of the walk. */
	private var nearest = Double.MAX_VALUE

	/** Since when the phone is somewhere else; 0 if it is not. */
	private var astraySince = 0L

	/** The first walk has begun, and when one has to go for it, as it was before that: the journey has it from when it began. */
	private var hasSetOff = false
	private var leavesAt = 0L

	/** The first fix by which the phone is not where the journey begins, with time left yet; 0 if it is there. */
	private var awaySince = 0L

	/** Somebody was told to get off: that stays so, whatever the next fix says. */
	private var isTold = false

	/** This part was begun by the clock alone. */
	private var isGuessed = false

	/** Where the phone was in the last minute. */
	private val trail = ArrayDeque<Fix>()

	/** What there is to do at that time. [fix]: the last that is known of where the phone is. */
	fun update(now: Long, fix: Fix?): Progress {
		val here = fix?.takeIf { now - it.at < FRESH_MS && it.accuracy <= ROUGH_M }
		if (here != null) {
			remember(here)
			find(now, here)
		}
		while (index < legs.size) {
			val leg = legs[index]
			val progress = if (leg.isStep) null else if (leg.isWalk) walk(now, leg, here) else ride(now, leg, here)
			if (progress != null) {
				return progress
			}
			turnTo(index + 1, now)
			isGuessed = here == null
		}
		return Progress(Doing.THERE, legs.lastIndex, 1f)
	}

	private fun turnTo(next: Int, now: Long) {
		index = next
		isAboard = false
		hasLeft = false
		leftBefore = Long.MAX_VALUE
		along = 0.0
		seenAt = 0
		begunAt = now
		following = 0
		nearest = Double.MAX_VALUE
		astraySince = 0
		isTold = false
		isGuessed = false
	}

	private fun remember(here: Fix) {
		if (trail.lastOrNull().let { it == null || here.at - it.at >= TRAIL_STEP_MS }) {
			trail.addLast(here)
		}
		while (trail.size > 1 && here.at - trail.first().at > TRAIL_MS) {
			trail.removeFirst()
		}
	}

	/** The part that one really is on, if it is another one: whoever sits in the bus already, or still in the train that the clock has at its end. */
	private fun find(now: Long, here: Fix) {
		if (isBack(now, here)) {
			return turnTo(0, now)
		}
		val next = (index + 1..legs.lastIndex).firstOrNull { !legs[it].isWalk }
		if (next != null && isRiding(next, now, here) && !(isAboard && isOn(index, here))) {
			turnTo(next, now)
			isAboard = true
		} else if (isGuessed) {
			val before = (index - 1 downTo 0).firstOrNull { !legs[it].isWalk } ?: return
			if (isRiding(before, now, here) && MapUtils.getDistance(here.place, track(before).end) > STILL_IN_IT_M) {
				turnTo(before, now)
				isAboard = true
			}
		}
	}

	/** Somebody went out long before it was time to, and is where the journey begins again. */
	private fun isBack(now: Long, here: Fix): Boolean = hasSetOff && index > 0 && now < leavesAt - AHEAD_MS && legs.take(index).all { it.isWalk } && track(0).length > AT_START_M * 4 &&
		fromStart(here) < AT_START_M + min(here.accuracy, MOST_ROUGH_M)

	/** How far it is to where the journey begins: the door of a house, or the road that is some way off, where the way of a car begins. */
	private fun fromStart(here: Fix): Double {
		val road = MapUtils.getDistance(here.place, track(0).start)
		return legs[0].from.place?.let { min(road, MapUtils.getDistance(here.place, it)) } ?: road
	}

	/** It goes along with that bus or train: at its speed, on its way, and not before it leaves. */
	private fun isRiding(at: Int, now: Long, here: Fix): Boolean {
		val leg = legs[at]
		val track = track(at)
		val leaves = if (at == index) min(leg.from.at.time, leftBefore) else leg.from.at.time
		if (!track.isKnown || !leg.from.isHeld && now < leaves - EARLY_MS || !isOn(at, here)) {
			return false
		}
		val before = trail.first()
		val seconds = (here.at - before.at) / 1000.0
		val gone = track.spot(here.place, 0.0).along
		val gained = gone - track.spot(before.place, 0.0).along
		return gone > (if (leg.isRail) LEFT_STATION_M else LEFT_STOP_M) && seconds >= LEAST_SECONDS && gained > LEAST_GAINED_M &&
			(gained / seconds > FAST || gone > SURELY_LEFT_M && now > leg.from.at.time)
	}

	private fun isOn(at: Int, here: Fix): Boolean {
		val spot = track(at).spot(here.place, if (at == index) along else 0.0)
		// Where the way is not known better, it is a straight line from stop to stop
		return spot.off <= (if (legs[at].isRail) BESIDE_TRACK_M else BESIDE_ROAD_M) + here.accuracy + STRAIGHT * max(0.0, spot.segment - STRAIGHT_FROM_M)
	}

	private fun walk(now: Long, leg: Leg, here: Fix?): Progress? {
		val track = track(index)
		if (index == 0 && !hasSetOff) {
			leavesAt = leg.from.at.time
		}
		val isEarly = index == 0 && now < leavesAt - AHEAD_MS
		if (here == null || !track.isKnown) {
			awaySince = 0
			return if (isEarly && !hasSetOff) Progress(Doing.LEAVE, index, 0f, leg.metres, isByClock = true) else walkOn(now, leg)
		}
		if (isEarly) {
			if (fromStart(here) < AT_START_M + here.accuracy) {
				seenAt = 0
				awaySince = 0
				hasSetOff = false
				return Progress(Doing.LEAVE, index, 0f, leg.metres)
			}
			awaySince = if (awaySince == 0L) here.at else awaySince
			if (!hasSetOff && here.at - awaySince < SETS_OFF_MS) {
				// One fix can be wrong
				return Progress(Doing.LEAVE, index, 0f, leg.metres)
			}
		}
		hasSetOff = true
		val left = MapUtils.getDistance(here.place, track.end)
		if (left <= reach(here)) {
			return null
		}
		val spot = track.spot(here.place, along)
		val isBeside = spot.off < BESIDE_PATH_M + here.accuracy
		nearest = min(nearest, left)
		// By car there may be a road that whoever planned it does not know to be the better one
		val isAway = !isBeside && left > nearest + if (leg.isDriven) DROVE_AWAY_M else TURNED_M
		// Beside it one may go straight on to the end, or back to it and along: at the station a taxi waits some way off
		val metres = if (isBeside) max(track.length - spot.along, left) else min(left * DETOUR, spot.off * DETOUR + track.length - spot.along)
		along = track.length - metres
		seenAt = here.at
		return Progress(Doing.WALK, index, (1 - metres / max(track.length, metres)).toFloat(), metres.roundToInt(), isAstray = isAstray(now, isAway, WALK_ASTRAY_MS))
	}

	/** Out of sight, as in a station: at the pace of somebody who walks from where one was last, or as long as the plan has it. */
	private fun walkOn(now: Long, leg: Leg): Progress? {
		val whole = max(1.0, if (track(index).isKnown) track(index).length else leg.metres.toDouble())
		val lasts = max(1L, leg.to.at.time - leg.from.at.time)
		val pace = if (leg.isDriven) whole / lasts else PACE
		val left = when {
			seenAt > 0 -> 1 - along / whole - (now - seenAt) * pace / whole
			begunAt > 0 -> 1 - (now - begunAt).toDouble() / lasts
			else -> (leg.to.at.time - now).toDouble() / lasts
		}
		// Nobody has seen one arrive
		val isOver = left <= 0 && (index < last || now > leg.to.at.time + LINGER_MS)
		return if (isOver) null else Progress(Doing.WALK, index, (1 - left).toFloat().coerceIn(0f, 1f), max(0.0, left * leg.metres).roundToInt(), isByClock = true)
	}

	/** So near to the end of a walk one is there: the doors of a station can be some way from where the map has it. */
	private fun reach(here: Fix): Double {
		val next = legs.drop(index + 1).firstOrNull { !it.isStep }
		// A car may stop on another side of the station, or in front of the house and not where its way ends
		return (if (legs[index].isDriven || next?.isRail == true) STATION_M else if (next == null) DOOR_M else STOP_M) + min(here.accuracy, MOST_ROUGH_M) / 2
	}

	private fun ride(now: Long, leg: Leg, here: Fix?): Progress? {
		if (!isAboard) {
			val isTimed = !leg.from.isHeld && !leg.isCancelled
			if (here == null && isTimed && begunAt > leg.from.at.time + SPARE_MS) {
				// It had gone before one was there
				return Progress(Doing.WAIT, index, 0f, isByClock = true, isLeft = true)
			}
			isAboard = if (here == null) isTimed && now >= leg.from.at.time + LEAVES_MS else isRiding(index, now, here)
			if (!isAboard) {
				return if (here == null) Progress(Doing.WAIT, index, 0f, isByClock = true) else waiting(now, leg, here)
			}
			isGuessed = here == null
		}
		val track = track(index)
		val end = leg.stops.lastIndex
		if (here != null && track.isKnown) {
			if (isOn(index, here)) {
				if (isGuessed && seenAt == 0L && MapUtils.getDistance(here.place, track.start) < STATION_M + here.accuracy) {
					// By the clock it should have left
					isAboard = false
					return waiting(now, leg, here)
				}
				astraySince = 0
				isGuessed = false
				along = max(track.spot(here.place, along).along, along - BACK_M)
				seenAt = here.at
				val left = track.length - along
				val near = (if (leg.isRail) STATION_M else STOP_M) + min(here.accuracy, MOST_ROUGH_M) / 2
				if (left < near || MapUtils.getDistance(here.place, track.end) < near) {
					return null
				}
				val next = nextStop(track)
				// So long it takes from here, late or not
				isTold = isTold || next >= end && (left < (if (leg.isRail) SOON_RAIL_M else SOON_ROAD_M) || leg.to.at.time - timeAt(leg, track) < SOON_MS)
				return Progress(if (isTold) Doing.GET_OFF else Doing.RIDE, index, (along / track.length).toFloat(), next = next)
			}
			if (isOnFoot(here)) {
				// Off it, and on the way from there
				return null
			}
		}
		// As late as it was where somebody saw it last
		val clock = if (seenAt == 0L) now else now - (seenAt - timeAt(leg, track)).coerceIn(-MOST_EARLY_MS, MOST_LATE_MS)
		// It is late, and nobody says how much: then its time is no reason to get off. Not for ever, for that can be the last word of it
		val comes = leg.to.at.time + if (leg.to.isHeld) MOST_LATE_MS else 0L
		if (clock >= comes + (if (index >= last) LINGER_MS else GETS_OFF_MS)) {
			return null
		}
		val next = timesOf(leg).indexOfFirst { it > clock }.let { if (it < 0) max(end, 0) else it }
		val isSoon = isTold || next >= end && comes - clock < SOON_MS
		return Progress(if (isSoon) Doing.GET_OFF else Doing.RIDE, index, share(clock, leg), next = next, isByClock = true,
			isAstray = isAstray(now, here != null && track.isKnown, if (leg.isRail) RAIL_ASTRAY_MS else ROAD_ASTRAY_MS))
	}

	/** The stop ahead. One that was behind does not come again because a fix is some metres off. */
	private fun nextStop(track: Track): Int {
		val next = track.stops.indexOfFirst { it > along + AT_STOP_M }.let { if (it < 0) max(track.stops.lastIndex, 0) else it }
		if (next > following || along < (track.stops.getOrNull(following - 1) ?: 0.0) - BACK_M) {
			following = next
		}
		return min(following, max(track.stops.lastIndex, 0))
	}

	/** At the stop, or near it: what one waits for may be late, or have left. */
	private fun waiting(now: Long, leg: Leg, here: Fix): Progress {
		val away = track(index).takeIf { it.isKnown }?.let { MapUtils.getDistance(here.place, it.start) } ?: 0.0
		val isThere = away < (if (leg.isRail) STATION_M else STOP_M) * 2 + here.accuracy
		val late = now - leg.from.at.time
		val isGone = isThere && !leg.from.isHeld && !leg.isCancelled && late > (if (hasLeft) GONE_MS else LONG_GONE_MS)
		return Progress(Doing.WAIT, index, 0f, isAstray = isAstray(now, away > AWAY_FROM_STOP_M, ROAD_ASTRAY_MS), isLeft = isGone)
	}

	/** On the walk that comes after this ride, and some way along it. */
	private fun isOnFoot(here: Fix): Boolean {
		val next = index + 1
		if (next > legs.lastIndex || !legs[next].isWalk || !track(next).isKnown) {
			return false
		}
		val spot = track(next).spot(here.place, 0.0)
		return spot.off < BESIDE_ROAD_M && spot.along > LEFT_STOP_M / 2
	}

	/** Not just for a moment: a fix can be wrong. */
	private fun isAstray(now: Long, isAway: Boolean, after: Long): Boolean {
		if (!isAway) {
			astraySince = 0
		} else if (astraySince == 0L) {
			astraySince = now
		}
		return isAway && now - astraySince > after
	}

	/** When it should have been where it was seen last. */
	private fun timeAt(leg: Leg, track: Track): Long {
		val times = timesOf(leg)
		val next = track.stops.indexOfFirst { it > along }
		if (next < 0) {
			return leg.to.at.time
		}
		val from = if (next == 0) 0.0 else track.stops[next - 1]
		val at = if (next == 0) leg.from.at.time else times[next - 1]
		return at + ((times[next] - at) * (along - from) / max(1.0, track.stops[next] - from)).toLong()
	}

	private fun share(now: Long, leg: Leg): Float {
		val from = leg.from.at.time
		return ((now - from).toFloat() / max(1L, leg.to.at.time - from)).coerceIn(0f, 1f)
	}

	private fun track(at: Int): Track = tracks.getOrPut(at) { Track(legs[at]) }

	/** The way of one part, and where on it its stops are. */
	private class Track(leg: Leg) {

		private val path: List<LatLon> = leg.path.takeIf { it.size > 1 } ?: listOfNotNull(leg.from.place, leg.to.place)

		/** How far it is to each point of the path. */
		private val far = DoubleArray(path.size)

		init {
			for (i in 1 until path.size) {
				far[i] = far[i - 1] + MapUtils.getDistance(path[i - 1], path[i])
			}
		}

		val length: Double = far.lastOrNull() ?: 0.0
		val isKnown: Boolean = path.size > 1 && length > 0
		val start: LatLon get() = path.first()
		val end: LatLon get() = path.last()

		/** How far along each of the stops is: where nobody says where they are, as if they were equally far apart. */
		val stops: DoubleArray = placed(leg.stops)

		private fun placed(stops: List<Stop>): DoubleArray {
			val placed = DoubleArray(stops.size) { length * (it + 1) / stops.size }
			if (isKnown && stops.size > 1 && stops.all { it.place != null }) {
				LinePlaces(path).find(stops.mapNotNull { it.place }).forEachIndexed { i, spot -> placed[i] = far[spot.after] + MapUtils.getDistance(path[spot.after], spot.place) }
				placed[stops.lastIndex] = length
			}
			return placed
		}

		/** Beside the path: so far along, and so far off it. [segment]: how long the straight piece of it there is. */
		class Spot(val along: Double, val off: Double, val segment: Double)

		/** Where on it that place is. A path can come by twice: one is hardly far behind where one was [before]. */
		fun spot(place: LatLon, before: Double): Spot {
			var best = Spot(0.0, Double.MAX_VALUE, 0.0)
			var least = Double.MAX_VALUE
			for (i in 0 until path.lastIndex) {
				val a = path[i]
				val b = path[i + 1]
				val on = MapUtils.getProjection(place.latitude, place.longitude, a.latitude, a.longitude, b.latitude, b.longitude)
				val off = MapUtils.getDistance(on, place)
				if (off >= least) {
					continue
				}
				val along = far[i] + MapUtils.getDistance(a, on)
				val cost = off + if (along < before - BACK_M) BEHIND_M else 0.0
				if (cost < least) {
					least = cost
					best = Spot(along, off, far[i + 1] - far[i])
				}
			}
			return best
		}
	}

	companion object {

		/** When it is at each of its stops; between two that somebody knows, as if they were equally far apart. */
		fun timesOf(leg: Leg): LongArray {
			val times = LongArray(leg.stops.size) { leg.stops[it].at?.time ?: 0L }
			if (times.isEmpty()) {
				return times
			}
			times[times.lastIndex] = leg.to.at.time
			var known = -1
			var before = leg.from.at.time
			for (i in times.indices) {
				if (times[i] == 0L) {
					continue
				}
				for (j in known + 1 until i) {
					times[j] = before + (times[i] - before) * (j - known) / (i - known)
				}
				known = i
				before = times[i]
			}
			return times
		}

		/** What is older says where the phone was, not where it is. */
		private const val FRESH_MS = 40_000L
		private const val ROUGH_M = 120f
		private const val MOST_ROUGH_M = 60f
		private const val TRAIL_MS = 60_000L
		private const val TRAIL_STEP_MS = 4_000L

		/** A time of the timetable is a full minute, and what it stands for leaves within that. */
		private const val EARLY_MS = 90_000L
		private const val AHEAD_MS = 60_000L
		/** From one fix to another that both have somebody on the way: then it is no slip of one of them, and the walk has begun. */
		private const val SETS_OFF_MS = 12_000L
		/** So late one is still there in time: see [asOf]. */
		private const val SPARE_MS = 60_000L
		private const val LEAVES_MS = 20_000L
		private const val GETS_OFF_MS = 20_000L
		/** Nobody has seen one arrive, and the clock can be wrong. */
		private const val LINGER_MS = 15 * 60_000L
		private const val SOON_MS = 90_000L
		private const val MOST_EARLY_MS = 3 * 60_000L
		private const val MOST_LATE_MS = 30 * 60_000L
		private const val GONE_MS = 60_000L
		private const val LONG_GONE_MS = 5 * 60_000L
		private const val WALK_ASTRAY_MS = 45_000L
		private const val ROAD_ASTRAY_MS = 90_000L
		private const val RAIL_ASTRAY_MS = 180_000L

		private const val DOOR_M = 25.0
		private const val STOP_M = 35.0
		private const val STATION_M = 100.0
		private const val AT_START_M = 60.0
		private const val BESIDE_PATH_M = 60.0
		private const val BESIDE_ROAD_M = 60.0
		private const val BESIDE_TRACK_M = 250.0
		private const val STRAIGHT = 0.3
		private const val STRAIGHT_FROM_M = 500.0
		private const val LEFT_STOP_M = 120.0
		private const val LEFT_STATION_M = 250.0
		private const val SURELY_LEFT_M = 400.0
		private const val LEAST_GAINED_M = 40.0
		private const val LEAST_SECONDS = 8.0
		/** In metres a second: nobody walks as fast. */
		private const val FAST = 3.0
		private const val STILL_IN_IT_M = 300.0
		private const val TURNED_M = 200.0
		private const val DROVE_AWAY_M = 3000.0
		private const val DETOUR = 1.3
		/** Of somebody who walks, in metres a millisecond. */
		private const val PACE = 0.0012
		private const val AT_STOP_M = 30.0
		private const val AWAY_FROM_STOP_M = 500.0
		private const val SOON_ROAD_M = 450.0
		private const val SOON_RAIL_M = 1300.0
		private const val BACK_M = 100.0
		private const val BEHIND_M = 80.0
	}
}
