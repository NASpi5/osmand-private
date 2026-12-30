package net.osmand.plus.mine.parking

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.notice.NoticeChannel
import net.osmand.plus.utils.AndroidUtils
import java.util.Date

/** Tells that a parking time is nearly over, with a clock that counts down to its end. A tap leads to where the car stands. */
internal class ParkingNotice(private val app: OsmandApplication) {

	/** For a stay that ends [until] then, at this [address]. */
	@SuppressLint("MissingPermission")
	fun show(until: Long, address: String) {
		if (!AndroidUtils.hasPostNotificationPermission(app)) {
			return
		}
		NoticeChannel.PARKING.create(app)
		val isOver = until <= System.currentTimeMillis()
		val end = DateFormat.getTimeFormat(app).format(Date(until))
		val notice = NotificationCompat.Builder(app, NoticeChannel.PARKING.id)
			.setSmallIcon(R.drawable.mine_ic_parking)
			.setColor(app.getColor(R.color.mine_accent_light))
			.setContentTitle(app.getString(if (isOver) R.string.mine_parking_over else R.string.mine_parking_ends, end))
			.setContentText(address.ifEmpty { app.getString(R.string.mine_parking_where) })
			.setWhen(until)
			.setShowWhen(true)
			.setUsesChronometer(true)
			.setChronometerCountDown(true)
			.setCategory(NotificationCompat.CATEGORY_REMINDER)
			.setPriority(NotificationCompat.PRIORITY_HIGH)
			.setContentIntent(opens())
			.setAutoCancel(true)
			.build()
		app.getSystemService(NotificationManager::class.java)?.notify(ID, notice)
	}

	fun end() {
		app.getSystemService(NotificationManager::class.java)?.cancel(ID)
	}

	private fun opens(): PendingIntent = PendingIntent.getActivity(app, ID, Intent(app, MapActivity::class.java).putExtra(OPENS, true),
		PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	companion object {
		private const val ID = 122
		private const val OPENS = "mapsand_parking"

		/** Whether a tap on it has brought the app up. True once for each: the app keeps the [intent], and comes up again with it later on. */
		fun takeTap(intent: Intent?): Boolean {
			val isTapped = intent != null && intent.hasExtra(OPENS) && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
			intent?.removeExtra(OPENS)
			return isTapped
		}
	}
}
