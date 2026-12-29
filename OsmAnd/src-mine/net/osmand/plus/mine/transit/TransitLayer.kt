package net.osmand.plus.mine.transit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import net.osmand.PlatformUtil
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.VectorDouble
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.layers.geometry.GeometryWayDrawer
import net.osmand.util.MapUtils

/**
 * The chosen journey on the map: each ride in its line's colour with a darker edge, walks as grey dots. The new map
 * engine also has a ring with the name of the stop where one gets on or off, and the name of the line on each ride.
 *
 * While the page of one bus or train is open, that is on the map in its place, from end to end: what lies behind the stop that one
 * looks from is pale.
 */
class TransitLayer(context: Context) : OsmandMapLayer(context) {

	/** A line on the map. */
	private class Part(val path: List<LatLon>, val color: Int, val isWalk: Boolean)

	/** A stop on such a line. [name]: null for one that it only passes. */
	private class Spot(val place: LatLon, val name: String?, val isPassed: Boolean)

	/** The name of a line, somewhere on it. */
	private class Badge(val place: LatLon, val color: Int, val name: String)

	/** All that is to be drawn: what comes first lies at the bottom. */
	private class Drawing(val what: String, val parts: List<Part>, val spots: List<Spot>, val badges: List<Badge>)

	private var journey: Journey? = null

	/** What tells the bus or the train that is shown from any other, and from itself with more of its way known. */
	private var run: String? = null
	private var runDrawn: Drawing? = null
	private var changed = false
	private var lines: VectorLinesCollection? = null

	/** The new map engine draws the map, and the journey with it: see [showOnEngine]. */
	private var onEngine = false

	fun show(shown: Journey?) {
		if (journey !== shown) {
			// At other times it is still the same on the map
			val isSame = shown != null && journey?.lines == shown.lines && journey?.legs?.map { it.path } == shown.legs.map { it.path }
			journey = shown
			if (run == null && !isSame) {
				redraw()
			}
		}
	}

	/** One bus or train of that [line] on its way; null for the journey again. */
	fun showRun(shown: Run?, line: LineAtStop?, night: Boolean) {
		val key = if (shown == null || line == null) null else "${line.key}/$night/${shown.own}/${shown.stops.size}/${shown.path.size}/${shown.path.firstOrNull()}/${shown.stops.last().name}"
		if (run != key) {
			run = key
			runDrawn = if (shown == null || line == null) null else drawingOf(shown, line, night)
			redraw()
		}
	}

	private fun redraw() {
		changed = true
		application.osmandMap.refreshMap()
	}

	private fun drawing(): Drawing? = runDrawn ?: journey?.let(::drawingOf)

	private fun drawingOf(journey: Journey): Drawing {
		val legs = journey.legs.filter { it.path.size > 1 }
		val rides = legs.filter { !it.isWalk }
		// Where one changes, a line ends and the next begins under one name: it is written once
		val named = HashSet<String>()
		return Drawing("${journey.legs.size} legs",
			// Walks first, so rides cover them where they meet
			(legs.filter { it.isWalk } + rides).map { Part(it.path, it.color, it.isWalk) },
			rides.flatMap { listOf(it.from to it.path.first(), it.to to it.path.last()) }.map { (end, place) -> Spot(place, end.name.takeIf(named::add), false) },
			rides.mapNotNull { ride -> ride.lineName?.let { Badge(middleOf(ride.path), ride.color, shortLineName(it, ride.mode)) } })
	}

	private fun drawingOf(run: Run, line: LineAtStop, night: Boolean): Drawing {
		val own = run.stops[run.own]
		val spots = run.stops.mapNotNull { stop -> stop.place?.let { Spot(it, stop.name.takeIf { stop === own || stop === run.stops.last() }, stop !== own && stop !== run.stops.last()) } }
		if (run.path.size < 2 || spots.isEmpty()) {
			return Drawing("${run.stops.size} stops", emptyList(), spots, emptyList())
		}
		// All stops in their turn: a line can come by the same one twice
		val along = LinePlaces(run.path)
		val at = along.find(run.stops.mapNotNull { it.place })
		val here = own.place?.let { at[run.stops.take(run.own).count { stop -> stop.place != null }] } ?: at.first()
		val behind = along.part(at.first(), here)
		val ahead = along.part(here, at.last())
		return Drawing("${run.stops.size} stops", listOf(Part(behind, ColorUtils.blendARGB(line.color, if (night) DARK_GROUND else Color.WHITE, PALE), false), Part(ahead, line.color, false))
			.filter { MapUtils.getDistance(it.path.first(), it.path.last()) > 0 || it.path.size > 2 },
			spots, listOf(Badge(middleOf(ahead), line.color, shortLineName(line.name, line.mode))))
	}

	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val renderer = mapRenderer
		if (renderer == null) {
			if (view.hasForeignEngine()) {
				showOnEngine()
			}
			return
		}
		if (onEngine) {
			// Back on OsmAnd's renderer, which draws the journey itself
			onEngine = false
			EngineOverlays.setLines(EngineOverlays.JOURNEY, "")
			EngineOverlays.setJourney(EngineOverlays.Signs())
			changed = true
		}
		if (!changed && !mapRendererChanged) {
			return
		}
		changed = false
		mapRendererChanged = false
		lines?.let { renderer.removeSymbolsProvider(it) }
		lines = null
		val shown = drawing() ?: return
		val collection = VectorLinesCollection()
		// Ahead of the map's tiles, as OsmAnd's route line. Without it the journey came last, after all of them
		collection.setPriority(Long.MAX_VALUE)
		val scale = GeometryWayDrawer.getVectorLineScale(context) * tileBox.density
		var id = 1
		for (part in shown.parts) {
			val points = QVectorPointI()
			for (point in part.path) {
				points.add(PointI(MapUtils.get31TileNumberX(point.longitude), MapUtils.get31TileNumberY(point.latitude)))
			}
			val builder = VectorLineBuilder()
			builder.setPoints(points)
				.setIsHidden(false)
				.setLineId(id++)
				.setFillColor(NativeUtilities.createFColorARGB(part.color))
				.setApproximationEnabled(false)
				.setBaseOrder(baseOrder - id)
			if (part.isWalk) {
				val dash = VectorDouble()
				dash.add(WALK_DOT_DP * scale)
				dash.add(WALK_GAP_DP * scale)
				builder.setLineWidth(WALK_WIDTH_DP * scale).setLineDash(dash)
			} else {
				builder.setLineWidth(RIDE_WIDTH_DP * scale)
					.setOutlineWidth((RIDE_WIDTH_DP + 2 * EDGE_DP) * scale)
					.setOutlineColor(NativeUtilities.createFColorARGB(edgeOf(part.color)))
			}
			builder.buildAndAddToCollection(collection)
		}
		lines = collection
		renderer.addSymbolsProvider(collection)
		LOG.info("Journey on the map: ${shown.what}, ${shown.parts.sumOf { it.path.size }} points")
	}

	/** The same journey for the new map engine: it is told the lines, and draws them with its map. */
	private fun showOnEngine() {
		if (!changed && onEngine) {
			return
		}
		changed = false
		onEngine = true
		lines = null
		val shown = drawing()
		val made = EngineOverlays.Lines()
		val signs = EngineOverlays.Signs()
		for (part in shown?.parts.orEmpty()) {
			if (part.isWalk) {
				made.begin("walk", part.color, part.color)
			} else {
				made.begin("ride", part.color, edgeOf(part.color))
			}
			for (point in part.path) {
				made.point(point.latitude, point.longitude)
			}
			made.end()
		}
		for (spot in shown?.spots.orEmpty()) {
			val place = spot.place
			if (spot.isPassed) signs.pass(place.latitude, place.longitude) else signs.stop(place.latitude, place.longitude, spot.name)
		}
		for (badge in shown?.badges.orEmpty()) {
			signs.line(badge.place.latitude, badge.place.longitude, badge.color, badge.name)
		}
		EngineOverlays.setLines(EngineOverlays.JOURNEY, made.toString())
		EngineOverlays.setJourney(signs)
		if (shown != null) {
			LOG.info("Journey on the map: ${shown.what}, ${shown.parts.sumOf { it.path.size }} points")
		}
	}

	private fun edgeOf(color: Int): Int = ColorUtils.blendARGB(color, Color.BLACK, EDGE_DARKEN) or OPAQUE

	/** The point half way along. */
	private fun middleOf(path: List<LatLon>): LatLon {
		val lengths = path.zipWithNext { a, b -> MapUtils.getDistance(a, b) }
		var left = lengths.sum() / 2
		for ((i, length) in lengths.withIndex()) {
			if (left <= length && length > 0) {
				val share = left / length
				val from = path[i]
				val to = path[i + 1]
				return LatLon(from.latitude + (to.latitude - from.latitude) * share,
					from.longitude + (to.longitude - from.longitude) * share)
			}
			left -= length
		}
		return path[path.size / 2]
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = false

	private companion object {
		val LOG = PlatformUtil.getLog(TransitLayer::class.java)
		const val RIDE_WIDTH_DP = 6.0
		const val EDGE_DP = 1.0
		const val EDGE_DARKEN = 0.25f
		/** So much of its colour a line loses behind the stop that one looks from. */
		const val PALE = 0.6f
		/** The land on the map at night. */
		const val DARK_GROUND = -0xded5cd
		const val WALK_WIDTH_DP = 4.0
		const val WALK_DOT_DP = 2.0
		const val WALK_GAP_DP = 6.0
		const val OPAQUE = -0x1000000
	}
}
