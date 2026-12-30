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
import net.osmand.data.SpecialPointType
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.parking.ParkingPositionPlugin
import net.osmand.plus.settings.backend.ApplicationMode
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
	private var end: LatLon? = null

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
			trip?.let { OsmAndFormatter.getFormattedDistance(it.metres.toFloat(), app) }.orEmpty(),
			trip?.takeIf { it.seconds > 0 && !mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) }?.let { OsmAndFormatter.getFormattedSpeed(it.metres.toFloat() / it.seconds, app) }.orEmpty(),
			mode.isDerivedRoutingFrom(ApplicationMode.CAR), isOwn)
		this.night = night
		view.visibility = View.VISIBLE
		isShown = true
		activity.refreshMap()
		LOG.info("Trip: the page at its end is there")
		return true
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

	/** The trip is over, as OsmAnd ends it with its page. */
	fun close() {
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
		close()
		onCarParks(at)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(Arrival::class.java)
		/** A trip to home or to work ends this near to it. */
		const val SAME_METRES = 100.0
	}
}
