package net.osmand.plus.mine.directions

import android.graphics.PointF
import android.graphics.RectF
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.data.RotatedTileBox
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.routing.RouteCalculationResult
import kotlin.math.cos

/**
 * How long each way to go takes, in a bubble on it where no other way runs, as in Google Maps. The new map engine
 * draws them with its map; OsmAnd's own map has none. [labelOf]: what one says.
 */
internal class RouteTimes(private val app: OsmandApplication, private val labelOf: (RouteWay) -> String) {

	private class Bubble(val way: RouteWay, val place: LatLon, val text: String, val toRight: Boolean)

	private val art by lazy(LazyThreadSafetyMode.NONE) { TimeArt(app) }
	private var bubbles = emptyList<Bubble>()
	private var ways = emptyList<RouteWay>()
	private var route: RouteCalculationResult? = null
	private var night = false

	/** Called at each drawing of the map: the engine hears of it if something is new. [route]: the way that is taken. */
	fun show(ways: List<RouteWay>, route: RouteCalculationResult, night: Boolean, box: RotatedTileBox) {
		if (ways === this.ways && (ways.isEmpty() || route === this.route && night == this.night)) {
			return
		}
		this.ways = ways
		this.route = route
		this.night = night
		// The route's own last: it lies over the others where they are close
		bubbles = arrange(ways, route, box).sortedBy { it.way.route === route }
		val made = EngineOverlays.Times()
		for (bubble in bubbles) {
			val look = when {
				bubble.way.route === route -> TimeArt.ROUTE
				night -> TimeArt.OTHER_NIGHT
				else -> TimeArt.OTHER
			}
			made.time(bubble.place.latitude, bubble.place.longitude, look, bubble.toRight, bubble.text)
		}
		EngineOverlays.setTimes(made)
	}

	fun hide() {
		if (bubbles.isNotEmpty()) {
			EngineOverlays.setTimes(EngineOverlays.Times())
		}
		bubbles = emptyList()
		ways = emptyList()
		route = null
	}

	/** The way whose bubble is at a spot of OsmAnd's flat picture of the map. */
	fun at(point: PointF, box: RotatedTileBox): RouteWay? {
		val slack = SLACK_DP * box.density
		return bubbles.lastOrNull {
			val footX = box.getPixXFromLatLon(it.place.latitude, it.place.longitude)
			val footY = box.getPixYFromLatLon(it.place.latitude, it.place.longitude)
			// A map that leans back has the bubble upright on the screen all the same
			val upright = MapEngine.upright(point.x, point.y, footX, footY)
			val x = if (upright != null) upright[0] - upright[2] else point.x - footX
			val y = if (upright != null) upright[1] - upright[3] else point.y - footY
			(if (it.toRight) x else -x) in -slack..art.width(it.text) + slack && y in -art.height(it.text) - slack..slack
		}?.way
	}

	/**
	 * Where each bubble goes once the sheet has fitted all the ways into the map above it: on a stretch where no other way runs,
	 * to the side that is away from the others, clear of the other bubbles, of both ends of the way and of the edges of the
	 * screen. The one of the route has the first choice.
	 */
	private fun arrange(ways: List<RouteWay>, route: RouteCalculationResult, box: RotatedTileBox): List<Bubble> {
		val known = ways.filter { it.spots.isNotEmpty() }.sortedByDescending { it.route === route }
		if (known.isEmpty()) {
			return emptyList()
		}
		val all = QuadRect(0.0, 0.0, 0.0, 0.0)
		for (way in known) {
			way.widen(all)
		}
		val centre = LatLon((all.top + all.bottom) / 2, (all.left + all.right) / 2)
		// A degree to the east is shorter than one to the north
		val narrow = cos(Math.toRadians(centre.latitude))
		val scale = minOf(box.pixWidth * FITTED / maxOf((all.right - all.left) * narrow, LEAST_DEGREES),
			box.pixHeight * FITTED * ABOVE_SHEET / maxOf(all.top - all.bottom, LEAST_DEGREES))
		// On the screen, from the middle of all of it
		fun across(place: LatLon) = ((place.longitude - centre.longitude) * narrow * scale).toFloat()
		fun down(place: LatLon) = ((centre.latitude - place.latitude) * scale).toFloat()
		val room = box.pixWidth / 2 - ROOM_DP * box.density
		val taken = ArrayList<RectF>()
		known.first().route.immutableAllLocations.let { places ->
			val start = places.first().let { LatLon(it.latitude, it.longitude) }
			val end = places.last().let { LatLon(it.latitude, it.longitude) }
			val dot = DOT_DP * box.density
			taken.add(RectF(across(start) - dot, down(start) - dot, across(start) + dot, down(start) + dot))
			taken.add(RectF(across(end) - PIN_DP * box.density, down(end) - PIN_HEIGHT_DP * box.density, across(end) + PIN_DP * box.density, down(end)))
		}
		return known.map { way ->
			val text = labelOf(way)
			val width = art.width(text)
			val height = art.height(text)
			val others = known.filter { it !== way }.map { across(it.spots.first()) }
			val gap = GAP_DP * box.density
			var best: Bubble? = null
			var bestAt = RectF()
			var leastCost = Float.MAX_VALUE
			for ((index, spot) in way.spots.withIndex()) {
				val outward = others.isEmpty() || across(spot) >= others.average()
				for (toRight in listOf(outward, !outward)) {
					val left = if (toRight) across(spot) else across(spot) - width
					val at = RectF(left - gap, down(spot) - height - gap, left + width + gap, down(spot))
					// In parts of itself: how much of it is over something else or off the screen, and a little for each step away from the best spot
					val covered = taken.sumOf { shared(it, at).toDouble() }.toFloat() / (at.width() * at.height())
					val outside = (maxOf(0f, -room - at.left) + maxOf(0f, at.right - room)) / at.width()
					val cost = covered + outside + index * LATER_SPOT + if (toRight == outward) 0f else INWARD
					if (cost < leastCost) {
						leastCost = cost
						best = Bubble(way, spot, text, toRight)
						bestAt = at
					}
				}
			}
			taken.add(bestAt)
			best!!
		}
	}

	/** How large the part is that two boxes have in common. */
	private fun shared(one: RectF, other: RectF): Float =
		maxOf(0f, minOf(one.right, other.right) - maxOf(one.left, other.left)) * maxOf(0f, minOf(one.bottom, other.bottom) - maxOf(one.top, other.top))

	private companion object {
		/** How far beside a bubble a tap is still on it. */
		const val SLACK_DP = 4f
		const val ROOM_DP = 8f
		/** Between two bubbles. */
		const val GAP_DP = 2f
		/** The dot where the way starts, and the pin where it ends. */
		const val DOT_DP = 9f
		const val PIN_DP = 15f
		const val PIN_HEIGHT_DP = 43f
		const val LATER_SPOT = 0.02f
		const val INWARD = 0.05f
		/** The part of the free map that OsmAnd fits a route into, and the part of the screen between card and sheet. */
		const val FITTED = 0.75
		const val ABOVE_SHEET = 0.55
		const val LEAST_DEGREES = 1e-5
	}
}
