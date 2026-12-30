package net.osmand.plus.mine.place

import net.osmand.data.LatLon
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import kotlin.system.exitProcess

/** The public holidays of the United Kingdom, as its government has published them, and what the hours of a place are on them. */
private class HoursLab {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, wanted: Any?, found: Any?) {
		val isRight = wanted == found
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found${if (isRight) "" else ", and not $wanted"}")
	}

	/** Those of a year on which banks are closed: "Jan 1, Mar 26". A Sunday is none. */
	private fun daysOf(map: String, year: Int): String {
		val holidays = BankHolidays.of(listOf(map))
		val day = GregorianCalendar(year, Calendar.JANUARY, 1, 12, 0)
		val found = ArrayList<String>()
		while (day.get(Calendar.YEAR) == year) {
			val isWeekend = day.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY)
			if (holidays.on(day)?.isPublic == true && !isWeekend) {
				found += SimpleDateFormat("MMM d", Locale.ENGLISH).format(day.time)
			}
			day.add(Calendar.DAY_OF_YEAR, 1)
		}
		return found.joinToString(", ")
	}

	private fun holidays() {
		val london = "gb_england_greater-london_europe"
		check("England 2025", "Jan 1, Apr 18, Apr 21, May 5, May 26, Aug 25, Dec 25, Dec 26", daysOf(london, 2025))
		check("England 2026", "Jan 1, Apr 3, Apr 6, May 4, May 25, Aug 31, Dec 25, Dec 28", daysOf(london, 2026))
		check("England 2027", "Jan 1, Mar 26, Mar 29, May 3, May 31, Aug 30, Dec 27, Dec 28", daysOf(london, 2027))
		check("Wales 2028", "Jan 3, Apr 14, Apr 17, May 1, May 29, Aug 28, Dec 25, Dec 26", daysOf("gb_wales_europe", 2028))
		// The one for the World Cup, in June, was given for once
		check("Scotland 2026", "Jan 1, Jan 2, Apr 3, May 4, May 25, Aug 3, Nov 30, Dec 25, Dec 28", daysOf("gb_scotland_europe", 2026))
		check("Scotland 2027", "Jan 1, Jan 4, Mar 26, May 3, May 31, Aug 2, Nov 30, Dec 27, Dec 28", daysOf("gb_scotland_europe", 2027))
		check("Northern Ireland 2026", "Jan 1, Mar 17, Apr 3, Apr 6, May 4, May 25, Jul 13, Aug 31, Dec 25, Dec 28", daysOf("gb_northern_ireland_europe", 2026))
		check("France 2027", "", daysOf("france_ile-de-france_europe", 2027))
	}

	/** Friday, 1 January 2027, is New Year's Day. */
	private fun at(day: Int, hour: Int, minute: Int = 0, month: Int = Calendar.JANUARY, year: Int = 2027) = GregorianCalendar(year, month, day, hour, minute)

	private val sun = SunTimes(LatLon(51.5074, -0.1278), TimeZone.getTimeZone("Europe/London"))

	private fun hours(rules: String, map: String = "gb_england_greater-london_europe") = PlaceHours.of(rules, BankHolidays.of(listOf(map)), sun)!!

	private fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

	/** What the details say of the seven days from that one on: "09:00-13:00 14:00-17:30 | -". */
	private fun week(rules: String, from: Calendar): String = OpenTimes(hours(rules), from).days(7)
		.mapIndexed { day, parts -> parts.joinToString(" ") { clock(it.first - day * OpenTimes.DAY) + "-" + clock(it.last - day * OpenTimes.DAY) }.ifEmpty { "-" } }.joinToString(" | ")

	private fun until(rules: String, now: Calendar): String =
		OpenTimes(hours(rules), now).openUntil(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE))?.let(::clock) ?: "closed"

	/** Monday, 4 January 2027, is a day like any other, and 31 August 2026, a Monday too, a bank holiday. */
	private fun rules() {
		val monday = at(4, 10)
		val holiday = Calendar.AUGUST
		val office = hours("Mo-Fr 09:00-17:00 || \"by appointment\"")
		check("by appointment besides", "09:00-17:00 | 09:00-17:00 | 09:00-17:00 | 09:00-17:00 | 09:00-17:00 | - | -", week("Mo-Fr 09:00-17:00 || \"by appointment\"", monday))
		check("which is said of a Sunday", "by appointment", office.wordsOn(at(10, 12)))
		check("nor is it open then", false, office.isOpen(at(10, 12)))
		check("and not at night", false, office.isOpen(at(5, 3)))
		val surgery = hours("Mo-Fr 09:00-17:00; Sa \"by appointment\"")
		check("by appointment on Saturdays", "by appointment", surgery.wordsOn(at(9, 12)))
		check("and closed on Sundays", null, surgery.wordsOn(at(10, 12)))
		check("closed on Saturdays without that", false, surgery.isOpen(at(9, 12)))
		check("a night before such a day", true, hours("Fr 18:00-02:00; Sa \"by appointment\"").isOpen(at(9, 1)))
		check("nothing but that", null, PlaceHours.of("\"by appointment\"", BankHolidays.of(emptyList()), sun)?.isOpen(monday))
		check("open, with a word to it", true, hours("Mo-Su open \"ring the bell\"").isOpen(at(10, 3)))
		check("what is said besides", listOf("last entry 16:00"), hours("Mo-Su 10:00-17:00 \"last entry 16:00\"").remarks)
		check("but not twice", emptyList<String>(), surgery.remarks)
		check("a holiday in summer", true, hours("Apr-Sep Mo-Su,PH 10:00-18:00; Oct-Mar Mo-Su,PH 10:00-16:00").isOpen(at(31, 17, 0, holiday, 2026)))
		check("a holiday in winter", false, hours("Oct-Mar Mo-Su,PH 10:00-16:00; Apr-Sep Mo-Su,PH 10:00-18:00").isOpen(at(1, 17)))
		val closed = hours("Mo-Su 09:00-17:00; Dec 25,PH off")
		check("one holiday by its date and all the others, at Easter", false, closed.isOpen(at(29, 12, 0, Calendar.MARCH)))
		check("in August", false, closed.isOpen(at(30, 12, 0, holiday)))
		check("at Christmas", false, closed.isOpen(at(25, 12, 0, Calendar.DECEMBER)))
		check("and a Monday that is none", true, closed.isOpen(at(5, 12, 0, Calendar.APRIL)))
		val summer = hours("Oct 31-Mar 26 Mo-Su,PH 10:00-16:00; Mar 27-Oct 30 Mo-Su,PH 10:00-18:00")
		check("the last holiday before a season that begins in the midst of a month", false, summer.isOpen(at(26, 17, 0, Calendar.MARCH)))
		check("and the first one of it", true, summer.isOpen(at(29, 17, 0, Calendar.MARCH)))
		check("days and nights on end", "06:00-24:00 | 00:00-24:00 | 00:00-24:00 | 00:00-24:00 | 00:00-24:00 | 00:00-22:00 | 10:00-16:00",
			week("Mo 06:00-24:00; Tu-Fr 00:00-24:00; Sa 00:00-22:00; Su 10:00-16:00", monday))
		check("the same on Saturday", "22:00", until("Mo 06:00-24:00; Tu-Fr 00:00-24:00; Sa 00:00-22:00; Su 10:00-16:00", at(9, 12)))
		check("nights", "18:00-26:00 | 18:00-26:00 | 18:00-26:00 | 18:00-26:00 | 18:00-26:00 | 18:00-26:00 | 18:00-26:00", week("Mo-Su 18:00-02:00", monday))
		check("always", List(7) { "00:00-24:00" }.joinToString(" | "), week("24/7", monday))
		check("a break of half an hour", "09:00-13:00 13:30-17:30 | -", week("Mo 09:00-13:00,13:30-17:30", monday).split(" | ").take(2).joinToString(" | "))
		check("until that", "13:00", until("Mo-Fr 09:00-13:00,13:30-17:30", monday))
		check("a break as a rule of its own", "09:00-13:00 14:00-17:30", week("Mo-Fr 09:00-17:30; Mo-Fr 13:00-14:00 off", monday).substringBefore(" |"))
		check("a night after a holiday, longer than on Mondays", "01:00", until("Su-Th 11:00-23:00; Fr-Sa,PH 11:00-01:00", at(31, 22, 0, holiday, 2026)).let { if (it == "25:00") "01:00" else it })
		check("still open then", true, hours("Su-Th 11:00-23:00; Fr-Sa,PH 11:00-01:00").isOpen(at(1, 0, 30, Calendar.SEPTEMBER, 2026)))
		check("a night after a holiday, shorter than on Mondays", "24:00", until("Mo-Su 11:00-01:00; PH 12:00-24:00", at(31, 23, 0, holiday, 2026)))
		check("always, and on holidays too", true, hours("Mo-Su,PH 24/7").isOpen(at(1, 12)))
		check("from sunrise to sunset at the end of December", "08:05-16:00", week("sunrise-sunset", at(30, 12, 0, Calendar.DECEMBER, 2026)).substringBefore(" |"))
		check("in June", "04:45-21:20", week("sunrise-sunset", at(21, 12, 0, Calendar.JUNE)).substringBefore(" |"))
		check("until dusk", "08:00-16:40", week("Mo-Su 08:00-dusk", at(30, 12, 0, Calendar.DECEMBER, 2026)).substringBefore(" |"))
		check("half an hour before sunset", "10:00-15:30", week("Mo-Su 10:00-(sunset-00:30)", at(30, 12, 0, Calendar.DECEMBER, 2026)).substringBefore(" |"))
		check("where the clock is another one", null, PlaceHours.of("sunrise-sunset", BankHolidays.of(emptyList()), null)?.isOpen(monday))
	}

	private fun hours() {
		val shop = hours("Mo-Sa 10:00-18:00; PH off")
		check("closed on holidays, on New Year's Day", false, shop.isOpen(at(1, 12)))
		check("closed on holidays, on the day after", true, shop.isOpen(at(2, 12)))
		check("closed on holidays, abroad", true, hours("Mo-Sa 10:00-18:00; PH off", "france_ile-de-france_europe").isOpen(at(1, 12)))
		check("its hours on New Year's Day are told", Holiday.NEW_YEARS_DAY to true, shop.holidayOn(at(1, 12)))
		check("those of New Year's Eve are not", Holiday.NEW_YEARS_EVE to false, shop.holidayOn(at(31, 12, 0, Calendar.DECEMBER, 2026)))
		check("no holiday", null, shop.holidayOn(at(5, 12)))
		val museum = hours("Mo-Fr 10:00-20:00; Sa,Su,PH 12:00-17:00")
		check("as on a Sunday, before", false, museum.isOpen(at(1, 11)))
		check("as on a Sunday, then", true, museum.isOpen(at(1, 13)))
		check("as on a Sunday, after", false, museum.isOpen(at(1, 18)))
		check("on a Monday that is none", true, museum.isOpen(at(4, 18)))
		check("on Christmas Eve, a Friday", true, museum.isOpen(at(24, 18, 0, Calendar.DECEMBER)))
		val plain = hours("Mo-Su 09:00-17:00")
		check("says nothing of holidays", true, plain.isOpen(at(1, 12)))
		check("says nothing of holidays, and so may differ", Holiday.NEW_YEARS_DAY to false, plain.holidayOn(at(1, 12)))
		val pub = hours("Mo-Su 12:00-01:00; PH off")
		check("a night that runs into New Year's Day", true, pub.isOpen(at(1, 0, 30)))
		check("and is over then", false, pub.isOpen(at(1, 2)))
		check("the same pub at noon", false, pub.isOpen(at(1, 13)))
		check("the evening of its day off", false, pub.isOpen(at(1, 23)))
		check("and the night after that", false, pub.isOpen(at(2, 0, 30)))
		check("the night after an evening like all others", true, pub.isOpen(at(3, 0, 30)))
		check("always open", null, hours("24/7").holidayOn(at(1, 12)))
		check("always open, but for holidays", false, hours("24/7; PH off").isOpen(at(1, 0, 30)))
		val seasons = hours("Apr-Sep Mo-Su 10:00-18:00; Oct-Mar Mo-Su 10:00-16:00; PH off")
		check("by the season, on a holiday", false, seasons.isOpen(at(1, 12)))
		check("by the season, on the day after", true, seasons.isOpen(at(2, 12)))
		val dated = hours("Mo-Su 10:00-18:00; PH 11:00-16:00; Dec 25 off")
		check("Christmas Day by its date", false, dated.isOpen(at(25, 12, 0, Calendar.DECEMBER)))
		check("which is told", Holiday.CHRISTMAS_DAY to true, dated.holidayOn(at(25, 12, 0, Calendar.DECEMBER)))
		check("the day after it by the holiday", true, dated.isOpen(at(26, 12, 0, Calendar.DECEMBER)))
		check("the day after it, late", false, dated.isOpen(at(26, 17, 0, Calendar.DECEMBER)))
		check("one that nobody can read", null, PlaceHours.of("whenever we like", BankHolidays.of(emptyList()), sun)?.isOpen(at(1, 12)))
	}

	/** What a sheet and a list say of now is found with few questions. It is to be what the stretches of the whole week say, at any minute of some days. */
	private fun now() {
		for (rules in listOf("Mo-Su 09:00-17:00", "Mo-Fr 08:30-18:15; Sa 10:00-14:00; PH off", "Mo-Su 12:00-01:00; PH off", "24/7", "24/7; PH off", "Mo-Fr 00:00-24:00",
			"Mo-Su 12:00-15:00,18:00-23:30", "Sa 08:00-13:00", "Mo-Th 11:00-23:00; Fr,Sa 11:00-02:00; Su 12:00-22:30", "Apr-Sep Mo-Su 10:00-18:00", "Mo-Su 06:00-00:00",
			"Mo off; Tu-Su 10:00-17:50", "Mo-Fr 09:00-13:00,13:30-17:30", "Mo-Fr 09:00-17:30; Mo-Fr 13:00-14:00 off", "sunrise-sunset", "Mo-Fr 09:00-17:00; Sa \"by appointment\"",
			"Su-Th 11:00-23:00; Fr-Sa,PH 11:00-01:00", "Mo-Su 11:00-01:00; PH 12:00-24:00", "Mo 06:00-24:00; Tu-Fr 00:00-24:00; Sa 00:00-22:00; Su 10:00-16:00")) {
			val hours = hours(rules)
			var differs = ""
			for (day in 28..32) {
				val spans = OpenTimes(hours, at(day, 0, 0, Calendar.DECEMBER, 2026)).spans()
				for (minute in 0 until OpenTimes.DAY step 5) {
					val times = OpenTimes(hours, at(day, minute / 60, minute % 60, Calendar.DECEMBER, 2026))
					val current = spans.firstOrNull { minute >= it.first && minute < it.last }
					val wanted = if (current == null) "opens ${spans.firstOrNull { it.first > minute }?.first}"
						else "until ${current.last}" + if (current.last - minute >= OpenTimes.DAY || current.first <= 0 && current.last >= OpenTimes.DAY) ", all day" else ""
					val until = times.openUntil(minute)
					val found = if (until == null) "opens ${times.opensAfter(minute)}" else "until $until" + if (times.isAllDay(minute, until)) ", all day" else ""
					if (found != wanted && differs.isEmpty()) {
						differs = "December $day, minute $minute: $found, and not $wanted"
					}
				}
			}
			check("now, by the rules $rules", "", differs)
		}
	}

	fun run(): Boolean {
		holidays()
		hours()
		rules()
		now()
		println("$right right, $wrong wrong")
		return wrong == 0
	}
}

fun main() {
	if (!HoursLab().run()) {
		exitProcess(1)
	}
}
