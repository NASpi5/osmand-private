package net.osmand.plus.mine.place

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import net.osmand.plus.R

/** "Open · Closes 6 pm", or "Open 24 hours": the first of it in green, or in red for a place that is closed. [next]: see [OpenWeek]. */
@Composable
internal fun hoursText(isOpen: Boolean, next: String): AnnotatedString {
	val colour = colorResource(if (isOpen) R.color.text_color_positive else R.color.text_color_negative)
	val word = stringResource(if (isOpen) R.string.mine_place_open else R.string.mine_place_closed)
	val allDay = stringResource(R.string.mine_place_open_all_day)
	return buildAnnotatedString {
		withStyle(SpanStyle(colour, fontWeight = FontWeight.Medium)) {
			append(if (next == allDay) allDay else word)
		}
		if (next.isNotEmpty() && next != allDay) {
			append(" · $next")
		}
	}
}

/** "New Year's Day: hours may differ". */
@Composable
internal fun HolidayText(text: String, modifier: Modifier = Modifier) {
	val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
	Text(text, modifier, color = colorResource(if (isDark) R.color.mine_early_dark else R.color.mine_early_light), style = MaterialTheme.typography.bodySmall)
}
