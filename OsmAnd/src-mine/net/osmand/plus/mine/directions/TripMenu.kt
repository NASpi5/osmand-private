package net.osmand.plus.mine.directions

import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R

/** A row of the menu. */
class TripChoice(@StringRes val title: Int, val act: () -> Unit)

/** What there is to do with a trip, behind the three dots on the card of its two ends, as in Google Maps: only what goes for the trip as it is now. */
class TripMenu(app: OsmandApplication, private val sheet: DirectionsSheet, private val stops: RouteStops) {

	private val icon = TripIcon(app)

	fun choices(): List<TripChoice> = listOfNotNull(
		TripChoice(R.string.mine_way_options, sheet::openOptions),
		// By public transport they would be left out
		if (sheet.state.isTransit) null else TripChoice(R.string.mine_route_edit_stops, stops::open),
		if (sheet.state.isOnTrip) null else TripChoice(R.string.mine_trip_time, sheet::askTime),
		if (icon.isPossible) TripChoice(R.string.mine_trip_to_home, icon::offer) else null,
		if (sheet.canShare) TripChoice(R.string.mine_trip_share_way, sheet::share) else null)
}
