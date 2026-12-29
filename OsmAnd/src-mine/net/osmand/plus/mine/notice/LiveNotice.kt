package net.osmand.plus.mine.notice

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.annotation.ColorInt
import net.osmand.PlatformUtil

/**
 * A notification that stays as long as somebody is on the way, and always has the newest. Android 16 gives such a one a place in the status bar, on the lock
 * screen and above all the others, and a bar with the parts of the way, if it goes on, has a title and no views of its own, stands for no group and asks for it.
 */
class LiveNotice(
	val title: String,
	val text: String,
	/** Beside the name of the app: when one is there. */
	val about: String?,
	/** For the status bar. The phone shows none of it if there are more than some seven letters. */
	val short: String?,
	/** For the status bar too: only its shape counts. */
	val sign: Bitmap,
	val picture: Bitmap?,
	@ColorInt val color: Int,
	val bar: Bar? = null
) {
	/** A way as a bar: its parts one after the other, and how far of it one has got. */
	class Bar(val parts: List<Part>, val done: Int,
		/** Where there is a stop on it. */
		val stops: List<Int> = emptyList(),
		/** What moves along it. */
		val sign: Bitmap? = null
	) {
		val length: Int = parts.sumOf { it.length }
	}

	class Part(val length: Int, @ColorInt val color: Int)

	/** [opens]: what a tap on it does. [isHeard]: as loud as its channel is, else nobody notices when it comes or changes. [gone]: it was swiped away. */
	fun build(context: Context, channel: NoticeChannel, opens: PendingIntent, actions: List<Notification.Action>, gone: PendingIntent?, isHeard: Boolean = false): Notification {
		channel.create(context)
		val hasLess = isBrief(isHeard)
		@Suppress("DEPRECATION")
		val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(context, channel.id) else Notification.Builder(context)
		builder.setContentTitle(title).setContentText(text).setSubText(about.takeUnless { hasLess })
			.setSmallIcon(Icon.createWithBitmap(sign)).setLargeIcon(picture).setColor(color)
			.setOngoing(true).setOnlyAlertOnce(!isHeard).setShowWhen(false)
			.setCategory(NAVIGATION).setVisibility(Notification.VISIBILITY_PUBLIC)
			.setContentIntent(opens).setDeleteIntent(gone)
		actions.forEach { builder.addAction(it) }
		if (!isHeard && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			// The only way to say that: another one of its group, which there is not, would have to make the sound
			builder.setGroup(QUIET).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
		}
		if (Build.VERSION.SDK_INT >= ANDROID_16) {
			promote(builder)
		} else if (bar != null && !hasLess) {
			builder.setProgress(bar.length, bar.done, false)
		}
		return builder.build()
	}

	/** All of it is open to every app, and newer than what this one is built against. */
	private fun promote(builder: Notification.Builder) {
		builder.addExtras(Bundle().apply { putBoolean(PROMOTED, true) })
		try {
			if (short != null) {
				Notification.Builder::class.java.getMethod("setShortCriticalText", String::class.java).invoke(builder, short)
			}
			if (bar != null) {
				builder.setStyle(styleOf(bar))
			}
		} catch (e: ReflectiveOperationException) {
			LOG.error("The phone does not know the notification of Android 16", e)
		}
	}

	private fun styleOf(bar: Bar): Notification.Style {
		val style = Class.forName(PROGRESS)
		val segment = Class.forName("$PROGRESS\$Segment")
		val point = Class.forName("$PROGRESS\$Point")
		val number = Int::class.javaPrimitiveType
		val parts = bar.parts.map { part -> segment.getConstructor(number).newInstance(part.length).also { segment.getMethod("setColor", number).invoke(it, part.color) } }
		val made = style.getConstructor().newInstance()
		style.getMethod("setProgressSegments", List::class.java).invoke(made, parts)
		style.getMethod("setProgress", number).invoke(made, bar.done)
		// The colours of the parts say already what lies behind
		style.getMethod("setStyledByProgress", Boolean::class.javaPrimitiveType).invoke(made, false)
		if (bar.stops.isNotEmpty()) {
			val stops = bar.stops.map { stop -> point.getConstructor(number).newInstance(stop).also { point.getMethod("setColor", number).invoke(it, color) } }
			style.getMethod("setProgressPoints", List::class.java).invoke(made, stops)
		}
		if (bar.sign != null) {
			style.getMethod("setProgressTrackerIcon", Icon::class.java).invoke(made, Icon.createWithBitmap(bar.sign))
		}
		return made as Notification.Style
	}

	companion object {
		private val LOG = PlatformUtil.getLog(LiveNotice::class.java)

		const val ANDROID_16 = 36

		/** One that is heard pops up over other apps. Before Android 16 it has a single line there if there is a bar, and what stands beside the app's name takes most of that: it comes without both. */
		fun isBrief(isHeard: Boolean): Boolean = isHeard && Build.VERSION.SDK_INT < ANDROID_16

		private const val PROGRESS = "android.app.Notification\$ProgressStyle"
		private const val QUIET = "mapsand_quiet"
		/** Notification.EXTRA_REQUEST_PROMOTED_ONGOING. */
		private const val PROMOTED = "android.requestPromotedOngoing"
		/** Notification.CATEGORY_NAVIGATION, which the phone knows since Android 9. */
		private const val NAVIGATION = "navigation"
	}
}
