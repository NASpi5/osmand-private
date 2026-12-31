package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.timeColor
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.privacy.noConnectionText
import net.osmand.plus.mine.search.Drive
import net.osmand.plus.mine.search.Shortcut

@Composable
fun MineTheme(night: Boolean, content: @Composable () -> Unit) {
	val base = if (night) darkColorScheme() else lightColorScheme()
	val surface = colorResource(if (night) R.color.mine_surface_dark else R.color.mine_surface_light)
	val soft = colorResource(if (night) R.color.mine_surface_variant_dark else R.color.mine_surface_variant_light)
	val grey = colorResource(if (night) R.color.mine_on_surface_variant_dark else R.color.mine_on_surface_variant_light)
	MaterialTheme(
		colorScheme = base.copy(
			primary = colorResource(if (night) R.color.mine_accent_dark else R.color.mine_accent_light),
			onPrimary = colorResource(if (night) R.color.mine_on_accent_dark else R.color.mine_on_accent_light),
			surface = surface,
			onSurface = colorResource(if (night) R.color.mine_on_surface_dark else R.color.mine_on_surface_light),
			onSurfaceVariant = grey,
			surfaceVariant = soft,
			surfaceBright = colorResource(if (night) R.color.mine_surface_bright_dark else R.color.mine_surface_bright_light),
			// Of its own the ground of a dialog and the track of a switch have some lilac in them
			surfaceContainerLowest = surface,
			surfaceContainerLow = surface,
			surfaceContainer = surface,
			surfaceContainerHigh = surface,
			surfaceContainerHighest = soft,
			outline = grey,
			outlineVariant = colorResource(if (night) R.color.mine_outline_dark else R.color.mine_outline_light),
			secondaryContainer = colorResource(
				if (night) R.color.mine_accent_soft_dark else R.color.mine_accent_soft_light),
			onSecondaryContainer = colorResource(
				if (night) R.color.mine_accent_dark else R.color.mine_accent_light),
			surfaceTint = surface
		),
		typography = LETTERS,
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
						Chips(state, screen)
					}
				}
				AnimatedVisibility(
					visible = state.isBare && state.listTitle == null && !screen.isListFull && (state.areaOffered || state.searchingArea),
					modifier = Modifier.align(Alignment.CenterHorizontally),
					enter = fadeIn() + slideInVertically { -it / 2 },
					exit = fadeOut()
				) {
					AreaPill(state, screen)
				}
				// A trip that was begun from the search page: no sheet says that its way is still looked for
				AnimatedVisibility(
					visible = state.isBare && screen.isStarting,
					modifier = Modifier.align(Alignment.CenterHorizontally),
					enter = fadeIn(),
					exit = fadeOut()
				) {
					StartingPill()
				}
				// It stays until somebody goes on with it or does not want to, or sets off on another one
				AnimatedContent(
					targetState = screen.oldTrip.takeIf { state.isBare },
					modifier = Modifier.align(Alignment.CenterHorizontally),
					transitionSpec = { fadeIn() togetherWith fadeOut() },
					label = "old trip"
				) { trip ->
					if (trip != null) {
						Strip(if (trip.to.isEmpty()) stringResource(R.string.mine_trip_old) else stringResource(R.string.mine_trip_old_to, trip.to), state.night,
							R.string.mine_trip_go_on, screen::dropOldTrip) { screen.goOn(trip) }
					}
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
				// The new engine's map has a part it cannot draw without a connection. A word with a button goes first
				AnimatedVisibility(
					visible = MapEngine.missing.value && state.notice == null,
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
	// Beside the directions a place has nothing to do with what had led to those
	val title = if (state.isBeside) state.placeTitle else state.listTitle ?: state.searchTitle ?: state.placeTitle
	Surface(
		onClick = screen::openSearch,
		modifier = Modifier
			.padding(start = 12.dp, end = 12.dp, top = 8.dp)
			.widthIn(max = 560.dp)
			.fillMaxWidth()
			.height(BAR_HEIGHT),
		shape = CircleShape,
		color = colors.surfaceBright,
		shadowElevation = 3.dp
	) {
		Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			if (title == null) {
				Logo(Modifier.size(44.dp))
			} else {
				BarButton(R.drawable.mine_ic_back, stringResource(R.string.mine_back)) { screen.backFromTitle() }
			}
			Text(
				text = title ?: stringResource(R.string.mine_search_here),
				modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
				color = if (title != null) colors.onSurface else colors.onSurfaceVariant,
				style = searchStyle,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
			if (title != null) {
				BarButton(R.drawable.mine_ic_close, stringResource(R.string.mine_clear)) { screen.clearSearch() }
			} else {
				if (screen.voice.isThere) {
					BarButton(R.drawable.mine_ic_microphone, stringResource(R.string.mine_voice_search), colors.primary) { screen.listen() }
				}
				AccountButton { screen.openMenu() }
			}
		}
	}
}

/** Our pin where Google Maps has its logo: that of the app's icon in its two blues, and at night in one that is light enough. */
@Composable
internal fun Logo(modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	Box(modifier, contentAlignment = Alignment.Center) {
		Icon(painterResource(R.drawable.mine_logo), null, tint = if (colors.surface.luminance() < 0.5f) colors.primary else Color.Unspecified)
	}
}

/** The menu, as a round account picture at the end of the bar like Google Maps. */
@Composable
private fun AccountButton(onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	IconButton(onClick = onClick) {
		Box(Modifier.size(32.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
			Icon(painterResource(R.drawable.mine_ic_person), stringResource(R.string.mine_menu), Modifier.size(20.dp),
				tint = colors.onPrimary)
		}
	}
}

@Composable
private fun BarButton(@DrawableRes iconId: Int, description: String, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
	IconButton(onClick = onClick) {
		Icon(painterResource(iconId), description, tint = tint)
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
		color = colors.surfaceBright,
		shadowElevation = 4.dp
	) {
		Row(Modifier.height(40.dp).padding(start = 14.dp, end = 18.dp),
			verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_ic_search), null, Modifier.size(18.dp), tint = colors.primary)
			Spacer(Modifier.width(8.dp))
			Text(stringResource(if (state.searchingArea) R.string.mine_searching else R.string.mine_search_area),
				color = colors.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

@Composable
private fun StartingPill() {
	val colors = MaterialTheme.colorScheme
	Surface(Modifier.padding(vertical = 6.dp), shape = CircleShape, color = colors.surfaceBright, shadowElevation = 4.dp) {
		Row(Modifier.height(40.dp).padding(start = 14.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
			CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
			Spacer(Modifier.width(10.dp))
			Text(stringResource(R.string.mine_rerouting), color = colors.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
		val context = LocalContext.current
		Text(if (MapEngine.isFetching(context)) stringResource(R.string.mine_engine_missing, stringResource(noConnectionText(context, R.string.mine_transit_offline)))
			else stringResource(R.string.mine_engine_not_fetched), Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
			color = colors.inverseOnSurface, style = MaterialTheme.typography.labelLarge, maxLines = 3,
			overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
	}
}

@Composable
private fun Chips(state: MapScreenState, screen: MapScreen) {
	Row(
		modifier = Modifier
			.horizontalScroll(rememberScrollState())
			// The shadow lies within what scrolls
			.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 3.dp),
		horizontalArrangement = Arrangement.spacedBy(6.dp)
	) {
		state.ownPlace?.let { OwnChip(it, screen.timeTo(it), state.night) { screen.goTo(it) } }
		MapCategory.entries.forEach { category ->
			Chip(stringResource(category.titleId), category.iconId) { screen.showCategory(category) }
		}
		Chip(stringResource(R.string.mine_more), R.drawable.mine_ic_more) { screen.openKinds() }
	}
}

/** Home or work, with how long it takes to get there, in the colour of the traffic where that is known. */
@Composable
private fun OwnChip(place: Shortcut, way: Drive?, night: Boolean, onClick: () -> Unit) {
	val time = way?.let { tripTime(LocalContext.current, it.seconds) }
	Chip(place.title, place.iconId, time, if (way?.load == null) MaterialTheme.colorScheme.onSurfaceVariant else colorResource(timeColor(way.load, night)), onClick)
}

/** [more]: a word behind the title. */
@Composable
private fun Chip(title: String, @DrawableRes iconId: Int, more: String? = null, moreColor: Color = Color.Unspecified, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, shape = CircleShape, color = colors.surfaceBright, shadowElevation = 2.dp) {
		Row(
			modifier = Modifier.height(36.dp).padding(start = 10.dp, end = 16.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			Icon(painterResource(iconId), null, Modifier.size(18.dp), tint = colors.onSurface)
			Spacer(Modifier.width(8.dp))
			Text(title, color = colors.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
			if (more != null) {
				Text(more, Modifier.padding(start = 6.dp), color = moreColor, style = MaterialTheme.typography.labelLarge, maxLines = 1)
			}
		}
	}
}

/** Of the bar that leads to the search, and of the field that is typed into. */
internal val BAR_HEIGHT = 48.dp
internal val searchStyle: TextStyle
	@Composable get() = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = 0.sp)
