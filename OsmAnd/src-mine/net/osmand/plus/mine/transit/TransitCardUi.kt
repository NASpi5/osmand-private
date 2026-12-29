package net.osmand.plus.mine.transit

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.Trouble
import net.osmand.plus.mine.directions.bigTime
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import java.util.Date
import java.util.TimeZone

/**
 * The journeys as Google Maps lists them: how long each takes in large, when one sets off and is there, the lines, and in how many
 * minutes the first ride leaves. A tap on one brings its page.
 */
@Composable
fun TransitCardUi(planner: TransitPlanner) {
	val state = planner.state
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Surface(Modifier.onSizeChanged { planner.resized() }, color = colors.surface, contentColor = colors.onSurface) {
			Column(Modifier.fillMaxWidth()) {
				if (state.isOffered) {
					Offer(planner)
					return@Column
				}
				val opened = state.selected
				if (state.isOpened && opened != null) {
					JourneyPage(opened, planner)
					Source(planner)
					return@Column
				}
				TimeRow(planner)
				if (state.choices.any { it.journey.isUnsure }) {
					val isChangeUnsure = state.choices.any { it.journey.isChangeUnsure }
					Text(stringResource(if (isChangeUnsure) R.string.mine_transit_unsure_changes else R.string.mine_transit_unsure), Modifier.padding(start = SIDE, end = SIDE, bottom = 8.dp),
						style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
				}
				val trouble = state.trouble
				when {
					state.choices.isNotEmpty() -> state.choices.forEachIndexed { index, choice ->
						if (index > 0) {
							HorizontalDivider(Modifier.padding(start = BESIDE_X, end = SIDE), color = colors.outlineVariant)
						}
						ChoiceRow(choice, planner)
					}
					trouble != null -> Trouble(trouble)
					else -> Finding()
				}
				Source(planner)
			}
		}
	}
}

/** Who found the journeys. */
@Composable
private fun Source(planner: TransitPlanner) {
	val isTransitous = planner.state.isTransitous
	val modifier = if (isTransitous) Modifier.clickable(onClick = planner::openSources) else Modifier
	Text(stringResource(if (isTransitous) R.string.mine_transitous_attribution else R.string.mine_transit_attribution),
		modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 12.dp), style = MaterialTheme.typography.labelSmall,
		color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Where nobody plans trips yet: who could, what they would get to know, and the button. */
@Composable
private fun Offer(planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 16.dp)) {
		Text(stringResource(R.string.mine_transitous_offer), style = MaterialTheme.typography.titleMedium)
		Text(stringResource(R.string.mine_transitous_offer_about), Modifier.padding(top = 4.dp, bottom = 12.dp),
			style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			Pill(R.drawable.ic_action_bus_dark, stringResource(R.string.mine_transitous_turn_on), filled = true, onClick = planner::turnOnTransitous)
			Pill(R.drawable.ic_action_info_outlined, stringResource(R.string.mine_transitous_who), onClick = planner::openAbout)
		}
		Text(stringResource(R.string.mine_transitous_without), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleSmall)
	}
}

/** Asks again, and "Leave now" with what else there is to choose: a time to leave or to arrive at. */
@Composable
private fun TimeRow(planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	val state = planner.state
	var open by remember { mutableStateOf(false) }
	val at = state.time.at
	val label = when {
		at == null -> stringResource(R.string.mine_transit_now)
		state.time.arriving -> stringResource(R.string.mine_transit_arrive_by) + " " + timeAndDay(at)
		else -> stringResource(R.string.mine_transit_depart_at) + " " + timeAndDay(at)
	}
	Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
			if (state.loading && state.choices.isNotEmpty()) {
				CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
			} else {
				IconButton(onClick = planner::load) {
					Icon(painterResource(R.drawable.ic_action_refresh_dark), stringResource(R.string.mine_transit_refresh), Modifier.size(22.dp),
						tint = colors.onSurfaceVariant)
				}
			}
		}
		Box {
			DropButton(label) { open = true }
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
		if (planner.isWished) {
			Spacer(Modifier.width(8.dp))
			Box(Modifier.weight(1f, fill = false).padding(end = 12.dp)) {
				DropButton(wished(planner.options)) { planner.openOptions(state.night) }
			}
		}
	}
}

/** What is chosen, and a sign that there is more to choose. */
@Composable
private fun DropButton(label: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, shape = RoundedCornerShape(6.dp), color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant)) {
		Row(Modifier.height(32.dp).padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(label, Modifier.weight(1f, fill = false), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Icon(painterResource(R.drawable.ic_action_arrow_drop_down), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
		}
	}
}

/** "Bus, Tube, Fewer changes": what the journeys are held to, so that nobody wonders where the others are. */
@Composable
private fun wished(options: TransitOptions): String {
	val wish = options.wish
	val titles = Ride.entries.filter { it in wish.rides }.map(options::titleOf) + listOfNotNull(wish.route.title.takeIf { wish.route != RouteWish.BEST })
	return titles.map { stringResource(it) }.joinToString(", ")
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

/** Until the first journeys are there: as high as they will be, in grey. */
@Composable
private fun Finding() {
	val grey = MaterialTheme.colorScheme.surfaceVariant
	val label = stringResource(R.string.mine_transit_loading)
	Column(Modifier.semantics { contentDescription = label }) {
		repeat(3) { row ->
			Box(Modifier.fillMaxWidth().height(ROW_HEIGHT).padding(end = SIDE)) {
				Box(Modifier.padding(start = MINUTES_X - 16.dp, top = 18.dp).size(32.dp, 38.dp).background(grey, RoundedCornerShape(6.dp)))
				Column(Modifier.padding(start = BESIDE_X, top = 17.dp)) {
					Box(Modifier.size(130.dp, 16.dp).background(grey, RoundedCornerShape(4.dp)))
					Spacer(Modifier.height(14.dp))
					Box(Modifier.size((180 - 20 * row).dp, 16.dp).background(grey, RoundedCornerShape(4.dp)))
					Spacer(Modifier.height(14.dp))
					Box(Modifier.size((230 - 20 * row).dp, 12.dp).background(grey, RoundedCornerShape(4.dp)))
				}
			}
		}
	}
}

@Composable
private fun ChoiceRow(choice: Choice, planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	val state = planner.state
	val journey = choice.journey
	Box(Modifier.fillMaxWidth().clickable { planner.open(choice) }.heightIn(min = ROW_HEIGHT)) {
		val time = bigTime(LocalContext.current, journey.minutes * 60)
		Column(Modifier.padding(start = MINUTES_X - 30.dp, top = 14.dp).width(60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
			Text(time.number, fontSize = 26.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
			Text(time.rest, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1, color = colors.onSurfaceVariant)
		}
		Column(Modifier.padding(start = BESIDE_X, end = SIDE, top = 13.dp, bottom = 14.dp)) {
			Row(Modifier.heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(hours(journey), Modifier.weight(1f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				journey.fare?.let { Text(it, Modifier.padding(start = 12.dp), fontSize = 14.sp, maxLines = 1, color = colors.onSurfaceVariant) }
			}
			LineStrip(journey, Modifier.padding(top = 6.dp))
			Row(Modifier.padding(top = 6.dp).heightIn(min = 20.dp)) {
				soonest(choice, state).firstOrNull()?.takeIf { it.punctuality != Punctuality.PLANNED }?.let {
					LiveSign(colorOf(it.punctuality), Modifier.padding(top = 5.dp, end = 4.dp))
				}
				Text(leaves(choice, state), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
			}
			journey.notices.firstOrNull { it.weight != Notice.Weight.WORD }?.let { notice ->
				Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
					Icon(painterResource(R.drawable.ic_action_alert), null, Modifier.size(14.dp), tint = colorOf(Punctuality.EARLY))
					Text(notice.title ?: notice.text, Modifier.padding(start = 4.dp), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1,
						overflow = TextOverflow.Ellipsis, color = colorOf(Punctuality.EARLY))
				}
			}
		}
	}
}

/** "11:02 – 11:34", and which day that is if it is not today. */
@Composable
private fun hours(journey: Journey): String {
	val hours = "${clockAt(journey.start)} – ${clockAt(journey.end)}"
	val start = journey.start.at.time
	return if (DateUtils.isToday(start)) hours
		else "$hours (${DateUtils.formatDateTime(LocalContext.current, start, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)})"
}

/** The next that one can still catch, if it is about now that one wants to go. */
private fun soonest(choice: Choice, state: TransitState): List<Departure> = if (state.time.at != null) emptyList() else choice.reachable(state.now)
	.takeWhile { it.at.time - state.now < COUNTED_MS }.distinctBy { it.at.time / 60_000 }.take(3)

/** "in 5 min (on time), 13 min from Trafalgar Square". For another day or a later hour the time of day. */
@Composable
private fun leaves(choice: Choice, state: TransitState): AnnotatedString {
	val journey = choice.journey
	val ride = journey.firstRide
	if (ride == null) {
		return AnnotatedString(stringResource(R.string.mine_transit_on_foot))
	}
	val from = stringResource(R.string.mine_transit_from_stop, listOfNotNull(ride.from.name, ride.from.platform).joinToString(", "))
	val next = soonest(choice, state)
	if (next.isEmpty()) {
		return AnnotatedString("${clockAt(ride.from)} $from")
	}
	val minutes = next.map { maxOf(0, (it.at.time - state.now) / 60_000).toInt() }
	val texts = minutes.map { if (it == 0) stringResource(R.string.mine_transit_leaves_now) else stringResource(R.string.mine_time_min, it) }
	val words = next.map { wordFor(it.punctuality)?.let { word -> stringResource(word) } }
	val shades = next.map { colorOf(it.punctuality) }
	val before = stringResource(R.string.mine_transit_in)
	return buildAnnotatedString {
		if (minutes.first() > 0) {
			append("$before ")
		}
		next.indices.forEach { index ->
			if (index > 0) {
				append(", ")
			}
			withStyle(SpanStyle(color = shades[index], fontWeight = FontWeight.Medium)) { append(texts[index]) }
			words[index]?.let { withStyle(SpanStyle(color = shades[index])) { append(" ($it)") } }
		}
		append(" $from")
	}
}

/** What is said of a departure; a time that is live without a timetable to hold it against has only the colour. */
@StringRes
internal fun wordFor(punctuality: Punctuality): Int? = when (punctuality) {
	Punctuality.ON_TIME -> R.string.mine_transit_on_time
	Punctuality.EARLY -> R.string.mine_transit_early
	Punctuality.LATE -> R.string.mine_transit_late
	Punctuality.LIVE, Punctuality.PLANNED -> null
}

/** As in Google Maps: green for what is known live and in time, orange for early, red for late, and dark for what only the timetable says. */
@Composable
internal fun colorOf(punctuality: Punctuality): Color {
	val isDark = MaterialTheme.colorScheme.surface.red < 0.5f
	return when (punctuality) {
		Punctuality.ON_TIME, Punctuality.LIVE -> colorResource(if (isDark) R.color.mine_eta_dark else R.color.mine_eta_light)
		Punctuality.EARLY -> colorResource(if (isDark) R.color.mine_early_dark else R.color.mine_early_light)
		Punctuality.LATE -> colorResource(if (isDark) R.color.mine_late_dark else R.color.mine_late_light)
		Punctuality.PLANNED -> MaterialTheme.colorScheme.onSurface
	}
}

/** What it stands beside is known live: a word that comes over the air. Not everybody sees that it is green. */
@Composable
internal fun LiveSign(color: Color, modifier: Modifier = Modifier) {
	Canvas(modifier.size(9.dp)) {
		val stroke = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
		val foot = Offset(1.dp.toPx(), size.height - 1.dp.toPx())
		drawCircle(color, 1.25.dp.toPx(), foot)
		for (radius in floatArrayOf(3.75.dp.toPx(), 7.dp.toPx())) {
			drawArc(color, -90f, 90f, false, Offset(foot.x - radius, foot.y - radius), Size(2 * radius, 2 * radius), style = stroke)
		}
	}
}

/** So long, in the words that the other ways to travel have for it. */
@Composable
internal fun lasting(minutes: Int): String = tripTime(LocalContext.current, minutes * 60)

/** The time of day there. */
@Composable
internal fun clockAt(end: LegEnd): String = clockAt(end.at, end.zone)

@Composable
internal fun clockAt(at: Date, zone: TimeZone): String = DateFormat.getTimeFormat(LocalContext.current).apply { timeZone = zone }.format(at)

/** The walks and the lines in their order, in as many rows as they take. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineStrip(journey: Journey, modifier: Modifier = Modifier) {
	FlowRow(modifier.heightIn(min = 22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Lines(journey) }
}

/** What a [LineStrip] is made of: each with the arrow that leads on from it, so that no row begins with one. */
@Composable
internal fun Lines(journey: Journey) {
	val colors = MaterialTheme.colorScheme
	val legs = journey.legs.filter { !it.isStep }.ifEmpty { journey.legs }
	legs.forEachIndexed { index, leg ->
		Row(Modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(modeIcon(leg.mode)), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
			if (leg.isWalk) {
				// At its foot, as small as an index
				Text(leg.minutes.toString(), Modifier.align(Alignment.Bottom), fontSize = 11.sp, lineHeight = 12.sp, color = colors.onSurfaceVariant)
			} else {
				Box(Modifier.padding(start = 4.dp).widthIn(max = 132.dp)) { LineBadge(leg.lineName ?: leg.mode, leg.color, 13.sp) }
			}
			if (index < legs.lastIndex) {
				Then(colors.onSurfaceVariant)
			}
		}
	}
}

/** A small ">" from one to the next. */
@Composable
private fun Then(color: Color) {
	Canvas(Modifier.padding(horizontal = 6.dp).size(4.dp, 8.dp)) {
		val tip = Offset(size.width, size.height / 2)
		drawLine(color, Offset.Zero, tip, 1.5.dp.toPx(), StrokeCap.Round)
		drawLine(color, Offset(0f, size.height), tip, 1.5.dp.toPx(), StrokeCap.Round)
	}
}

/** A line's name or a bus number on the line's colour. */
@Composable
internal fun LineBadge(name: String, color: Int, size: TextUnit = 14.sp) {
	Text(name, Modifier.background(Color(color), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
		color = Color(TflColors.textOn(color)), fontSize = size, lineHeight = size * 1.25f, fontWeight = FontWeight.Bold, maxLines = 1,
		overflow = TextOverflow.Ellipsis)
}

@DrawableRes
internal fun modeIcon(mode: String): Int = when (mode) {
	Leg.WALKING -> R.drawable.ic_action_pedestrian_dark
	Leg.CYCLE -> R.drawable.ic_action_bicycle_dark
	Leg.BUS, "coach" -> R.drawable.ic_action_bus_dark
	"tram" -> R.drawable.ic_action_transport_tram
	"tube", "dlr" -> R.drawable.ic_action_subway
	"river-bus" -> R.drawable.ic_action_motorboat
	else -> R.drawable.ic_action_train
}

internal val SIDE = 20.dp
/** From one line between the journeys to the next. */
private val ROW_HEIGHT = 114.dp
/** The middle of the minutes, and where all that is written beside them begins. */
private val MINUTES_X = 38.dp
private val BESIDE_X = 74.dp
/** What leaves later than that has the time of day. */
private const val COUNTED_MS = 60 * 60_000L
