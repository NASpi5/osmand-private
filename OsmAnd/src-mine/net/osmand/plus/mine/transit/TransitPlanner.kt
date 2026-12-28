package net.osmand.plus.mine.transit

import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.directions.ModeTabs
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard
import net.osmand.plus.utils.UiUtilities
import net.osmand.util.MapUtils
import java.util.Calendar
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** What the transit card shows. */
class TransitState {
	var loading by mutableStateOf(false)
	var journeys by mutableStateOf(emptyList<Journey>())
	var error by mutableStateOf<String?>(null)
	var selected by mutableIntStateOf(0)
	/** The legs of the selected journey are listed. */
	var expanded by mutableStateOf(false)
	var time by mutableStateOf(TripTime.NOW)
	var night by mutableStateOf(false)
}

/** London trips planned by TfL, shown in OsmAnd's directions sheet in place of its own public transport routes. */
class TransitPlanner(private val activity: MapActivity, private val layer: TransitLayer) : ModeTabs.TransitTime {

	val state = TransitState()

	private val app = activity.getApp()
	private val tfl = Tfl.forApp(app)
	private val executor: ExecutorService = Executors.newSingleThreadExecutor()
	private var request = 0
	private var from: LatLon? = null
	private var to: LatLon? = null
	private var failedAt = 0L
	private var shownCard: TransitCard? = null
	// The sheet shows our card, so the chosen journey belongs on the map
	private var carded = false

	/** A card for the sheet, or null when the trip is not around London: OsmAnd's own routes show then. */
	fun card(night: Boolean): BaseCard? {
		val ends = ends()
		if (ends == null || !Tfl.covers(ends.first) || !Tfl.covers(ends.second)) {
			carded = false
			hide()
			return null
		}
		carded = true
		state.night = night
		val start = from
		val end = to
		// The sheet refreshes often: after a failure, ask TfL again only now and then
		val retry = state.error != null && System.currentTimeMillis() - failedAt > RETRY_MS
		if (start == null || end == null || retry
			|| MapUtils.getDistance(start, ends.first) > MOVED_M || MapUtils.getDistance(end, ends.second) > MOVED_M) {
			if (end == null || MapUtils.getDistance(end, ends.second) > MOVED_M) {
				// Another trip
				state.time = TripTime.NOW
			}
			from = ends.first
			to = ends.second
			load()
		} else {
			showSelected()
		}
		return TransitCard(activity, this).also { shownCard = it }
	}

	/** Where the journey on the map is, so the sheet can fit the map to it. */
	fun rect(): QuadRect? {
		val journey = state.journeys.getOrNull(state.selected) ?: return null
		val rect = QuadRect(0.0, 0.0, 0.0, 0.0)
		for (leg in journey.legs) {
			for (point in leg.path) {
				MapUtils.insetLatLonRect(rect, point.latitude, point.longitude)
			}
		}
		from?.let { MapUtils.insetLatLonRect(rect, it.latitude, it.longitude) }
		to?.let { MapUtils.insetLatLonRect(rect, it.latitude, it.longitude) }
		return if (rect.left == 0.0 && rect.right == 0.0) null else rect
	}

	/** What the quickest journey of the trip that is planned takes, once TfL was asked for one; null before. */
	override val minutes: Int?
		get() {
			val ends = ends() ?: return null
			val start = from ?: return null
			val end = to ?: return null
			if (state.loading || MapUtils.getDistance(start, ends.first) > MOVED_M
				|| MapUtils.getDistance(end, ends.second) > MOVED_M) {
				return null
			}
			return state.journeys.minOfOrNull { it.minutes }
		}

	override val isComing: Boolean get() = state.loading

	fun load() {
		val start = from ?: return
		val end = to ?: return
		val time = state.time
		val id = ++request
		state.loading = true
		state.error = null
		// Not the journey of the trip before
		hide()
		executor.execute {
			val result = runCatching { tfl.journeys(start, end, time) }
			app.runInUIThread {
				if (id == request) {
					loaded(result)
				}
			}
		}
	}

	fun travel(time: TripTime) {
		state.time = time
		// The journeys of another time say nothing about this one
		state.journeys = emptyList()
		load()
		shownCard?.setLayoutNeeded()
	}

	/** Asks for the time to leave or to arrive at: today, or tomorrow if that has passed. */
	fun askTime(arriving: Boolean) {
		val shown = Calendar.getInstance()
		state.time.at?.let { shown.time = it }
		TimePickerDialog(UiUtilities.getThemedContext(activity, state.night), { _, hour, minute ->
			val at = Calendar.getInstance()
			at.set(Calendar.HOUR_OF_DAY, hour)
			at.set(Calendar.MINUTE, minute)
			at.set(Calendar.SECOND, 0)
			if (at.timeInMillis < System.currentTimeMillis() - PAST_MS) {
				at.add(Calendar.DAY_OF_YEAR, 1)
			}
			travel(TripTime(at.time, arriving))
		}, shown.get(Calendar.HOUR_OF_DAY), shown.get(Calendar.MINUTE), DateFormat.is24HourFormat(activity)).show()
	}

	fun select(index: Int) {
		if (state.selected == index) {
			state.expanded = !state.expanded
		} else {
			state.selected = index
			state.expanded = true
		}
		showSelected()
		fitMap()
		// The sheet measures its cards once; the legs make this one taller
		shownCard?.setLayoutNeeded()
	}

	/** Lowers the sheet so the chosen journey shows on the map. False when there is none. */
	fun showOnMap(): Boolean {
		if (state.journeys.getOrNull(state.selected) == null) {
			return false
		}
		activity.mapRouteInfoMenu.openMenuHeaderOnly()
		// After the sheet has gone down, so the journey fits the map left above it
		app.runInUIThread({ fitMap() }, SHEET_MOVE_MS)
		return true
	}

	/**
	 * Called as the map changes: the journey leaves the map with the sheet or the transport mode, and comes
	 * back with them, also after the sheet was briefly away while it changed height. [away]: the sheet has left
	 * the whole map to the journey.
	 */
	fun followMenu(away: Boolean) {
		if (carded && !state.loading && app.routingHelper.isPublicTransportMode
			&& (away || activity.mapRouteInfoMenu.isVisible)) {
			showSelected()
		} else {
			hide()
		}
	}

	fun detach() {
		executor.shutdownNow()
		hide()
	}

	private fun loaded(result: Result<List<Journey>>) {
		val journeys = result.getOrNull().orEmpty()
		state.loading = false
		state.journeys = journeys
		state.selected = 0
		state.expanded = false
		state.error = when {
			result.isFailure -> message(result.exceptionOrNull())
			journeys.isEmpty() -> app.getString(R.string.mine_transit_none)
			else -> null
		}
		if (state.error != null) {
			failedAt = System.currentTimeMillis()
		}
		showSelected()
		fitMap()
		// The sheet's buttons follow: "Show on map" turns active with journeys
		activity.mapRouteInfoMenu.updateMenu()
		shownCard?.setLayoutNeeded()
	}

	private fun hide() = layer.show(null)

	private fun showSelected() = layer.show(state.journeys.getOrNull(state.selected))

	private fun fitMap() {
		activity.mapRouteInfoMenu.findMenuFragment()?.get()?.fitRouteToMap()
	}

	private fun ends(): Pair<LatLon, LatLon>? {
		val targets = app.targetPointsHelper
		val end = targets.pointToNavigate?.latLon ?: return null
		val start = targets.pointToStart?.latLon
			?: app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) }
			?: return null
		return start to end
	}

	private fun message(error: Throwable?): String = app.getString(
		when {
			error is TflException && error.code == 404 -> R.string.mine_transit_none
			error is TflException && (error.code == 429 || error.code == 420) -> R.string.mine_transit_busy
			error is TflException -> R.string.mine_transit_failed
			else -> R.string.mine_transit_offline
		})

	private companion object {
		/** A start or end that moved less than this keeps the journeys. */
		const val MOVED_M = 150.0
		const val RETRY_MS = 30_000L
		/** A time this long ago is still now, not tomorrow. */
		const val PAST_MS = 10 * 60_000L
		const val SHEET_MOVE_MS = 350L
	}
}

/** The card OsmAnd's directions sheet adds: our journeys, drawn by Compose. */
class TransitCard(mapActivity: MapActivity, private val planner: TransitPlanner) : MapBaseCard(mapActivity) {

	override fun getCardLayoutId(): Int = 0

	override fun inflate(ctx: Context): View = ComposeView(ctx).apply {
		setContent { TransitCardUi(planner) }
	}

	override fun updateContent() = Unit
}
