package net.osmand.plus.mine.map

import android.view.Gravity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import net.osmand.plus.R

private val CARD_SHAPE = RoundedCornerShape(28.dp)
private const val DIM = 0.32f

/** A card over the top of the map, closed by Back or a tap outside it. */
@Composable
fun MenuCardUi(menu: MenuCard) {
	val state = menu.state
	if (!state.open) {
		return
	}
	Dialog(onDismissRequest = menu::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
		// Dialogs sit in the middle of the screen; this one hangs from the top, under the account button
		val window = (LocalView.current.parent as? DialogWindowProvider)?.window
		SideEffect {
			window?.setGravity(Gravity.TOP)
			window?.setDimAmount(DIM)
		}
		MineTheme(state.night) {
			val colors = MaterialTheme.colorScheme
			Surface(
				modifier = Modifier
					.windowInsetsPadding(WindowInsets.statusBars)
					.padding(horizontal = 12.dp, vertical = 8.dp)
					.widthIn(max = 480.dp)
					.fillMaxWidth(),
				shape = CARD_SHAPE,
				color = colors.surface,
				contentColor = colors.onSurface,
				shadowElevation = 8.dp
			) {
				Column(Modifier.verticalScroll(rememberScrollState())) {
					Header(menu)
					HorizontalDivider(color = colors.outlineVariant)
					Spacer(Modifier.height(8.dp))
					MenuRow(R.drawable.ic_action_bookmark, R.string.mine_saved, onClick = menu::openSaved)
					MenuRow(R.drawable.ic_action_folder_tracks, R.string.mine_menu_tracks, onClick = menu::openTracks)
					if (state.recording) {
						MenuRow(R.drawable.ic_action_track_recordable, R.string.mine_menu_record, onClick = menu::recordTrip)
					}
					MenuRow(R.drawable.ic_action_plan_route, R.string.mine_menu_plan, onClick = menu::planRoute)
					MenuRow(R.drawable.ic_action_download, R.string.mine_menu_offline, state.mapUpdates,
						onClick = menu::openOfflineMaps)
					if (state.engine) {
						MenuRow(R.drawable.ic_action_map_download, R.string.mine_menu_areas, onClick = menu::saveArea)
					}
					HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
					MenuRow(R.drawable.ic_action_settings, R.string.mine_menu_settings, onClick = menu::openSettings)
					MenuRow(R.drawable.ic_navigation_drawer, R.string.mine_menu_all, onClick = menu::openAllTools)
					Text(
						text = stringResource(R.string.mine_osm_attribution),
						modifier = Modifier
							.align(Alignment.CenterHorizontally)
							.padding(top = 12.dp, bottom = 16.dp, start = 24.dp, end = 24.dp),
						style = MaterialTheme.typography.labelSmall,
						color = colors.onSurfaceVariant
					)
				}
			}
		}
	}
}

/** Close at the start and our pin with the app's name in the middle, where Google Maps has its own logo. */
@Composable
private fun Header(menu: MenuCard) {
	val colors = MaterialTheme.colorScheme
	Box(Modifier.fillMaxWidth().height(60.dp)) {
		IconButton(onClick = menu::close, modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
			Icon(painterResource(R.drawable.ic_action_close), stringResource(R.string.mine_close),
				tint = colors.onSurfaceVariant)
		}
		Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_icon_foreground), null, Modifier.size(40.dp), tint = colors.primary)
			Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
		}
	}
}

/** One row: an icon, a name and, when there are any, a count in a blue pill at the end. */
@Composable
private fun MenuRow(@DrawableRes iconId: Int, @StringRes titleId: Int, count: Int = 0, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.clickable(onClick = onClick)
			.heightIn(min = 52.dp)
			.padding(horizontal = 24.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Spacer(Modifier.width(20.dp))
		Text(stringResource(titleId), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
		if (count > 0) {
			Surface(shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary) {
				Text(count.toString(), Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
					style = MaterialTheme.typography.labelMedium)
			}
		}
	}
}
