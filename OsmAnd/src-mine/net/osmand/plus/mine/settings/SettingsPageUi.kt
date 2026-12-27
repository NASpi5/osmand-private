package net.osmand.plus.mine.settings

import android.webkit.URLUtil
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.settings.fragments.SettingsScreenType
import net.osmand.shared.settings.enums.MetricsConstants

/** The whole screen, one list. Back closes it. */
@Composable
fun SettingsPageUi(page: SettingsPage) {
	val state = page.state
	if (!state.open) {
		return
	}
	Dialog(onDismissRequest = page::close,
		properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		// The window is the page's own: dark icons in its status bar by day, light ones by night
		val view = LocalView.current
		val window = (view.parent as? DialogWindowProvider)?.window
		SideEffect {
			window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !state.night }
		}
		MineTheme(state.night) {
			val colors = MaterialTheme.colorScheme
			Surface(Modifier.fillMaxSize(), color = colors.surface, contentColor = colors.onSurface) {
				Column(Modifier.systemBarsPadding()) {
					Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
						IconButton(onClick = page::close, modifier = Modifier.padding(start = 4.dp)) {
							Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.mine_back),
								tint = colors.onSurfaceVariant)
						}
						Text(stringResource(R.string.mine_menu_settings), Modifier.padding(start = 8.dp),
							style = MaterialTheme.typography.titleLarge)
					}
					Column(Modifier.verticalScroll(rememberScrollState())) {
						Units(page)
						SwitchRow(R.drawable.ic_action_volume_up, stringResource(R.string.mine_settings_voice),
							stringResource(R.string.mine_settings_voice_detail), state.voice, page::setVoice)
						SwitchRow(R.drawable.ic_map, stringResource(R.string.mine_settings_engine),
							stringResource(R.string.mine_settings_engine_detail), state.engine, page::setEngine)
						SwitchRow(R.drawable.ic_action_search_dark, stringResource(R.string.mine_settings_online),
							stringResource(R.string.mine_settings_online_detail), state.online, page::setOnline)
						if (state.online) {
							ServerRow(page)
						}
						HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
						LinkRow(R.drawable.ic_action_gdirections_dark, R.string.mine_settings_navigation, page,
							SettingsScreenType.NAVIGATION)
						LinkRow(R.drawable.ic_action_settings, R.string.mine_settings_general, page,
							SettingsScreenType.GENERAL_PROFILE)
						LinkRow(R.drawable.ic_action_history, R.string.mine_settings_history, page,
							SettingsScreenType.HISTORY_SETTINGS)
						LinkRow(R.drawable.ic_action_folder, R.string.mine_settings_storage, page,
							SettingsScreenType.DATA_STORAGE)
						HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
						LinkRow(R.drawable.ic_navigation_drawer, R.string.mine_settings_all, page,
							SettingsScreenType.MAIN_SETTINGS)
						Text(state.version, Modifier.padding(16.dp), color = colors.onSurfaceVariant,
							style = MaterialTheme.typography.labelMedium)
					}
				}
			}
		}
	}
}

/** Kilometres, or miles with feet or yards: the three that the roads of the world use. */
@Composable
private fun Units(page: SettingsPage) {
	val state = page.state
	Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
		Text(stringResource(R.string.mine_settings_units), style = MaterialTheme.typography.bodyLarge)
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			for ((units, label) in listOf(
				MetricsConstants.KILOMETERS_AND_METERS to R.string.mine_settings_units_km,
				MetricsConstants.MILES_AND_YARDS to R.string.mine_settings_units_yards,
				MetricsConstants.MILES_AND_FEET to R.string.mine_settings_units_feet)) {
				FilterChip(selected = state.units == units, onClick = { page.setUnits(units) },
					label = { Text(stringResource(label)) })
			}
		}
	}
}

@Composable
private fun SwitchRow(@DrawableRes iconId: Int, title: String, detail: String, on: Boolean, set: (Boolean) -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier.fillMaxWidth().clickable { set(!on) }.heightIn(min = 64.dp)
			.padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Spacer(Modifier.width(24.dp))
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.bodyLarge)
			Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		}
		Spacer(Modifier.width(16.dp))
		// The whole row is the switch
		Switch(checked = on, onCheckedChange = null)
	}
}

/** The server that the search online asks: its rules want an app to be able to change it without an update. */
@Composable
private fun ServerRow(page: SettingsPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().clickable { state.editingServer = true }
		.padding(start = 64.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
		Text(stringResource(R.string.mine_settings_online_server), style = MaterialTheme.typography.bodyLarge)
		Text(state.onlineServer.substringAfter("://").substringBefore('/'), color = colors.onSurfaceVariant,
			style = MaterialTheme.typography.bodyMedium)
	}
	if (state.editingServer) {
		var typed by remember { mutableStateOf(state.onlineServer) }
		val address = typed.trim()
		AlertDialog(
			onDismissRequest = { state.editingServer = false },
			title = { Text(stringResource(R.string.mine_settings_online_server)) },
			text = {
				Column {
					Text(stringResource(R.string.mine_settings_online_server_about),
						style = MaterialTheme.typography.bodyMedium)
					OutlinedTextField(value = typed, onValueChange = { typed = it },
						modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
						label = { Text(stringResource(R.string.mine_settings_online_server_address)) }, singleLine = true,
						keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done))
				}
			},
			confirmButton = {
				TextButton(onClick = { page.setOnlineServer(address) },
					enabled = address.isEmpty() || URLUtil.isNetworkUrl(address)) {
					Text(stringResource(R.string.shared_string_save))
				}
			},
			dismissButton = {
				TextButton(onClick = { state.editingServer = false }) {
					Text(stringResource(R.string.shared_string_cancel))
				}
			},
			containerColor = colors.surface
		)
	}
}

@Composable
private fun LinkRow(@DrawableRes iconId: Int, titleId: Int, page: SettingsPage, screen: SettingsScreenType) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier.fillMaxWidth().clickable { page.openScreen(screen) }.heightIn(min = 56.dp)
			.padding(horizontal = 16.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Spacer(Modifier.width(24.dp))
		Text(stringResource(titleId), style = MaterialTheme.typography.bodyLarge)
	}
}
