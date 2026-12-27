package net.osmand.plus.mine.directions

import android.graphics.PointF
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.data.RotatedTileBox
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.utils.OsmAndFormatter
import kotlin.math.cos

/**
 * How long each way to go takes, in a bubble on it where no other way runs, as in Google Maps. The new map engine
 * draws them with its map; OsmAnd's own map has none.
 */
internal class RouteTimes(private val app: OsmandApplication) {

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
		bubbles = arrange(ways, box).sortedBy { it.way.route === route }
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
			(if (it.toRight) x else -x) in -slack..art.width(it.text) + slack && y in -art.height - slack..slack
		}?.way
	}

	/**
	 * Which side of its way each bubble goes to: away from those of the others, unless it would leave the screen
	 * there once the sheet has fitted all the ways into the map above it.
	 */
	private fun arrange(ways: List<RouteWay>, box: RotatedTileBox): List<Bubble> {
		val known = ways.filter { it.middle != null }
		if (known.isEmpty()) {
			return emptyList()
		}
		val all = QuadRect(0.0, 0.0, 0.0, 0.0)
		for (way in known) {
			way.widen(all)
		}
		val centre = (all.left + all.right) / 2
		// A degree to the east is shorter than one to the north
		val narrow = cos(Math.toRadians((all.top + all.bottom) / 2))
		val scale = minOf(box.pixWidth * FITTED / maxOf((all.right - all.left) * narrow, LEAST_DEGREES),
			box.pixHeight * FITTED * ABOVE_SHEET / maxOf(all.top - all.bottom, LEAST_DEGREES))
		val room = box.pixWidth / 2 - ROOM_DP * box.density
		val across = known.map { (it.middle!!.longitude - centre) * narrow * scale }
		return known.mapIndexed { index, way ->
			val text = OsmAndFormatter.getFormattedDuration(way.seconds.toLong(), app)
			val x = across[index]
			val width = art.width(text)
			val fitsRight = x + width <= room
			val fitsLeft = x - width >= -room
			val others = across.filterIndexed { other, _ -> other != index }
			val outward = others.isEmpty() || x >= others.average()
			Bubble(way, way.middle!!, text, if (outward) fitsRight || !fitsLeft else !fitsLeft && fitsRight)
		}
	}

	private companion object {
		/** How far beside a bubble a tap is still on it. */
		const val SLACK_DP = 4f
		const val ROOM_DP = 8f
		/** The part of the free map that OsmAnd fits a route into, and the part of the screen between card and sheet. */
		const val FITTED = 0.75
		const val ABOVE_SHEET = 0.35
		const val LEAST_DEGREES = 1e-5
	}
}
