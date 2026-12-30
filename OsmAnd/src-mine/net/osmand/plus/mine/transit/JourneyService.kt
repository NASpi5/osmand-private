package net.osmand.plus.mine.transit

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.helpers.LocationCallback
import net.osmand.plus.helpers.LocationServiceHelper
import net.osmand.plus.mine.location.FixChoice
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.AndroidUtils
import kotlin.math.max
import kotlin.math.min

/**
 * Keeps the app going while somebody is on a journey by public transport, with the screen off too, and looks where the phone is. What there is to do then
 * [JourneyTrip] knows. OsmAnd's own service of that kind is there for its routes, and has their notifications.
 */
class JourneyService : Service() {

	private val app get() = application as OsmandApplication
	private var trip: JourneyTrip? = null
	private var places: LocationServiceHelper? = null
	private var awake: PowerManager.WakeLock? = null
	private var awakeAt = 0L
	private var alarmAt = 0L

	/** It is about to begin, says the alarm of the phone. */
	private val alarm = object : BroadcastReceiver() {
		override fun onReceive(context: Context, intent: Intent) {
			// Else the phone could sleep again before that is worked out
			stayAwake()
			// If it came long before that, there is to be another one
			alarmAt = 0
			trip?.look()
		}
	}

	override fun onBind(intent: Intent?): IBinder? = null

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		val trip = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.journeyTrip
		val notification = trip?.notification()
		if (trip == null || notification == null) {
			stopSelf()
			return START_NOT_STICKY
		}
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				startForeground(JourneyNotice.ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
			} else {
				startForeground(JourneyNotice.ID, notification)
			}
		} catch (e: RuntimeException) {
			// The journey is followed all the same, as long as the app is on the screen
			LOG.error("Journey: it cannot go on without the app on the screen", e)
			stopSelf()
			return START_NOT_STICKY
		}
		if (this.trip == null) {
			AndroidUtils.registerBroadcastReceiver(this, BEGINS, alarm, false)
		}
		this.trip = trip
		trip.attach(this)
		return START_NOT_STICKY
	}

	/** [isNear]: it is under way or about to begin, so that the phone has to stay awake and to look where it is. Else it may sleep until [wakesAt]. */
	fun follow(isNear: Boolean, wakesAt: Long) {
		if (isNear) {
			locate()
			stayAwake()
			setAlarm(0)
		} else {
			stopLocating()
			sleep()
			setAlarm(wakesAt)
		}
	}

	/** Nobody is on the journey any more. */
	fun end() {
		stopForeground(STOP_FOREGROUND_REMOVE)
		stopSelf()
	}

	override fun onDestroy() {
		super.onDestroy()
		stopLocating()
		sleep()
		setAlarm(0)
		if (trip != null) {
			unregisterReceiver(alarm)
		}
		trip = null
	}

	private fun locate() {
		if (places != null) {
			return
		}
		val choice = FixChoice(app)
		val callback = object : LocationCallback() {
			override fun onLocationResult(locations: List<Location>) {
				locations.lastOrNull()?.let(choice::take)?.let { trip?.hear(it) }
			}
		}
		val helper = app.createLocationServiceHelper()
		places = helper
		try {
			helper.requestLocationUpdates(callback)
		} catch (e: RuntimeException) {
			// Neither a phone without GPS nor one that may not be asked where it is: the clock says how far one is
			LOG.error("Journey: no location by GPS", e)
		}
		try {
			if (helper.isNetworkLocationUpdatesSupported) {
				helper.requestNetworkLocationUpdates(callback)
			}
		} catch (e: RuntimeException) {
			LOG.error("Journey: no location by network", e)
		}
	}

	private fun stopLocating() {
		try {
			places?.removeLocationUpdates()
		} catch (e: SecurityException) {
			LOG.error("Journey: the location was forbidden meanwhile", e)
		}
		places = null
	}

	/** For some minutes at a time: whatever goes wrong, the phone goes to sleep in the end. */
	private fun stayAwake() {
		val now = SystemClock.elapsedRealtime()
		if (awake != null && now - awakeAt < RENEW_MS) {
			return
		}
		val lock = awake ?: (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mapsand:journey").apply { setReferenceCounted(false) }
		lock.acquire(AWAKE_MS)
		awake = lock
		awakeAt = now
	}

	private fun sleep() {
		awake?.takeIf { it.isHeld }?.release()
		awake = null
	}

	/**
	 * Wakes the phone at that time, or some minutes later: it needs a permission for more than that. As it is, an alarm may be late by three quarters of the time that it was
	 * set ahead, and by an hour at most. So it is set for so much sooner, and if it comes sooner, for the rest of the time again. 0: none is needed.
	 */
	private fun setAlarm(at: Long) {
		if (at == alarmAt) {
			return
		}
		alarmAt = at
		val alarms = getSystemService(ALARM_SERVICE) as AlarmManager
		val wakes = PendingIntent.getBroadcast(this, 0, Intent(BEGINS).setPackage(packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
		if (at == 0L) {
			alarms.cancel(wakes)
		} else {
			val now = System.currentTimeMillis()
			val latest = at + LATE_MS
			alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, min(at, max(now + (latest - now) * 4 / 7, latest - MOST_LATE_MS)), wakes)
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(JourneyService::class.java)
		private const val BEGINS = "net.osmand.plus.mine.JOURNEY_BEGINS"
		private const val AWAKE_MS = 10 * 60_000L
		private const val RENEW_MS = 60_000L
		/** Early enough all the same: see [JourneyTrip]. */
		private const val LATE_MS = 8 * 60_000L
		private const val MOST_LATE_MS = 60 * 60_000L

		/** While the app is on the screen: only then it may. */
		fun start(app: OsmandApplication) {
			try {
				app.startService(Intent(app, JourneyService::class.java))
			} catch (e: RuntimeException) {
				LOG.error("Journey: the service does not start", e)
			}
		}
	}
}
