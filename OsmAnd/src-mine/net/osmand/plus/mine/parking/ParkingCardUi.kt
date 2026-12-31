package net.osmand.plus.mine.parking

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.directions.timeAndDay
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.map.Wheel
import net.osmand.plus.mine.parking.ParkingCard.Companion.DAY
import net.osmand.plus.mine.parking.ParkingCard.Companion.DAYS
import net.osmand.plus.mine.parking.ParkingCard.Companion.HOUR
import net.osmand.plus.mine.parking.ParkingCard.Companion.STEP
import net.osmand.plus.mine.place.DetailRow
import java.util.Date

/** Until when the car may stand where it is, and what one wants to remember of it: a tap on either changes it. */
@Composable
internal fun ParkingCardUi(card: ParkingCard) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
		DetailRow(R.drawable.mine_ic_clock, { card.ask(ParkingCard.Asked.TIME) }) {
			if (card.until == 0L) {
				Text(stringResource(R.string.mine_parking_limit))
			} else {
				Left(card.until)
			}
		}
		DetailRow(R.drawable.mine_ic_note, { card.ask(ParkingCard.Asked.NOTE) }) {
			if (card.note.isEmpty()) {
				Text(stringResource(R.string.mine_parking_note), color = colors.onSurfaceVariant)
			} else {
				Text(card.note)
			}
		}
	}
	when (card.asked) {
		ParkingCard.Asked.TIME -> TimeDialog(card)
		ParkingCard.Asked.NOTE -> NoteDialog(card)
		null -> {}
	}
}

/** "Until 5:30 PM" over "1 hr 20 min left", which goes on by the minute. */
@Composable
private fun Left(until: Long) {
	val context = LocalContext.current
	var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
	LaunchedEffect(until) {
		while (true) {
			now = System.currentTimeMillis()
			// On the minute that is left
			delay((until - now).mod(DateUtils.MINUTE_IN_MILLIS) + 50)
		}
	}
	val left = until - now
	val isOver = left <= 0
	Column {
		Text(stringResource(if (isOver) R.string.mine_parking_over else R.string.mine_car_until, timeAndDay(context, Date(until))))
		// What is left of a minute counts as one
		val minutes = ((left + DateUtils.MINUTE_IN_MILLIS - 1) / DateUtils.MINUTE_IN_MILLIS).toInt()
		if (!isOver) {
			Text(stringResource(R.string.mine_parking_left, tripTime(context, minutes * 60)), style = MaterialTheme.typography.bodyMedium,
				color = if (minutes <= ParkingCard.FEW_MINUTES) colorResource(R.color.text_color_negative) else MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** Three wheels: days, hours, and minutes in steps of five. Under them stands until when that is. */
@Composable
private fun TimeDialog(card: ParkingCard) {
	val context = LocalContext.current
	val minutes = card.minutes
	// By what the card has at that moment: two wheels can come to rest one right after the other
	fun set(days: Int = card.minutes / DAY, hours: Int = card.minutes % DAY / HOUR, rest: Int = card.minutes % HOUR) {
		card.minutes = days * DAY + hours * HOUR + rest
	}
	AlertDialog(
		onDismissRequest = card::leave,
		title = { Text(stringResource(R.string.mine_parking_limit_title)) },
		text = {
			Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					Dial(R.string.mine_parking_days, List(DAYS) { it.toString() }, minutes / DAY, isRound = false) { set(days = it) }
					Dial(R.string.mine_parking_hours, List(24) { it.toString() }, minutes % DAY / HOUR) { set(hours = it) }
					Dial(R.string.mine_parking_minutes, List(HOUR / STEP) { (it * STEP).toString().padStart(2, '0') }, minutes % HOUR / STEP) { set(rest = it * STEP) }
				}
				Text(if (minutes == 0) stringResource(R.string.mine_parking_choose) else
					stringResource(R.string.mine_car_until, timeAndDay(context, Date(System.currentTimeMillis() + minutes * DateUtils.MINUTE_IN_MILLIS))),
					Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
				Text(stringResource(R.string.mine_parking_told), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
			}
		},
		confirmButton = {
			TextButton(onClick = { card.limit(minutes) }, enabled = minutes > 0) { Text(stringResource(R.string.shared_string_set)) }
		},
		dismissButton = {
			if (card.until > 0) {
				TextButton(onClick = { card.limit(null) }) { Text(stringResource(R.string.mine_parking_no_limit)) }
			} else {
				TextButton(onClick = card::leave) { Text(stringResource(R.string.shared_string_cancel)) }
			}
		},
		containerColor = MaterialTheme.colorScheme.surface
	)
}

/** A wheel with what it counts over it. */
@Composable
private fun Dial(name: Int, labels: List<String>, chosen: Int, isRound: Boolean = true, onChoose: (Int) -> Unit) {
	Column(horizontalAlignment = Alignment.CenterHorizontally) {
		Text(stringResource(name), style = MaterialTheme.typography.labelMedium)
		Wheel(stringResource(name), labels, chosen, isRound, onChoose)
	}
}

@Composable
private fun NoteDialog(card: ParkingCard) {
	val field = remember { FocusRequester() }
	AlertDialog(
		onDismissRequest = card::leave,
		title = { Text(stringResource(R.string.mine_parking_note_title)) },
		text = {
			OutlinedTextField(value = card.typed, onValueChange = { if (it.text.length <= MOST_LETTERS) card.typed = it }, modifier = Modifier.fillMaxWidth().focusRequester(field),
				label = { Text(stringResource(R.string.mine_parking_note)) }, maxLines = 5, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
			LaunchedEffect(Unit) { field.requestFocus() }
		},
		confirmButton = { TextButton(onClick = { card.write(card.typed.text) }) { Text(stringResource(R.string.shared_string_save)) } },
		dismissButton = { TextButton(onClick = card::leave) { Text(stringResource(R.string.shared_string_cancel)) } },
		containerColor = MaterialTheme.colorScheme.surface
	)
}

private const val MOST_LETTERS = 400
