package net.osmand.plus.mine.navigation

import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.search.LastFix

/**
 * A trip that nobody has ended goes on when the app is started again: Android may have closed it in the middle of a drive, and somebody opens it at once. OsmAnd does so however long ago that was.
 * Days later the map then went after the location by itself, with the arrow of a trip on it in place of the dot. Such a trip is only offered here: see RestoreNavigationHelper.
 */
class OldTrip(app: OsmandApplication) {

	/** When the phone was found last before the app was started. The trip was on then, as one that is on looks for the phone all the time. */
	private val seenAt = LastFix(app).seenAt

	/** One was on when the app was closed, and nobody has looked at it since. */
	private var isFound = app.settings.FOLLOW_THE_ROUTE.get()

	/** Whether the trip that is on by OsmAnd's word is one of those. Only once: from then on it is one that somebody has begun. */
	fun isLongAgo(): Boolean {
		val isOld = isFound
		isFound = false
		return isOld && System.currentTimeMillis() - seenAt !in 0..GOES_ON_MILLIS
	}

	private companion object {
		/** A stop for petrol, with a phone that was started anew. */
		const val GOES_ON_MILLIS = 20 * 60_000L
	}
}
