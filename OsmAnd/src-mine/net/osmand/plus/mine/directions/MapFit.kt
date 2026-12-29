package net.osmand.plus.mine.directions

import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.views.OsmandMapTileView.TouchListener
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * What the map shows above the directions. OsmAnd fits the route into it when the sheet opens, when that changes its height, and
 * once more a moment after each route has come; the other ways to go come after that. Each time the map would break off its
 * movement and begin another one, to where it was going already or to nearly the same place.
 *
 * A map that fingers have moved stays as they left it, whatever comes and wherever the sheet goes, until the directions are about
 * something else ([Question]) or something is to be looked at.
 */
class MapFit(private val activity: MapActivity) {

	private data class Room(val width: Int, val height: Int, val top: Int)

	/** What the directions are about. [from]: null for where the phone is. */
	private data class Question(val mode: ApplicationMode?, val from: LatLon?, val stops: List<LatLon>, val to: LatLon?)

	private val app = activity.getApp()
	private val map get() = activity.mapView

	/** What was fitted into the map last, into how much of it, and when. */
	private var last: QuadRect? = null
	private var room = Room(0, 0, 0)
	private var at = 0L

	/** What the directions were about when fingers last moved the map. */
	private var held: Question? = null

	/** What the sheet is to fit in instead of the ways, while [look] has it do so. */
	var part: QuadRect? = null
		private set

	/** Hears of each touch on the map before that does, whichever engine draws it. */
	private val fingers = object : TouchListener {
		private val slops = ViewConfiguration.get(activity)
		private var x = 0f
		private var y = 0f
		private var liftedAt = 0L
		private var isMoving = false

		private fun isNear(event: MotionEvent, reach: Int) = abs(event.x - x) <= reach && abs(event.y - y) <= reach

		override fun onTouchEvent(event: MotionEvent) {
			val moves = when (event.actionMasked) {
				MotionEvent.ACTION_DOWN -> {
					// The second tap of two zooms the map
					val isSecond = event.eventTime - liftedAt < ViewConfiguration.getDoubleTapTimeout() && isNear(event, slops.scaledDoubleTapSlop)
					x = event.x
					y = event.y
					isMoving = false
					isSecond
				}
				MotionEvent.ACTION_MOVE -> !isNear(event, slops.scaledTouchSlop)
				MotionEvent.ACTION_POINTER_DOWN -> true
				MotionEvent.ACTION_UP -> {
					liftedAt = event.eventTime
					false
				}
				else -> false
			}
			if (moves && !isMoving) {
				isMoving = true
				if (app.routingHelper.isRoutePlanningMode || activity.mapRouteInfoMenu.isVisible) {
					held = question()
				}
			}
		}
	}

	fun attach() = map.addTouchListener(fingers)

	fun detach() = map.removeTouchListener(fingers)

	private fun question(): Question {
		val targets = app.targetPointsHelper
		return Question(app.routingHelper.appMode, targets.pointToStart?.latLon, targets.intermediatePointsLatLon, targets.pointToNavigate?.latLon)
	}

	/**
	 * Called before [part] is fitted into the free part of the map: [width] by [height] pixels, from [top] on (0: all there is).
	 * True: the map shows it already, or is on its way to do so, about as large as it would be then.
	 */
	fun isShown(part: QuadRect, width: Int, height: Int, top: Int): Boolean {
		held?.let {
			if (it == question()) {
				return true
			}
			release()
		}
		val box = map.rotatedTileBox
		val next = Room(if (width > 0) width else box.pixWidth, if (height > 0) height else box.pixHeight, top)
		val before = last
		val now = SystemClock.uptimeMillis()
		if (before != null && next == room && now - at < RECENT_MILLIS) {
			val scale = scaleFor(part, part, next)
			val shown = scaleFor(before, before, next)
			if (scale > shown * SMALLER && scaleFor(part, before, next) < shown * LARGER) {
				return true
			}
		}
		last = QuadRect(part)
		room = next
		at = now
		return false
	}

	/** The sheet of the directions opens: the map was elsewhere in between. */
	fun forget() {
		last = null
	}

	/** Something else is to be seen, or the directions are left: also a map that fingers have moved goes there. */
	fun release() {
		held = null
		last = null
	}

	/** A look at a spot, with so many [metres] around it to each side: a step of the way, or where the phone is. */
	fun look(at: LatLon, metres: Double, isLow: Boolean = false) =
		look(QuadRect(at.longitude, at.latitude, at.longitude, at.latitude), isLow, metres)

	/**
	 * A look at a part of the way: all of [part], and at least so many [metres] to each side of its middle. When the sheet next moves
	 * it is the ways again. [isLow]: the sheet makes room for it.
	 */
	fun look(part: QuadRect, isLow: Boolean = false, metres: Double = LEAST_METRES) {
		this.part = part.withRoom(metres)
		release()
		val menu = activity.mapRouteInfoMenu
		if (isLow) {
			menu.openMenuHeaderOnly()
		}
		// Also where the sheet was down before, or lies beside the map
		menu.findMenuFragment()?.get()?.takeIf { it.isVisible }?.fitRouteToMap()
		this.part = null
	}

	/** Degrees for each pixel, for all of [part] to be in the [room] with the middle of [middle] in the middle of that. */
	private fun scaleFor(part: QuadRect, middle: QuadRect, room: Room): Double {
		val latitude = (middle.top + middle.bottom) / 2
		val longitude = (middle.left + middle.right) / 2
		val narrower = cos(Math.toRadians(latitude))
		val turn = Math.toRadians(map.rotate.toDouble())
		var aside = 0.0
		var along = 0.0
		for (x in doubleArrayOf(part.left, part.right)) {
			for (y in doubleArrayOf(part.top, part.bottom)) {
				val east = (x - longitude) * narrower
				val north = y - latitude
				aside = maxOf(aside, abs(east * cos(turn) + north * sin(turn)))
				along = maxOf(along, abs(east * sin(turn) - north * cos(turn)))
			}
		}
		return maxOf(aside / maxOf(room.width, 1), along / maxOf(room.height, 1))
	}

	private companion object {
		/** Later the map may have been taken elsewhere, and what comes then is to be shown. */
		const val RECENT_MILLIS = 3000L
		/** The route is fitted into four fifths of the map: something so much larger is still on the screen. */
		const val LARGER = 1.2
		/** Something smaller than this is worth going closer. */
		const val SMALLER = 0.75
		/** A walk across the road does not need all of the screen. */
		const val LEAST_METRES = 90.0
	}
}

/** All of this part of the map, and at least so many [metres] to each side of its middle. */
internal fun QuadRect.withRoom(metres: Double): QuadRect {
	val latitude = (top + bottom) / 2
	val longitude = (left + right) / 2
	val north = metres / METRES_A_DEGREE
	val east = north / cos(Math.toRadians(latitude))
	return QuadRect(minOf(left, longitude - east), maxOf(top, latitude + north), maxOf(right, longitude + east), minOf(bottom, latitude - north))
}

private const val METRES_A_DEGREE = 111_320.0
