package net.osmand.plus.mine.directions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.settings.backend.ApplicationMode

/** The whole screen, one list. There is no button to save: to close it is enough. */
@Composable
fun WayOptionsUi(options: WayOptions) {
	val mode = options.mode ?: return
	Dialog(onDismissRequest = { options.close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		// The window is the page's own: dark icons in its status bar by day, light ones by night
		val view = LocalView.current
		val window = (view.parent as? DialogWindowProvider)?.window
		SideEffect {
			window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !options.night }
		}
		MineTheme(options.night) {
			val colors = MaterialTheme.colorScheme
			Surface(Modifier.fillMaxSize(), color = colors.surface, contentColor = colors.onSurface) {
				Column(Modifier.systemBarsPadding()) {
					Box(Modifier.fillMaxWidth().height(56.dp)) {
						IconButton(onClick = { options.close() }, modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) {
							Icon(painterResource(R.drawable.mine_ic_close), stringResource(R.string.mine_close), tint = colors.onSurfaceVariant)
						}
						Text(stringResource(R.string.mine_way_options), Modifier.align(Alignment.Center), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
					}
					Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
						Text(tripsBy(mode), Modifier.padding(start = SIDE, end = SIDE, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
						options.questions.forEach { question -> Question(question) { options.choose(it, question) } }
						options.switches.forEach { OptionRow(it) { options.turn(it) } }
						HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
						Column(Modifier.fillMaxWidth().clickable(onClick = options::openMore).padding(horizontal = SIDE, vertical = 12.dp)) {
							Text(stringResource(R.string.mine_options_more), style = MaterialTheme.typography.bodyLarge)
							Text(stringResource(R.string.mine_options_more_about), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
						}
					}
				}
			}
		}
	}
}

/** What all of this is for. */
@Composable
private fun tripsBy(mode: ApplicationMode): String = when (mode) {
	ApplicationMode.CAR -> stringResource(R.string.mine_options_by_car)
	ApplicationMode.BICYCLE -> stringResource(R.string.mine_options_by_bicycle)
	ApplicationMode.PEDESTRIAN -> stringResource(R.string.mine_options_on_foot)
	else -> stringResource(R.string.mine_options_by_profile, mode.toHumanString())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Question(question: WayQuestions, onChoose: (WayOption) -> Unit) {
	Column(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 8.dp)) {
		Text(question.title, style = MaterialTheme.typography.bodyLarge)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			question.answers.forEach { answer ->
				FilterChip(selected = answer.isOn, onClick = { onChoose(answer) }, label = { Text(answer.title) })
			}
		}
	}
}

@Composable
private fun OptionRow(option: WayOption, onTurn: () -> Unit) {
	Row(Modifier.fillMaxWidth().toggleable(option.isOn, role = Role.Switch) { onTurn() }.heightIn(min = 48.dp).padding(horizontal = SIDE, vertical = 6.dp),
		verticalAlignment = Alignment.CenterVertically) {
		Column(Modifier.weight(1f)) {
			Text(option.title, style = MaterialTheme.typography.bodyLarge)
			option.about?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
		}
		Spacer(Modifier.width(16.dp))
		// The whole row is the switch
		Switch(checked = option.isOn, onCheckedChange = null)
	}
}

/** What the ways keep away from now. A tap on one of them, and they no longer do. One that the way there is does not keep to has a sign for that. */
@Composable
internal fun AvoidedChips(options: WayOptions, modifier: Modifier = Modifier) {
	Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
		options.avoided.forEach { option ->
			InputChip(selected = option.isHeeded, onClick = { options.allow(option) }, label = { Text(option.title, maxLines = 1) },
				leadingIcon = if (option.isHeeded) null else {
					{ Icon(painterResource(R.drawable.mine_ic_alert), stringResource(R.string.mine_options_unheeded_here), Modifier.size(InputChipDefaults.IconSize)) }
				},
				trailingIcon = { Icon(painterResource(R.drawable.mine_ic_close), stringResource(R.string.mine_options_drop), Modifier.size(InputChipDefaults.IconSize)) })
		}
	}
}

private val SIDE = 20.dp
