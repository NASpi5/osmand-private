package net.osmand.plus.mine.directions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Popping
import net.osmand.plus.mine.map.RoundButton

/** The layers of the map, the search for places along the way, and what sets the map north up again. Each takes 48 dp, for the finger. */
@Composable
fun RouteUpperButtons(buttons: RouteButtons) {
	val state = buttons.state
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Popping(state.upper) {
			Column(Modifier.padding(start = 8.dp, top = 5.dp, end = 12.dp, bottom = 8.dp)) {
				RoundButton(R.drawable.ic_action_layers, stringResource(R.string.mine_map_layers), 40.dp, colors.surface,
					colors.onSurfaceVariant, onClick = buttons.onLayers)
				if (state.hasSearch) {
					Spacer(Modifier.height(6.dp))
					RoundButton(R.drawable.ic_action_search_dark, stringResource(R.string.mine_way_search), 40.dp, colors.surface,
						colors.onSurfaceVariant, onClick = buttons.onSearch)
				}
				Popping(state.hasCompass) {
					Compass(state, Modifier.padding(top = 6.dp), buttons.onNorth)
				}
			}
		}
	}
}

/** With OsmAnd's own needle, which goes with the map as it turns. */
@Composable
private fun Compass(state: RouteButtonsState, modifier: Modifier, onClick: () -> Unit) {
	Surface(onClick, modifier.size(40.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
		Box(contentAlignment = Alignment.Center) {
			Icon(painterResource(if (state.night) R.drawable.ic_compass_manual_white else R.drawable.ic_compass_manual),
				stringResource(R.string.map_widget_compass), Modifier.graphicsLayer { rotationZ = state.turn }, tint = Color.Unspecified)
		}
	}
}

@Composable
fun RouteLocationButton(buttons: RouteButtons) {
	MineTheme(buttons.state.night) {
		val colors = MaterialTheme.colorScheme
		Popping(buttons.state.location) {
			Box(Modifier.padding(start = 8.dp, top = 8.dp, end = 16.dp, bottom = 16.dp)) {
				RoundButton(R.drawable.ic_my_location, stringResource(R.string.mine_my_location), 56.dp, colors.surface,
					colors.onSurfaceVariant, onClick = buttons.onLocation)
			}
		}
	}
}
