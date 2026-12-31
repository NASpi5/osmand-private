package net.osmand.plus.mine.directions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.plus.OsmandApplication
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.backend.ApplicationMode
import java.util.function.Consumer

/** A mode to travel by, for its tab. */
class ModeTab(val mode: ApplicationMode, val name: String, val icon: Int)

/**
 * The tabs of the directions sheet: by car, by public transport, on foot, by bicycle, each with the time the trip takes that
 * way, as in Google Maps ([ModeTimes]; [transit] for the second of them). OsmAnd's own have no times, and stand in the order
 * of the profiles: public transport was the last of them, where long times pushed it off the screen.
 */
class ModeTabs(private val app: OsmandApplication, private val times: ModeTimes, private val transit: TransitTime, private val asked: AskedTime) {

	/** How long the trip takes by public transport. Read while the tabs are drawn: what it says must be observable. */
	interface TransitTime {
		val minutes: Int?
		/** It is being asked for. */
		val isComing: Boolean
		/** There is no journey, or none that keeps to what is wished for. */
		val hasNone: Boolean
		/** Not just any journey: some options are chosen. */
		val isWished: Boolean
		/** Shows those options. False if there are none of its own for this trip. */
		fun openOptions(night: Boolean): Boolean
		/** A trip is planned: it can be asked for. */
		fun prepare()
		/** The directions are left. */
		fun stop()
	}

	var tabs by mutableStateOf(emptyList<ModeTab>())
		private set
	var chosen by mutableStateOf<ApplicationMode?>(null)
		private set

	private var onChoose: Consumer<ApplicationMode> = Consumer { }

	/** Called each time OsmAnd brings its sheet up to date. */
	fun update(onChoose: Consumer<ApplicationMode>) {
		this.onChoose = onChoose
		// A tap on public transport would leave a trip by road without a way, and closing the sheet does not take that back
		val isOnTrip = app.routingHelper.run { isFollowingMode || isPauseNavigation }
		val modes = modesInOrder(app).filter { !isOnTrip || !isTransit(it) || it == app.routingHelper.appMode }
		if (modes.isNotEmpty() && app.routingHelper.appMode !in modes) {
			// The profile was turned off since: the first there is
			onChoose.accept(modes.first())
		}
		val names = modes.map { it.toHumanString() }
		if (tabs.map { it.mode } != modes || tabs.map { it.name } != names) {
			tabs = modes.mapIndexed { index, mode -> ModeTab(mode, names[index], mode.iconRes) }
		}
		chosen = app.routingHelper.appMode
		val isPlanning = app.routingHelper.isRoutePlanningMode && !app.routingHelper.isFollowingMode
		if (isPlanning) {
			// First of all: a trip to somewhere else is one for now again
			app.targetPointsHelper.pointToNavigate?.let { asked.goTo(it.latLon) }
		}
		times.update()
		if (isPlanning && modes.any(::isTransit)) {
			transit.prepare()
		}
	}

	/** What the tab says of the trip; null while that is not known. */
	fun timeBy(mode: ApplicationMode): String? {
		val seconds = if (isTransit(mode)) transit.minutes?.let { it * 60 } else times.secondsBy(mode)
		return seconds?.let { tabTime(app, it) }
	}

	/** There is no way to go by it. */
	fun hasNone(mode: ApplicationMode): Boolean = if (isTransit(mode)) transit.hasNone else times.hasNone(mode)

	/** Its time is not known yet, and on its way: the tab keeps room for it. */
	fun isTimeComing(mode: ApplicationMode): Boolean = if (isTransit(mode)) transit.isComing else times.isComing(mode)

	val isTransitWished: Boolean get() = transit.isWished

	fun openTransitOptions(night: Boolean): Boolean = transit.openOptions(night)

	fun choose(mode: ApplicationMode) {
		if (mode != chosen) {
			// The tab at once: the route by it takes a moment
			chosen = mode
			onChoose.accept(mode)
		}
	}

	/** A way by car takes another time than before. */
	fun trafficChanged(route: RouteCalculationResult) = times.trafficChanged(route)

	/** The directions are left. */
	fun leave() {
		stop()
		asked.reset()
	}

	/** Nobody sees them any more. */
	fun stop() {
		times.stop()
		transit.stop()
	}

	private fun isTransit(mode: ApplicationMode) = mode.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT)
}

private val FIRST_MODES = listOf(ApplicationMode.CAR, ApplicationMode.PUBLIC_TRANSPORT, ApplicationMode.PEDESTRIAN, ApplicationMode.BICYCLE)

/** The ways to travel, as Google Maps has them. What else there is in the phone's list of profiles comes after them, as it stands there. */
fun modesInOrder(app: OsmandApplication): List<ApplicationMode> {
	val modes = ApplicationMode.getModesForRouting(app)
	return FIRST_MODES.filter { it in modes } + modes.filter { it !in FIRST_MODES }
}

/** What the phone itself can lead somewhere by: as the last time, but by car after public transport. */
val MapActivity.leadingMode: ApplicationMode
	get() = mapActions.routeMode.takeIf { !it.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT) }
		?: modesInOrder(getApp()).firstOrNull { !it.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT) } ?: ApplicationMode.CAR
