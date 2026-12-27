package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.osmand.plus.R

private val TILE_SHAPE = RoundedCornerShape(12.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayersSheetUi(sheet: LayersSheet) {
	val state = sheet.state
	if (!state.open) {
		return
	}
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
		val scope = rememberCoroutineScope()
		ModalBottomSheet(
			onDismissRequest = { sheet.close() },
			sheetState = sheetState,
			containerColor = colors.surface,
			contentColor = colors.onSurface
		) {
			Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
				// The kind of map, which only the new engine has two of
				if (state.engine) {
					Text(stringResource(R.string.mine_map_type), style = MaterialTheme.typography.titleMedium)
					Spacer(Modifier.height(16.dp))
					Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
						LayerTile(R.drawable.ic_map, R.string.mine_map_type_default, !state.satellite) {
							sheet.setSatellite(false)
						}
						LayerTile(R.drawable.ic_world_globe_dark, R.string.mine_map_type_satellite, state.satellite) {
							sheet.setSatellite(true)
						}
					}
					Spacer(Modifier.height(20.dp))
				}
				Text(stringResource(R.string.mine_map_details), style = MaterialTheme.typography.titleMedium)
				Spacer(Modifier.height(16.dp))
				Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
					LayerTile(R.drawable.ic_action_transport_subway, R.string.mine_layer_transit, state.transit) {
						sheet.setTransit(it)
					}
					LayerTile(R.drawable.ic_action_bicycle_dark, R.string.mine_layer_cycling, state.cycling) {
						sheet.setCycling(it)
					}
					// The engine draws these as part of its map: small, and from close up with their sign
					if (state.engine) {
						LayerTile(sheet.bikeParkingIcon, R.string.mine_layer_bike_parking, state.bikeParking) {
							sheet.setBikeParking(it)
						}
					}
					// Buildings stand up in OsmAnd's own renderer only
					if (!state.engine) {
						LayerTile(R.drawable.ic_action_3d_buildings, R.string.mine_layer_buildings, state.buildings) {
							sheet.setBuildings(it)
						}
					}
				}
				HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 4.dp), color = colors.outlineVariant)
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(8.dp))
						.toggleable(value = state.engine, role = Role.Switch, onValueChange = { sheet.setEngine(it) })
						.padding(vertical = 10.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					Column(Modifier.weight(1f)) {
						Text(stringResource(R.string.mine_engine_switch), style = MaterialTheme.typography.bodyLarge)
						Text(stringResource(R.string.mine_engine_note), style = MaterialTheme.typography.bodySmall,
							color = colors.onSurfaceVariant)
						// How smooth it is on this phone, in numbers
						state.engineMove?.let { move ->
							Text(stringResource(R.string.mine_engine_last_move, move[0], move[1], move[2]),
								style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
						}
						// And in full, to copy: the phone, its screen and the last moves
						if (state.engineReport) {
							Text(stringResource(R.string.mine_engine_copy), style = MaterialTheme.typography.labelLarge,
								color = colors.primary,
								modifier = Modifier
									.padding(top = 2.dp)
									.clip(RoundedCornerShape(8.dp))
									.clickable(role = Role.Button) { sheet.copyEngineReport() }
									.padding(vertical = 8.dp))
						}
						// A trip to watch at a desk: the next one that starts drives along its route by itself
						if (state.engine) {
							Text(stringResource(if (state.trial) R.string.mine_engine_trial_on else R.string.mine_engine_trial),
								style = MaterialTheme.typography.labelLarge, color = colors.primary,
								modifier = Modifier
									.clip(RoundedCornerShape(8.dp))
									.clickable(role = Role.Button) { sheet.setTrial(!state.trial) }
									.padding(vertical = 8.dp))
						}
					}
					Spacer(Modifier.width(16.dp))
					// The whole row is the switch
					Switch(checked = state.engine, onCheckedChange = null)
				}
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(8.dp))
						.clickable {
							scope.launch { sheetState.hide() }.invokeOnCompletion { sheet.openAllSettings() }
						}
						.padding(vertical = 14.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					Icon(painterResource(R.drawable.ic_action_settings), null, Modifier.size(24.dp),
						tint = colors.onSurfaceVariant)
					Spacer(Modifier.width(16.dp))
					Text(stringResource(R.string.mine_more_map_settings), style = MaterialTheme.typography.bodyLarge)
				}
			}
		}
	}
}

/** A square with the layer's icon and its name below; blue edge and name when the layer is on. */
@Composable
private fun LayerTile(@DrawableRes iconId: Int, @StringRes titleId: Int, on: Boolean, onChange: (Boolean) -> Unit) {
	val colors = MaterialTheme.colorScheme
	val edge by animateColorAsState(if (on) colors.primary else Color.Transparent, label = "layer edge")
	val tint by animateColorAsState(if (on) colors.primary else colors.onSurfaceVariant, label = "layer tint")
	Column(
		modifier = Modifier
			.width(84.dp)
			.clip(TILE_SHAPE)
			.toggleable(value = on, role = Role.Checkbox, onValueChange = onChange)
			.padding(vertical = 4.dp),
		horizontalAlignment = Alignment.CenterHorizontally
	) {
		Box(
			modifier = Modifier
				.size(64.dp)
				.clip(TILE_SHAPE)
				.background(colors.surfaceVariant)
				.border(2.dp, edge, TILE_SHAPE),
			contentAlignment = Alignment.Center
		) {
			Icon(painterResource(iconId), null, Modifier.size(28.dp), tint = tint)
		}
		Spacer(Modifier.height(6.dp))
		Text(stringResource(titleId), style = MaterialTheme.typography.labelMedium, color = if (on) tint else colors.onSurface,
			textAlign = TextAlign.Center, maxLines = 2)
	}
}
