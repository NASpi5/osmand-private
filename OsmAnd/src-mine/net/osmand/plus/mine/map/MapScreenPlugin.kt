package net.osmand.plus.mine.map

import android.content.Context
import android.view.View
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.search.SearchPinsLayer
import net.osmand.plus.plugins.OsmandPlugin
import net.osmand.plus.render.RendererRegistry
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.controls.maphudbuttons.MapButton

/** Puts our search bar, chips and round buttons on the map in place of OsmAnd's buttons. */
class MapScreenPlugin(app: OsmandApplication) : OsmandPlugin(app) {

	private var screen: MapScreen? = null

	/** Pins of the last search. */
	val searchPins = SearchPinsLayer(app)

	init {
		// Glide over longer jumps instead of cutting, and refresh overlays at 120 Hz during animations
		AnimateDraggingMapThread.ZOOM_DIFF_SKIP_ANIMATION = 4
		AnimateDraggingMapThread.DEFAULT_SLEEP_TO_REDRAW = 8
		// Longer glide after a flick. OsmAnd cuts a flick at 4000 px/s and stops it in half a second
		AnimateDraggingMapThread.TARGET_MOVE_VELOCITY_LIMIT = 10000f
		AnimateDraggingMapThread.TARGET_MOVE_DECELERATION = 4000f
		// Only the default: a style picked for a profile stays
		app.settings.RENDERER.setDefaultValue(RendererRegistry.MINE_RENDER)
	}

	override fun getId(): String = "mine.map_screen"

	override fun getName(): String = app.getString(R.string.mine_map_screen)

	override fun getDescription(linksEnabled: Boolean): CharSequence =
		app.getString(R.string.mine_map_screen_desc)

	override fun isEnableByDefault(): Boolean = true

	override fun registerLayers(context: Context, mapActivity: MapActivity?) =
		updateLayers(context, mapActivity)

	override fun mapActivityCreate(activity: MapActivity) {
		requestFastestRefreshRate(activity)
		attach(activity)
	}

	override fun updateLayers(context: Context, mapActivity: MapActivity?) {
		val mapView = app.osmandMap.mapView
		if (isActive && !mapView.isLayerExists(searchPins)) {
			mapView.addLayer(searchPins, SEARCH_PINS_Z_ORDER)
		} else if (!isActive && mapView.isLayerExists(searchPins)) {
			mapView.removeLayer(searchPins)
		}
		// Covers the plugin being turned on while the map is already open
		if (isActive && mapActivity?.findViewById<View>(R.id.map_hud_container) != null) {
			attach(mapActivity)
		}
	}

	override fun mapActivityDestroy(activity: MapActivity) {
		if (screen?.activity === activity) {
			screen?.detach()
			screen = null
		}
	}

	/** True while our own panels show the route: OsmAnd's widgets stay away then. */
	val isNavigating: Boolean get() = screen?.isNavigating == true

	/** True if the map screen has its own version of this OsmAnd button right now. */
	fun replaces(button: MapButton): Boolean = screen?.replaces(button) == true

	/** Android may run a map at 60 Hz on a 120 Hz screen unless the window asks for more. */
	private fun requestFastestRefreshRate(activity: MapActivity) {
		if (app.settings.BATTERY_SAVING_MODE.get()) {
			return
		}
		@Suppress("DEPRECATION")
		val display = activity.windowManager.defaultDisplay
		val current = display.mode
		val fastest = display.supportedModes
			.filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
			.maxByOrNull { it.refreshRate } ?: return
		activity.window.attributes = activity.window.attributes.apply {
			preferredDisplayModeId = fastest.modeId
		}
	}

	private fun attach(activity: MapActivity) {
		if (screen?.activity !== activity) {
			screen?.detach()
			screen = MapScreen(activity, this).also { it.attach() }
		}
	}

	private companion object {
		// Above favourites and stops, below the context menu's own pin
		const val SEARCH_PINS_Z_ORDER = 7.2f
	}
}
