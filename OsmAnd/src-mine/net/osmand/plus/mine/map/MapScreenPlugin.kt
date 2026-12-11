package net.osmand.plus.mine.map

import android.content.Context
import android.view.View
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.OsmandPlugin
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.controls.maphudbuttons.MapButton

/** Puts our search bar, chips and round buttons on the map in place of OsmAnd's buttons. */
class MapScreenPlugin(app: OsmandApplication) : OsmandPlugin(app) {

	private var screen: MapScreen? = null

	init {
		// Glide over longer jumps instead of cutting, and refresh overlays at 120 Hz during animations
		AnimateDraggingMapThread.ZOOM_DIFF_SKIP_ANIMATION = 4
		AnimateDraggingMapThread.DEFAULT_SLEEP_TO_REDRAW = 8
	}

	override fun getId(): String = "mine.map_screen"

	override fun getName(): String = app.getString(R.string.mine_map_screen)

	override fun getDescription(linksEnabled: Boolean): CharSequence =
		app.getString(R.string.mine_map_screen_desc)

	override fun isEnableByDefault(): Boolean = true

	override fun mapActivityCreate(activity: MapActivity) = attach(activity)

	override fun updateLayers(context: Context, mapActivity: MapActivity?) {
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

	/** True if the map screen has its own version of this OsmAnd button right now. */
	fun replaces(button: MapButton): Boolean = screen?.replaces(button) == true

	private fun attach(activity: MapActivity) {
		if (screen?.activity !== activity) {
			screen?.detach()
			screen = MapScreen(activity, this).also { it.attach() }
		}
	}
}
