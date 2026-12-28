package net.osmand.plus.mine.map

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * A view of ours that goes from one sheet of OsmAnd's to the next. A sheet is made anew each time it opens; what we
 * put into it is made once and stays as long as the [activity] does, so that only the first opening waits for that.
 *
 * It belongs to the activity rather than to the sheet that it happens to be in: that one's end would be its own.
 */
fun keptComposeView(activity: ComponentActivity, content: @Composable () -> Unit) = ComposeView(activity).apply {
	setViewTreeLifecycleOwner(activity)
	setViewTreeSavedStateRegistryOwner(activity)
	setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(activity))
	setContent(content)
}
