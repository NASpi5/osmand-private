package net.osmand.plus.mine.map

import kotlin.math.abs
import kotlin.system.exitProcess

/** Where a sheet goes that a finger lets go, and how it gets there, and how near the map comes to the location. In pixels of a phone with 2.6 of them to a dp. */
private class SheetLab {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	private fun stops(half: Int? = HALF, low: Int? = LOW, end: Int = -600, isClosable: Boolean = true) =
		SheetStops(FULL, half, low, end, ROOM, 0, 0, false, isClosable)

	private fun goes(what: String, wanted: Int?, from: Int, at: Int, speed: Int, stops: SheetStops = stops()) {
		val to = stops.next(from.toFloat(), at.toFloat(), speed.toFloat(), LEAST)
		check(what, to == wanted, "$to")
	}

	private fun moves(what: String, from: Float, goal: Float, speed: Float, pull: Float, longest: Float) {
		val way = Settling(from, goal, speed, pull)
		val places = generateSequence(0f) { it + 1 / 120f }.takeWhile { it <= way.seconds }.map { way.at(it) }.toList()
		val isPast = places.any { if (from < goal) it > goal + 0.01f else it < goal - 0.01f }
		check("$what, at its goal in time", way.at(way.seconds) == goal && way.speedAt(way.seconds) == 0f && way.seconds in 0f..longest, way.seconds)
		check("$what, and not past it", !isPast, places.take(8).map { it.toInt() })
		check("$what, from the speed of the finger", abs(way.speedAt(0f) - speed) < 1, way.speedAt(0f).toInt())
	}

	/** [radius]: of the circle in which the phone is, in metres. */
	private fun nears(what: String, wanted: Double, now: Double, radius: Float) {
		val zoom = zoomAtLocation(now, zoomOfCircle(radius, 51.5, WIDTH, DENSITY))
		check(what, abs(zoom - wanted) < 0.1, String.format("%.2f", zoom))
	}

	private fun turns(what: String, wanted: Double, isTurning: Boolean, radius: Float) {
		val zoom = zoomWithPhone(isTurning, zoomOfCircle(radius, 51.5, WIDTH, DENSITY))
		check(what, abs(zoom - wanted) < 0.1, String.format("%.2f", zoom))
	}

	fun run() {
		nears("the map comes near from afar", 15.0, 6.0, 20f)
		nears("not as near where the phone is anywhere in the town", 13.55, 6.0, 1500f)
		nears("not back from where it was for that", 12.8, 12.8, 20_000f)
		nears("as it is from half near", 13.4, 13.4, 20f)
		nears("as it is from near by", 18.0, 18.0, 20f)
		nears("back until the circle fits", 17.46, 20.0, 100f)
		nears("and no farther than a country", 7.0, 15.0, 900_000f)
		nears("as it is where nobody knows how wide the circle is", 19.0, 19.0, 0f)
		turns("near where the map turns with the phone", 17.0, true, 20f)
		turns("a little farther off where it is flat again", 16.0, false, 20f)
		turns("the circle fits there too", 15.14, true, 500f)

		goes("a short slow way up goes back", HALF, HALF, HALF - 150, 0)
		goes("a fifth of it goes on", FULL, HALF, HALF - 220, 0)
		goes("the same on the way down", LOW, HALF, HALF + 180, 0)
		goes("and back", HALF, HALF, HALF + 140, 0)
		goes("two heights by a slow finger", LOW, FULL, LOW - 30, 0)
		goes("back to where it was, past the height between", FULL, FULL, FULL + 150, 0)
		goes("on from half, in the way to full from low", FULL, LOW, HALF - 260, 0)
		goes("a soft throw goes to the next", HALF, LOW, LOW - 40, -1500)
		goes("a hard one past it", FULL, LOW, LOW - 40, -6000)
		goes("down from full to half", HALF, FULL, FULL + 60, 2500)
		goes("down from full to low", LOW, FULL, FULL + 60, 6000)
		goes("thrown away from low", null, LOW, LOW + 10, 1500)
		goes("not from half", LOW, HALF, HALF + 30, 9000)
		goes("nor where it cannot be closed", LOW, LOW, LOW, 9000, stops(isClosable = false))
		goes("dragged away", null, LOW, LOW + 300, 0)
		goes("not far enough for that", LOW, LOW, LOW + 100, 0)
		goes("too slow for a throw", HALF, HALF, HALF + 20, 900)
		goes("without a height between", FULL, LOW, LOW - 400, 0, stops(half = null))
		goes("without a low one", null, HALF, HALF + 700, 0, stops(low = null))
		goes("at the top already", FULL, FULL, FULL, -4000)

		moves("let go", 900f, 95f, 0f, 20f, 0.55f)
		moves("thrown", 1900f, 95f, -5000f, 20f, 0.55f)
		moves("thrown hard", 1900f, 95f, -20000f, 20f, 0.55f)
		moves("thrown a short way", 200f, 95f, -9000f, 20f, 0.55f)
		moves("let go while it went the other way", 900f, 95f, 800f, 20f, 0.6f)
		moves("after a tap", 1900f, 1098f, 0f, 30f, 0.4f)
		println("$right right, $wrong wrong")
		if (wrong > 0) {
			exitProcess(1)
		}
	}

	private companion object {
		const val FULL = 95
		const val HALF = 1098
		const val LOW = 1900
		const val ROOM = 2337
		const val LEAST = 1050f
		const val WIDTH = 1080
		const val DENSITY = 2.625
	}
}

fun main() = SheetLab().run()
