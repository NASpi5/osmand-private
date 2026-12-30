package net.osmand.plus.mine.transit

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.osmand.plus.R

/** What one can go by, as Google Maps asks for it, and what the services call that. */
enum class Ride(@StringRes val title: Int, @DrawableRes val icon: Int, val tfl: List<String>, val transitous: List<String>) {
	BUS(R.string.mine_transit_bus, R.drawable.mine_ic_bus, listOf("bus"), listOf("BUS", "COACH")),

	/** The Elizabeth line is both to those who look for it: a line of the Tube's map, and a train. */
	METRO(R.string.mine_transit_metro, R.drawable.mine_ic_metro, listOf("tube", "elizabeth-line"), listOf("SUBWAY")),
	TRAIN(R.string.mine_transit_train, R.drawable.mine_ic_train, listOf("national-rail", "overground", "elizabeth-line"),
		listOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_RAIL", "SUBURBAN")),
	TRAM(R.string.mine_transit_tram, R.drawable.mine_ic_tram, listOf("tram", "dlr"), listOf("TRAM", "FUNICULAR"))
}

/** What counts among the ways to go. */
enum class RouteWish(@StringRes val title: Int) {
	BEST(R.string.mine_transit_best),
	FEWER_CHANGES(R.string.mine_transit_fewer_changes),
	LESS_WALKING(R.string.mine_transit_less_walking),
	STEP_FREE(R.string.mine_transit_step_free)
}

/** What somebody wants of a trip by public transport. */
data class TransitWish(
	/** To go by these and nothing else; by whatever there is if none is chosen. */
	val rides: Set<Ride> = emptySet(),
	val route: RouteWish = RouteWish.BEST,
	/** Only from stops that one can walk to: others are no answer, however far away these are. */
	val isOnFoot: Boolean = false,
	/** Somebody drives at these ends of the trip, as is known from before: there is no need to ask whether one can go without. */
	val driven: Set<TripEnd> = emptySet()
) {
	val isNone: Boolean get() = rides.isEmpty() && route == RouteWish.BEST
}
