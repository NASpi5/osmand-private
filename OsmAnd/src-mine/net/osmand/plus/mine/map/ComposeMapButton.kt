package net.osmand.plus.mine.map

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.views.mapwidgets.configure.buttons.MapButtonState
import net.osmand.shared.grid.ButtonPositionSize

/**
 * Compose content that takes part in OsmAnd's button grid, so widgets and other buttons move out
 * of its way.
 */
@SuppressLint("ViewConstructor")
class ComposeMapButton(
	context: Context,
	private val position: () -> ButtonPositionSize,
	private val onUpdate: (ComposeMapButton) -> Unit = {},
	content: @Composable () -> Unit
) : MapButton(context) {

	private val hide = Runnable { visibility = View.GONE }
	private var shown = true

	// Read by onUpdate: what MapControlsLayer last told this button
	val isNight: Boolean get() = nightMode
	val isRouteDialogOpen: Boolean get() = routeDialogOpened
	val areBottomButtonsShown: Boolean get() = showBottomButtons

	init {
		imageView.visibility = View.GONE
		addView(ComposeView(context).apply { setContent(content) },
			FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	/** Leaves the view in place until the exit animation of its content is over. */
	fun setShown(show: Boolean) {
		if (shown != show) {
			shown = show
			removeCallbacks(hide)
			if (show) {
				visibility = View.VISIBLE
			} else {
				postDelayed(hide, EXIT_MILLIS)
			}
		}
	}

	override fun update() = onUpdate(this)

	override fun getButtonState(): MapButtonState? = null

	override fun getDefaultPositionSize(): ButtonPositionSize = position()

	override fun shouldShow(): Boolean = shown

	override fun updateVisibility(): Boolean = false

	private companion object {
		const val EXIT_MILLIS = 250L
	}
}
