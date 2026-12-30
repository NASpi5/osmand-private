package net.osmand.plus.mine.search

import androidx.annotation.StringRes
import net.osmand.plus.R
import java.util.Calendar

/** What was looked for within the same days, the last of it first. */
class PastDays(@StringRes val title: Int, val all: List<Recent>)

/** All of it by how long ago it was: today, yesterday, in the days before that, a week before those, and earlier. */
fun byDays(recents: List<Recent>, now: Calendar = Calendar.getInstance()): List<PastDays> {
	fun midnight(daysAgo: Int): Long = (now.clone() as Calendar).apply {
		set(Calendar.HOUR_OF_DAY, 0)
		set(Calendar.MINUTE, 0)
		set(Calendar.SECOND, 0)
		set(Calendar.MILLISECOND, 0)
		add(Calendar.DAY_OF_YEAR, -daysAgo)
	}.timeInMillis

	val begins = DAYS.map { (title, daysAgo) -> title to midnight(daysAgo) }
	return recents.groupBy { recent -> begins.firstOrNull { recent.time >= it.second }?.first ?: R.string.mine_history_older }
		.map { (title, all) -> PastDays(title, all) }
}

/** How many days ago the first of them was. */
private val DAYS = listOf(R.string.mine_history_today to 0, R.string.mine_history_yesterday to 1, R.string.mine_history_week to 6, R.string.mine_history_two_weeks to 13)
