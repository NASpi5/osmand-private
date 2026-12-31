package net.osmand.plus.mine.directions

import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.mine.search.Travel
import net.osmand.plus.settings.backend.ApplicationMode

/** A way in plain words, as it is given to somebody else: where it leads, how long it takes, what it keeps away from, each of its steps, and a link to it. */
internal class WayText(private val app: OsmandApplication) {

	fun title(way: WayToShare): String =
		if (way.from == null) app.getString(R.string.mine_directions_to, way.to.name) else app.getString(R.string.mine_transit_text_title, way.from.name, way.to.name)

	/** [isLater]: the trip is planned for a time that somebody has chosen, and the hours of it are told. */
	fun write(way: WayToShare, line: RouteLine, steps: List<RouteStep>, avoided: List<WayOption>, isLater: Boolean): String {
		val lines = arrayListOf(title(way))
		if (way.stops.isNotEmpty()) {
			lines += app.getString(R.string.mine_way_text_stops, way.stops.joinToString(", ") { it.name })
		}
		lines += listOfNotNull(means(line.way.route.appMode), tripTime(app, line.seconds), line.distance, line.via).joinToString(" · ")
		if (isLater) {
			lines += line.hours
		}
		if (avoided.isNotEmpty()) {
			lines += avoided.joinToString(" · ") { it.title }
		}
		if (steps.isNotEmpty()) {
			lines += ""
			steps.forEachIndexed { index, step -> lines += "${index + 1}. ${step.text}" + if (step.distance.isEmpty()) "" else " (${step.distance})" }
		}
		lines += ""
		if (way.stops.isNotEmpty()) {
			lines += app.getString(R.string.mine_way_text_direct)
		}
		return (lines + way.link).joinToString("\n")
	}

	private fun means(mode: ApplicationMode): String = when (mode.travel()) {
		Travel.DRIVE -> app.getString(R.string.mine_way_text_by_car)
		Travel.CYCLE -> app.getString(R.string.mine_way_text_by_bicycle)
		Travel.WALK -> app.getString(R.string.mine_way_text_on_foot)
		else -> mode.toHumanString()
	}
}

/** The trip that is planned, as its points are now. Null without a destination. */
internal fun plannedWay(app: OsmandApplication): WayToShare? {
	val targets = app.targetPointsHelper
	fun point(point: TargetPoint) = WayToShare.Point(point.latLon, if (point.isSearchingAddress(app)) "" else point.onlyName)
	return targets.pointToNavigate?.let { end -> WayToShare(targets.pointToStart?.let { point(it) }, point(end), targets.intermediatePoints.map { point(it) }, app.routingHelper.appMode.travel()) }
}
