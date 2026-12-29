package net.osmand.plus.mine.transit

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.ModalSheetHandle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransitOptionsUi(options: TransitOptions) {
	if (!options.isOpen) {
		return
	}
	MineTheme(options.night) {
		val colors = MaterialTheme.colorScheme
		val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
		val scope = rememberCoroutineScope()
		ModalBottomSheet(
			onDismissRequest = { options.close() },
			sheetState = sheetState,
			containerColor = colors.surface,
			contentColor = colors.onSurface,
			dragHandle = { ModalSheetHandle() }
		) {
			Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
				Heading(R.string.mine_transit_only_by)
				FlowRow(Modifier.padding(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					for (ride in Ride.entries) {
						val isChosen = ride in options.wish.rides
						FilterChip(selected = isChosen, onClick = { options.toggle(ride) }, label = { Text(stringResource(options.titleOf(ride))) },
							leadingIcon = {
								Icon(painterResource(if (isChosen) R.drawable.ic_action_done else ride.icon), null, Modifier.size(FilterChipDefaults.IconSize))
							})
					}
				}
				Heading(R.string.mine_transit_route)
				for (route in RouteWish.entries) {
					val isChosen = route == options.wish.route
					Row(Modifier.fillMaxWidth().selectable(isChosen, role = Role.RadioButton) { options.choose(route) }.heightIn(min = 48.dp)
						.padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) {
						RadioButton(selected = isChosen, onClick = null)
						Text(stringResource(route.title), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
					}
				}
				Row(Modifier.fillMaxWidth().padding(start = SIDE - 12.dp, end = SIDE, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
					TextButton(onClick = options::reset, enabled = !options.wish.isNone) { Text(stringResource(R.string.shared_string_reset)) }
					Spacer(Modifier.weight(1f))
					Button(onClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { options.close() } }) {
						Text(stringResource(R.string.shared_string_done))
					}
				}
			}
		}
	}
}

@Composable
private fun Heading(@StringRes title: Int) {
	Text(stringResource(title), Modifier.padding(start = SIDE, end = SIDE, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
}
