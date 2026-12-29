package net.osmand.plus.mine.navigation

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.directions.timeColor
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.map.RisingSheetUi
import net.osmand.plus.mine.map.SheetHandle
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.router.TurnType

/** The rest of the trip at the foot of the map. Pulled up there is what else one may want on a trip, and all of its turns. */
@Composable
fun TripPanel(panels: NavigationPanels) {
	val state = panels.state
	Box(Modifier.fillMaxSize()) {
		MineTheme(state.night) { OverTrip(panels) }
		// All of its head is there when it is low
		var head by remember { mutableIntStateOf(0) }
		RisingSheetUi(panels.sheet, state.night, if (head == 0) LOW else with(LocalDensity.current) { head.toDp() }, covered = panels.turnFoot, head = {
			Head(panels, Modifier.onSizeChanged { head = it.height })
		}) { below -> Rows(panels, below) }
	}
}

@Composable
private fun Rows(panels: NavigationPanels, below: Dp) {
	val state = panels.state
	val sheet = panels.sheet
	val isLow = sheet.height == SheetHeight.LOW
	val rows = rememberLazyListState()
	LaunchedEffect(isLow) {
		if (isLow) {
			rows.scrollToItem(0)
		}
	}
	// Out of sight nobody has to be told twice a second how far it is to each of the turns
	val isUp by remember { derivedStateOf { sheet.top < sheet.stopOf(SheetHeight.LOW) - 1f } }
	var metres by remember { mutableIntStateOf(state.metresLeft) }
	if (isUp) {
		metres = state.metresLeft
	}
	LazyColumn(Modifier.fillMaxSize(), rows, contentPadding = PaddingValues(bottom = below + 16.dp)) {
		item { Tools(panels) }
		item { HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.outlineVariant) }
		item { NextRow(state, panels::showNext) }
		items(state.later) { step ->
			TurnRow(step.turn, step.text, panels.format((metres - step.left).coerceAtLeast(0)), step.index == state.looked) { panels.look(step) }
		}
	}
}

@Composable
private fun Head(panels: NavigationPanels, modifier: Modifier) {
	val state = panels.state
	val sheet = panels.sheet
	Column(modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClickLabel = stringResource(R.string.mine_trip_more)) {
		sheet.moveTo(if (sheet.height == SheetHeight.LOW) SheetHeight.HALF else SheetHeight.LOW)
	}) {
		SheetHandle(Modifier.align(Alignment.CenterHorizontally))
		Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
			PanelButton(R.drawable.ic_action_close, stringResource(R.string.mine_stop_navigation), onClick = panels::close)
			Box(Modifier.weight(1f).heightIn(min = 56.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
				if (state.choosingVoice) VoiceChoice(panels) else TimeLeft(state)
			}
			PanelButton(iconOf(state.said), stringResource(R.string.mine_trip_voice), isOn = state.choosingVoice) { state.choosingVoice = !state.choosingVoice }
		}
	}
}

@Composable
private fun TimeLeft(state: NavigationState) {
	val colors = MaterialTheme.colorScheme
	Column(horizontalAlignment = Alignment.CenterHorizontally) {
		Text(state.timeLeft, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, color = colorResource(timeColor(state.load, state.night)))
		Text("${state.distanceLeft} · ${state.arrival}", fontSize = 17.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1,
			overflow = TextOverflow.Ellipsis)
	}
}

/** The voice says all turns, warns only, or is silent. It is there for a moment, in place of the time. */
@Composable
private fun VoiceChoice(panels: NavigationPanels) {
	val state = panels.state
	LaunchedEffect(Unit) {
		delay(CHOICE_MS)
		state.choosingVoice = false
	}
	Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		for (said in listOf(Said.NOTHING, Said.WARNINGS, Said.ALL)) {
			PanelButton(iconOf(said), stringResource(when (said) {
				Said.NOTHING -> R.string.mine_voice_nothing
				Said.WARNINGS -> R.string.mine_voice_warnings
				Said.ALL -> R.string.mine_voice_all
			}), Modifier.semantics { selected = said == state.said }, isOn = said == state.said) { panels.say(said) }
		}
	}
}

@DrawableRes
private fun iconOf(said: Said): Int = when (said) {
	Said.NOTHING -> R.drawable.ic_action_volume_mute
	Said.WARNINGS -> R.drawable.ic_action_alert
	Said.ALL -> R.drawable.ic_action_volume_up
}

@Composable
private fun Tools(panels: NavigationPanels) {
	val state = panels.state
	Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		Pill(R.drawable.ic_action_search_dark, stringResource(R.string.mine_way_search), onClick = panels.onSearch)
		Pill(R.drawable.ic_action_gshare_dark, stringResource(R.string.mine_trip_share), onClick = panels::share)
		if (state.stop != null) {
			Pill(R.drawable.ic_action_remove_dark, stringResource(R.string.mine_trip_leave_out_next), onClick = panels::leaveOutStop)
		}
		Pill(R.drawable.ic_action_layers, stringResource(R.string.mine_map_layers), onClick = panels.onLayers)
		Pill(R.drawable.ic_action_settings, stringResource(R.string.mine_trip_options), onClick = panels::openRoute)
	}
}

/** The next turn as the first of the list: a tap leads back to it. */
@Composable
private fun NextRow(state: NavigationState, onClick: () -> Unit) {
	if (state.index >= 0) {
		TurnRow(if (state.isEnd) null else state.turn, state.street, state.distance, state.looked == null, onClick)
	}
}

/** [distance]: from where the phone is. [isHere]: the card at the top has it. */
@Composable
private fun TurnRow(turn: TurnType?, text: String, distance: String, isHere: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
		if (turn == null) {
			Icon(painterResource(R.drawable.ic_action_flag), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		} else {
			TurnArrow(turn, colors.onSurface, 24.dp)
		}
		Text(text, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = if (isHere) FontWeight.SemiBold else null, maxLines = 2,
			overflow = TextOverflow.Ellipsis)
		Text(distance, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = colors.onSurfaceVariant)
	}
}

/** [isOn]: it is the one that is chosen. */
@Composable
private fun PanelButton(@DrawableRes iconId: Int, description: String, modifier: Modifier = Modifier, isOn: Boolean = false, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, modifier = modifier.size(48.dp), shape = CircleShape, color = if (isOn) colors.secondaryContainer else colors.surfaceVariant) {
		Box(contentAlignment = Alignment.Center) {
			Icon(painterResource(iconId), description, Modifier.size(24.dp), tint = if (isOn) colors.onSecondaryContainer else colors.onSurface)
		}
	}
}

/** What shows of it when it is low, until it is known how much its head needs. */
private val LOW = 88.dp
private const val CHOICE_MS = 8000L
