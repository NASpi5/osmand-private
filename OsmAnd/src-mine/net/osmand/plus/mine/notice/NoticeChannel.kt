package net.osmand.plus.mine.notice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import net.osmand.plus.R

/** The kinds of notifications that the app has of its own: each has a switch in the settings of the phone. */
enum class NoticeChannel(val id: String, @StringRes private val title: Int, private val importance: Int) {

	/** The next turn of a trip. It makes no sound, for the voice says it. */
	TRIP("mapsand_trip", R.string.mine_notice_trips, NotificationManager.IMPORTANCE_LOW),

	/** What there is to do on a journey by public transport. When that is something new it is heard, and for a moment lies over what is on the screen. */
	JOURNEY("mapsand_journey", R.string.mine_notice_journeys, NotificationManager.IMPORTANCE_HIGH),

	/** The time that the car may stand where it was left is nearly over. */
	PARKING("mapsand_parking", R.string.mine_notice_parking, NotificationManager.IMPORTANCE_HIGH);

	/** As often as one likes: the phone keeps the one that is there, and what was set for it. */
	fun create(context: Context) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(id, context.getString(title), importance))
		}
	}
}
