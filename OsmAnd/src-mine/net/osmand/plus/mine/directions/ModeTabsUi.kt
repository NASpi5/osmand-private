package net.osmand.plus.mine.directions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.osmand.plus.mine.map.MineTheme

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ModeTabsUi(tabs: ModeTabs) {
	MineTheme(tabs.night) {
		Row(
			Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(2.dp)
		) {
			tabs.tabs.forEach { tab ->
				val chosen = tab.mode == tabs.chosen
				val time = tabs.timeBy(tab.mode)
				val place = remember { BringIntoViewRequester() }
				Tab(tab, chosen, time, Modifier.bringIntoViewRequester(place)) { tabs.choose(tab.mode) }
				if (chosen) {
					// The whole of it, also when the times of the others or its own have made the row wider
					LaunchedEffect(tabs.tabs.map { tabs.timeBy(it.mode) }) {
						withFrameNanos { }
						place.bringIntoView()
					}
				}
			}
		}
	}
}

@Composable
private fun Tab(tab: ModeTab, chosen: Boolean, time: String?, modifier: Modifier, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val colour = if (chosen) colors.primary else colors.onSurfaceVariant
	Row(
		modifier
			.clip(CircleShape)
			.background(if (chosen) colors.secondaryContainer else Color.Transparent)
			.selectable(selected = chosen, role = Role.Tab, onClick = onClick)
			.semantics { contentDescription = tab.name }
			.height(40.dp)
			.padding(horizontal = 11.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(painterResource(tab.icon), null, Modifier.size(22.dp), tint = colour)
		if (time != null) {
			Text(time, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1,
				color = colour)
		}
	}
}
