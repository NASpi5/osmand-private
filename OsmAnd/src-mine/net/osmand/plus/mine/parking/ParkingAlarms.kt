package net.osmand.plus.mine.parking

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils.HOUR_IN_MILLIS
import android.text.format.DateUtils.MINUTE_IN_MILLIS
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import kotlin.math.max
import kotlin.math.min

/**
 * Two notices for a parking time that ends: one about twenty minutes before that, and one right before it. An app gets the very minute from Android only with a permission
 * for exact alarms, which this one does not ask for. So each notice has ten minutes in which it may come, and those are over before the end. A phone that has lain
 * still for long does not wake for such an alarm. A second one beside it does, but takes its time, see [soonest]. The one that is there first tells it. A stay of some
 * minutes has the last notice alone, in its second half.
 *
 * They go when the phone is started anew, and are set again as soon as the app is opened ([renew]).
 */
internal class ParkingAlarms(private val app: OsmandApplication) {

	/** [early]: so long before the end its time begins. */
	enum class Notice(val early: Long) {
		SOON(25 * MINUTE_IN_MILLIS),
		OVER(12 * MINUTE_IN_MILLIS)
	}

	private val manager = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** The end that they are set for; 0 for none. */
	val until: Long get() = preferences.getLong(UNTIL, 0)
	var address: String
		get() = preferences.getString(ADDRESS, null).orEmpty()
		set(address) {
			if (address != this.address) {
				preferences.edit().putString(ADDRESS, address).apply()
			}
		}

	/** For a stay that ends [until] then; 0 for none, or one without an end. */
	fun set(until: Long, address: String) {
		val stay = until - System.currentTimeMillis()
		// The first one would come right after one has parked
		preferences.edit().clear().putLong(UNTIL, until).putLong(STAY, stay).putString(ADDRESS, address).putBoolean(Notice.SOON.name, stay < SHORT_STAY).apply()
		ParkingNotice(app).end()
		putAll()
	}

	/** Tells what is to be told by now, and sets those that are left: one of them has woken the app, or somebody has opened it, and the phone may have been started anew since. */
	fun renew() {
		val now = System.currentTimeMillis()
		if (until > 0 && now < until + LATE) {
			// Two at once say no more than the last one
			Notice.entries.lastOrNull { now >= begins(it) }?.let(::tell)
			putAll()
		}
	}

	private fun begins(notice: Notice): Long {
		val stay = preferences.getLong(STAY, Long.MAX_VALUE)
		return until - if (stay <= Notice.OVER.early) stay / 2 else notice.early
	}

	private fun putAll() {
		val manager = manager ?: return
		val now = System.currentTimeMillis()
		for (notice in Notice.entries) {
			for (isWaking in listOf(false, true)) {
				manager.cancel(intent(notice, isWaking))
			}
			if (until <= now || isTold(notice)) {
				continue
			}
			val from = max(now, begins(notice))
			manager.setWindow(AlarmManager.RTC_WAKEUP, from, WINDOW, intent(notice, false))
			manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, soonest(now, min(from + WINDOW, until)), intent(notice, true))
		}
	}

	/**
	 * When an alarm that wakes the phone is to be set for, to be there by [latest]: in its sleep the phone gives it up to three quarters more than the time that it was set for. It may well
	 * come long before there is anything to tell, and is set once more then.
	 */
	private fun soonest(now: Long, latest: Long): Long = now + (latest - now) * 4 / 7

	private fun isTold(notice: Notice) = preferences.getBoolean(notice.name, false)

	/** Once each, and not the first one after the last. */
	private fun tell(notice: Notice) {
		if (isTold(notice) || isTold(Notice.OVER)) {
			return
		}
		preferences.edit().putBoolean(Notice.SOON.name, true).putBoolean(notice.name, true).apply()
		LOG.info("Parking: notice $notice, ${(until - System.currentTimeMillis()) / MINUTE_IN_MILLIS} min before the end")
		ParkingNotice(app).show(until, address)
	}

	private fun intent(notice: Notice, isWaking: Boolean): PendingIntent =
		PendingIntent.getBroadcast(app, notice.ordinal * 2 + if (isWaking) 1 else 0, Intent(app, ParkingReceiver::class.java),
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	private companion object {
		val LOG = PlatformUtil.getLog(ParkingAlarms::class.java)
		const val PREFERENCES = "mapsand_parking"
		const val UNTIL = "until"
		/** How long it was to be when it was set. */
		const val STAY = "stay"
		const val ADDRESS = "address"
		/** Android gives no less. */
		const val WINDOW = 10 * MINUTE_IN_MILLIS
		const val SHORT_STAY = 40 * MINUTE_IN_MILLIS
		/** So long after the end it is still worth a word. */
		const val LATE = 2 * HOUR_IN_MILLIS
	}
}
