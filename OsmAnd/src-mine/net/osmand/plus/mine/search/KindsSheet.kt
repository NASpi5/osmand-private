package net.osmand.plus.mine.search

import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.ApplicationMode

/**
 * All kinds of places that people look for most, under their headings: what "More" at the end of the chips opens, as in
 * Google Maps. A tap on one puts its places on the map and into the list.
 *
 * On a trip the search along its route begins here: with what one stops for first, and a line that leads to the search page.
 */
class KindsSheet(private val activity: MapActivity, private val kinds: PlaceKinds, private val icons: KindIcons,
	private val onChoose: (PlaceKind) -> Unit) {

	var isOpen by mutableStateOf(false)
		private set
	var night by mutableStateOf(false)
		private set

	/** What one stops for on the trip that is under way. Empty without one. */
	var forTrip by mutableStateOf(emptyList<PlaceKind>())
		private set

	/** The search by a name, and by voice where the phone can do that, for the line at the top. */
	var onType: (() -> Unit)? = null
		private set
	var onSpeak: (() -> Unit)? = null
		private set

	val groups: Map<String, List<PlaceKind>>
		get() = if (forTrip.isEmpty()) kinds.groups else mapOf(activity.getString(R.string.mine_way_kinds) to forTrip) + kinds.groups

	// The sheet draws in a window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { KindsSheetUi(this@KindsSheet) }
	}

	fun attach(parent: ViewGroup) = parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

	fun open(night: Boolean) {
		this.night = night
		forTrip = emptyList()
		isOpen = true
	}

	/** For the trip that is under way with [mode]. */
	fun openForTrip(night: Boolean, mode: ApplicationMode, onType: () -> Unit, onSpeak: (() -> Unit)?) {
		this.night = night
		this.onType = onType
		this.onSpeak = onSpeak
		forTrip = when {
			mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) -> ON_FOOT
			mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) -> BY_BICYCLE
			else -> BY_CAR
		}.mapNotNull(kinds::named)
		isOpen = true
	}

	fun close() {
		isOpen = false
	}

	fun choose(kind: PlaceKind) {
		close()
		onChoose(kind)
	}

	fun type() {
		close()
		onType?.invoke()
	}

	fun speak() {
		close()
		onSpeak?.invoke()
	}

	fun icon(kind: PlaceKind): Drawable? = icons.of(kind)

	private companion object {
		// By their titles in mine_kinds.txt
		val BY_CAR = listOf("Petrol stations", "EV charging", "Car parks", "Toilets", "Coffee", "Takeaways", "Restaurants", "Groceries")
		val BY_BICYCLE = listOf("Bike parking", "Bike shops", "Bike pumps", "Drinking water", "Coffee", "Groceries", "Toilets", "Pubs")
		val ON_FOOT = listOf("Coffee", "Groceries", "Toilets", "Drinking water", "Cash machines", "Pharmacies", "Restaurants", "Pubs")
	}
}
