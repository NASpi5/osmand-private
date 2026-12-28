package net.osmand.plus.mine.transit

import android.content.Context
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity

/**
 * The options of trips by public transport, as Google Maps has them: what to go by, and whether there should be fewer changes, less
 * to walk or no steps. They stay as they are until somebody changes them. [onChange]: called once their sheet is closed, if they are
 * others then.
 */
class TransitOptions(activity: MapActivity, private val onChange: () -> Unit) {

	private val preferences = activity.getApp().getSharedPreferences(Transitous.PREFERENCES, Context.MODE_PRIVATE)

	var wish by mutableStateOf(read())
		private set
	var isOpen by mutableStateOf(false)
		private set
	var night by mutableStateOf(false)
		private set
	private var isLondon by mutableStateOf(true)

	/** What it was when the sheet was opened. */
	private var before = wish

	// The sheet draws in a window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { TransitOptionsUi(this@TransitOptions) }
	}

	fun attach(parent: ViewGroup) = parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

	fun open(night: Boolean, isLondon: Boolean) {
		this.night = night
		this.isLondon = isLondon
		before = wish
		isOpen = true
	}

	/** However it is closed: what was tapped counts. */
	fun close() {
		if (!isOpen) {
			return
		}
		isOpen = false
		if (wish != before) {
			LOG.info("Public transport: wishes ${wish.rides.joinToString("+").ifEmpty { "any" }}, ${wish.route}")
			onChange()
		}
	}

	fun toggle(ride: Ride) = change(wish.copy(rides = if (ride in wish.rides) wish.rides - ride else wish.rides + ride))

	fun choose(route: RouteWish) = change(wish.copy(route = route))

	fun reset() = change(TransitWish())

	/** London's metro has a name of its own. */
	@StringRes
	fun titleOf(ride: Ride): Int = if (ride == Ride.METRO && isLondon) R.string.mine_transit_tube else ride.title

	private fun change(next: TransitWish) {
		wish = next
		preferences.edit().putStringSet(RIDES, next.rides.map { it.name }.toSet()).putString(ROUTE, next.route.name).apply()
	}

	private fun read(): TransitWish {
		val rides = preferences.getStringSet(RIDES, null).orEmpty()
		val route = preferences.getString(ROUTE, null)
		return TransitWish(Ride.entries.filter { it.name in rides }.toSet(), RouteWish.entries.firstOrNull { it.name == route } ?: RouteWish.BEST)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(TransitOptions::class.java)
		const val RIDES = "rides"
		const val ROUTE = "route"
	}
}
