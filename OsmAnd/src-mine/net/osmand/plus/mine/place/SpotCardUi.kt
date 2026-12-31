package net.osmand.plus.mine.place

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mapcontextmenu.other.ShareMenu

/** Its code and its coordinates, which a tap copies, and what one can do from there. Null for what is not possible now. */
@Composable
internal fun SpotCardUi(card: SpotCard, onMeasure: (() -> Unit)?, onPark: (() -> Unit)?) {
	val context = LocalContext.current
	fun copy(text: String) = ShareMenu.copyToClipboardWithToast(context, text, false)
	Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
		DetailRow(R.drawable.mine_ic_plus_code, { copy(card.code) }) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text(card.code, Modifier.weight(1f))
				IconButton(onClick = { card.isAsked = true }, Modifier.size(36.dp)) {
					Icon(painterResource(R.drawable.mine_ic_info), stringResource(R.string.mine_plus_code_what), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
		DetailRow(R.drawable.mine_ic_cross_hair, { copy(card.coordinates) }) { Text(card.coordinates) }
		if (onMeasure != null || onPark != null) {
			Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
				onMeasure?.let { WideButton(R.drawable.mine_ic_ruler, stringResource(R.string.mine_measure), it) }
				onPark?.let { WideButton(R.drawable.mine_ic_parking, stringResource(R.string.mine_parking_here), it) }
			}
		}
	}
	if (card.isAsked) {
		AlertDialog(
			onDismissRequest = { card.isAsked = false },
			title = { Text(stringResource(R.string.mine_plus_code_what)) },
			text = { Text(stringResource(R.string.mine_plus_code_is)) },
			confirmButton = { TextButton(onClick = { card.isAsked = false }) { Text(stringResource(R.string.shared_string_ok)) } },
			containerColor = MaterialTheme.colorScheme.surface
		)
	}
}

/** As wide as the sheet. */
@Composable
private fun WideButton(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = CircleShape, color = colors.secondaryContainer) {
		Row(Modifier.height(40.dp), Arrangement.Center, Alignment.CenterVertically) {
			Icon(painterResource(icon), null, Modifier.size(18.dp), tint = colors.primary)
			Spacer(Modifier.width(8.dp))
			Text(text, color = colors.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}
