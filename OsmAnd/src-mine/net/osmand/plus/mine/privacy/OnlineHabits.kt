package net.osmand.plus.mine.privacy

import android.content.Context

/** What the app does online that is no service of its own, and that OsmAnd has no setting for. The page on privacy has the switches. */
class OnlineHabits(context: Context) {

	private val preferences = context.getSharedPreferences(OnlineDoor.PREFERENCES, Context.MODE_PRIVATE)

	/** Every other day OsmAnd is asked for its list of maps, to tell which of those on the phone are out of date. */
	var looksForMaps: Boolean
		get() = preferences.getBoolean(NEWER_MAPS, true)
		set(on) = preferences.edit().putBoolean(NEWER_MAPS, on).apply()

	/** A short link of Google Maps says nothing itself: Google is asked where it leads. */
	var followsShortLinks: Boolean
		get() = preferences.getBoolean(GOOGLE_LINKS, true)
		set(on) = preferences.edit().putBoolean(GOOGLE_LINKS, on).apply()

	private companion object {
		const val NEWER_MAPS = "newer_maps"
		const val GOOGLE_LINKS = "google_links"
	}
}
