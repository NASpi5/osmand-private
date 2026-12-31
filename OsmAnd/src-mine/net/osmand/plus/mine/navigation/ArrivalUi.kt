package net.osmand.plus.mine.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.map.SHEET_CORNER

/** Where a trip has ended, at the foot of the map: its name in large, what the trip was like, and what there may be to do now. */
@Composable
internal fun ArrivalPage(arrival: Arrival) {
	val shown = remember { MutableTransitionState(false) }
	shown.targetState = arrival.isShown
	LaunchedEffect(shown.isIdle, shown.currentState) {
		if (shown.isIdle && !shown.currentState) {
			arrival.gone()
		}
	}
	MineTheme(arrival.night) {
		AnimatedVisibility(shown, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
			arrival.told?.let { Page(arrival, it) }
		}
	}
}

@Composable
private fun Page(arrival: Arrival, told: Arrival.Told) {
	val colors = MaterialTheme.colorScheme
	Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
		Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth(), shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER), color = colors.surface, shadowElevation = 12.dp) {
			Column(Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(vertical = 20.dp)) {
				Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
					Box(Modifier.size(48.dp).background(colorResource(R.color.mine_nav_banner), CircleShape), contentAlignment = Alignment.Center) {
						Icon(painterResource(R.drawable.mine_ic_flag), null, Modifier.size(26.dp), tint = colorResource(R.color.mine_nav_on_banner))
					}
					Column(Modifier.padding(start = 16.dp)) {
						if (told.name.isNotEmpty()) {
							Text(stringResource(R.string.mine_notice_there), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
						}
						Text(told.name.ifEmpty { stringResource(R.string.mine_notice_there) }, fontSize = 24.sp, lineHeight = 30.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
				}
				if (told.time.isNotEmpty()) {
					Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
						Figure(told.time, stringResource(R.string.mine_arrival_time), Modifier.weight(1f))
						Figure(told.distance, stringResource(R.string.mine_arrival_distance), Modifier.weight(1f))
						if (told.speed.isNotEmpty()) {
							Figure(told.speed, stringResource(R.string.mine_arrival_speed), Modifier.weight(1f))
						}
					}
				}
				Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Pill(R.drawable.mine_ic_check, stringResource(R.string.mine_arrival_done), filled = true, onClick = arrival::close)
					if (told.isByCar && !told.isOwn) {
						if (arrival.isParked) {
							Pill(R.drawable.mine_ic_check, stringResource(R.string.mine_arrival_parked), onClick = arrival::openCar)
							Pill(R.drawable.mine_ic_clock, stringResource(R.string.mine_parking_more), onClick = arrival::openCar)
						} else {
							Pill(R.drawable.mine_ic_parking, stringResource(R.string.mine_arrival_park), onClick = arrival::park)
						}
						Pill(R.drawable.mine_ic_search, stringResource(R.string.mine_arrival_car_parks), onClick = arrival::findCarPark)
					}
				}
			}
		}
	}
}

/** One of the numbers of the trip, over what it is. */
@Composable
private fun Figure(number: String, what: String, modifier: Modifier) =
	Column(modifier) {
		Text(number, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
		Text(what, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
	}
