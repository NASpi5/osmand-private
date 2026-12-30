package net.osmand.plus.mine.parking

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils.MINUTE_IN_MILLIS
import net.osmand.plus.OsmandApplication
import kotlin.math.max

/**
 * Two notices for a parking time that ends: one a quarter of an hour before that, and one at the end. An app gets the very minute from Android only with a permission
 * for exact alarms, which this one does not ask for. So each notice has ten minutes in which it may come, and those lie early. A phone that sleeps can still be late
 * with it: a second alarm beside the first may wake it, and the one that is there first tells it.
 *
 * They go when the phone is started anew, and are set again as soon as the app is opened ([renew]).
 */
internal class ParkingAlarms(private val app: OsmandApplication) {

	/** [early]: so long before the end its time begins. [least]: for a shorter stay it would come right after one has parked. */
	enum class Notice(val early: Long, val least: Long) {
		SOON(21 * MINUTE_IN_MILLIS, 30 * MINUTE_IN_MILLIS),
		OVER(8 * MINUTE_IN_MILLIS, 0)
	}

	private val manager = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** The end that they are set for; 0 for none. */
	val until: Long get() = preferences.getLong(UNTIL, 0)
	val address: String get() = preferences.getString(ADDRESS, null).orEmpty()

	/** For a stay that ends [until] then; 0 for none, or one without an end. */
	fun set(until: Long, address: String) {
		preferences.edit().clear().putLong(UNTIL, until).putString(ADDRESS, address).apply()
		ParkingNotice(app).end()
		putAll()
	}

	/** Sets them once more: the phone may have been started anew since. */
	fun renew() {
		if (until > 0) {
			putAll()
		}
	}

	private fun putAll() {
		val manager = manager ?: return
		val now = System.currentTimeMillis()
		for (notice in Notice.entries) {
			for (isWaking in listOf(false, true)) {
				manager.cancel(intent(notice, isWaking))
			}
			val from = max(now, until - notice.early)
			if (until <= now || isTold(notice) || until - now < notice.least) {
				continue
			}
			manager.setWindow(AlarmManager.RTC_WAKEUP, from, WINDOW, intent(notice, false))
			manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, from + WINDOW / 2, intent(notice, true))
		}
	}

	private fun isTold(notice: Notice) = preferences.getBoolean(notice.name, false)

	/** Its time has come. False if it was told already, or if there is nothing to be told by now. */
	fun take(notice: Notice): Boolean {
		if (until == 0L || isTold(notice) || notice == Notice.SOON && isTold(Notice.OVER)) {
			return false
		}
		preferences.edit().putBoolean(notice.name, true).apply()
		return true
	}

	private fun intent(notice: Notice, isWaking: Boolean): PendingIntent =
		PendingIntent.getBroadcast(app, notice.ordinal * 2 + if (isWaking) 1 else 0, Intent(app, ParkingReceiver::class.java).putExtra(ParkingReceiver.NOTICE, notice.name),
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	private companion object {
		const val PREFERENCES = "mapsand_parking"
		const val UNTIL = "until"
		const val ADDRESS = "address"
		/** Android gives no less. */
		const val WINDOW = 10 * MINUTE_IN_MILLIS
	}
}
