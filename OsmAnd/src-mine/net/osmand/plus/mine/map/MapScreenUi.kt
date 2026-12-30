package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.render.RenderingIcons

@Composable
fun MineTheme(night: Boolean, content: @Composable () -> Unit) {
	val base = if (night) darkColorScheme() else lightColorScheme()
	val surface = colorResource(if (night) R.color.mine_surface_dark else R.color.mine_surface_light)
	MaterialTheme(
		colorScheme = base.copy(
			primary = colorResource(if (night) R.color.mine_accent_dark else R.color.mine_accent_light),
			onPrimary = colorResource(if (night) R.color.mine_on_accent_dark else R.color.mine_on_accent_light),
			surface = surface,
			onSurface = colorResource(if (night) R.color.mine_on_surface_dark else R.color.mine_on_surface_light),
			onSurfaceVariant = colorResource(
				if (night) R.color.mine_on_surface_variant_dark else R.color.mine_on_surface_variant_light),
			surfaceVariant = colorResource(
				if (night) R.color.mine_surface_variant_dark else R.color.mine_surface_variant_light),
			outlineVariant = colorResource(if (night) R.color.mine_outline_dark else R.color.mine_outline_light),
			secondaryContainer = colorResource(
				if (night) R.color.mine_accent_soft_dark else R.color.mine_accent_soft_light),
			onSecondaryContainer = colorResource(
				if (night) R.color.mine_accent_dark else R.color.mine_accent_light),
			surfaceTint = surface
		),
		content = content
	)
}

@Composable
fun MapTopBar(state: MapScreenState, screen: MapScreen) {
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
		.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
	MineTheme(state.night) {
		AnimatedVisibility(
			visible = state.barVisible,
			enter = slideInVertically { -it } + fadeIn(),
			exit = slideOutVertically { -it } + fadeOut()
		) {
			Column(Modifier.fillMaxWidth().windowInsetsPadding(insets)) {
				val top = insets.getTop(LocalDensity.current)
				Column(Modifier.fillMaxWidth().onSizeChanged { state.barFoot = top + it.height }) {
					SearchBar(state, screen)
					AnimatedVisibility(visible = state.chipsVisible && !screen.isListFull, enter = fadeIn(), exit = fadeOut()) {
						Chips(screen)
					}
				}
				AnimatedVisibility(
					visible = state.layersVisible && !screen.isListFull && (state.areaOffered || state.searchingArea),
					modifier = Modifier.align(Alignment.CenterHorizontally),
					enter = fadeIn() + slideInVertically { -it / 2 },
					exit = fadeOut()
				) {
					AreaPill(state, screen)
				}
				AnimatedContent(
					targetState = state.notice,
					modifier = Modifier.align(Alignment.CenterHorizontally),
					transitionSpec = { fadeIn() togetherWith fadeOut() },
					label = "notice"
				) { notice ->
					if (notice != null) {
						NoticeStrip(notice, state.night) { state.notice = null }
					}
				}
				// The new engine's map has a part it cannot draw without a connection
				AnimatedVisibility(
					visible = MapEngine.missing.value,
					modifier = Modifier.align(Alignment.CenterHorizontally),
					enter = fadeIn(),
					exit = fadeOut()
				) {
					MissingPill()
				}
			}
		}
	}
}

@Composable
private fun SearchBar(state: MapScreenState, screen: MapScreen) {
	val colors = MaterialTheme.colorScheme
	val title = state.searchTitle ?: state.placeTitle
	Surface(
		onClick = screen::openSearch,
		modifier = Modifier
			.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
			.widthIn(max = 560.dp)
			.fillMaxWidth()
			.height(56.dp),
		shape = CircleShape,
		color = colors.surface,
		shadowElevation = 6.dp
	) {
		Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			if (title == null) {
				// Our pin where Google Maps has its logo
				Icon(painterResource(R.drawable.mine_icon_foreground), null, Modifier.size(48.dp), tint = colors.primary)
			} else {
				BarButton(R.drawable.ic_arrow_back, stringResource(R.string.mine_back)) { screen.backFromTitle() }
			}
			Text(
				text = title ?: stringResource(R.string.mine_search_here),
				modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
				color = if (title != null) colors.onSurface else colors.onSurfaceVariant,
				style = MaterialTheme.typography.bodyLarge,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			if (title != null) {
				BarButton(R.drawable.ic_action_close, stringResource(R.string.mine_clear)) { screen.clearSearch() }
			} else {
				if (screen.voice.isThere) {
					BarButton(R.drawable.ic_action_micro_dark, stringResource(R.string.mine_voice_search)) { screen.voice.listen() }
				}
				AccountButton { screen.openMenu() }
			}
		}
	}
}

/** The menu, as a round account picture at the end of the bar like Google Maps. */
@Composable
private fun AccountButton(onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	IconButton(onClick = onClick) {
		Box(Modifier.size(32.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
			Icon(painterResource(R.drawable.ic_action_user), stringResource(R.string.mine_menu), Modifier.size(20.dp),
				tint = colors.onPrimary)
		}
	}
}

@Composable
private fun BarButton(@DrawableRes iconId: Int, description: String, onClick: () -> Unit) {
	IconButton(onClick = onClick) {
		Icon(painterResource(iconId), description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}

@Composable
private fun AreaPill(state: MapScreenState, screen: MapScreen) {
	val colors = MaterialTheme.colorScheme
	Surface(
		onClick = { screen.searchArea() },
		modifier = Modifier.padding(vertical = 6.dp),
		enabled = !state.searchingArea,
		shape = CircleShape,
		color = colors.surface,
		shadowElevation = 4.dp
	) {
		Row(Modifier.height(40.dp).padding(start = 14.dp, end = 18.dp),
			verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.ic_action_search_dark), null, Modifier.size(18.dp), tint = colors.primary)
			Spacer(Modifier.width(8.dp))
			Text(stringResource(if (state.searchingArea) R.string.mine_searching else R.string.mine_search_area),
				color = colors.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

/**
 * Why a part of the new engine's map is blank, in a dark strip under the search bar. It is in the middle and
 * no wider than leaves the layers button beside it free.
 */
@Composable
private fun MissingPill() {
	val colors = MaterialTheme.colorScheme
	Surface(
		modifier = Modifier.padding(horizontal = 68.dp, vertical = 6.dp),
		shape = CircleShape,
		color = colors.inverseSurface,
		shadowElevation = 4.dp
	) {
		Text(stringResource(R.string.mine_engine_missing), Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
			color = colors.inverseOnSurface, style = MaterialTheme.typography.labelLarge, maxLines = 3,
			overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
	}
}

@Composable
private fun Chips(screen: MapScreen) {
	Row(
		modifier = Modifier
			.horizontalScroll(rememberScrollState())
			.padding(start = 12.dp, end = 12.dp, bottom = 2.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp)
	) {
		MapCategory.entries.forEach { category ->
			Chip(stringResource(category.titleId), RenderingIcons.getBigIconResourceId(category.iconKey)) { screen.showCategory(category) }
		}
		Chip(stringResource(R.string.mine_more), R.drawable.ic_overflow_menu_white) { screen.openKinds() }
	}
}

/** [iconId]: 0 for none. */
@Composable
private fun Chip(title: String, @DrawableRes iconId: Int, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, shape = CircleShape, color = colors.surface, shadowElevation = 2.dp) {
		Row(
			modifier = Modifier.height(36.dp).padding(horizontal = 12.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			if (iconId != 0) {
				Icon(painterResource(iconId), null, Modifier.size(18.dp), tint = colors.primary)
				Spacer(Modifier.width(6.dp))
			}
			Text(title, color = colors.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

@Composable
fun MapLayersButton(state: MapScreenState, screen: MapScreen) {
	MineTheme(state.night) {
		Popping(state.layersVisible) {
			Box(Modifier.padding(4.dp)) {
				RoundButton(R.drawable.ic_action_layers, stringResource(R.string.mine_map_layers), 44.dp,
					MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurfaceVariant,
					onClick = { screen.openLayers() })
			}
		}
	}
}

@Composable
fun MapRoundButtons(state: MapScreenState, screen: MapScreen) {
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Column(Modifier.padding(8.dp)) {
			Popping(state.locationVisible && !screen.isListUp) {
				val tint by animateColorAsState(
					if (state.locationCurrent && state.followingLocation) colors.primary else colors.onSurfaceVariant,
					label = "location")
				Box(Modifier.padding(bottom = if (state.directionsVisible || state.routeSearchVisible) 12.dp else 0.dp)) {
					RoundButton(
						when {
							!state.locationKnown -> R.drawable.ic_action_location_off
							// A compass: the map turns with the phone
							state.turnsWithPhone -> R.drawable.ic_action_explore
							else -> R.drawable.ic_my_location
						},
						stringResource(R.string.mine_my_location), 56.dp, colors.surface, tint,
						onClick = { screen.goToMyLocation() })
				}
			}
			Popping(state.wholeRouteVisible) {
				val tint by animateColorAsState(if (screen.isWholeTrip) colors.primary else colors.onSurfaceVariant, label = "whole route")
				Box(Modifier.padding(bottom = if (state.routeSearchVisible) 12.dp else 0.dp)) {
					RoundButton(R.drawable.ic_action_route_distance, stringResource(R.string.mine_trip_whole), 56.dp, colors.surface, tint, onClick = { screen.showWholeTrip() })
				}
			}
			Popping(state.directionsVisible && !screen.isListUp) {
				RoundButton(R.drawable.ic_action_gdirections_dark, stringResource(R.string.mine_directions),
					56.dp, colors.primary, colors.onPrimary, onClick = { screen.openDirections() })
			}
			Popping(state.routeSearchVisible) {
				RoundButton(R.drawable.ic_action_search_dark, stringResource(R.string.mine_way_search),
					56.dp, colors.surface, colors.onSurfaceVariant, onClick = { screen.openRouteSearch() })
			}
		}
	}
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
internal fun RoundButton(@DrawableRes iconId: Int, description: String, size: Dp,
	background: Color, tint: Color, onClick: () -> Unit) {
	Surface(onClick = onClick, modifier = Modifier.size(size), shape = CircleShape,
		color = background, shadowElevation = 4.dp) {
		Box(contentAlignment = Alignment.Center) {
			Icon(painterResource(iconId), description, tint = tint)
		}
	}
}
