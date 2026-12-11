package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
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
				SearchBar(state, screen)
				AnimatedVisibility(visible = state.chipsVisible, enter = fadeIn(), exit = fadeOut()) {
					Chips(state, screen)
				}
			}
		}
	}
}

@Composable
private fun SearchBar(state: MapScreenState, screen: MapScreen) {
	val category = state.category
	Surface(
		onClick = screen::openSearch,
		modifier = Modifier
			.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
			.widthIn(max = 560.dp)
			.fillMaxWidth()
			.height(56.dp),
		shape = CircleShape,
		color = MaterialTheme.colorScheme.surface,
		shadowElevation = 6.dp
	) {
		Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			IconButton(onClick = { screen.openMenu() }) {
				Icon(painterResource(R.drawable.ic_navigation_drawer), stringResource(R.string.mine_menu),
					tint = MaterialTheme.colorScheme.onSurfaceVariant)
			}
			Text(
				text = stringResource(category?.titleId ?: R.string.mine_search_here),
				modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
				color = if (category != null) MaterialTheme.colorScheme.onSurface
				else MaterialTheme.colorScheme.onSurfaceVariant,
				style = MaterialTheme.typography.bodyLarge,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			if (category != null) {
				IconButton(onClick = { screen.clearCategory() }) {
					Icon(painterResource(R.drawable.ic_action_close), stringResource(R.string.mine_clear),
						tint = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			} else {
				Icon(painterResource(R.drawable.ic_action_search_dark), null,
					modifier = Modifier.padding(end = 12.dp),
					tint = MaterialTheme.colorScheme.onSurfaceVariant)
			}
		}
	}
}

@Composable
private fun Chips(state: MapScreenState, screen: MapScreen) {
	Row(
		modifier = Modifier
			.horizontalScroll(rememberScrollState())
			.padding(start = 12.dp, end = 12.dp, bottom = 2.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp)
	) {
		MapCategory.entries.forEach { category ->
			Chip(category, selected = state.category == category) { screen.toggleCategory(category) }
		}
	}
}

@Composable
private fun Chip(category: MapCategory, selected: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val background by animateColorAsState(if (selected) colors.primary else colors.surface, label = "chip")
	val foreground = if (selected) colors.onPrimary else colors.onSurface
	val iconId = RenderingIcons.getBigIconResourceId(category.iconKey)
	Surface(onClick = onClick, shape = CircleShape, color = background, shadowElevation = 2.dp) {
		Row(
			modifier = Modifier.height(36.dp).padding(horizontal = 12.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			if (iconId != 0) {
				Icon(painterResource(iconId), null, Modifier.size(18.dp),
					tint = if (selected) foreground else colors.primary)
				Spacer(Modifier.width(6.dp))
			}
			Text(stringResource(category.titleId), color = foreground,
				style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

@Composable
fun MapLayersButton(state: MapScreenState, screen: MapScreen) {
	MineTheme(state.night) {
		Popping(state.chipsVisible) {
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
			Popping(state.locationVisible) {
				val tint by animateColorAsState(
					if (state.locationKnown && state.followingLocation) colors.primary else colors.onSurfaceVariant,
					label = "location")
				Box(Modifier.padding(bottom = if (state.directionsVisible) 12.dp else 0.dp)) {
					RoundButton(
						if (state.locationKnown) R.drawable.ic_action_my_location else R.drawable.ic_action_location_off,
						stringResource(R.string.mine_my_location), 56.dp, colors.surface, tint,
						onClick = { screen.goToMyLocation() })
				}
			}
			Popping(state.directionsVisible) {
				RoundButton(R.drawable.ic_action_gdirections_dark, stringResource(R.string.mine_directions),
					56.dp, colors.primary, colors.onPrimary, onClick = { screen.openDirections() })
			}
		}
	}
}

@Composable
private fun Popping(visible: Boolean, content: @Composable () -> Unit) {
	AnimatedVisibility(
		visible = visible,
		enter = scaleIn(initialScale = 0.6f) + fadeIn(),
		exit = scaleOut(targetScale = 0.6f) + fadeOut()
	) {
		content()
	}
}

@Composable
private fun RoundButton(@DrawableRes iconId: Int, description: String, size: Dp,
	background: Color, tint: Color, onClick: () -> Unit) {
	Surface(onClick = onClick, modifier = Modifier.size(size), shape = CircleShape,
		color = background, shadowElevation = 4.dp) {
		Box(contentAlignment = Alignment.Center) {
			Icon(painterResource(iconId), description, tint = tint)
		}
	}
}
