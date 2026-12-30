package net.osmand.plus.mine.place

import net.osmand.util.OpeningHoursParser
import net.osmand.util.OpeningHoursParser.BasicOpeningHourRule
import net.osmand.util.OpeningHoursParser.OpeningHours
import java.util.Calendar

/**
 * When a place is open, by the rules that OpenStreetMap has of it ("Mo-Th 10:00-18:00; PH off"). OsmAnd's parser reads them, but does not know which days are
 * public holidays, and takes it that the sun always sets at nine. [holidays] and [sun] know better, for where the place is.
 */
class PlaceHours private constructor(private val text: String, private val first: Rules, private val holidays: BankHolidays, private val sun: SunTimes?) {

	/** What the parser makes of the rules, which are others on each day where they go by the sun. [isOpenSaid]: see [OPEN]. */
	private class Rules(val hours: OpeningHours, isOpenSaid: Boolean) {

		private val all = hours.rules.filterIsInstance<BasicOpeningHourRule>()

		/** "by appointment", and no times: neither open nor closed. The parser would have that for open around the clock. */
		val worded = all.filter { it.timesSize() == 0 && !it.isOff && !it.comment.isNullOrBlank() && !isOpenSaid }

		/** Those of them that are for some days, and the words that are for all the time that nothing else is said of. */
		val onDays = worded.filter { !it.isOpened24_7() }
		val otherwise = worded.lastOrNull { it.isOpened24_7() }?.comment

		init {
			hours.rules.removeAll { it in worded }
		}

		/** "Dec 25 off": for a few days, and not for a season. */
		private val dated = all.filter { rule -> rule.hasDayMonths() && (0 until 12).sumOf { month -> rule.getDayMonths(month).count { it } } <= A_FEW }

		/** That day is in the season that the rule is for. "Dec 25,PH off" means every holiday, whatever the month. */
		private fun BasicOpeningHourRule.isFor(day: Calendar): Boolean = this in dated || containsMonth(day)
				&& (!hasDayMonths() || getDayMonths(day.get(Calendar.MONTH))[day.get(Calendar.DAY_OF_MONTH) - 1])

		val isAlways = onDays.isEmpty() && hours.rules.all { it.isOpened24_7() }
		val namesHolidays = all.any { it.appliesToPublicHolidays() || it.appliesEaster() }

		fun isDated(day: Calendar): Boolean = dated.any { it.appliesToDay(day) }

		/** Null where nothing is said of that holiday, or the day is named by its date, which the parser goes by. */
		fun ruleFor(holiday: Holiday, day: Calendar): BasicOpeningHourRule? = when {
			isDated(day) -> null
			holiday == Holiday.EASTER_SUNDAY -> all.lastOrNull { it.appliesEaster() && it.isFor(day) }
			holiday.isPublic -> all.lastOrNull { it.appliesToPublicHolidays() && it.isFor(day) }
			else -> null
		}

		/** Closed on that day of the week, and not only without hours. */
		fun isOff(day: Calendar): Boolean = all.any { it.isOff && it.timesSize() == 0 && it.appliesToDay(day) }
	}

	private val known = HashMap<Int, Rules>()

	private fun rulesOn(day: Calendar): Rules =
		if (sun == null) first else known.getOrPut(day.get(Calendar.YEAR) * 1000 + day.get(Calendar.DAY_OF_YEAR)) { read(sun.told(text, day)) ?: first }

	/** It never closes, not even on a holiday. */
	val isAlways: Boolean get() = first.isAlways

	/** What the rules say besides: "last entry 16:30". */
	val remarks: List<String> = QUOTED.findAll(text).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.distinct().toList() -
		(first.worded.mapNotNull { it.comment?.trim() } + first.otherwise?.trim().orEmpty()).toSet()

	fun isOpen(at: Calendar): Boolean {
		val rules = rulesOn(at)
		val byWeekday = rules.hours.isOpenedForTime(at)
		if (!rules.namesHolidays && rules.onDays.isEmpty()) {
			return byWeekday
		}
		val minute = at.get(Calendar.HOUR_OF_DAY) * 60 + at.get(Calendar.MINUTE)
		if (minute < MORNING) {
			// The night belongs to the day before, and has the hours of that
			val evening = on(at, -1, LAST_MINUTE)
			val rule = holidays.on(evening)?.let { rules.ruleFor(it, evening) }
			if (rule != null && isOpenAfter(rule, minute)) {
				return true
			}
			if (byWeekday && !rules.hours.isOpenedForTime(on(at, 0, MORNING)) && rules.hours.isOpenedForTime(evening)) {
				return rule == null && rules.onDays.none { it.appliesToDay(evening) }
			}
		}
		val rule = holidays.on(at)?.let { rules.ruleFor(it, at) }
		return if (rule != null) rule !in rules.worded && isOpenAt(rule, minute) else byWeekday && rules.onDays.none { it.appliesToDay(at) }
	}

	/** "PH open" has no times. */
	private fun isOpenAt(rule: BasicOpeningHourRule, minute: Int): Boolean = !rule.isOff && (rule.timesSize() == 0 || (0 until rule.timesSize()).any {
		val from = rule.getStartTime(it)
		val until = rule.getEndTime(it)
		minute >= from && (minute < until || until <= from)
	})

	/** Still, so many minutes after the midnight of its day. */
	private fun isOpenAfter(rule: BasicOpeningHourRule, minute: Int): Boolean =
		!rule.isOff && (0 until rule.timesSize()).any { rule.getEndTime(it).let { until -> until <= rule.getStartTime(it) && minute < until } }

	private fun on(day: Calendar, days: Int, minute: Int) = (day.clone() as Calendar).apply {
		add(Calendar.DAY_OF_YEAR, days)
		set(Calendar.HOUR_OF_DAY, minute / 60)
		set(Calendar.MINUTE, minute % 60)
	}

	/** What is said of a day without hours: "by appointment". Null where it is closed then, and no more is said. */
	fun wordsOn(day: Calendar): String? {
		val rules = rulesOn(day)
		val rule = holidays.on(day)?.let { rules.ruleFor(it, day) }
		return when {
			rule != null -> rule.comment.takeIf { rule in rules.worded }
			rules.isOff(day) -> null
			else -> rules.onDays.lastOrNull { it.appliesToDay(day) }?.comment ?: rules.otherwise
		}
	}

	/** The holiday which that day is, and whether the rules tell the hours of it: else they are those of any such day of the week, and may well be others. */
	fun holidayOn(day: Calendar): Pair<Holiday, Boolean>? {
		val holiday = if (isAlways) null else holidays.on(day)
		return holiday?.let { it to rulesOn(day).run { ruleFor(it, day) != null || isDated(day) } }
	}

	companion object {
		private const val A_FEW = 14
		private const val MORNING = 6 * 60
		private const val LAST_MINUTE = 24 * 60 - 1
		private val QUOTED = Regex("\"([^\"]*)\"")
		/** A rule without times is open all the time if it says so. */
		private val OPEN = Regex("24/7|\\bopen\\b", RegexOption.IGNORE_CASE)

		/** Null where there are no rules, or none that can be read. [sun]: null where the time of the phone's clock is not that of the place. */
		fun of(rules: String?, holidays: BankHolidays, sun: SunTimes?): PlaceHours? {
			val text = rules?.ifBlank { null } ?: return null
			val bySun = SunTimes.areIn(text)
			val told = if (!bySun) text else sun?.told(text, Calendar.getInstance()) ?: return null
			return read(told)?.let { PlaceHours(text, it, holidays, sun.takeIf { bySun }) }
		}

		private fun read(text: String): Rules? {
			val hours = OpeningHoursParser.parseOpenedHours(text)?.takeIf { hours -> hours.rules.none { it is OpeningHoursParser.UnparseableRule } } ?: return null
			// Nothing but words is best shown as it is
			return Rules(hours, OPEN.containsMatchIn(QUOTED.replace(text, " "))).takeIf { hours.rules.isNotEmpty() }
		}
	}
}
