package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A button on a sheet, as the place's sheet and that of the directions have them in a row. [filled]: the first thing to do. */
@Composable
fun Pill(@DrawableRes icon: Int, text: String, filled: Boolean = false, isBusy: Boolean = false, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val foreground = if (filled) colors.onPrimary else colors.primary
	Surface(onClick = onClick, shape = CircleShape, color = if (filled) colors.primary else colors.secondaryContainer) {
		Row(Modifier.height(40.dp).padding(start = 14.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
			if (isBusy) {
				CircularProgressIndicator(Modifier.size(18.dp), color = foreground, strokeWidth = 2.dp)
			} else {
				Icon(painterResource(icon), null, Modifier.size(18.dp), tint = foreground)
			}
			Spacer(Modifier.width(8.dp))
			Text(text, color = foreground, style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

/** The same without its words, for the first thing to do. */
@Composable
fun RoundPill(@DrawableRes icon: Int, name: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, modifier = Modifier.semantics { contentDescription = name }, shape = CircleShape, color = colors.primary) {
		Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
			Icon(painterResource(icon), null, Modifier.size(20.dp), tint = colors.onPrimary)
		}
	}
}
