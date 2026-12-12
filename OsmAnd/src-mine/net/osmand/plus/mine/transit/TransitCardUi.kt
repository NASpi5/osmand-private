package net.osmand.plus.mine.transit

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import java.util.Date
import java.util.Locale

/** TfL's journeys like Google Maps lists them: times, duration, the lines in order, where to board. */
@Composable
fun TransitCardUi(planner: TransitPlanner) {
	val state = planner.state
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Surface(color = colors.surface, contentColor = colors.onSurface) {
			Column(Modifier.fillMaxWidth()) {
				TimeMenu(planner)
				val error = state.error
				when {
					state.loading && state.journeys.isEmpty() -> Status(stringResource(R.string.mine_transit_loading), null)
					state.journeys.isEmpty() && error != null -> Status(error) { planner.load() }
					else -> state.journeys.forEachIndexed { index, journey ->
						if (index > 0) {
							HorizontalDivider(Modifier.padding(start = 16.dp), color = colors.outlineVariant)
						}
						JourneyRow(journey, index == state.selected, index == state.selected && state.expanded) {
							planner.select(index)
						}
					}
				}
				Text(stringResource(R.string.mine_transit_attribution), style = MaterialTheme.typography.labelSmall,
					color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp))
			}
		}
	}
}

/** "Leave now", and what else there is to choose: a time to leave or to arrive at. */
@Composable
private fun TimeMenu(planner: TransitPlanner) {
	var open by remember { mutableStateOf(false) }
	val time = planner.state.time
	val at = time.at
	val label = when {
		at == null -> stringResource(R.string.mine_transit_now)
		time.arriving -> stringResource(R.string.mine_transit_arrive_by) + " " + timeAndDay(at)
		else -> stringResource(R.string.mine_transit_depart_at) + " " + timeAndDay(at)
	}
	Box(Modifier.padding(start = 4.dp, top = 4.dp)) {
		TextButton(onClick = { open = true }) {
			Text(label)
			Icon(painterResource(R.drawable.ic_action_arrow_drop_down), null, Modifier.size(20.dp))
		}
		DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
			TimeChoice(R.string.mine_transit_now) {
				open = false
				planner.travel(TripTime.NOW)
			}
			TimeChoice(R.string.mine_transit_depart_at) {
				open = false
				planner.askTime(arriving = false)
			}
			TimeChoice(R.string.mine_transit_arrive_by) {
				open = false
				planner.askTime(arriving = true)
			}
		}
	}
}

@Composable
private fun TimeChoice(@StringRes title: Int, onClick: () -> Unit) {
	DropdownMenuItem(text = { Text(stringResource(title)) }, onClick = onClick)
}

/** "18:30", or "Sun, 18:30" when that is not today. */
@Composable
private fun timeAndDay(at: Date): String {
	val day = if (DateUtils.isToday(at.time)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
	return DateUtils.formatDateTime(LocalContext.current, at.time, DateUtils.FORMAT_SHOW_TIME or day)
}

/** Finding journeys (with a spinner), or why there are none (with a retry). */
@Composable
private fun Status(text: String, retry: (() -> Unit)?) {
	Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
		if (retry == null) {
			CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
			Spacer(Modifier.width(12.dp))
		}
		Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
		if (retry != null) {
			TextButton(onClick = retry) { Text(stringResource(R.string.mine_transit_retry)) }
		}
	}
}

@Composable
private fun JourneyRow(journey: Journey, selected: Boolean, expanded: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val context = LocalContext.current
	val clock = remember(context) { DateFormat.getTimeFormat(context) }
	val time = { date: Date -> clock.format(date) }
	Column(
		Modifier
			.fillMaxWidth()
			.background(if (selected) colors.primary.copy(alpha = SELECTED_ALPHA) else Color.Transparent)
			.clickable(onClick = onClick)
			.padding(horizontal = 16.dp, vertical = 12.dp)
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Text("${time(journey.departure)} – ${time(journey.arrival)}", Modifier.weight(1f),
				style = MaterialTheme.typography.bodyLarge)
			Text(duration(journey.minutes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
				color = if (selected) colors.primary else colors.onSurface)
		}
		Spacer(Modifier.height(8.dp))
		LegChips(journey)
		Spacer(Modifier.height(6.dp))
		val ride = journey.firstRide
		val parts = ArrayList<String>()
		if (journey.disrupted) {
			parts.add(stringResource(R.string.mine_transit_disrupted))
		}
		if (ride != null) {
			parts.add(stringResource(R.string.mine_transit_from, time(ride.departure), ride.from))
		}
		journey.fare?.let { parts.add(String.format(Locale.UK, "£%.2f", it / 100.0)) }
		Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, maxLines = 2,
			overflow = TextOverflow.Ellipsis, color = if (journey.disrupted) colors.error else colors.onSurfaceVariant)
		if (expanded) {
			LegList(journey, time)
		}
	}
}

/** The walks and lines in order, like a strip of tickets. */
@Composable
private fun LegChips(journey: Journey) {
	val colors = MaterialTheme.colorScheme
	Row(
		Modifier.horizontalScroll(rememberScrollState()),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(4.dp)
	) {
		journey.legs.forEachIndexed { index, leg ->
			if (index > 0) {
				Text("›", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
			}
			if (leg.isWalk) {
				Icon(painterResource(R.drawable.ic_action_pedestrian_dark), null, Modifier.size(18.dp),
					tint = colors.onSurfaceVariant)
				Text(leg.minutes.toString(), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
			} else {
				Icon(painterResource(modeIcon(leg.mode)), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
				LineBadge(leg.lineName ?: leg.mode, TflColors.of(leg))
			}
		}
	}
}

/** A line's name or a bus number on the line's colour. */
@Composable
internal fun LineBadge(name: String, color: Int) {
	Box(
		Modifier
			.background(Color(color), RoundedCornerShape(4.dp))
			.padding(horizontal = 6.dp, vertical = 2.dp)
	) {
		Text(name, color = Color(TflColors.textOn(color)), style = MaterialTheme.typography.labelLarge, maxLines = 1)
	}
}

/** Each leg with its time, a bar in the line's colour, where to board and how long. */
@Composable
private fun LegList(journey: Journey, time: (Date) -> String) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.padding(top = 12.dp)) {
		journey.legs.forEach { leg ->
			Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
				Text(time(leg.departure), Modifier.width(TIME_WIDTH.dp).padding(top = 2.dp),
					style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
				Box(
					Modifier
						.padding(vertical = 2.dp)
						.width(if (leg.isWalk) 2.dp else 4.dp)
						.fillMaxHeight()
						.background(Color(TflColors.of(leg)), RoundedCornerShape(2.dp))
				)
				Column(Modifier.padding(start = 12.dp, bottom = 12.dp)) {
					if (leg.isWalk) {
						Text(stringResource(R.string.mine_transit_walk, leg.minutes), style = MaterialTheme.typography.bodyMedium)
						if (leg.summary.isNotEmpty()) {
							Text(leg.summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
						}
					} else {
						Text(leg.from, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
						Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
							LineBadge(leg.lineName ?: leg.mode, TflColors.of(leg))
							leg.direction?.let {
								Text(stringResource(R.string.mine_transit_towards, it), Modifier.padding(start = 8.dp),
									style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
							}
						}
						Text(
							if (leg.stops == 1) stringResource(R.string.mine_transit_one_stop, leg.minutes)
							else stringResource(R.string.mine_transit_stops, leg.stops, leg.minutes),
							style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
						if (leg.disrupted) {
							Text(stringResource(R.string.mine_transit_disrupted), style = MaterialTheme.typography.bodySmall,
								color = colors.error)
						}
					}
				}
			}
		}
		Row(verticalAlignment = Alignment.CenterVertically) {
			Text(time(journey.arrival), Modifier.width(TIME_WIDTH.dp), style = MaterialTheme.typography.bodySmall,
				color = colors.onSurfaceVariant)
			Box(Modifier.size(10.dp).background(colors.onSurface, CircleShape))
			Text(journey.legs.last().to, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
				fontWeight = FontWeight.SemiBold)
		}
	}
}

@DrawableRes
private fun modeIcon(mode: String): Int = when (mode) {
	"bus", "coach" -> R.drawable.ic_action_bus_dark
	"tram" -> R.drawable.ic_action_transport_tram
	"tube", "dlr" -> R.drawable.ic_action_subway
	else -> R.drawable.ic_action_train
}

@Composable
private fun duration(minutes: Int): String =
	if (minutes < 60) stringResource(R.string.mine_transit_minutes, minutes)
	else stringResource(R.string.mine_transit_hours, minutes / 60, minutes % 60)

private const val SELECTED_ALPHA = 0.06f
private const val TIME_WIDTH = 56
