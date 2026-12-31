package net.osmand.plus.mine.map

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.timeToAct

/** A word about something that was asked for, on the map under the search bar: [text], or what is [said]. With a button, if there is something to do about it. */
class Notice(@StringRes val text: Int, @StringRes val action: Int = 0, val said: String? = null, val onAction: () -> Unit = {}) {

	private val madeAt = SystemClock.elapsedRealtime()

	/** How much is left of the time that it is there for. The strip can be drawn anew meanwhile, as when the phone was in the pocket, and is old news then. */
	internal fun left(millis: Long): Long = (madeAt + millis - SystemClock.elapsedRealtime()).coerceAtLeast(0)
}

/** Goes by itself after a while. */
@Composable
fun NoticeStrip(notice: Notice, night: Boolean, onGone: () -> Unit) {
	val hasAction = notice.action != 0
	val context = LocalContext.current
	LaunchedEffect(notice) {
		delay(notice.left(timeToAct(context, if (hasAction) LONG_MILLIS else SHORT_MILLIS, hasAction)))
		onGone()
	}
	Strip(notice.said ?: stringResource(notice.text), night, notice.action) { notice.onAction(); onGone() }
}

/** One that stays until somebody has an answer to it: [action], or the cross ([onClose]). Without that it says something, and has a button if [action] is not 0. */
@Composable
internal fun Strip(text: String, night: Boolean, @StringRes action: Int, onClose: (() -> Unit)? = null, onAction: () -> Unit) {
	val hasAction = action != 0
	val colors = MaterialTheme.colorScheme
	Surface(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 480.dp).semantics { liveRegion = LiveRegionMode.Polite },
		shape = RoundedCornerShape(20.dp), color = colors.inverseSurface, shadowElevation = 4.dp) {
		Row(Modifier.heightIn(min = 40.dp).padding(start = 18.dp, end = if (onClose != null) 0.dp else if (hasAction) 6.dp else 18.dp, top = 4.dp, bottom = 4.dp),
			verticalAlignment = Alignment.CenterVertically) {
			Text(text, Modifier.weight(1f, fill = false).padding(vertical = 6.dp), color = colors.inverseOnSurface, style = MaterialTheme.typography.bodyMedium)
			if (hasAction) {
				// The strip is dark by day and light at night, the other way round than all else
				val accent = colorResource(if (night) R.color.mine_accent_light else R.color.mine_accent_dark)
				TextButton(onClick = onAction, colors = ButtonDefaults.textButtonColors(contentColor = accent)) {
					Text(stringResource(action), maxLines = 1, softWrap = false)
				}
			}
			if (onClose != null) {
				IconButton(onClick = onClose) {
					Icon(painterResource(R.drawable.mine_ic_close), stringResource(R.string.mine_close), Modifier.size(20.dp), tint = colors.inverseOnSurface)
				}
			}
		}
	}
}

private const val SHORT_MILLIS = 4000L
private const val LONG_MILLIS = 9000L
