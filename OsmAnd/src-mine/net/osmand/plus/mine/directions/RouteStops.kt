package net.osmand.plus.mine.directions

import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.routepreparationmenu.data.PointType

/**
 * Which point of the trip a place is for, counted from the first stop on and with the destination behind the last one: in the stead of the one that is there, or as one more
 * if it [isNew].
 */
class StopSlot(val index: Int, val isNew: Boolean)

/** A point of the trip as a row of the list. [id]: stays with it wherever it is taken. [at]: null for where the phone is. */
class TripPoint internal constructor(val id: Int, val name: String, internal val at: LatLon?, internal val description: PointDescription?) {

	val isHere: Boolean get() = at == null
}

class RouteStopsState {
	var isOpen by mutableStateOf(false)
	var rows by mutableStateOf(emptyList<TripPoint>())

	/** The first row that can be taken away from its place. It is the second one on a trip, and where nobody knows the place of the phone that the trip begins at. */
	var first by mutableIntStateOf(0)
}

/**
 * The points of a trip in the card itself, as in Google Maps: a row for each, which a finger takes to another place by its handle and out by a cross, and one more at the end for a further
 * stop. Each change works the way out anew at once. OsmAnd has a page of its own for them, with the alarms and the places of interest on the way.
 */
class RouteStops(private val activity: MapActivity) {

	val state = RouteStopsState()

	/** Another place is wanted for the start, the destination, or for what is in that slot. */
	var onChoose: (PointType, StopSlot?) -> Unit = { _, _ -> }

	/** The list has come, or gone: it takes more of the map than the card, or less again. */
	var onOpen: (Boolean) -> Unit = {}

	/** Where the phone was when it became another point of the trip than the start. OsmAnd looks up a street for it. */
	private var phoneAt: LatLon? = null

	private val app = activity.getApp()
	private val targets get() = app.targetPointsHelper
	private var lastId = 0

	/** OsmAnd tells of each point that is written, and the list is right with the last of them. */
	private var isWriting = false

	private val closeOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = close()
	}

	val canAdd: Boolean get() = state.rows.size < MOST_POINTS

	/** How high the rows of the points are together. More of them than there is room for can be pulled along. */
	val listDp: Int get() = minOf(state.rows.size * PITCH_DP, activity.resources.configuration.screenHeightDp * MOST_PERCENT / 100 - PITCH_DP - RoutePoints.ROW_DP)

	/** With the row for one more, and the button under it. */
	val heightDp: Int get() = listDp + (if (canAdd) PITCH_DP else 0) + RoutePoints.ROW_DP

	fun open() {
		if (state.isOpen || app.routingHelper.isPublicTransportMode) {
			return
		}
		read()
		if (state.rows.isEmpty()) {
			return
		}
		LOG.info("Directions: the points of the trip can be put in order, ${state.rows.size} of them")
		state.isOpen = true
		activity.onBackPressedDispatcher.addCallback(activity, closeOnBack)
		onOpen(true)
	}

	fun close() {
		if (!state.isOpen) {
			return
		}
		state.isOpen = false
		closeOnBack.remove()
		onOpen(false)
	}

	/** Called each time OsmAnd has brought its own rows up to date. By public transport there are no stops. */
	fun update() {
		if (isWriting) {
			return
		}
		if (targets.allPoints.none { isPhone(it.latLon) }) {
			// Another trip
			phoneAt = null
		}
		if (state.isOpen) {
			if (app.routingHelper.isPublicTransportMode || targets.pointToNavigate == null) close() else read()
		}
	}

	/** Whether the list can be seen: Back is for what lies over it. */
	fun follow(isSeen: Boolean) {
		closeOnBack.isEnabled = state.isOpen && isSeen
	}

	fun isPhone(at: LatLon?): Boolean = at != null && at == phoneAt

	/** The phone was at that place when the ends of the trip changed places. Null: it is at none but the start. */
	fun setPhone(at: LatLon?) {
		phoneAt = at
	}

	fun nameOf(point: TargetPoint): String = if (isPhone(point.latLon)) activity.getString(R.string.mine_your_location) else point.getRoutePointDescription(activity, false)

	/** The points as OsmAnd has them. One that was there before keeps its row: it may only have got its name. */
	private fun read() {
		val end = targets.pointToNavigate ?: return
		val before = ArrayList(state.rows)
		fun rowAt(at: LatLon?, name: String, description: PointDescription?): TripPoint {
			val known = before.firstOrNull { it.at == at }?.also { before.remove(it) }
			return TripPoint(known?.id ?: ++lastId, name, at, description)
		}
		fun rowOf(point: TargetPoint) = rowAt(point.latLon.takeUnless { isPhone(it) }, nameOf(point), point.originalPointDescription)
		val start = targets.pointToStart
		state.rows = listOf(if (start == null) rowAt(null, activity.getString(R.string.mine_your_location), null) else rowOf(start)) + (targets.intermediatePoints + end).map { rowOf(it) }
		state.first = if (isOnTrip || start == null && here == null) 1 else 0
	}

	private val isOnTrip: Boolean get() = app.routingHelper.run { isFollowingMode || isPauseNavigation }
	private val here: LatLon? get() = app.locationProvider.lastStaleKnownLocation?.let { LatLon(it.latitude, it.longitude) }

	fun move(from: Int, to: Int) {
		val rows = ArrayList(state.rows)
		if (from != to && from in rows.indices && to in rows.indices && minOf(from, to) >= state.first) {
			LOG.info("Directions: point ${from + 1} of the trip becomes number ${to + 1}")
			rows.add(to, rows.removeAt(from))
			write(rows)
		}
	}

	fun remove(index: Int) {
		if (state.rows.size > LEAST_POINTS && index in state.first..state.rows.lastIndex) {
			LOG.info("Directions: point ${index + 1} of the trip is taken out")
			write(state.rows.filterIndexed { at, _ -> at != index })
		}
	}

	/** The trip goes by them in this order from now on. The phone's place is a fixed one anywhere but at the start. */
	private fun write(rows: List<TripPoint>) {
		val start = rows.first()
		val isPhoneBehind = rows.any { it.isHere && it !== start }
		val phone = if (isPhoneBehind) (phoneAt ?: here ?: return) else null
		val others = rows.drop(1).mapNotNull { row ->
			(row.at ?: phone)?.let { TargetPoint(it, row.description ?: PointDescription(PointDescription.POINT_TYPE_LOCATION, PointDescription.getSearchAddressStr(app))) }
		}
		phoneAt = phone
		state.rows = rows
		isWriting = true
		if (start.isHere) {
			if (targets.pointToStart != null) targets.clearStartPoint(false)
		} else if (start.at != targets.pointToStart?.latLon) {
			targets.setStartPoint(start.at, false, start.description)
		}
		targets.reorderAllTargetPoints(others, true)
		isWriting = false
		activity.mapRouteInfoMenu.updateMenu()
	}

	/** Somebody wants another place there. */
	fun change(index: Int) = when (index) {
		0 -> onChoose(PointType.START, null)
		state.rows.lastIndex -> onChoose(PointType.TARGET, null)
		else -> onChoose(PointType.INTERMEDIATE, StopSlot(index - 1, isNew = false))
	}

	fun add() = onChoose(PointType.INTERMEDIATE, StopSlot(state.rows.lastIndex, isNew = true))

	/** The place that was chosen for that, or none. A new one is where the trip ends from now on. */
	fun put(slot: StopSlot, at: LatLon?, description: PointDescription?) {
		if (at != null) {
			LOG.info("Directions: a place is chosen as point ${slot.index + 2} of the trip" + if (slot.isNew) ", behind the others" else "")
			if (slot.isNew) {
				targets.navigateToPoint(at, true, targets.intermediatePoints.size + 1, description)
			} else {
				targets.removeWayPoint(false, slot.index)
				targets.navigateToPoint(at, true, slot.index, description)
			}
			activity.mapRouteInfoMenu.updateMenu()
		}
		// It went with the sheet if that had to make way for the map
		open()
	}

	internal companion object {
		private val LOG = PlatformUtil.getLog(RouteStops::class.java)
		const val LEAST_POINTS = 2
		/** As many as Google Maps takes, with both ends. */
		const val MOST_POINTS = 10
		/** A row, and the line under it. */
		const val PITCH_DP = RoutePoints.ROW_DP + 1
		/** So much of the screen the list has at most: the ways on the map are to be seen between it and the sheet. */
		const val MOST_PERCENT = 50
	}
}
