package net.osmand.plus.mine.settings

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import net.osmand.plus.R
import net.osmand.plus.mine.privacy.noConnectionText
import net.osmand.plus.mine.traffic.TomTom
import net.osmand.plus.utils.AndroidUtils

/** Asks for the key that TomTom tells of the traffic for. [onClose]: true if the key that was typed last is not to stay. */
@Composable
internal fun TomTomKeyDialog(tomtom: TomTom, night: Boolean, onRemove: () -> Unit, onClose: (Boolean) -> Unit) {
	val context = LocalContext.current
	KeyDialog(R.string.mine_traffic_title, R.string.mine_traffic_about, R.string.mine_traffic_key, tomtom.hasKey, standOf(tomtom.state), wordFor(context, tomtom.state),
		onSite = { AndroidUtils.openUrl(context, Uri.parse(TomTom.KEYS), night) }, onSave = tomtom::set, onRemove = onRemove, onClose = onClose)
}

private fun standOf(state: TomTom.State): KeyStand = when (state) {
	TomTom.State.CHECKING -> KeyStand.TRIED
	TomTom.State.ON, TomTom.State.MAP_ONLY, TomTom.State.TIMES_ONLY -> KeyStand.GOOD
	TomTom.State.KEY_REFUSED -> KeyStand.REFUSED
	TomTom.State.OFF, TomTom.State.USED_UP, TomTom.State.NO_CONNECTION, TomTom.State.NO_ANSWER -> KeyStand.UNKNOWN
}

@StringRes
internal fun wordFor(context: Context, state: TomTom.State): Int = when (state) {
	TomTom.State.OFF -> R.string.mine_traffic_off
	TomTom.State.CHECKING -> R.string.mine_key_checking
	TomTom.State.ON -> R.string.mine_traffic_on
	TomTom.State.MAP_ONLY -> R.string.mine_traffic_map_only
	TomTom.State.TIMES_ONLY -> R.string.mine_traffic_times_only
	TomTom.State.KEY_REFUSED -> R.string.mine_traffic_key_refused
	TomTom.State.USED_UP -> R.string.mine_traffic_used_up
	TomTom.State.NO_CONNECTION -> noConnectionText(context, R.string.mine_traffic_offline)
	TomTom.State.NO_ANSWER -> R.string.mine_traffic_silent
}
