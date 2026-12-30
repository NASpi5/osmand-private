package net.osmand.plus.mine.parking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication

/** Android calls it when a parking time is nearly over, also with the app closed. */
class ParkingReceiver : BroadcastReceiver() {

	override fun onReceive(context: Context, intent: Intent) {
		val app = context.applicationContext as? OsmandApplication ?: return
		val notice = ParkingAlarms.Notice.entries.find { it.name == intent.getStringExtra(NOTICE) } ?: return
		val alarms = ParkingAlarms(app)
		if (alarms.take(notice)) {
			LOG.info("Parking: notice $notice, ${(alarms.until - System.currentTimeMillis()) / 60_000} min before the end")
			ParkingNotice(app).show(alarms.until, alarms.address)
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(ParkingReceiver::class.java)
		internal const val NOTICE = "notice"
	}
}
