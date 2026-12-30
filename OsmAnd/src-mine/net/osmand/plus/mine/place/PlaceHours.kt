package net.osmand.plus.mine.place

import net.osmand.util.OpeningHoursParser
import net.osmand.util.OpeningHoursParser.BasicOpeningHourRule
import net.osmand.util.OpeningHoursParser.OpeningHours
import java.util.Calendar

/**
 * When a place is open, by the rules that OpenStreetMap has of it ("Mo-Th 10:00-18:00; PH off"). OsmAnd's parser reads what they say of public holidays, but does
 * not know which days those are. [holidays] knows, for where the place is.
 */
class PlaceHours private constructor(private val hours: OpeningHours, private val holidays: BankHolidays) {

	private val rules = hours.rules.filterIsInstance<BasicOpeningHourRule>()

	/** "Dec 25 off": for a few days, and not for a season. */
	private val dated = rules.filter { rule -> rule.hasDayMonths() && (0 until 12).sumOf { month -> rule.getDayMonths(month).count { it } } <= A_FEW }

	private val isAlways = hours.rules.all { it.isOpened24_7() }
	private val namesHolidays = rules.any { it.appliesToPublicHolidays() || it.appliesEaster() }

	fun isOpen(at: Calendar): Boolean {
		val byWeekday = hours.isOpenedForTime(at)
		if (!namesHolidays) {
			return byWeekday
		}
		val minute = at.get(Calendar.HOUR_OF_DAY) * 60 + at.get(Calendar.MINUTE)
		if (byWeekday && minute < MORNING && !hours.isOpenedForTime(on(at, 0, MORNING))) {
			// Still open from the evening before, if it was: that has the hours of its own day
			val evening = on(at, -1, LAST_MINUTE)
			if (hours.isOpenedForTime(evening)) {
				return isOpen(evening)
			}
		}
		val rule = holidays.on(at)?.let { ruleFor(it, at) } ?: return byWeekday
		return !rule.isOff && (0 until rule.timesSize()).any {
			val from = rule.getStartTime(it)
			val until = rule.getEndTime(it)
			minute >= from && (minute < until || until <= from)
		}
	}

	private fun on(day: Calendar, days: Int, minute: Int) = (day.clone() as Calendar).apply {
		add(Calendar.DAY_OF_YEAR, days)
		set(Calendar.HOUR_OF_DAY, minute / 60)
		set(Calendar.MINUTE, minute % 60)
	}

	/** Null where the rules say nothing of that holiday, or name the day by its date, which the parser goes by. */
	private fun ruleFor(holiday: Holiday, day: Calendar): BasicOpeningHourRule? = when {
		dated.any { it.appliesToDay(day) } -> null
		holiday == Holiday.EASTER_SUNDAY -> rules.lastOrNull { it.appliesEaster() }
		holiday.isPublic -> rules.lastOrNull { it.appliesToPublicHolidays() }
		else -> null
	}

	/** The holiday which that day is, and whether the rules tell the hours of it: else they are those of any such day of the week, and may well be others. */
	fun holidayOn(day: Calendar): Pair<Holiday, Boolean>? =
		if (isAlways) null else holidays.on(day)?.let { holiday -> holiday to (ruleFor(holiday, day) != null || dated.any { it.appliesToDay(day) }) }

	companion object {
		private const val A_FEW = 14
		private const val MORNING = 6 * 60
		private const val LAST_MINUTE = 24 * 60 - 1

		/** Null where there are no rules, or none that can be read. */
		fun of(rules: String?, holidays: BankHolidays): PlaceHours? {
			val hours = rules?.ifBlank { null }?.let { OpeningHoursParser.parseOpenedHours(it) } ?: return null
			val isRead = !hours.rules.isNullOrEmpty() && hours.rules.none { it is OpeningHoursParser.UnparseableRule }
			return if (isRead) PlaceHours(hours, holidays) else null
		}
	}
}
