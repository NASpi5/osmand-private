package net.osmand.plus.mine.ways

import net.osmand.binary.BinaryMapRouteReaderAdapter.RouteRegion
import net.osmand.binary.RouteDataObject
import net.osmand.data.LatLon
import net.osmand.plus.mine.readPolyline
import net.osmand.router.RouteSegmentResult
import net.osmand.router.RoutingContext
import net.osmand.router.TurnType
import net.osmand.util.MapUtils
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2

/** Where the roads of an answer are from. For OsmAnd each road belongs to a map; these belong to none, and it is by this that one knows them. */
internal class ToldRegion : RouteRegion() {

	/** All the ways of the answer, the best one first. */
	var ways: List<List<RouteSegmentResult>> = emptyList()

	/** What the phone knew when it found no way itself: which maps it has. */
	var phone: RoutingContext? = null
}

/**
 * Reads the ways that Valhalla answers, and makes of each what OsmAnd's own router would have given: pieces of road with their names and numbers, and the turns between
 * them. The line on the map, the steps, the lanes and the voice all go by these.
 *
 * Valhalla tells a way by what there is to do on it: from one turn to the next it is all one piece. Where some of the ways of an answer have a stretch in common they are
 * cut at the same places, and the pieces there have the same numbers. That is how the app knows where they part, see mine.directions.RouteWay.
 *
 * [isLeftSide]: people drive on the left where the trip is, as far as the way itself does not tell.
 */
internal class WayReader(private val isLeftSide: Boolean) {

	fun read(answer: JSONObject): List<List<RouteSegmentResult>> {
		val region = ToldRegion()
		// OsmAnd does not find the very first rule again
		region.initRouteEncodingRule(0, "told", "yes")
		val ways = (listOf(answer) + answer.optJSONArray("alternates").objects()).mapNotNull { it.optJSONObject("trip") }.map(::Way).filter { it.parts.isNotEmpty() }
		cut(ways)
		region.ways = ways.map { it.roads(region) }
		return region.ways
	}

	/** Each is cut wherever one of them is, and where they part and meet. */
	private fun cut(ways: List<Way>) {
		val marks = HashSet<Long>()
		val users = HashMap<Long, Int>()
		ways.forEachIndexed { index, way ->
			way.parts.forEach { part -> listOf(part.from, part.first, part.to).mapTo(marks, way::key) }
			for (at in 1..way.last) {
				val step = way.step(at)
				users[step] = (users[step] ?: 0) or (1 shl index)
			}
		}
		for (way in ways) {
			for (at in 1 until way.last) {
				way.cuts[at] = way.key(at) in marks || users[way.step(at)] != users[way.step(at + 1)]
			}
		}
	}

	/** What stands on the signs of a road. */
	private data class Signs(val name: String?, val number: String?, val exit: String? = null, val exitName: String? = null, val branch: String? = null, val towards: String? = null)

	/**
	 * From one thing to do to the next: the points of the line from [from] to [to]. [signs]: what the road is called on the way; up to the point [first] it is
	 * [atFirst], what one reads at the turn.
	 */
	private class Part(val from: Int, val to: Int, val first: Int, val seconds: Double, val turn: TurnType?, val atFirst: Signs, val signs: Signs, val kinds: List<Pair<String, String>>)

	private inner class Way(trip: JSONObject) {

		private val points = ArrayList<LatLon>()

		/** How far it is to each of them. */
		private val far: DoubleArray
		private val x: IntArray
		private val y: IntArray
		val parts = ArrayList<Part>()
		val last: Int get() = points.lastIndex
		val cuts: BooleanArray

		/** Which way round the last roundabout went: the next one goes the same way unless its line says otherwise. */
		private var isClockwise = isLeftSide

		init {
			val legs = trip.optJSONArray("legs").objects().map { leg ->
				val begins = points.size
				points += readPolyline(leg.optString("shape"), DIGITS)
				begins to leg.optJSONArray("maneuvers").objects()
			}
			far = DoubleArray(points.size)
			for (i in 1 until points.size) {
				far[i] = far[i - 1] + MapUtils.getDistance(points[i - 1], points[i])
			}
			x = IntArray(points.size) { MapUtils.get31TileNumberX(points[it].longitude) }
			y = IntArray(points.size) { MapUtils.get31TileNumberY(points[it].latitude) }
			cuts = BooleanArray(points.size)
			var before: JSONObject? = null
			for ((begins, tasks) in legs) {
				tasks.forEachIndexed { index, task ->
					read(task, before, tasks.getOrNull(index + 1), begins)
					before = task
				}
			}
		}

		fun key(at: Int): Long = (x[at].toLong() shl 31) or y[at].toLong()

		/** The step that ends at that point. The way back is another one. */
		fun step(at: Int): Long = key(at - 1) * 1_000_003 xor key(at)

		private fun read(task: JSONObject, before: JSONObject?, next: JSONObject?, begins: Int) {
			val from = begins + task.optInt("begin_shape_index")
			val to = begins + task.optInt("end_shape_index")
			val type = task.optInt("type")
			if (from >= to || to > last) {
				// The end, where there is no road left
				return
			}
			val isRound = type == ROUNDABOUT
			if (isRound) {
				isClockwise = goesRound(from, to) ?: isClockwise
			}
			// On a roundabout one goes on where one leaves it
			val leaves = (if (isRound) next?.takeIf { it.optInt("type") == OFF_ROUNDABOUT } else null) ?: task
			val turn = if (before == null) TurnType.straight() else turnOf(type, before.optInt("type"), angle(task, before, leaves), task.optInt("roundabout_exit_count"))
			lanesOf(task.optJSONArray("lanes").objects(), turn)?.let { turn?.lanes = it }

			val names = task.optJSONArray("street_names").texts()
			val isBritish = isInBritain(points[from])
			val signs = named(names, isBritish)
			val sign = task.optJSONObject("sign")
			val exit = sign.words("exit_number_elements", ", ")
			val (name, number) = named(task.optJSONArray("begin_street_names").texts().ifEmpty { names }, isBritish)
			val atFirst = Signs(name, number, exit, exit?.let { sign.words("exit_name_elements", ", ") }, sign.words("exit_branch_elements", ";"), sign.words("exit_toward_elements", ";", MOST_PLACES))
			parts += Part(from, to, if (atFirst == signs) from else firstUpTo(from, to), task.optDouble("time", 0.0), turn, atFirst, signs, kindsOf(task, type))
		}

		/** Up to there one still has in mind what the sign at the turn said. */
		private fun firstUpTo(from: Int, to: Int): Int {
			val end = far[from] + FIRST_M
			return if (far[to] - end < FIRST_M) to else (from + 1..to).first { far[it] >= end }
		}

		/** By how much one turns, to the right. */
		private fun angle(task: JSONObject, before: JSONObject, leaves: JSONObject): Float {
			// At a stop the way ends and begins anew
			val came = task.optInt("bearing_before", before.optInt("bearing_before"))
			val goes = leaves.optInt("bearing_after", came)
			return (((goes - came) % 360 + 540) % 360 - 180).toFloat()
		}

		/** Whether the line there bends to the right all in all. Null if it is too short to tell. */
		private fun goesRound(from: Int, to: Int): Boolean? {
			var turned = 0.0
			var before: Double? = null
			for (i in from + 1..to) {
				if (far[i] - far[i - 1] < LEAST_STEP_M) {
					continue
				}
				val bearing = Math.toDegrees(atan2((x[i] - x[i - 1]).toDouble(), (y[i - 1] - y[i]).toDouble()))
				before?.let { turned += MapUtils.degreesDiff(bearing, it) }
				before = bearing
			}
			return if (abs(turned) < LEAST_BEND) null else turned > 0
		}

		private fun turnOf(type: Int, before: Int, angle: Float, exit: Int): TurnType? {
			val turn = when (type) {
				in STARTS -> if (abs(angle) < BEND) null else byAngle(angle)
				ON, STRAIGHT, RAMP_AHEAD -> silent()
				FERRY -> TurnType.straight()
				// The crossing ends here, whichever way it goes on
				OFF_FERRY -> byAngle(angle).apply { isSkipToSpeak = false }
				in INDOORS -> byAngle(angle)
				9 -> of(TurnType.TSLR)
				10 -> of(TurnType.TR)
				11 -> of(TurnType.TSHR)
				12 -> TurnType.valueOf(TurnType.TU, true)
				13 -> TurnType.valueOf(TurnType.TU, false)
				14 -> of(TurnType.TSHL)
				15 -> of(TurnType.TL)
				16 -> of(TurnType.TSLL)
				in OFF_TO_THE_RIGHT -> of(if (angle < BEND) TurnType.KR else if (angle < CORNER) TurnType.TSLR else TurnType.TR)
				in OFF_TO_THE_LEFT -> of(if (angle > -BEND) TurnType.KL else if (angle > -CORNER) TurnType.TSLL else TurnType.TL)
				23 -> of(TurnType.KR)
				24 -> of(TurnType.KL)
				ROUNDABOUT -> return TurnType.getExitTurn(maxOf(exit, 1), angle, isClockwise)
				// Whoever sets off on a roundabout has not been told yet where to leave it
				OFF_ROUNDABOUT -> if (before == ROUNDABOUT) null else byAngle(angle)
				// The road is called something else, another one joins it, one is on it now: nothing to do
				else -> null
			}
			return turn?.apply { turnAngle = angle }
		}

		private fun byAngle(angle: Float): TurnType {
			val far = abs(angle)
			val isRight = angle > 0
			return when {
				far < BEND -> silent()
				far < CORNER -> of(if (isRight) TurnType.TSLR else TurnType.TSLL)
				far < SHARP -> of(if (isRight) TurnType.TR else TurnType.TL)
				far < BACK -> of(if (isRight) TurnType.TSHR else TurnType.TSHL)
				else -> TurnType.valueOf(TurnType.TU, isLeftSide)
			}
		}

		private fun of(turn: Int): TurnType = TurnType.valueOf(turn, isLeftSide)

		/** Straight on, which is not worth a word. */
		private fun silent(): TurnType = TurnType.straight().apply { isSkipToSpeak = true }

		fun roads(region: ToldRegion): List<RouteSegmentResult> {
			val roads = ArrayList<RouteSegmentResult>()
			for (part in parts) {
				val whole = far[part.to] - far[part.from]
				var begins = part.from
				for (at in part.from + 1..part.to) {
					if (at < part.to && !cuts[at]) {
						continue
					}
					val metres = far[at] - far[begins]
					val seconds = if (whole > 0) part.seconds * metres / whole else if (begins == part.from) part.seconds else 0.0
					roads += RouteSegmentResult(road(region, part, begins, at), 0, at - begins).apply {
						distance = metres.toFloat()
						segmentTime = seconds.toFloat()
						setSegmentSpeed((if (metres > 0 && seconds > 0) metres / seconds else SOME_SPEED).toFloat())
						if (begins == part.from) {
							turnType = part.turn
						}
					}
					begins = at
				}
			}
			return roads
		}

		private fun road(region: ToldRegion, part: Part, from: Int, to: Int): RouteDataObject {
			val signs = if (from < part.first) part.atFirst else part.signs
			val words = listOf("name" to signs.name, "ref" to signs.number, "junction:ref" to signs.exit, "junction:name" to signs.exitName, "destination:ref" to signs.branch,
				"destination" to signs.towards).filter { it.second != null }
			val road = RouteDataObject(region, IntArray(words.size) { region.findOrCreateRouteType(words[it].first, null) }, Array(words.size) { words[it].second })
			road.pointsX = x.copyOfRange(from, to + 1)
			road.pointsY = y.copyOfRange(from, to + 1)
			road.types = IntArray(part.kinds.size) { region.findOrCreateRouteType(part.kinds[it].first, part.kinds[it].second) }
			// The same for the same stretch, and larger than any number that a road of OpenStreetMap has
			road.id = ((key(from) * 31 + key(to)) * 31 + (to - from)) and Long.MAX_VALUE or (1L shl 61)
			return road
		}
	}

	/** By the tags of OpenStreetMap, as in OsmAnd's maps. */
	private fun kindsOf(task: JSONObject, type: Int): List<Pair<String, String>> = listOfNotNull(
		if (type == FERRY) null else "highway" to when {
			task.optBoolean("highway") -> "motorway"
			type in OFF_TO_THE_RIGHT || type in OFF_TO_THE_LEFT || type == RAMP_AHEAD -> "motorway_link"
			else -> "unclassified"
		},
		if (type == ROUNDABOUT) "junction" to "roundabout" else null,
		if (task.optBoolean("toll")) "toll" to "yes" else null,
		if (type == FERRY) "route" to "ferry" else null)

	/** Its lanes, where some of them are better than others. */
	private fun lanesOf(told: List<JSONObject>, turn: TurnType?): IntArray? {
		if (turn == null || told.size < 2) {
			return null
		}
		val key = if (told.any { it.optInt("active") != 0 }) "active" else "valid"
		if (told.none { it.optInt(key) != 0 }) {
			return null
		}
		val lanes = IntArray(told.size)
		told.forEachIndexed { index, lane ->
			val taken = lane.optInt(key)
			val turns = (turnsOf(taken) + turnsOf(lane.optInt("directions"))).distinct().ifEmpty { listOf(TurnType.C) }
			TurnType.setPrimaryTurnAndReset(lanes, index, turns.first())
			turns.getOrNull(1)?.let { TurnType.setSecondaryTurn(lanes, index, it) }
			turns.getOrNull(2)?.let { TurnType.setTertiaryTurn(lanes, index, it) }
			if (taken != 0) {
				lanes[index] = lanes[index] or 1
			}
		}
		return lanes
	}

	private fun turnsOf(mask: Int): List<Int> = LANE_TURNS.filter { mask and it.first != 0 }.map { it.second }.distinct()

	private fun named(names: List<String>, isBritish: Boolean): Signs {
		val (numbers, words) = names.partition(::isNumber)
		// No sign in Britain has the number of a European road
		val signed = if (isBritish) numbers.filterNot { it.startsWith("E") } else numbers
		return Signs(words.firstOrNull(), signed.take(MOST_NUMBERS).joinToString(";").ifEmpty { null })
	}

	/** Valhalla has the names and the numbers of a road in one list. */
	private fun isNumber(text: String): Boolean = NUMBER.matches(text)

	private fun isInBritain(place: LatLon): Boolean = place.latitude in 49.9..61.0 && place.longitude in -8.7..1.8 && !(place.latitude < 51.05 && place.longitude > 1.4)

	private fun JSONObject?.words(key: String, between: String, most: Int = Int.MAX_VALUE): String? =
		this?.optJSONArray(key).objects().map { it.optString("text").trim() }.filter { it.isNotEmpty() }.distinct().take(most).joinToString(between).ifEmpty { null }

	private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

	private fun JSONArray?.texts(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it).trim() }.filter { it.isNotEmpty() }

	private companion object {
		/** Of a degree, after the point. */
		const val DIGITS = 6

		/** What Valhalla calls what there is to do. */
		val STARTS = 1..3
		const val ON = 8
		const val RAMP_AHEAD = 17
		val OFF_TO_THE_RIGHT = setOf(18, 20)
		val OFF_TO_THE_LEFT = setOf(19, 21)
		const val STRAIGHT = 22
		const val ROUNDABOUT = 26
		const val OFF_ROUNDABOUT = 27
		const val FERRY = 28
		const val OFF_FERRY = 29
		/** A lift, stairs, a moving staircase, into a building and out of it. */
		val INDOORS = 39..43

		/** Its bits for where a lane goes. One that says nothing goes on, and so does one that joins another. */
		val LANE_TURNS = listOf(2 to TurnType.C, 4 to TurnType.TSHL, 8 to TurnType.TL, 16 to TurnType.TSLL, 32 to TurnType.TSLR, 64 to TurnType.TR, 128 to TurnType.TSHR,
			256 to TurnType.TU, 1 to TurnType.C, 512 to TurnType.C, 1024 to TurnType.C)

		/** Degrees. */
		const val BEND = 15f
		const val CORNER = 55f
		const val SHARP = 125f
		const val BACK = 155f
		const val LEAST_BEND = 15.0

		const val LEAST_STEP_M = 0.5
		const val FIRST_M = 150.0
		const val MOST_PLACES = 3
		const val MOST_NUMBERS = 2

		/** "A1", "SS 16", "St 2078", "N-340", "A1(M)", "M6 Toll", "417", and not "Rue 1er Mai", "5th Avenue". */
		val NUMBER = Regex("(\\p{Lu}{1,4}|\\p{Lu}\\p{Ll})[ .\\-/]?\\d{1,5} ?(\\(?\\p{L}{1,5}\\)?)?|\\d{1,5}\\p{Lu}?")

		/** In metres a second, where no time is told. */
		const val SOME_SPEED = 10.0
	}
}
