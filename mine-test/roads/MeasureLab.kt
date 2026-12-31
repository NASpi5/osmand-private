package net.osmand.plus.mine.measure

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.system.exitProcess

/** The strip of the map that is the line from a point to the middle of the screen, looked at in dp of that screen, and how long a way is that somebody measures. */
private class MeasureLab {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	/** Where a place is on the screen, in dp from its middle. A tile of OsmAnd's is 256 dp wide, half as wide as one of MapLibre's at the same zoom. */
	private fun seen(latitude: Double, longitude: Double, middle: LatLon, zoom: Float): Pair<Double, Double> {
		val across = MapUtils.getTileNumberX(zoom + 1, longitude) - MapUtils.getTileNumberX(zoom + 1, middle.longitude)
		val down = MapUtils.getTileNumberY(zoom + 1, latitude) - MapUtils.getTileNumberY(zoom + 1, middle.latitude)
		return across * TILE to down * TILE
	}

	private fun apart(a: Pair<Double, Double>, b: Pair<Double, Double>) = hypot(a.first - b.first, a.second - b.second)

	private fun half(a: Pair<Double, Double>, b: Pair<Double, Double>) = (a.first + b.first) / 2 to (a.second + b.second) / 2

	private fun rounded(spot: Pair<Double, Double>) = "${spot.first.roundToInt()}, ${spot.second.roundToInt()}"

	/** [point] is where the line comes from, [ends] where it is to be seen to come from: elsewhere for one that is beyond what a strip can be. */
	private fun leads(what: String, point: LatLon, middle: LatLon, zoom: Float, longest: Double = LONGEST) {
		val corners = stripTo(point, middle.latitude, middle.longitude, zoom.toDouble(), WIDTH, longest)
		if (corners == null) {
			check(what, false, "no strip")
			return
		}
		val spots = corners.toList().chunked(2).map { (latitude, longitude) -> seen(latitude, longitude, middle, zoom) }
		val from = seen(point.latitude, point.longitude, middle, zoom)
		val whole = apart(from, 0.0 to 0.0)
		val part = min(1.0, longest / whole)
		val wanted = from.first * part to from.second * part
		val near = half(spots[1], spots[2])
		val far = half(spots[0], spots[3])
		check("$what, to the middle", apart(near, 0.0 to 0.0) < CLOSE, rounded(near))
		check("$what, from the point or in its direction", apart(far, wanted) < CLOSE, "${rounded(far)} of ${rounded(from)}")
		check("$what, as wide as it is to be", listOf(spots[0] to spots[3], spots[1] to spots[2]).all { (a, b) -> abs(apart(a, b) - WIDTH) < CLOSE },
			String.format("%.2f", apart(spots[1], spots[2])))
		// The picture lies the right way up and is not twisted: both sides are as long as the line
		check("$what, with straight sides", listOf(spots[0] to spots[1], spots[2] to spots[3]).all { (a, b) -> abs(apart(a, b) - whole * part) < CLOSE },
			String.format("%.1f", apart(spots[0], spots[1])))
	}

	private fun long(what: String, wanted: Double, metres: Double) = check(what, abs(metres - wanted) <= wanted * 0.001, metres.roundToInt())

	fun run() {
		leads("a line across the park", LatLon(51.5033, -0.1500), TRAFALGAR_SQUARE, 14f)
		leads("one up the street", LatLon(51.5099, -0.1276), TRAFALGAR_SQUARE, 17f)
		leads("one that goes far off the screen", BIG_BEN, TRAFALGAR_SQUARE, 20f)
		leads("one from another country", EIFFEL_TOWER, TRAFALGAR_SQUARE, 15f)
		leads("one to the other side of the world", LatLon(-33.8568, 151.2153), TRAFALGAR_SQUARE, 3f)
		leads("near the pole", LatLon(78.2232, 15.6267), LatLon(78.9235, 11.9099), 6f)
		// From Fiji's islands on the one side of the line of the date to those on the other
		val taveuni = LatLon(-16.85, -179.97)
		val vanuaLevu = LatLon(-16.60, 179.40)
		val strip = stripTo(taveuni, vanuaLevu.latitude, vanuaLevu.longitude, 8.0, WIDTH, LONGEST)
		check("the short way around the world", strip != null && strip[1] > vanuaLevu.longitude && strip[1] < 180.5, strip?.map { (it * 100).roundToInt() / 100.0 })
		check("no line where the point is the middle", stripTo(BIG_BEN, BIG_BEN.latitude, BIG_BEN.longitude, 16.0, WIDTH, LONGEST) == null, null)

		val none = Measured()
		check("nothing without a point", none.whole(BIG_BEN) == 0.0 && none.last(BIG_BEN) == 0.0, none.whole(BIG_BEN))
		// By a formula of its own, for the same round earth
		val trip = none.with(TRAFALGAR_SQUARE)
		long("from London to Paris", TO_PARIS, trip.whole(EIFFEL_TOWER))
		check("one leg alone is all of it", trip.whole(EIFFEL_TOWER) == trip.last(EIFFEL_TOWER), trip.points.size)
		val more = trip.with(EIFFEL_TOWER)
		long("and on to Milan", TO_PARIS + TO_MILAN, more.whole(DUOMO))
		long("of which the last leg", TO_MILAN, more.last(DUOMO))
		check("the same point is not set twice", more.with(EIFFEL_TOWER) === more, more.points.size)
		check("a point can be taken back", more.back().points == trip.points, more.back().points.size)
		check("and all of them", more.back().back().back().points.isEmpty(), more.back().back().back().points.size)
		println("$right right, $wrong wrong")
		if (wrong > 0) {
			exitProcess(1)
		}
	}

	private companion object {
		val TRAFALGAR_SQUARE = LatLon(51.5080, -0.1281)
		val BIG_BEN = LatLon(51.50072, -0.12462)
		val EIFFEL_TOWER = LatLon(48.85837, 2.29448)
		val DUOMO = LatLon(45.46411, 9.19192)
		const val TO_PARIS = 341_457.0
		const val TO_MILAN = 643_503.0
		const val TILE = 256
		const val WIDTH = 5.0
		const val LONGEST = 1500.0
		/** Half a pixel of a phone. */
		const val CLOSE = 0.2
	}
}

fun main() = MeasureLab().run()
