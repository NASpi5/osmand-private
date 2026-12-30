package net.osmand.plus.mine.transit

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.notice.LiveNotice
import net.osmand.plus.mine.notice.NoticeArt
import net.osmand.plus.mine.notice.NoticeChannel
import net.osmand.plus.utils.AndroidUtils
import kotlin.math.max

/**
 * What there is to do next on a journey without the app on the screen: in the status bar, on the lock screen and above the other notifications, with all of
 * the way as a bar in the colours of its lines. It is heard when it is time to go, to get off, and when something goes wrong.
 */
internal class JourneyNotice(private val app: OsmandApplication, private val trip: JourneyTrip) {

	/** What one can read and see in the last one. */
	private var told: List<Any?>? = null
	private var ready: Notification? = null
	private var shown: Notification? = null

	/** What there was to do then. */
	private var step: JourneyTrip.Step? = null

	/** When the last one came without some of what there is to see, to be read at a glance; 0 if it has all of it. */
	private var briefAt = 0L

	/** It was swiped away: it does not come back before there is something new to hear. */
	private var isGone = false
	private val art = NoticeArt(app)
	private val words = StepWords(app)

	init {
		listen(GONE) { isGone = true }
		listen(END) { trip.end() }
		listen(ANEW) { trip.searchAnew() }
	}

	/** As the journey stands now; the very same object as before if there is nothing new to see. Null if there is nothing to be shown. */
	fun build(): Notification? {
		val now = trip.step ?: return null
		val journey = now.journey
		val progress = now.progress
		val hitch = now.hitch
		val before = step
		val isHeard = before != null && (hitch != null && hitch != before.hitch || !progress.isAs(before.progress) && isLoud(progress))
		step = now
		if (isHeard) {
			isGone = false
		}
		if (isGone) {
			return null
		}
		val said = words.of(journey, progress, hitch, trip.to, trip.now)
		// What is wrong further ahead stands under what there is to do now
		val text = hitch?.takeIf { !said.isHitch }?.let { words.of(it, journey).title } ?: said.text
		val about = if (hitch == null && progress.doing != Doing.THERE) words.arrival(journey, trip.now) else null
		val bar = bar(journey, progress)
		val seen = listOf(said.title, text, said.short, about, said.icon, hitch != null, bar.done.toLong() * STEPS / bar.length)
		val clock = SystemClock.elapsedRealtime()
		if (isHeard || ready == null || seen != told || briefAt > 0 && clock - briefAt > BRIEF_MS) {
			told = seen
			briefAt = if (LiveNotice.isBrief(isHeard)) clock else 0L
			val color = if (said.isHitch) app.getColor(R.color.mine_late_light) else said.ride?.color ?: app.getColor(R.color.mine_accent_light)
			val actions = listOfNotNull(if (hitch != null) action(R.drawable.mine_ic_refresh, R.string.mine_follow_anew, ANEW) else null, action(R.drawable.mine_ic_close, R.string.mine_notice_end, END))
			ready = LiveNotice(said.title, text, about, said.short, art.sign(said.icon), art.picture(said.icon, color), color, bar)
				.build(app, NoticeChannel.JOURNEY, opens(), actions, broadcast(GONE), isHeard)
		}
		return ready
	}

	/** Brings up to date what is there. */
	@SuppressLint("MissingPermission")
	fun refresh() {
		val next = build()
		if (next == null) {
			shown = null
		} else if (next !== shown && AndroidUtils.hasPostNotificationPermission(app)) {
			app.getSystemService(NotificationManager::class.java)?.notify(ID, next)
			shown = next
		}
	}

	fun end() {
		app.getSystemService(NotificationManager::class.java)?.cancel(ID)
		told = null
		ready = null
		shown = null
		step = null
		isGone = false
	}

	/** Who has the journey on the screen sees where to go. When to get off nobody may miss. */
	private fun isLoud(progress: Progress): Boolean = progress.doing == Doing.GET_OFF
		|| !app.settings.MAP_ACTIVITY_ENABLED && (progress.doing == Doing.WALK || progress.doing == Doing.THERE)

	/** All of the journey, a second as long as the other. What one waits is a part of the walk before it. */
	private fun bar(journey: Journey, progress: Progress): LiveNotice.Bar {
		val legs = journey.legs
		fun begins(index: Int): Long = legs[index].from.at.time
		fun lasts(index: Int): Int = max(1, (((if (index < legs.lastIndex) begins(index + 1) else legs[index].to.at.time) - begins(index)) / 1000).toInt())
		val behind = (0 until progress.index).sumOf(::lasts)
		val now = when (progress.doing) {
			Doing.LEAVE, Doing.WAIT -> 0
			Doing.THERE -> lasts(progress.index)
			else -> (lasts(progress.index) * progress.share).toInt()
		}
		val done = behind + now
		val parts = ArrayList<LiveNotice.Part>()
		if (done > 0) {
			parts += LiveNotice.Part(done, app.getColor(R.color.mine_behind))
		}
		for (index in progress.index..legs.lastIndex) {
			val length = lasts(index) - if (index == progress.index) now else 0
			val color = if (legs[index].isWalk && !legs[index].isDriven) app.getColor(R.color.mine_accent_dark) else legs[index].color
			if (length > 0) {
				// The phone has room for some ten of them
				val last = parts.lastOrNull()?.takeIf { parts.size > 1 && (it.color == color || parts.size == MOST_PARTS) }
				if (last == null) {
					parts += LiveNotice.Part(length, color)
				} else {
					parts[parts.lastIndex] = LiveNotice.Part(last.length + length, last.color)
				}
			}
		}
		val leg = legs[progress.index]
		val mover = if (leg.isWalk || progress.doing == Doing.WAIT) art.mover(app.getColor(R.color.mine_accent_light)) else art.mover(modeIcon(leg.mode), leg.color)
		return LiveNotice.Bar(parts, done, sign = mover)
	}

	private fun listen(action: String, act: () -> Unit) {
		AndroidUtils.registerBroadcastReceiver(app, action, object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) = act()
		}, false)
	}

	private fun action(@DrawableRes icon: Int, @StringRes title: Int, action: String): Notification.Action =
		Notification.Action.Builder(Icon.createWithResource(app, icon), app.getString(title), broadcast(action)).build()

	private fun opens(): PendingIntent = PendingIntent.getActivity(app, 0, Intent(app, MapActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	private fun broadcast(action: String): PendingIntent = PendingIntent.getBroadcast(app, 0, Intent(action).setPackage(app.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	companion object {
		const val ID = 121
		private const val GONE = "net.osmand.plus.mine.JOURNEY_NOTICE_GONE"
		private const val END = "net.osmand.plus.mine.JOURNEY_END"
		private const val ANEW = "net.osmand.plus.mine.JOURNEY_ANEW"
		private const val STEPS = 200
		/** By then it is among the others. */
		private const val BRIEF_MS = 8000L
		private const val MOST_PARTS = 10
	}
}
