package net.osmand.plus.mine.search

import android.os.SystemClock
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.backend.ApplicationMode

/**
 * The first of the chips over the map: the way home, or to work for who is at home, with how long it takes, as in Google Maps. The time is
 * that of the way of travelling that directions had the last time, which a tap opens them with. A timetable is not asked for it: by public
 * transport the chip has the name alone. Only for the UI thread.
 */
class OwnWay(private val app: OsmandApplication, traffic: TrafficTimes, private val lastFix: LastFix) {

	/** Where the chip leads. Null where neither place is set, or where nobody goes there from here on a day like any other. */
	var goal: Shortcut? = null
		private set

	private val drives = ShortcutDrives(app, traffic, ::mode)
	private var lookedAt = NEVER
	private var askedAt = NEVER
	private var by: ApplicationMode? = null

	/** How the directions would lead there. Null by public transport. */
	private fun mode(): ApplicationMode? =
		app.osmandMap.mapActions.getUsualRouteMode(false)?.takeIf { !it.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT) }

	/** How long it takes to get there. Null while nobody knows. */
	fun timeTo(place: Shortcut): Drive? = drives.all[place.type]

	/** The chips are on the screen. Does little when nothing is new: it is called with each picture of the map. */
	fun follow() {
		val now = SystemClock.elapsedRealtime()
		if (now - lookedAt < LOOK_MILLIS) {
			return
		}
		lookedAt = now
		val by = mode()
		// Also the place where the phone was when the app was last there: a chip that comes later moves all others along
		val goal = lastFix.get()?.let { here -> ownPlaces(app).firstOrNull { place -> place.point?.let { ShortcutDrives.isUseful(here, it.at, by) } == true } }
		val isOther = by != this.by || goal?.type != this.goal?.type || goal?.point?.at != this.goal?.point?.at
		if (isOther) {
			this.by = by
			this.goal = goal
		}
		if (goal == null) {
			drives.stop()
		} else if (isOther || now - askedAt > ASK_MILLIS) {
			askedAt = now
			drives.show(listOf(goal))
		}
	}

	/** The map has something else to show: whoever waits for a way comes first. */
	fun rest() {
		if (lookedAt != NEVER) {
			lookedAt = NEVER
			drives.leave()
		}
	}

	/** The app is on the screen again. */
	fun renew() {
		lookedAt = NEVER
		askedAt = NEVER
	}

	fun trafficChanged(route: RouteCalculationResult) = drives.trafficChanged(route)

	private val FavouritePoint.at: LatLon get() = LatLon(latitude, longitude)

	private companion object {
		const val NEVER = -1_000_000_000L
		const val LOOK_MILLIS = 2_000L
		/** The phone works a way out in a moment, but somebody who looks at the map on a bus has no need of a new one at each stop. */
		const val ASK_MILLIS = 2 * 60_000L
	}
}

/** Home and work, each with its place if it has one. */
internal fun ownPlaces(app: OsmandApplication): List<Shortcut> {
	val favorites = app.favoritesHelper
	return listOf(
		Shortcut(SpecialPointType.HOME, app.getString(R.string.mine_home), app.getString(R.string.mine_home_address),
			R.drawable.mine_ic_home, favorites.getSpecialPoint(SpecialPointType.HOME)),
		Shortcut(SpecialPointType.WORK, app.getString(R.string.mine_work), app.getString(R.string.mine_work_address),
			R.drawable.mine_ic_work, favorites.getSpecialPoint(SpecialPointType.WORK)))
}
