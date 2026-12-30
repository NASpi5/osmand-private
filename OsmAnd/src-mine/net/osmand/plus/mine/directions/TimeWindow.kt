package net.osmand.plus.mine.directions

import android.app.DatePickerDialog
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.transit.TripTime
import net.osmand.plus.utils.UiUtilities
import java.util.Calendar
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt

/** What the window says while it is open. It outlasts the map: whoever turns the phone finds the wheels as they were. */
class TimeWindowState {
	var isOpen by mutableStateOf(false)
	var night by mutableStateOf(false)
	var pages by mutableStateOf(emptyList<TimeWindow.Page>())
	var page by mutableStateOf(TimeWindow.Page.LEAVE)
	var hour by mutableIntStateOf(0)
	var minute by mutableIntStateOf(0)
	var chosen by mutableStateOf<Date?>(null)
}

/**
 * Where somebody says when a trip is to be made, as in Google Maps: one page for when to leave, one for when to be there, and one for the last connection of a day. The first two have wheels for
 * the time, and all of them a line for the day. What is set there is told to [asked].
 */
class TimeWindow(private val activity: MapActivity, private val asked: AskedTime, state: TimeWindowState) {

	enum class Page(@StringRes val title: Int) {
		LEAVE(R.string.mine_transit_depart_at),
		ARRIVE(R.string.mine_transit_arrive_by),
		LAST(R.string.mine_when_last)
	}

	var isOpen by state::isOpen
		private set
	var night by state::night
		private set
	var pages by state::pages
		private set
	var page by state::page

	/** What the wheels say. */
	var hour by state::hour
	var minute by state::minute

	/** A moment of the day that somebody has chosen. */
	private var chosen by state::chosen

	// The window is one of the phone's own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { TimeWindowUi(this@TimeWindow) }
	}

	fun attach(parent: ViewGroup) = parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

	/** [hasLast]: there can be a last connection. */
	fun open(hasLast: Boolean, night: Boolean) {
		val time = asked.time
		this.night = night
		pages = Page.entries.filter { it != Page.LAST || hasLast }
		page = when {
			time.isLast -> if (hasLast) Page.LAST else Page.LEAVE
			time.arriving -> Page.ARRIVE
			else -> Page.LEAVE
		}
		val at = time.at?.let { if (time.isLast) Date(it.time - LAST_NIGHT_MS) else it }
		val shown = Calendar.getInstance()
		if (at != null && !time.isLast) {
			shown.time = at
		}
		hour = shown.get(Calendar.HOUR_OF_DAY)
		minute = shown.get(Calendar.MINUTE)
		chosen = at
		isOpen = true
	}

	fun close() {
		isOpen = false
	}

	/** The first day there is: today, but tomorrow for a time that has passed today. */
	private val first: Int get() = if (page != Page.LAST && dateOf(0).time < System.currentTimeMillis() - PAST_MS) 1 else 0

	/** The day, counted from the one it is now. */
	val day: Int get() = max(first, chosen?.let(::daysTo) ?: 0)

	/** The night is not over yet: "tomorrow" could be the day it is by the clock as well as the one after it. */
	val isLate: Boolean get() = page == Page.LAST && Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < NIGHT_HOURS

	val hasBefore: Boolean get() = day > first
	val hasAfter: Boolean get() = day < MOST_DAYS

	/** What is chosen: for the last connection the evening of that day. */
	val date: Date get() = dateOf(day)

	fun turnDay(by: Int) {
		chosen = dateOf((day + by).coerceIn(first, MOST_DAYS))
	}

	/** Asks for a day further off. */
	fun askDay() {
		val shown = Calendar.getInstance().apply { time = date }
		DatePickerDialog(UiUtilities.getThemedContext(activity, night), { _, year, month, dayOfMonth ->
			chosen = Calendar.getInstance().apply { set(year, month, dayOfMonth, EVENING, 0) }.time
		}, shown.get(Calendar.YEAR), shown.get(Calendar.MONTH), shown.get(Calendar.DAY_OF_MONTH)).apply {
			datePicker.minDate = dateOf(first).time
			datePicker.maxDate = dateOf(MOST_DAYS).time
		}.show()
	}

	fun set() {
		val time = if (page == Page.LAST) TripTime(startOf(day + 1, NIGHT_HOURS).time, arriving = true, isLast = true) else TripTime(date, page == Page.ARRIVE)
		LOG.info("Asked for: ${page.name.lowercase()}, in ${(time.at!!.time - System.currentTimeMillis()) / 60_000} min")
		close()
		asked.ask(time)
	}

	/** Now is what it is to be. */
	fun reset() {
		close()
		if (asked.time.at != null) {
			asked.ask(TripTime.NOW)
		}
	}

	private fun dateOf(day: Int): Date = if (page == Page.LAST) startOf(day, EVENING).time else startOf(day, hour).apply { set(Calendar.MINUTE, minute) }.time

	/** That hour, so many days on. The trains and buses of a night still belong to the day before it. */
	private fun startOf(day: Int, hour: Int): Calendar = Calendar.getInstance().apply {
		if (page == Page.LAST) {
			add(Calendar.HOUR_OF_DAY, -NIGHT_HOURS)
		}
		add(Calendar.DAY_OF_YEAR, day)
		set(Calendar.HOUR_OF_DAY, hour)
		set(Calendar.MINUTE, 0)
		set(Calendar.SECOND, 0)
		set(Calendar.MILLISECOND, 0)
	}

	private fun daysTo(at: Date): Int {
		val noon = Calendar.getInstance().apply {
			time = at
			if (page == Page.LAST) {
				add(Calendar.HOUR_OF_DAY, -NIGHT_HOURS)
			}
			set(Calendar.HOUR_OF_DAY, NOON)
		}
		return ((noon.timeInMillis - startOf(0, NOON).timeInMillis) / DAY_MS).roundToInt()
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TimeWindow::class.java)
		/** At this hour of the morning the last way of the day before has come to its end. */
		private const val NIGHT_HOURS = 4
		/** So long before that it is the evening of that day, also when the clocks are changed in between. */
		const val LAST_NIGHT_MS = 6 * 3600_000L
		private const val EVENING = 22
		private const val NOON = 12
		private const val DAY_MS = 86_400_000.0
		/** A time this long ago is still now, not tomorrow. */
		private const val PAST_MS = 10 * 60_000L
		/** No timetable goes on for longer. */
		private const val MOST_DAYS = 90
	}
}
