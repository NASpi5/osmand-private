package net.osmand.plus.mine.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.MapMarkerBuilder
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.RotatedTileBox
import net.osmand.plus.helpers.LocaleHelper
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.place.PlaceGlyphs
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.util.MapUtils
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The places a search found, on the map: pins with names beside them, and dots where there is no room for a pin, which
 * turn into pins as the map is zoomed in (see [PinSpace]). Tapping one opens the place.
 */
class SearchPinsLayer(context: Context) : OsmandMapLayer(context), IContextMenuProvider {

	/** A place and its markers, each made when it first shows. */
	private class Spot(val place: Amenity, val name: String, art: PinArt) {
		val location: LatLon = place.location
		val nameSize by lazy(LazyThreadSafetyMode.NONE) { if (name.isEmpty()) null else art.nameSize(name) }
		/** For the new map engine, which draws the pin itself: the name in its lines. */
		val nameLines by lazy(LazyThreadSafetyMode.NONE) { art.nameLines(name).joinToString("\n") }
		val markers = EnumMap<PinLook, MapMarker>(PinLook::class.java)
		/** It may not be what is looked for: a dot at the most. */
		var isDoubtful = false
		var look = PinLook.HIDDEN
		var shown = PinLook.HIDDEN
	}

	private var places: List<Amenity> = emptyList()
	private var placesChanged = false

	/** So many of them are sure to be what is looked for, the first ones. */
	private var sure = 0

	/** The pins are off the map for now, for the directions to one of the places. */
	var isAway = false
		set(away) {
			if (field != away) {
				field = away
				placesChanged = true
			}
		}
	private var spots: List<Spot> = emptyList()
	private var art: PinArt? = null
	private var night = false
	private var reported = true
	private var said = ""
	private var lastMarkerId = 0

	/** The new map engine draws the map, and the pins with it: see [prepareForEngine]. */
	private var onEngine = false

	/** Where the place is whose sheet is open. It has a pin of its own there, with its name: the others keep out of their way. */
	private var openAt: LatLon? = null
	private var openName: String? = null

	// Markers that others took the place of, hidden once those had the time to show: nothing blinks
	private val replaced = ArrayList<MapMarker>()
	private var replacedAt = 0L

	// The map when the pins last got their room on it
	private var arrangedCenter: LatLon? = null
	private var arrangedZoom = 0.0
	private var arrangedRotation = 0f

	// On the new engine's map: when they last got it, and the round that is owed them after one left out
	private var arrangedAt = 0L
	private var arrangeOwed = false
	private val arrangeLater = Runnable {
		arrangeOwed = false
		application.osmandMap.refreshMap()
	}

	/** Best match first. [doubtful]: places that may be what is looked for, or not. They are dots, unless there are no others. */
	@JvmOverloads
	fun show(found: List<Amenity>, doubtful: List<Amenity> = emptyList()) {
		val known = found.filter { it.location != null }.take(MAX_PLACES)
		places = (known + doubtful.filter { it.location != null }).take(MAX_PLACES)
		sure = if (known.isEmpty()) places.size else known.size
		placesChanged = true
	}

	fun clear() = show(emptyList())

	/**
	 * Moves the map so that the best matches are seen between its top [above] pixels, where the search bar and the
	 * chips are, and its lower [below], where the list of them is. Where as many as [least] of them would be with the zoom as
	 * it is, the map only makes room for the list: what was in its middle comes to the middle of the part that is left. Else
	 * the first of them are the ones to be seen if they come [bestFirst], or those nearest to the middle. Not [from] a spot:
	 * that is seen as well, whatever the zoom.
	 */
	@JvmOverloads
	fun fit(above: Int = 0, below: Int = 0, from: LatLon? = null, least: Int = 1, bestFirst: Boolean = least == 1) {
		if (places.isEmpty()) {
			return
		}
		val box = view.currentRotatedTileBox
		val height = box.pixHeight
		// A screen on its side has next to nothing left between the two
		val hasRoom = height - above - below >= height / LEAST_ROOM
		val shift = if (hasRoom && below > 0) box.centerPixelY - (above + height - below) / 2 else 0
		val seen = if (hasRoom) above + shift..height - below + shift else above..height
		if (from == null && box.zoom >= MIN_USEFUL_ZOOM && places.count {
				box.containsLatLon(it.location)
					&& box.getPixYFromLatLon(it.location.latitude, it.location.longitude).toInt() in seen
			} >= minOf(least, places.size)) {
			if (shift != 0) {
				val centre = box.getLatLonFromPixel(box.centerPixelX.toFloat(), (box.centerPixelY + shift).toFloat())
				view.animatedDraggingThread.startMoving(centre.latitude, centre.longitude, box.zoom, box.zoomFloatPart.toFloat())
			}
			return
		}
		val spots = places.map { it.location }.let { all ->
			if (bestFirst) all else (from ?: box.centerLatLon).let { spot -> all.sortedBy { MapUtils.getDistance(it, spot) } } }
		val near = spots.take(FIT_PINS).filter { MapUtils.getDistance(it, spots[0]) <= FIT_RADIUS_M } + listOfNotNull(from)
		// The part of the map that shows, and how far its middle is below the map's own, which is further down on a trip
		val middle = if (hasRoom) (above + height - below) / 2 else height / 2
		view.fitRectToMap(
			near.minOf { it.longitude } - FIT_PADDING_DEG, near.maxOf { it.longitude } + FIT_PADDING_DEG,
			near.maxOf { it.latitude } + FIT_PADDING_DEG, near.minOf { it.latitude } - FIT_PADDING_DEG,
			0, if (hasRoom) height - above - below else 0, middle - box.centerPixelY)
	}

	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val renderer = mapRenderer
		if (renderer == null) {
			if (view.hasForeignEngine()) {
				prepareForEngine(tileBox, settings)
			}
			return
		}
		if (onEngine) {
			// Back on OsmAnd's renderer: the pins are its markers again
			onEngine = false
			EngineOverlays.setPins(EngineOverlays.Pins())
			startOver()
		}
		if (mapRendererChanged || mapActivityInvalidated || night != settings.isNightMode) {
			mapRendererChanged = false
			mapActivityInvalidated = false
			night = settings.isNightMode
			startOver()
		}
		if (places.isEmpty() && spots.isEmpty()) {
			return
		}
		val art = art ?: PinArt(context, tileBox.density, night, textScale).also { this.art = it }
		if (placesChanged) {
			placesChanged = false
			replaceSpots(art)
			arrangedCenter = null
			reported = places.isEmpty()
		}
		if (hasMoved(tileBox)) {
			arrange(tileBox, art)
		}
		if (draw(renderer, art)) {
			application.osmandMap.refreshMap()
		} else if (!reported) {
			reported = true
			LOG.info("Search pins: ${looks()}")
		}
	}

	/** What shows of the places, for the log. */
	private fun looks(): String {
		val told = "${spots.count { it.shown.isPin && it.shown != PinLook.PIN }} with names, ${spots.count { it.shown == PinLook.PIN }} without, " +
			"${spots.count { it.shown == PinLook.DOT }} dots, of ${minOf(sure, spots.size)} places"
		return if (spots.size > sure) "$told and ${spots.size - sure} that may be some" else told
	}

	/**
	 * The same for the new map engine. The room on the screen is handed out here as ever, and the engine is
	 * told what shows at each place: it draws the pins with its map, so they move with it.
	 */
	private fun prepareForEngine(tileBox: RotatedTileBox, settings: DrawSettings) {
		if (!onEngine || night != settings.isNightMode) {
			onEngine = true
			night = settings.isNightMode
			startOver()
		}
		if (places.isEmpty() && spots.isEmpty()) {
			return
		}
		val art = art ?: PinArt(context, tileBox.density, night, textScale).also { this.art = it }
		var changed = false
		if (placesChanged) {
			placesChanged = false
			replaceSpots(art)
			arrangedCenter = null
			reported = places.isEmpty()
			changed = true
			// New places get their room at once
			arrangedAt = 0L
		}
		val open = mapActivity?.contextMenu?.takeIf { it.isActive }?.latLon
		val name = if (open == null) null else EngineOverlays.openName
		if (open != openAt || name != openName) {
			openAt = open
			openName = name
			arrangedCenter = null
			changed = true
		}
		if (hasMoved(tileBox)) {
			// A pinch passes the step of the zoom ten times a second, and each time every place is weighed
			// against the others and the engine is told of them all anew, on the main thread, between the
			// frames of the pinch. Some times a second is as good to the eye. But not for a map that flies:
			// the pins have their room for half a screen around the last arrangement and no further, and a
			// strong fling ran into parts without pins
			val now = SystemClock.uptimeMillis()
			if (now - arrangedAt >= ARRANGE_MILLIS || hasLeft(tileBox)) {
				arrangedAt = now
				arrange(tileBox, art)
			} else if (!arrangeOwed) {
				// And once more when the time is up, should the map have stopped by then
				arrangeOwed = true
				application.runInUIThread(arrangeLater, ARRANGE_MILLIS - (now - arrangedAt))
			}
		}
		for (spot in spots) {
			if (spot.shown != spot.look) {
				spot.shown = spot.look
				changed = true
			}
		}
		if (changed) {
			EngineOverlays.setPins(pinsForEngine())
		}
		if (changed || !reported) {
			// More of them show as the map comes to the places found: the log tells of each change
			val now = looks()
			if (!reported || now != said) {
				reported = true
				said = now
				LOG.info("Search pins: $now")
			}
		}
	}

	private fun pinsForEngine(): EngineOverlays.Pins {
		val pins = EngineOverlays.Pins()
		// The best match last: the engine draws them in the order written, a later one over an earlier one
		for (spot in spots.asReversed()) {
			val place = spot.location
			if (place == openAt) {
				continue
			}
			when (spot.shown) {
				PinLook.HIDDEN -> Unit
				PinLook.DOT -> pins.pin(place.latitude, place.longitude, "dot", "", null)
				PinLook.PIN -> pins.pin(place.latitude, place.longitude, "pin", pictureOf(spot.place), null)
				PinLook.NAMED_RIGHT -> pins.pin(place.latitude, place.longitude, "right", pictureOf(spot.place), spot.nameLines)
				PinLook.NAMED_LEFT -> pins.pin(place.latitude, place.longitude, "left", pictureOf(spot.place), spot.nameLines)
				PinLook.NAMED_BELOW -> pins.pin(place.latitude, place.longitude, "below", pictureOf(spot.place), spot.nameLines)
			}
		}
		return pins
	}

	/** The markers are gone with the renderer, or were drawn for the other theme. */
	private fun startOver() {
		clearMapMarkersCollections()
		mapMarkersCollection = null
		art = null
		spots = emptyList()
		replaced.clear()
		placesChanged = true
	}

	/** Places found again keep their markers, so they stay on the map while the new ones come in. */
	private fun replaceSpots(art: PinArt) {
		val before = HashMap<Pair<Long?, LatLon>, Spot>()
		spots.associateByTo(before) { it.place.id to it.location }
		val language = LocaleHelper.getPreferredPlacesLanguage(application)
		val transliterate = application.settings.MAP_TRANSLITERATE_NAMES.get()
		spots = (if (isAway) emptyList() else places).map { place ->
			before.remove(place.id to place.location)
				?: Spot(place, place.getName(language, transliterate).orEmpty(), art)
		}
		spots.forEachIndexed { index, spot -> spot.isDoubtful = index >= sure }
		mapMarkersCollection?.let { collection ->
			before.values.forEach { spot -> spot.markers.values.forEach { collection.removeMarker(it) } }
			mapRenderer?.requestRender()
		}
	}

	/** Whether the map has nearly left what the last arrangement gave the pins their room in ([EDGE]). */
	private fun hasLeft(box: RotatedTileBox): Boolean {
		val center = arrangedCenter ?: return true
		val x = box.getPixXFromLatLon(center.latitude, center.longitude)
		val y = box.getPixYFromLatLon(center.latitude, center.longitude)
		return abs(x - box.centerPixelX) > box.pixWidth * LEFT_STEP
				|| abs(y - box.centerPixelY) > box.pixHeight * LEFT_STEP
	}

	/** Whether the map is far enough from where it was to give the pins their room again. */
	private fun hasMoved(box: RotatedTileBox): Boolean {
		val center = arrangedCenter ?: return true
		val x = box.getPixXFromLatLon(center.latitude, center.longitude)
		val y = box.getPixYFromLatLon(center.latitude, center.longitude)
		return abs(box.fullZoom - arrangedZoom) > ZOOM_STEP
				|| abs(MapUtils.degreesDiff(box.rotate.toDouble(), arrangedRotation.toDouble())) > ROTATION_STEP
				|| abs(x - box.centerPixelX) > box.pixWidth * MOVE_STEP
				|| abs(y - box.centerPixelY) > box.pixHeight * MOVE_STEP
	}

	private fun arrange(box: RotatedTileBox, art: PinArt) {
		arrangedCenter = box.centerLatLon
		arrangedZoom = box.fullZoom
		arrangedRotation = box.rotate
		val space = PinSpace(art, if (onEngine) NAME_SIDES else NAME_BELOW)
		val open = if (onEngine) openAt else null
		if (open != null) {
			space.keep(box.getPixXFromLatLon(open.latitude, open.longitude), box.getPixYFromLatLon(open.latitude, open.longitude),
				openName?.takeIf { it.isNotBlank() }?.let { art.chosenNameSize(it) })
		}
		val edgeX = box.pixWidth * EDGE
		val edgeY = box.pixHeight * EDGE
		// The best matches in view have the pins, as in Google Maps, and the rest are dots, however much room
		// there is: a street of cafes is not a wall of pins. Around the screen it is the same, by its size
		var pinsInView = 0
		var pinsAround = 0
		for (spot in spots) {
			if (spot.location == open) {
				continue
			}
			val x = box.getPixXFromLatLon(spot.location.latitude, spot.location.longitude)
			val y = box.getPixYFromLatLon(spot.location.latitude, spot.location.longitude)
			// Those further off get their turn when the map comes near them
			if (x > -edgeX && x < box.pixWidth + edgeX && y > -edgeY && y < box.pixHeight + edgeY) {
				val inView = x >= 0 && x <= box.pixWidth && y >= 0 && y <= box.pixHeight
				val pinLeft = !spot.isDoubtful && if (inView) pinsInView < MOST_PINS else pinsAround < MOST_PINS * AROUND
				spot.look = space.lookAt(x, y, pinLeft) { spot.nameSize }
				if (spot.look.isPin) {
					if (inView) pinsInView++ else pinsAround++
				}
			}
		}
	}

	/** Brings the markers in line with the arrangement, a few at a time: true if there are more to do. */
	private fun draw(renderer: MapRendererView, art: PinArt): Boolean {
		val start = SystemClock.uptimeMillis()
		var changes = 0
		if (replaced.isNotEmpty() && start - replacedAt >= SWAP_MILLIS) {
			replaced.forEach { it.setIsHidden(true) }
			replaced.clear()
			changes++
		}
		var more = false
		for ((rank, spot) in spots.withIndex()) {
			if (spot.shown == spot.look) {
				continue
			}
			if (changes >= FRAME_PINS && SystemClock.uptimeMillis() - start >= FRAME_MILLIS) {
				more = true
				break
			}
			change(renderer, spot, rank, art)
			changes++
		}
		if (changes > 0) {
			renderer.requestRender()
		}
		return more || replaced.isNotEmpty()
	}

	private fun change(renderer: MapRendererView, spot: Spot, rank: Int, art: PinArt) {
		val before = spot.markers[spot.shown]
		if (spot.look == PinLook.HIDDEN) {
			before?.setIsHidden(true)
		} else {
			val marker = spot.markers.getOrPut(spot.look) { createMarker(renderer, spot, rank, art) }
			marker.setIsHidden(false)
			replaced.remove(marker)
			if (before != null) {
				replaced.add(before)
				replacedAt = SystemClock.uptimeMillis()
			}
		}
		spot.shown = spot.look
	}

	private fun createMarker(renderer: MapRendererView, spot: Spot, rank: Int, art: PinArt): MapMarker {
		val isDot = spot.look == PinLook.DOT
		val builder = MapMarkerBuilder()
		builder.setIsAccuracyCircleSupported(false)
			// Shown at the next frame, as OsmAnd's own markers: not once every label nearby has loaded
			.setUpdateAfterCreated(true)
			.setMarkerId(++lastMarkerId)
			// A lower order is drawn on top: the best match covers the others, and pins cover dots
			.setBaseOrder(getPointsOrder() - MAX_PLACES + rank - if (isDot) 0 else MAX_PLACES)
			.setPinIcon(NativeUtilities.createSkImageFromBitmap(if (isDot) art.dot else pinOf(spot.place, art)))
			.setPosition(NativeUtilities.getPoint31FromLatLon(spot.location))
			.setPinIconVerticalAlignment(if (isDot) MapMarker.PinIconVerticalAlignment.CenterVertical
				else MapMarker.PinIconVerticalAlignment.Top)
			.setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
		if (spot.look == PinLook.NAMED_BELOW) {
			builder.setCaptionStyle(art.nameStyle).setCaptionTopSpace(0.0).setCaption(spot.name)
		}
		return builder.buildAndAddToCollection(markers(renderer))
	}

	private fun pinOf(place: Amenity, art: PinArt): Bitmap = art.pin(pictureOf(place))

	/** The name of our picture for the kind of place, or of OsmAnd's icon. Empty when it has neither. */
	private fun pictureOf(place: Amenity): String =
		PlaceGlyphs.of(application).of(place)?.name ?: RenderingIcons.getBigIconNameForAmenity(application, place).orEmpty()

	/** One collection for all searches: the engine drops what leaves it and loads what is new. */
	private fun markers(renderer: MapRendererView): MapMarkersCollection =
		mapMarkersCollection ?: MapMarkersCollection().also {
			// Ahead of the map's tiles. Without it the pins came last, after every tile in sight
			it.setPriority(Long.MAX_VALUE)
			renderer.addSymbolsProvider(it)
			mapMarkersCollection = it
		}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = true

	override fun collectObjectsFromPoint(result: MapSelectionResult, rules: MapSelectionRules) {
		SearchPins.touched = null
		val art = art ?: return
		// The new engine draws a pin upright on the screen, also on a map that leans back, where the tap comes
		// as OsmAnd's flat picture of the map has it: the tap is taken back to the screen, and each pin's
		// place with it, where the pin is as large as it is drawn
		val tapOnScreen = MapEngine.onScreen(result.point.x, result.point.y)
		val place = spots.mapNotNull { spot -> distance(spot, result, art, tapOnScreen)?.let { spot to it } }
			.minByOrNull { it.second }?.first?.place ?: return
		SearchPins.touched = place
		// OsmAnd's layer knows how to open a place
		result.collect(place, application.osmandMap.mapLayers.poiMapLayer)
	}

	/** How far a tap is from the middle of what shows at a place, or null when it missed it. */
	private fun distance(spot: Spot, result: MapSelectionResult, art: PinArt, tapOnScreen: PointF?): Float? {
		if (spot.shown == PinLook.HIDDEN) {
			return null
		}
		var tip = NativeUtilities.getElevatedPixelFromLatLon(mapRenderer, result.tileBox, spot.location)
		var tap = result.point
		val tipOnScreen = if (tapOnScreen != null) MapEngine.onScreen(tip.x, tip.y) else null
		if (tapOnScreen != null && tipOnScreen != null) {
			tip = tipOnScreen
			tap = tapOnScreen
		}
		val x = tap.x - tip.x
		val y = tap.y - tip.y
		val density = result.tileBox.density
		if (spot.shown == PinLook.DOT) {
			return hypot(x, y).takeIf { it <= DOT_TOUCH_DP * density }
		}
		val slop = TOUCH_SLOP_DP * density
		val onPin = abs(x) <= art.pinWidth / 2 + slop && y in -art.pinHeight - slop..slop
		val onName = spot.nameSize?.let { PinSpace.nameAt(spot.shown, 0f, 0f, it, art) }?.contains(x, y) == true
		return if (onPin || onName) hypot(x, y + art.pinHeight / 2) else null
	}

	override fun getObjectLocation(o: Any?): LatLon? = (o as? Amenity)?.location

	override fun getObjectName(o: Any?): PointDescription? =
		(o as? Amenity)?.let { PointDescription(PointDescription.POINT_TYPE_POI, it.name) }

	private companion object {
		val LOG = PlatformUtil.getLog(SearchPinsLayer::class.java)
		const val MAX_PLACES = 1000
		const val MIN_USEFUL_ZOOM = 12
		const val FIT_PINS = 10
		const val FIT_RADIUS_M = 5000.0
		const val FIT_PADDING_DEG = 0.002
		/** This part of the height at least is to be free for the map, or it is fitted as if nothing lay over it. */
		const val LEAST_ROOM = 8
		const val TOUCH_SLOP_DP = 8f
		const val DOT_TOUCH_DP = 16f

		/** How far the map zooms, turns or moves (in screens) before the pins are arranged again. */
		const val ZOOM_STEP = 0.2
		const val ROTATION_STEP = 10.0
		const val MOVE_STEP = 0.25f
		/** On the new engine's map: not sooner than this after the last time, unless it has moved by [LEFT_STEP]. */
		const val ARRANGE_MILLIS = 250L
		const val LEFT_STEP = 0.4f
		/** How far off the screen (in screens) the pins are arranged too. */
		const val EDGE = 0.5f
		/** Where a name may stand, the best side first. OsmAnd's engine writes it under the pin and nowhere else. */
		val NAME_SIDES = listOf(PinLook.NAMED_RIGHT, PinLook.NAMED_LEFT, PinLook.NAMED_BELOW)
		val NAME_BELOW = listOf(PinLook.NAMED_BELOW)
		/** The pins of one screen, and how many screens lie around it within [EDGE]. */
		const val MOST_PINS = 20
		const val AROUND = 3

		/** Drawn in one frame: at least so many, and more while it has taken less than this. */
		const val FRAME_PINS = 8
		const val FRAME_MILLIS = 4L
		const val SWAP_MILLIS = 100L
	}
}

/** What OsmAnd's own code asks about the pins. */
object SearchPins {
	/** The place whose pin the last tap on the map was on, if it was on one. */
	internal var touched: Amenity? = null

	/**
	 * Whether this, of what lies under a finger, is the place whose pin the finger was on: that place was
	 * meant, where OsmAnd would list all that lies there and ask which. [found] is the place itself, or
	 * OsmAnd's gathering of what it knows of one place.
	 */
	@JvmStatic
	fun isTouched(found: Any?): Boolean {
		val place = touched ?: return false
		return found === place || (found as? BaseDetailsObject)?.objects?.any { it === place } == true
	}
}
