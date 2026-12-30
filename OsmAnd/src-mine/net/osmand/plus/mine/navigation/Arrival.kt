package net.osmand.plus.mine.navigation

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Gravity
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.data.SpecialPointType
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.mine.directions.fitNorthUp
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.directions.withRoom
import net.osmand.plus.mine.distanceText
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.parking.ParkingPositionPlugin
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils

/**
 * The end of a trip, in place of OsmAnd's page: where one is, how long it took and how far it was. Whoever came by car can have the place kept where it stands, or
 * look for a car park. The trip is over once this is closed.
 *
 * [onCarParks]: they are to be looked for around a place.
 */
class Arrival(private val activity: MapActivity, private val log: TripLog, private val onCarParks: (LatLon) -> Unit) {

	/** What there is to say. [time], [distance] and [speed] of the trip are empty where that is not known. */
	class Told(val name: String, val time: String, val distance: String, val speed: String, val isByCar: Boolean, val isOwn: Boolean)

	private val app = activity.getApp()
	private val routing get() = app.routingHelper
	private val tracking get() = app.mapViewTrackingUtilities
	private var end: LatLon? = null
	/** The map has yet to show it. */
	private var isToLookAt = false

	/** What the page says; on its way out it says what it said. */
	var told by mutableStateOf<Told?>(null)
		private set
	var isShown by mutableStateOf(false)
		private set
	var night by mutableStateOf(false)
		private set

	/** Where the car stands is kept. */
	val isParked: Boolean get() = log.isParked

	/** It is there, or on its way out. */
	val hasScreen: Boolean get() = view.visibility == View.VISIBLE

	private val view = ComposeView(activity).apply {
		visibility = View.GONE
		setContent { ArrivalPage(this@Arrival) }
		addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
			if (isToLookAt && isShown && bottom > top) {
				isToLookAt = false
				post { lookAtEnd(top) }
			}
		}
	}

	fun attach(parent: ViewGroup, index: Int) =
		parent.addView(view, index, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))

	/** The trip has come to its end. False if it goes on, and somebody asks to end it in OsmAnd's way. */
	fun show(night: Boolean): Boolean {
		if (!routing.isRouteWasFinished) {
			return false
		}
		val target = app.targetPointsHelper.pointToNavigate
		val at = target?.latLon ?: app.locationProvider.lastStaleKnownLocation?.let { LatLon(it.latitude, it.longitude) }
		val trip = log.trip
		val mode = routing.appMode
		val isOwn = at != null && listOf(SpecialPointType.HOME, SpecialPointType.WORK).any { type ->
			app.favoritesHelper.getSpecialPoint(type)?.let { MapUtils.getDistance(at, it.latitude, it.longitude) < SAME_METRES } == true
		}
		end = at
		told = Told(target?.onlyName.orEmpty(), trip?.let { tripTime(activity, it.seconds) }.orEmpty(),
			trip?.let { distanceText(app, it.metres) }.orEmpty(),
			trip?.takeIf { it.seconds > 0 && !mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) }?.let { OsmAndFormatter.getFormattedSpeed(it.metres.toFloat() / it.seconds, app) }.orEmpty(),
			mode.isDerivedRoutingFrom(ApplicationMode.CAR), isOwn)
		this.night = night
		isToLookAt = at != null
		view.visibility = View.VISIBLE
		isShown = true
		activity.refreshMap()
		LOG.info("Trip: the page at its end is there")
		return true
	}

	/** The map above the page, whose edge is at [top], shows where the trip went to and where the phone is: level, with north up, and it stays there. */
	private fun lookAtEnd(top: Int) {
		val at = end ?: return
		if (!isShown) {
			return
		}
		val part = QuadRect(at.longitude, at.latitude, at.longitude, at.latitude)
		app.locationProvider.lastStaleKnownLocation?.takeIf { MapUtils.getDistance(at, it.latitude, it.longitude) < NEAR_METRES }?.let {
			MapUtils.insetLatLonRect(part, it.latitude, it.longitude)
		}
		tracking.isMapLinkedToLocation = false
		activity.fitNorthUp(part.withRoom(LEAST_METRES), AndroidUtils.getStatusBarHeight(activity), top)
	}

	/** Called as the map's controls come and go: another trip, or directions, have the screen. */
	fun follow(night: Boolean) {
		this.night = night
		if (isShown && !routing.isRouteWasFinished) {
			isShown = false
		}
	}

	/** It has left the screen. */
	fun gone() {
		if (!isShown) {
			view.visibility = View.GONE
			// What it had put away is there again
			activity.refreshMap()
		}
	}

	/** The trip is over, and the map is with the phone again. */
	fun close() {
		endTrip()
		if (!tracking.isMapLinkedToLocation && app.locationProvider.lastStaleKnownLocation != null) {
			tracking.backToLocationAt(activity.mapView.zoom, activity.mapView.zoomFloatPart)
		}
	}

	/** As OsmAnd ends it with its page. */
	private fun endTrip() {
		isShown = false
		app.targetPointsHelper.removeWayPoint(true, -1)
		val menu = activity.contextMenu
		val open = menu.`object` as? TargetPoint
		if (menu.isActive && open != null && !open.start && !open.intermediate) {
			menu.close()
		}
		app.settings.setApplicationMode(app.settings.DEFAULT_APPLICATION_MODE.get())
		activity.mapActions.stopNavigationWithoutConfirm()
		activity.refreshMap()
	}

	/** The car stands where the phone is, or where the trip went if nobody knows that. */
	fun park() {
		val here = app.locationProvider.lastStaleKnownLocation?.let { LatLon(it.latitude, it.longitude) } ?: end ?: return
		val parking = PluginsHelper.getPlugin(ParkingPositionPlugin::class.java) ?: return
		parking.setParkingPosition(here.latitude, here.longitude)
		parking.setParkingType(false)
		parking.setParkingPickupDate(System.currentTimeMillis())
		app.favoritesHelper.setParkingPoint(here, null, parking.parkingTime, false)
		log.isParked = true
		activity.refreshMap()
		LOG.info("Trip: the place of the car is kept")
	}

	fun findCarPark() {
		val at = end ?: return
		endTrip()
		onCarParks(at)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(Arrival::class.java)
		/** A trip to home or to work ends this near to it. */
		const val SAME_METRES = 100.0
		/** Further away than this the phone is not at the end of the trip, whatever it says. */
		const val NEAR_METRES = 500.0
		/** To each side of what the map shows at the end. */
		const val LEAST_METRES = 90.0
	}
}
