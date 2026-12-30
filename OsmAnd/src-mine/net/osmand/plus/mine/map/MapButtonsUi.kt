package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.osmand.plus.R

/** What the map can show besides, and under it, while the map is turned or leans back, what sets it right again. */
@Composable
fun MapLayersButton(state: MapScreenState, screen: MapScreen) {
	MineTheme(state.night) {
		Column(Modifier.padding(start = 8.dp, top = 8.dp, end = 6.dp, bottom = 8.dp)) {
			Popping(state.layersVisible) { LayersButton(state.hasLayer, screen::openLayers) }
			Popping(state.compassVisible) {
				NorthButton({ state.turn }, Modifier.padding(top = if (state.layersVisible) 8.dp else 0.dp), screen::chooseTurning, screen::turnNorth)
			}
		}
	}
}

/** The location and the directions. On a trip its whole route and the search along that, which are round as all that is there. */
@Composable
fun MapRoundButtons(state: MapScreenState, screen: MapScreen) {
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Column(Modifier.padding(8.dp)) {
			Popping(state.locationVisible && !screen.isListUp) {
				Box(Modifier.padding(bottom = if (state.directionsVisible || state.routeSearchVisible) 16.dp else 0.dp)) {
					LocationButton(state.location, screen::goToMyLocation)
				}
			}
			Popping(state.wholeRouteVisible) {
				val tint by animateColorAsState(if (screen.isWholeTrip) colors.primary else colors.onSurface, label = "whole route")
				Box(Modifier.padding(bottom = if (state.routeSearchVisible) 12.dp else 0.dp)) {
					RoundButton(R.drawable.mine_ic_route, stringResource(R.string.mine_trip_whole), ON_TRIP, colors.surfaceBright, tint, onClick = { screen.showWholeTrip() })
				}
			}
			Popping(state.directionsVisible && !screen.isListUp) {
				MapButton(stringResource(R.string.mine_directions), SQUARE, SQUARE_SHAPE, colors.primary, onClick = { screen.openDirections() }) {
					Icon(painterResource(R.drawable.mine_ic_directions), null, tint = colors.onPrimary)
				}
			}
			Popping(state.routeSearchVisible) {
				RoundButton(R.drawable.mine_ic_search, stringResource(R.string.mine_way_search), ON_TRIP, colors.surfaceBright, colors.onSurface,
					onClick = { screen.openRouteSearch() })
			}
		}
	}
}

/** [isOn]: the map shows more than it does by itself. */
@Composable
internal fun LayersButton(isOn: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	RoundButton(R.drawable.mine_ic_layers, stringResource(R.string.mine_map_layers), DISC, if (isOn) colors.secondaryContainer else colors.surfaceBright,
		if (isOn) colors.primary else colors.onSurface, onClick = onClick)
}

/** The needle goes with the map as it turns. A long press asks what is to turn the map. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NorthButton(turn: () -> Float, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
	Surface(modifier.size(DISC), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceBright, shadowElevation = 2.dp) {
		Box(Modifier.clip(CircleShape).combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick), contentAlignment = Alignment.Center) {
			Icon(painterResource(R.drawable.mine_ic_north), stringResource(R.string.map_widget_compass), Modifier.graphicsLayer { rotationZ = turn() },
				tint = Color.Unspecified)
		}
	}
}

/** Its sign tells what is known of the location, and what a tap does: go there, turn the map with the phone, or let go of that. */
@Composable
internal fun LocationButton(location: MapLocation, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val background by animateColorAsState(if (location == MapLocation.TURNING) colors.secondaryContainer else colors.surfaceBright, label = "location")
	MapButton(stringResource(R.string.mine_my_location), SQUARE, SQUARE_SHAPE, background, onClick) {
		Crossfade(location, label = "location sign") { shown ->
			Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
				when (shown) {
					MapLocation.UNKNOWN -> Icon(painterResource(R.drawable.mine_ic_cross_hair), null, tint = colors.onSurfaceVariant)
					MapLocation.PAST -> LocationDot(colors.onSurfaceVariant, colors.surfaceBright)
					MapLocation.AWAY -> LocationDot(colors.primary, colors.surfaceBright)
					MapLocation.HERE -> Icon(painterResource(R.drawable.mine_ic_compass), null, tint = colors.onSurface)
					MapLocation.TURNING -> Icon(painterResource(R.drawable.mine_ic_compass_full), null, tint = colors.primary)
				}
			}
		}
	}
}

/** The location as it is on the map: a dot with an edge, in a paler disc. */
@Composable
private fun LocationDot(color: Color, edge: Color) = Canvas(Modifier.size(32.dp)) {
	drawCircle(color.copy(alpha = 0.14f))
	drawCircle(edge, 7.4.dp.toPx())
	drawCircle(color, 5.3.dp.toPx())
}

@Composable
internal fun Popping(visible: Boolean, content: @Composable () -> Unit) {
	AnimatedVisibility(
		visible = visible,
		enter = scaleIn(initialScale = 0.6f) + fadeIn(),
		exit = scaleOut(targetScale = 0.6f) + fadeOut()
	) {
		content()
	}
}

@Composable
internal fun RoundButton(@DrawableRes iconId: Int, description: String, size: Dp, background: Color, tint: Color, onClick: () -> Unit) =
	MapButton(description, size, CircleShape, background, onClick) { Icon(painterResource(iconId), null, tint = tint) }

/** One that lies over the map. */
@Composable
private fun MapButton(description: String, size: Dp, shape: Shape, background: Color, onClick: () -> Unit, sign: @Composable () -> Unit) {
	Surface(onClick = onClick, modifier = Modifier.size(size).semantics { contentDescription = description }, shape = shape, color = background,
		shadowElevation = if (size > DISC) 3.dp else 2.dp) {
		Box(contentAlignment = Alignment.Center) { sign() }
	}
}

private val DISC = 40.dp
private val SQUARE = 48.dp
private val SQUARE_SHAPE = RoundedCornerShape(16.dp)
private val ON_TRIP = 56.dp
