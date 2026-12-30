package net.osmand.plus.mine.directions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.LayersButton
import net.osmand.plus.mine.map.LocationButton
import net.osmand.plus.mine.map.MapLocation
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.NorthButton
import net.osmand.plus.mine.map.Popping
import net.osmand.plus.mine.map.RoundButton

/** The layers of the map, the search for places along the way, and what sets the map north up again. */
@Composable
fun RouteUpperButtons(buttons: RouteButtons) {
	val state = buttons.state
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Popping(state.upper) {
			Column(Modifier.padding(start = 8.dp, top = 8.dp, end = 14.dp, bottom = 8.dp)) {
				LayersButton(buttons.map.hasLayer, buttons.onLayers)
				if (state.hasSearch) {
					Spacer(Modifier.height(8.dp))
					RoundButton(R.drawable.mine_ic_search, stringResource(R.string.mine_way_search), 40.dp, colors.surfaceBright, colors.onSurface, buttons.onSearch)
				}
				Popping(state.hasCompass) {
					NorthButton({ state.turn }, Modifier.padding(top = 8.dp), onClick = buttons.onNorth)
				}
			}
		}
	}
}

@Composable
fun RouteLocationButton(buttons: RouteButtons) {
	MineTheme(buttons.state.night) {
		Popping(buttons.state.location) {
			Box(Modifier.padding(start = 8.dp, top = 8.dp, end = 16.dp, bottom = 16.dp)) {
				// This map shows the way: it goes to the phone and does not stay with it
				val location = buttons.map.location
				LocationButton(if (location == MapLocation.UNKNOWN || location == MapLocation.PAST) location else MapLocation.AWAY, buttons.onLocation)
			}
		}
	}
}
