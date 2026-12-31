package net.osmand.plus.mine.measure

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.utils.OsmAndFormatter

/** What [MeasureUi] shows. */
internal class MeasureState {
	var isOpen by mutableStateOf(false)
	var isNight by mutableStateOf(false)

	/** A light cross is to be seen on it, and not a dark one. */
	var isMapDark by mutableStateOf(false)
	var way by mutableStateOf(Measured())

	/** How long it is, and how much of that is the last bit of it. */
	var length by mutableStateOf("")
	var lastBit by mutableStateOf<String?>(null)

	/** Where the middle of the map is on the screen. */
	var middle by mutableStateOf(IntOffset.Zero)

	/** How high the panel at the foot is, in pixels. */
	var panelHeight = 0
}

/**
 * Measures on the map as the crow flies, as Google Maps does: a ring stays in the middle of the map, somebody moves the map under it and reads how far it is
 * by now from the first point, and a button sets the next one there. [onBack]: it is over.
 */
internal class MeasurePage(private val activity: MapActivity, val onBack: () -> Unit) {

	val state = MeasureState()

	private val app = activity.app
	private val spot = IntArray(2)
	private var view: ComposeView? = null
	private val away = Runnable { view?.visibility = View.GONE }

	// What was told last of where the map is
	private var latitude = Double.NaN
	private var longitude = Double.NaN
	private var told: Measured? = null

	val isOpen: Boolean get() = state.isOpen

	/** Goes on with a [way], or begins one. */
	fun open(way: Measured, isNight: Boolean) {
		LOG.info("Measuring: begins, points: ${way.points.size}")
		val view = view ?: ComposeView(activity).also {
			view = it
			it.setContent { MeasureUi(this) }
			(activity.findViewById<View>(R.id.map_hud_container).parent as ViewGroup).addView(it, MATCH_PARENT, MATCH_PARENT)
		}
		view.removeCallbacks(away)
		view.visibility = View.VISIBLE
		state.isOpen = true
		take(way)
		follow(isNight)
	}

	fun close() {
		if (!isOpen) {
			return
		}
		LOG.info("Measuring: over")
		state.isOpen = false
		EngineOverlays.setMeasured(emptyList())
		view?.postDelayed(away, AWAY_MILLIS)
	}

	fun detach() {
		view?.removeCallbacks(away)
		close()
	}

	/** Before each frame of the window: how far it is to where the map is by now. The phone can turn dark meanwhile. */
	fun follow(isNight: Boolean) {
		if (!isOpen) {
			return
		}
		state.isNight = isNight
		val map = activity.mapView
		val box = map.currentRotatedTileBox
		state.middle = IntOffset(box.centerPixelX, box.centerPixelY)
		state.isMapDark = state.isNight || MapEngine.isSatellite(app)
		if (map.latitude == latitude && map.longitude == longitude && told === state.way) {
			return
		}
		latitude = map.latitude
		longitude = map.longitude
		told = state.way
		val middle = LatLon(latitude, longitude)
		state.length = words(state.way.whole(middle))
		state.lastBit = if (state.way.points.size > 1) words(state.way.last(middle)) else null
	}

	private fun words(metres: Double): String = OsmAndFormatter.getFormattedDistance(metres.toFloat(), app)

	/** A point where the map is. */
	fun add() = take(state.way.with(LatLon(activity.mapView.latitude, activity.mapView.longitude)))

	/** The last one was wrong. */
	fun takeBack() = take(state.way.back())

	fun clear() = take(Measured())

	private fun take(way: Measured) {
		state.way = way
		EngineOverlays.setMeasured(way.points)
		activity.refreshMap()
	}

	/** That spot comes under the ring. */
	fun lookAt(at: LatLon) {
		val map = activity.mapView
		app.mapViewTrackingUtilities.isMapLinkedToLocation = false
		map.animatedDraggingThread.startMoving(at.latitude, at.longitude, map.zoom, map.zoomFloatPart)
	}

	/** Where in the window the panel begins, for the buttons that stand on it. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		val view = view
		if (!isOpen || view == null || state.panelHeight == 0) {
			return null
		}
		view.getLocationInWindow(spot)
		return spot[1] + view.height - state.panelHeight
	}

	private companion object {
		val LOG = PlatformUtil.getLog(MeasurePage::class.java)
		/** After the bars have gone. */
		const val AWAY_MILLIS = 400L
	}
}
