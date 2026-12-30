package net.osmand.plus.mine.transit

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.utils.AndroidUtils

/** Who told what stands above it. A tap leads to where the service itself names those that it has it from. */
@Composable
internal fun Credit(services: List<TransitService>, side: Dp = SIDE) {
	val open = openPage()
	Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
		services.forEach { service ->
			val page = when (service) {
				TransitService.TFL -> null
				TransitService.TRANSITOUS -> Transitous.SOURCES
				TransitService.NATIONAL_RAIL -> NationalRail.SITE
			}
			Text(stringResource(when (service) {
				TransitService.TFL -> R.string.mine_transit_attribution
				TransitService.TRANSITOUS -> R.string.mine_transitous_attribution
				TransitService.NATIONAL_RAIL -> R.string.mine_rail_attribution
			}), (if (page == null) Modifier else Modifier.clickable { open(page) }).fillMaxWidth().padding(horizontal = side, vertical = 8.dp),
				style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** Where nobody is asked, because that is switched off: who could be, what they would get to know, and the button. */
@Composable
internal fun TransitousOffer(title: String, side: Dp, turnOn: () -> Unit) {
	val open = openPage()
	Column(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 16.dp)) {
		Text(title, style = MaterialTheme.typography.titleMedium)
		Text(stringResource(R.string.mine_transitous_offer_about), Modifier.padding(top = 4.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyMedium,
			color = MaterialTheme.colorScheme.onSurfaceVariant)
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			Pill(R.drawable.mine_ic_bus, stringResource(R.string.mine_transitous_turn_on), filled = true, onClick = turnOn)
			Pill(R.drawable.mine_ic_info, stringResource(R.string.mine_transitous_who)) { open(Transitous.ABOUT) }
		}
	}
}

/** Under what leaves a railway station of Great Britain, as long as nobody tells where the trains are: who does, once there is a key. */
@Composable
internal fun RailOffer(side: Dp, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = side, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(R.drawable.mine_ic_train), null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
		Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
			Text(stringResource(R.string.mine_rail_offer), style = MaterialTheme.typography.bodyLarge)
			Text(stringResource(R.string.mine_rail_offer_about), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
		}
		Forward()
	}
}

/** Opens a page of the web in the colours that the sheet has. */
@Composable
private fun openPage(): (String) -> Unit {
	val context = LocalContext.current
	val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
	return { address -> AndroidUtils.openUrl(context, Uri.parse(address), isDark) }
}
