package net.osmand.plus.mine.search

import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.activities.MapActivity

/**
 * All kinds of places that people look for most, under their headings: what "More" at the end of the chips opens, as in
 * Google Maps. A tap on one puts its places on the map and into the list.
 */
class KindsSheet(activity: MapActivity, kinds: PlaceKinds, private val icons: KindIcons, private val onChoose: (PlaceKind) -> Unit) {

	var isOpen by mutableStateOf(false)
		private set
	var night by mutableStateOf(false)
		private set

	val groups: Map<String, List<PlaceKind>> by lazy { kinds.groups }

	// The sheet draws in a window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { KindsSheetUi(this@KindsSheet) }
	}

	fun attach(parent: ViewGroup) = parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

	fun open(night: Boolean) {
		this.night = night
		isOpen = true
	}

	fun close() {
		isOpen = false
	}

	fun choose(kind: PlaceKind) {
		close()
		onChoose(kind)
	}

	fun icon(kind: PlaceKind): Drawable? = icons.of(kind)
}
