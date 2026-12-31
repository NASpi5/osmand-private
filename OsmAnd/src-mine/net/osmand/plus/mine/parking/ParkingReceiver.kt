package net.osmand.plus.mine.parking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import net.osmand.plus.OsmandApplication

/** Android calls it when a parking time may be nearly over, also with the app closed. It can be too early for that, see [ParkingAlarms]. */
class ParkingReceiver : BroadcastReceiver() {

	override fun onReceive(context: Context, intent: Intent) {
		(context.applicationContext as? OsmandApplication)?.let { ParkingAlarms(it).renew() }
	}
}
