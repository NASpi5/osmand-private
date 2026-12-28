package net.osmand.plus.mine.map

import android.os.Handler
import android.os.Looper
import androidx.activity.OnBackPressedCallback
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mine.place.SheetRise
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenuFragment
import net.osmand.plus.settings.backend.OsmandSettings

/**
 * Keeps the map clear of what was only looked at, as Google Maps does.
 *
 * OsmAnd leaves such things on it. Back closes the directions sheet, but the route stays, with the pin at its end, and
 * that pin is there again at each start of the app until the directions are opened once more and cancelled. The pin of
 * a place stays where a menu or a tool has taken the place's sheet away.
 *
 * Here a route goes with its sheet, and the sheet of the place it led to is there again. A pin goes with its sheet.
 */
class TidyMap(private val activity: MapActivity, private val sheetRise: SheetRise) {

	/** A place whose sheet was open, and how near the map was to it. [isRaised]: the sheet had come half up by itself. */
	private class Place(val location: LatLon, val description: PointDescription?, val found: Any?, val zoom: Int, val isRaised: Boolean)

	private val app = activity.getApp()
	private val routing = app.routingHelper
	private val handler = Handler(Looper.getMainLooper())

	/** The place that the directions were opened from. */
	private var origin: Place? = null

	/** A place that OsmAnd was told to show waits until the directions are gone. */
	private var isPlaceWaiting = false

	private var bare = false
	private var waiting = false

	private val tidy = Runnable {
		waiting = false
		if (bare) {
			clear()
		}
	}

	private val leaveOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = leaveDirections()
	}

	/** Directions are open, and no trip is under way. */
	private val isPlanning: Boolean
		get() = routing.isRoutePlanningMode && !routing.isFollowingMode && !routing.isPauseNavigation

	/** A trip is under way, or a crash has ended one that goes on at the next start once the app is up. */
	private val isOnTrip: Boolean
		get() = routing.isFollowingMode || routing.isPauseNavigation || app.settings.FOLLOW_THE_ROUTE.get()

	/** Of a route: where it goes, starts or stops on the way. */
	private val hasPoints: Boolean
		get() = app.targetPointsHelper.let { it.pointToNavigate != null || it.pointToStart != null || it.intermediatePoints.isNotEmpty() }

	fun attach() {
		activity.onBackPressedDispatcher.addCallback(activity, leaveOnBack)
	}

	fun detach() {
		leaveOnBack.remove()
		handler.removeCallbacksAndMessages(null)
	}

	/** Directions to the place whose sheet is open, by what [open] does. */
	fun openDirections(menu: MapContextMenu, open: () -> Unit) {
		val place = menu.latLon?.let {
			Place(it, menu.pointDescription, menu.`object`, app.osmandMap.mapView.zoom, sheetRise.isRaised)
		}
		// These are directions to this place alone. OsmAnd asks whether the stops of the ones before are to stay
		if (!isOnTrip && hasPoints) {
			app.targetPointsHelper.removeAllWayPoints(false, true)
		}
		open()
		// On a trip the place has become a stop, or OsmAnd asks what it is to be
		origin = place.takeIf { isPlanning }
		showDirections()
	}

	/**
	 * Directions were asked for: their sheet comes now, and takes the place of the one that is open ([SheetSwap]). OsmAnd shows
	 * it with one of the next frames of its map: the other one had gone by then, and the bare map was there in between.
	 */
	fun showDirections() {
		if (isPlanning && activity.mapRouteInfoMenu.needShowMenu()) {
			activity.mapRouteInfoMenu.setVisible(true)
			settle()
		}
	}

	/** What OsmAnd has put off, sheets that go and come, is done at once: nothing is to see the map without them. */
	private fun settle() {
		activity.supportFragmentManager.executePendingTransactions()
	}

	/**
	 * OsmAnd is about to show a place, that of a link for one. Directions that are open make room for it, as in Google Maps:
	 * OsmAnd leaves their sheet up and only moves the map under it. True if there are any: the place comes once they are gone.
	 */
	fun makeRoom(): Boolean {
		val settings = app.settings
		if (!isPlanning || !settings.settingsAPI.contains(settings.globalPreferences, OsmandSettings.MAP_LAT_TO_SHOW)) {
			return false
		}
		LOG.info("Tidy map: the directions make room for a place")
		origin = null
		isPlaceWaiting = true
		leaveDirections()
		return true
	}

	/** Out of the directions: by Back, and by the cross on their sheet. The place that they led to has its sheet back. */
	fun leaveDirections() {
		leaveOnBack.isEnabled = false
		activity.mapActions.stopNavigationWithoutConfirm()
		activity.mapRouteInfoMenu.resetRouteCalculation()
		LOG.info("Tidy map: the directions are left, and the route with them")
		val place = origin ?: return
		origin = null
		show(place)
		settle()
	}

	/** Called before each frame of the window. */
	fun onFrame() {
		leaveOnBack.isEnabled = isPlanning && isDirectionsSheetOnTop()
		// Not while the sheet of the directions is still going: OsmAnd closes a place's sheet that opens under it
		val isLeft = !routing.isRoutePlanningMode && !activity.mapRouteInfoMenu.isVisible
		if (isPlaceWaiting && isLeft) {
			isPlaceWaiting = false
			handler.post { activity.readLocationToShow() }
		}
		val place = origin ?: return
		if (routing.isFollowingMode) {
			origin = null
		} else if (isLeft) {
			// Left some other way than by leaveDirections
			origin = null
			handler.post { show(place) }
		}
	}

	/**
	 * Called with each refresh of the map's controls. [bare]: the search bar and the chips are on the map, and no sheet,
	 * no page, no directions and no trip.
	 */
	fun follow(bare: Boolean) {
		this.bare = bare
		val wait = bare && origin == null && (isPinLeft() || isRouteLeft() || isDestinationLeft())
		if (wait != waiting) {
			waiting = wait
			handler.removeCallbacks(tidy)
			if (wait) {
				// A sheet comes a moment after it was asked for
				handler.postDelayed(tidy, WAIT_MILLIS)
			}
		}
	}

	private fun isDirectionsSheetOnTop(): Boolean {
		val fragments = activity.supportFragmentManager
		val top = fragments.backStackEntryCount - 1
		return top >= 0 && fragments.getBackStackEntryAt(top).name == MapRouteInfoMenuFragment.TAG
	}

	private fun isPinLeft(): Boolean = activity.contextMenu.let { it.isActive && !it.isVisible }

	private fun isRouteLeft(): Boolean = isPlanning && !activity.mapRouteInfoMenu.isSelectFromMap

	private fun isDestinationLeft(): Boolean = !routing.isRoutePlanningMode && !isOnTrip && !app.isApplicationInitializing && hasPoints

	private fun clear() {
		if (isPinLeft()) {
			LOG.info("Tidy map: the pin of a place goes, its sheet is gone")
			activity.contextMenu.close()
		}
		if (isRouteLeft()) {
			// A place beside the route was opened, or a screen of OsmAnd's, and is closed again
			LOG.info("Tidy map: back to the directions")
			activity.mapRouteInfoMenu.show()
		} else if (isDestinationLeft()) {
			LOG.info("Tidy map: a destination without a route goes")
			app.targetPointsHelper.removeAllWayPoints(false, true)
			activity.refreshMap()
		}
	}

	private fun show(place: Place) {
		val menu = activity.contextMenu
		if (activity.isFinishing || activity.isDestroyed || menu.isVisible) {
			return
		}
		LOG.info("Tidy map: back to the place that the directions led to")
		menu.setMapCenter(place.location)
		menu.setCenterMarker(true)
		menu.setMapZoom(place.zoom)
		if (place.isRaised) {
			sheetRise.open { menu.show(place.location, place.description, place.found) }
		} else {
			menu.show(place.location, place.description, place.found)
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(TidyMap::class.java)
		const val WAIT_MILLIS = 700L
	}
}
