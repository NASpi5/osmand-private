package net.osmand.plus.mine.transit

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.directions.fitBetween
import net.osmand.plus.mine.directions.withRoom
import net.osmand.plus.mine.map.MapFingers
import net.osmand.plus.mine.map.RisingSheet
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils

/**
 * The journey that somebody is on, over the map: what there is to do now, and when one is there. Pulled up it has the page of the whole journey, with a mark
 * where one is. [JourneyTrip] knows all that, with the app on the screen or not. It makes way for whatever is opened over the map, and is there again after that.
 *
 * With each step the map goes to where that is, unless somebody is looking at it or has it go along with the phone.
 *
 * [covered]: how much of the top of the map the search bar takes, in pixels. [onRun]: told what is to be there when a ride is tapped.
 */
class FollowSheet(private val activity: MapActivity, internal val trip: JourneyTrip, private val sources: TransitSources, private val layer: TransitLayer,
	private val lastFix: LastFix, private val covered: () -> Int, private val onRun: (RunPage) -> Unit) {

	val sheet = RisingSheet { view.visibility = View.GONE }
	var night by mutableStateOf(false)
		private set

	/** Where one is by now. On its way out of the screen the sheet still has what was there last. */
	val step: JourneyTrip.Step? get() = (trip.step ?: last).also { last = it }
	private var last: JourneyTrip.Step? = null

	/** The map has yet to go to where there is something to do. */
	private var isToLook = true
	private var movedAt = 0L
	private val fingers = MapFingers(activity) { movedAt = SystemClock.uptimeMillis() }

	private val view: ComposeView = ComposeView(activity).apply {
		visibility = View.GONE
		setContent { FollowSheetUi(this@FollowSheet) }
	}

	/** It covers more of the map than its foot. */
	val isRaised: Boolean get() = sheet.isShown && sheet.height != SheetHeight.LOW

	val isFull: Boolean get() = sheet.isShown && sheet.height == SheetHeight.FULL

	init {
		sheet.moveTo(SheetHeight.LOW)
	}

	fun attach(parent: ViewGroup, index: Int) {
		parent.addView(view, index, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
		activity.mapView.addTouchListener(fingers)
		trip.onStep = {
			isToLook = true
			activity.refreshMap()
		}
	}

	fun detach() {
		activity.mapView.removeTouchListener(fingers)
		trip.onStep = {}
	}

	/** Where in the window its upper edge is, for the buttons that stand on it. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		if (view.visibility != View.VISIBLE || view.height == 0) {
			return null
		}
		view.getLocationInWindow(spot)
		return spot[1] + minOf(sheet.edge, view.height.toFloat()).toInt()
	}

	/** Called as the map's controls come and go. [hasRoom]: nothing else is over the map. [isAlone]: nor is there another way to go on it. */
	fun follow(hasRoom: Boolean, isAlone: Boolean, night: Boolean) {
		this.night = night
		val step = trip.step
		layer.follow(step?.journey?.takeIf { isAlone }, step?.progress?.index ?: 0, trip.end, night)
		if (step == null || !hasRoom) {
			sheet.hide()
			return
		}
		if (!sheet.isShown) {
			view.visibility = View.VISIBLE
			sheet.show()
		}
		if (isToLook) {
			look(step)
		}
	}

	/** A tap on the map takes all that is over it away, and the next one brings it back: so it does with this. */
	fun fade(alpha: Float, isAway: Boolean) {
		if (view.visibility == View.GONE) {
			return
		}
		val visibility = if (isAway) View.INVISIBLE else View.VISIBLE
		if (view.visibility != visibility) {
			view.visibility = visibility
		}
		if (view.alpha != alpha) {
			view.alpha = alpha
		}
	}

	/** Something else is to be seen on the map: it goes down to what there is to do now. */
	fun makeRoom() {
		if (sheet.isShown) {
			sheet.moveTo(SheetHeight.LOW)
		}
	}

	private fun look(step: JourneyTrip.Step) {
		if (activity.app.mapViewTrackingUtilities.isMapLinkedToLocation) {
			// It goes along with the phone, and so to where there is something to do
			isToLook = false
			return
		}
		if (isFull || SystemClock.uptimeMillis() - movedAt < HELD_MS) {
			return
		}
		if (sheet.stopOf(sheet.height) == 0f) {
			// Nobody knows yet how much of the map it takes
			activity.refreshMap()
			return
		}
		isToLook = false
		val leg = step.journey.legs[step.progress.index]
		when (step.progress.doing) {
			Doing.LEAVE, Doing.WALK -> fit(pathOf(leg), PART_METRES, isHereToo = true)
			Doing.WAIT -> fit(listOfNotNull(leg.from.place ?: leg.path.firstOrNull()), STOP_METRES, isHereToo = true)
			Doing.RIDE -> fit(pathOf(leg), PART_METRES)
			Doing.GET_OFF -> fit(listOfNotNull(leg.to.place ?: leg.path.lastOrNull()), STOP_METRES)
			Doing.THERE -> fit(listOfNotNull(trip.end), STOP_METRES)
		}
	}

	/** That part of the journey, with the sheet out of the way. */
	internal fun look(leg: Leg) = show(pathOf(leg), PART_METRES)

	internal fun lookAtEnd(isStart: Boolean) =
		show(listOfNotNull(if (isStart) step?.journey?.legs?.first()?.let { it.from.place ?: it.path.firstOrNull() } else trip.end), STOP_METRES)

	private fun show(spots: List<LatLon>, metres: Double) {
		sheet.moveTo(SheetHeight.LOW)
		isToLook = false
		fit(spots, metres)
	}

	private fun pathOf(leg: Leg): List<LatLon> = leg.path.ifEmpty { listOfNotNull(leg.from.place, leg.to.place) }

	/** All of these [spots] between the search bar and the sheet, with at least so many [metres] around their middle. [isHereToo]: and where the phone is, unless that is far away. */
	private fun fit(spots: List<LatLon>, metres: Double, isHereToo: Boolean = false) {
		val first = spots.firstOrNull() ?: return
		val part = QuadRect(0.0, 0.0, 0.0, 0.0)
		spots.forEach { MapUtils.insetLatLonRect(part, it.latitude, it.longitude) }
		if (isHereToo) {
			lastFix.get()?.takeIf { MapUtils.getDistance(it, first) < NEAR_METRES }?.let { MapUtils.insetLatLonRect(part, it.latitude, it.longitude) }
		}
		val below = sheet.stopOf(sheet.height).toInt()
		val above = covered().takeIf { it < below - AndroidUtils.dpToPx(activity, LEAST_ROOM_DP) } ?: 0
		activity.fitBetween(part.withRoom(metres), above, below)
	}

	/** Whether anybody tells where the bus or the train of that ride goes. */
	internal fun knows(ride: Leg, departure: Departure): Boolean = trip.source?.let { sources.of(ride, it) }?.let { it.source.knowsRun(it.line, departure) } == true

	/** Where it goes, over the map in place of this. */
	internal fun openRun(ride: Leg, departure: Departure, others: List<Departure>) {
		val of = sources.of(ride, trip.source ?: return)
		onRun(RunPage(of.source, of.line, departure, others, ride))
	}

	internal fun distance(metres: Int): String = OsmAndFormatter.getFormattedDistance(metres.toFloat(), activity.app)

	private companion object {
		/** So long after somebody has moved the map it stays where it is. */
		const val HELD_MS = 60_000L
		const val PART_METRES = 120.0
		const val STOP_METRES = 200.0
		/** From further away nobody walks there. */
		const val NEAR_METRES = 3000.0
		const val LEAST_ROOM_DP = 80f
	}
}

/** The journey at that [step] of somebody who is on it, for its page on the [sheet]. */
internal class JourneyUnderWay(private val step: JourneyTrip.Step, private val sheet: FollowSheet) : JourneyAbout {

	private val trip get() = sheet.trip

	override val journey: Journey get() = step.journey
	override val from: String get() = trip.from
	override val to: String get() = trip.to
	override val isFromHere: Boolean get() = true
	override val now: Long get() = trip.now
	override val askedAt: Long get() = trip.askedAt
	override val progress: Progress get() = step.progress

	override val next: Leg? = when (progress.doing) {
		Doing.THERE -> null
		Doing.RIDE, Doing.GET_OFF -> rideFrom(progress.index + 1)
		else -> rideFrom(progress.index)
	}

	private fun rideFrom(index: Int): Leg? = journey.legs.drop(index).firstOrNull { !it.isWalk }

	override fun due(ride: Leg): Departure = ride.departure

	override fun after(ride: Leg): List<Departure> = trip.after(journey.legs.indexOfFirst { it === ride })

	override fun look(leg: Leg) = sheet.look(leg)

	override fun lookAtEnd(isStart: Boolean) = sheet.lookAtEnd(isStart)

	override fun knows(ride: Leg, departure: Departure): Boolean = sheet.knows(ride, departure)

	override fun openRun(ride: Leg, departure: Departure) = sheet.openRun(ride, departure, if (ride === next) listOf(departure) + after(ride) else emptyList())

	override fun distance(metres: Int): String = sheet.distance(metres)
}
