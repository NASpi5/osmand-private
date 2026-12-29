package net.osmand.plus.mine.notice

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import net.osmand.PlatformUtil
import net.osmand.data.ValueHolder
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.directions.RouteSteps
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.notifications.NavigationNotification
import net.osmand.plus.routing.IRouteInformationListener
import net.osmand.plus.routing.NextDirectionInfo
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.router.TurnType
import java.util.Date
import kotlin.math.max

/**
 * The next turn of a trip by car, by bicycle or on foot without the app on the screen: in the status bar, on the lock screen and above the other notifications.
 * Android 16 keeps that place for notifications of one kind, which OsmAnd's own is not; there this one stands in for it, with the arrow, how far it is
 * until the turn, and all of the way as a bar.
 */
class TripNotice(private val app: OsmandApplication) : IRouteInformationListener {

	/** What one can read and see in the last one. */
	private var told: List<Any?>? = null
	private var ready: Notification? = null

	/** It was swiped away: it does not come back before the next trip. */
	private var isGone = false
	private val art = NoticeArt(app)
	private val steps = RouteSteps(app)

	init {
		app.routingHelper.addListener(this)
		AndroidUtils.registerBroadcastReceiver(app, GONE, object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) {
				isGone = true
			}
		}, false)
	}

	/** Whether it is this one that is to be shown. In a car the app has a screen of its own, and OsmAnd's notification knows how to get there. */
	val isWanted: Boolean
		get() = Build.VERSION.SDK_INT >= LiveNotice.ANDROID_16 && app.carNavigationSession == null && app.routingHelper.isFollowingMode && !app.routingHelper.isPublicTransportMode

	/** As the trip stands now; the very same object as before if there is nothing new to see. [isBegun]: the trip begins. Null: nobody wants it any more. */
	@Synchronized
	fun build(isBegun: Boolean): NotificationCompat.Builder? {
		if (isBegun) {
			isGone = false
			told = null
		}
		if (isGone) {
			return null
		}
		val now = read()
		val seen = now.seen
		if (ready == null || seen != told) {
			told = seen
			ready = now.write().build(app, NoticeChannel.TRIP, opens(), listOf(ends()), broadcast(GONE))
		}
		return ready?.let { Ready(app, NoticeChannel.TRIP.id, it) }
	}

	/** One that is made already, for those who ask for how to make it. */
	private class Ready(context: Context, channel: String, private val notification: Notification) : NotificationCompat.Builder(context, channel) {
		override fun build(): Notification = notification
	}

	/** The next turn, and how much of the way lies behind. */
	private inner class Turn(val title: String, val text: String, val about: String, val short: String?, val turn: TurnType?, val length: Int, val done: Int, val stops: List<Int>) {

		/** The bar moves in steps that one can see. */
		val seen: List<Any?> get() = listOf(title, text, about, short, turn?.toXmlString(), length, done.toLong() * STEPS / max(1, length), stops.size)

		fun write(): LiveNotice {
			val color = app.getColor(R.color.mine_nav_banner)
			val blue = app.getColor(R.color.mine_accent_light)
			val parts = listOf(LiveNotice.Part(done, app.getColor(R.color.mine_behind)), LiveNotice.Part(length - done, blue)).filter { it.length > 0 }
			return LiveNotice(title, text, about, short, if (turn == null) art.sign(R.drawable.ic_action_flag) else art.sign(turn),
				if (turn == null) art.picture(R.drawable.ic_action_flag, color) else art.picture(turn, color), color,
				LiveNotice.Bar(parts, done, stops, art.mover(blue)).takeIf { length > 0 })
		}
	}

	private fun read(): Turn {
		val routing = app.routingHelper
		val route = routing.route
		val isFound = routing.isRouteCalculated
		val left = routing.leftDistance
		val length = max(route.wholeDistance, left)
		val done = length - left
		val seconds = routing.leftTime
		val arrival = DateFormat.getTimeFormat(app).format(Date(System.currentTimeMillis() + seconds * 1000L))
		val about = if (isFound) app.getString(R.string.mine_notice_arrival, arrival, tripTime(app, seconds)) else ""
		// More than four of them the phone does not show
		val stops = if (isFound) route.intermediatePointInfos.map { done + it.distance }.filter { it in 1 until length }.take(MOST_STOPS) else emptyList()
		val next = if (isFound) routing.getNextRouteDirectionInfo(NextDirectionInfo(), true) else null
		val direction = next?.directionInfo
		if (next == null || direction == null || next.distanceTo < 0) {
			val error = routing.lastRouteCalcErrorShort.orEmpty()
			return Turn(app.getString(if (isFound) R.string.mine_follow_route else R.string.mine_rerouting), error, about, null, TurnType.straight(), length, done, stops)
		}
		val ahead = steps.ahead(direction, route, app.targetPointsHelper.pointToNavigate?.onlyName.orEmpty())
		if (app.locationProvider.lastKnownLocation == null) {
			// Nobody knows how far it still is
			return Turn(app.getString(R.string.mine_notice_no_location), listOfNotNull(ahead.what, ahead.where).joinToString(" · "), about, null, ahead.turn, length, done, stops)
		}
		val distance = OsmAndFormatter.getFormattedDistance(next.distanceTo.toFloat(), app)
		return Turn("$distance · ${ahead.what}", ahead.where.orEmpty(), about, distance.takeIf { next.distanceTo >= AT_HAND_M }, ahead.turn, length, done, stops)
	}

	private fun opens(): PendingIntent = PendingIntent.getActivity(app, 0, Intent(app, MapActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	private fun ends(): Notification.Action = Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_action_close), app.getString(R.string.mine_notice_end),
		broadcast(NavigationNotification.OSMAND_STOP_NAVIGATION_SERVICE_ACTION)).build()

	private fun broadcast(action: String): PendingIntent = PendingIntent.getBroadcast(app, 0, Intent(action).setPackage(app.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	override fun newRouteIsCalculated(newRoute: Boolean, showToast: ValueHolder<Boolean>) = Unit

	override fun routeWasCancelled() = Unit

	/** On the screen the app says itself that one is there. Else this does, for a minute. */
	@SuppressLint("MissingPermission")
	override fun routeWasFinished() {
		if (app.settings.MAP_ACTIVITY_ENABLED || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !AndroidUtils.hasPostNotificationPermission(app)) {
			return
		}
		NoticeChannel.TRIP.create(app)
		val color = app.getColor(R.color.mine_nav_banner)
		val notification = Notification.Builder(app, NoticeChannel.TRIP.id).setContentTitle(app.getString(R.string.mine_notice_there)).setContentText(app.targetPointsHelper.pointToNavigate?.onlyName)
			.setSmallIcon(Icon.createWithBitmap(art.sign(R.drawable.ic_action_flag))).setLargeIcon(art.picture(R.drawable.ic_action_flag, color)).setColor(color)
			.setContentIntent(opens()).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PUBLIC).setTimeoutAfter(THERE_MILLIS).build()
		app.getSystemService(NotificationManager::class.java)?.notify(THERE_ID, notification)
		LOG.info("Notification: the trip has come to its end")
	}

	private companion object {
		val LOG = PlatformUtil.getLog(TripNotice::class.java)
		const val GONE = "net.osmand.plus.mine.TRIP_NOTICE_GONE"
		const val THERE_ID = 120
		const val THERE_MILLIS = 60_000L
		/** So near to it the arrow says enough. */
		const val AT_HAND_M = 50
		const val MOST_STOPS = 4
		const val STEPS = 200
	}
}
