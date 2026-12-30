package net.osmand.plus.mine.place

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.concurrent.ConcurrentHashMap

/** A day on which many places keep other hours. [isPublic]: what a place says of public holidays is meant for it. */
enum class Holiday(val isPublic: Boolean = true) {
	NEW_YEARS_DAY, GOOD_FRIDAY, EASTER_SUNDAY(false), EASTER_MONDAY, BANK_HOLIDAY, CHRISTMAS_EVE(false), CHRISTMAS_DAY, BOXING_DAY, NEW_YEARS_EVE(false)
}

/**
 * The holidays of a part of the United Kingdom, by the rules that they go by. One that is given for once, as for a coronation, is not known, nor are those of
 * other countries.
 */
class BankHolidays private constructor(private val land: Land) {

	/** [maps]: how the names of OsmAnd's maps of it begin. */
	private enum class Land(val maps: String?) {
		ENGLAND("gb_england"), WALES("gb_wales"), SCOTLAND("gb_scotland"), NORTHERN_IRELAND("gb_northern_ireland"), ELSEWHERE(null)
	}

	/** By the number of the day in its year. */
	private val years = ConcurrentHashMap<Int, Map<Int, Holiday>>()

	fun on(day: Calendar): Holiday? =
		if (land == Land.ELSEWHERE) null else years.getOrPut(day.get(Calendar.YEAR)) { daysOf(day.get(Calendar.YEAR)) }[day.get(Calendar.DAY_OF_YEAR)]

	private fun daysOf(year: Int): Map<Int, Holiday> {
		val days = HashMap<Int, Holiday>()
		fun put(day: Calendar, holiday: Holiday) = days.putIfAbsent(day.get(Calendar.DAY_OF_YEAR), holiday)
		fun date(month: Int, day: Int) = GregorianCalendar(year, month, day)

		// Those that keep to a date, in their order
		val own: List<Calendar> = when (land) {
			Land.SCOTLAND -> listOf(date(Calendar.JANUARY, 2), date(Calendar.NOVEMBER, 30))
			Land.NORTHERN_IRELAND -> listOf(date(Calendar.MARCH, 17), date(Calendar.JULY, 12))
			else -> emptyList()
		}
		val dated = listOf<Pair<Calendar, Holiday>>(date(Calendar.JANUARY, 1) to Holiday.NEW_YEARS_DAY) + own.map { it to Holiday.BANK_HOLIDAY } +
				listOf(date(Calendar.DECEMBER, 25) to Holiday.CHRISTMAS_DAY, date(Calendar.DECEMBER, 26) to Holiday.BOXING_DAY)
		dated.forEach { (day, holiday) -> put(day, holiday) }
		// One that falls on a weekend gives a working day after it as well: the first that is not taken
		for ((day) in dated.filter { (day) -> isWeekend(day) }) {
			while (isWeekend(day) || day.get(Calendar.DAY_OF_YEAR) in days) {
				day.add(Calendar.DAY_OF_YEAR, 1)
			}
			put(day, Holiday.BANK_HOLIDAY)
		}
		put(easter(year, -2), Holiday.GOOD_FRIDAY)
		put(easter(year, 0), Holiday.EASTER_SUNDAY)
		if (land != Land.SCOTLAND) {
			put(easter(year, 1), Holiday.EASTER_MONDAY)
		}
		put(monday(year, Calendar.MAY, 1), Holiday.BANK_HOLIDAY)
		put(monday(year, Calendar.MAY, LAST), Holiday.BANK_HOLIDAY)
		put(monday(year, Calendar.AUGUST, if (land == Land.SCOTLAND) 1 else LAST), Holiday.BANK_HOLIDAY)
		put(date(Calendar.DECEMBER, 24), Holiday.CHRISTMAS_EVE)
		put(date(Calendar.DECEMBER, 31), Holiday.NEW_YEARS_EVE)
		return days
	}

	private fun isWeekend(day: Calendar) = day.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }

	/** The first Monday of a month, or its last one. */
	private fun monday(year: Int, month: Int, which: Int): Calendar = GregorianCalendar(year, month, 1).apply {
		set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
		set(Calendar.DAY_OF_WEEK_IN_MONTH, which)
	}

	/** Easter Sunday, or so many days from it: it is reckoned by the moon, and falls between 22 March and 25 April. */
	private fun easter(year: Int, daysOn: Int): Calendar {
		val golden = year % 19
		val century = year / 100
		val rest = year % 100
		val moon = (19 * golden + century - century / 4 - (century - (century + 8) / 25 + 1) / 3 + 15) % 30
		val sunday = (32 + 2 * (century % 4) + 2 * (rest / 4) - moon - rest % 4) % 7
		val late = (golden + 11 * moon + 22 * sunday) / 451
		val at = moon + sunday - 7 * late + 114
		return GregorianCalendar(year, at / 31 - 1, at % 31 + 1).apply { add(Calendar.DAY_OF_YEAR, daysOn) }
	}

	companion object {
		private const val LAST = -1
		private val all = Land.entries.associateWith(::BankHolidays)

		/** [maps]: the names of OsmAnd's maps that a place is on. */
		fun of(maps: Collection<String>): BankHolidays =
			all.getValue(Land.entries.firstOrNull { land -> land.maps != null && maps.any { it.startsWith(land.maps) } } ?: Land.ELSEWHERE)
	}
}
