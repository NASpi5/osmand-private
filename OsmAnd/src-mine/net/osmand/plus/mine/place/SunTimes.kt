package net.osmand.plus.mine.place

import net.osmand.data.LatLon
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * When the sun rises and sets at a place, and when it gets light and dark there, to a minute or two: the gates of many a park go by that. The formulas are those of
 * the solar calculator of the United States' weather service. [zone]: of the clocks at that place.
 */
class SunTimes(private val place: LatLon, private val zone: TimeZone = TimeZone.getDefault()) {

	/** The rules of a place with the times of that day in place of such words: "08:00-dusk" is "08:00-16:40" at the end of December. */
	fun told(rules: String, day: Calendar): String = WORDS.replace(rules) { found ->
		val (word, sign, hours, minutes, alone) = found.destructured
		when {
			word.isNotEmpty() -> timeOf(minuteOf(word, day) + (if (sign == "-") -1 else 1) * (hours.toInt() * 60 + minutes.toInt()))
			alone.isNotEmpty() -> timeOf(minuteOf(alone, day))
			else -> found.value
		}
	}

	/** From midnight on, by the clocks there. Where the sun does not set on that day it does so at the darkest moment, and where it does not rise at noon. */
	private fun minuteOf(word: String, day: Calendar): Double {
		val year = 2 * PI / 365 * (day.get(Calendar.DAY_OF_YEAR) - 1)
		// How many minutes a sundial is ahead of a clock, and how far north of the equator the sun stands
		val ahead = 229.18 * (0.000075 + 0.001868 * cos(year) - 0.032077 * sin(year) - 0.014615 * cos(2 * year) - 0.040849 * sin(2 * year))
		val north = 0.006918 - 0.399912 * cos(year) + 0.070257 * sin(year) - 0.006758 * cos(2 * year) + 0.000907 * sin(2 * year) - 0.002697 * cos(3 * year) + 0.00148 * sin(3 * year)
		val latitude = Math.toRadians(place.latitude)
		val name = word.lowercase(Locale.ENGLISH)
		val low = Math.toRadians(if (name.startsWith("sun")) SETS else DARK)
		val half = Math.toDegrees(acos((cos(low) / (cos(latitude) * cos(north)) - tan(latitude) * tan(north)).coerceIn(-1.0, 1.0)))
		val noon = 720 - 4 * place.longitude - ahead + zone.getOffset(day.timeInMillis) / 60_000.0
		return if (name == "sunrise" || name == "dawn") noon - 4 * half else noon + 4 * half
	}

	/** Nobody shuts a gate by the minute. */
	private fun timeOf(minute: Double): String = Math.floorMod((minute / ROUND).roundToInt() * ROUND, 24 * 60).let { "%02d:%02d".format(Locale.ENGLISH, it / 60, it % 60) }

	companion object {
		/** So many degrees from right above the sun is when it goes down, and when it is dark. */
		private const val SETS = 90.833
		private const val DARK = 96.0
		private const val ROUND = 5

		/** "dusk", "(sunset-00:30)". Without the brackets "sunset-22:00" is from the one to the other. What stands in quotes is for people to read. */
		private val WORDS = Regex("\"[^\"]*\"|\\(\\s*(sunrise|sunset|dawn|dusk)\\s*([+-])\\s*(\\d{1,2}):(\\d{2})\\s*\\)|\\b(sunrise|sunset|dawn|dusk)\\b", RegexOption.IGNORE_CASE)

		fun areIn(rules: String): Boolean = WORDS.findAll(rules).any { !it.value.startsWith('"') }
	}
}
