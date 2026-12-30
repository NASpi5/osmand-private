package net.osmand.plus.mine.map

import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import net.osmand.PlatformUtil
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The finger on one of OsmAnd's sheets, on an upright screen. The [sheet] goes with it, is caught by it on its way, and goes on as fast as it was let
 * go: to one of its heights by its [glide], or through its page. A page that is read moves up with all of its sheet. OsmAnd laid the sheet out anew at
 * each step of the finger, and took 200 ms for every way that was left.
 *
 * What is on the sheet gets each touch first. A tap on its head is one where no button took it: with OsmAnd one on "Share" pulled the sheet up as well.
 */
class SheetHand(private val sheet: View, private val glide: SheetGlide, private val held: Held) {

	/** What the finger does to a sheet. */
	interface Held {

		val stops: SheetStops

		fun moveTo(y: Int)

		/** It is to come to rest there: at one of its heights, or where it is in its page. */
		fun letGo(y: Int)

		/** It is to leave the screen. */
		fun throwAway()

		fun onHeadTapped()

		/** What has been put off as long as the hand was [isBusy]. */
		fun onRest()
	}

	private val slop: Int
	private val slowest: Int
	private val fastest: Float
	private val throwLeast = SheetStops.THROW_LEAST_DP * sheet.resources.displayMetrics.density
	private val scroller = OverScroller(sheet.context)
	private var tracker: VelocityTracker? = null

	private var pointer = MotionEvent.INVALID_POINTER_ID
	private var downX = 0f
	private var downY = 0f

	/** From the finger that has the sheet to the sheet's edge. */
	private var grip = 0f

	/** Where the sheet was when the finger took it. */
	private var start = 0f

	private var isDragged = false
		set(value) {
			field = value
			glide.isHeld = value || isRunning
		}

	/** The page goes on by itself. */
	private var isRunning = false
		set(value) {
			field = value
			glide.isHeld = value || isDragged
		}

	/** The finger has gone to the side first: a row of photos may move, but not the sheet. */
	private var isAside = false

	/** Nothing on the sheet wants this finger. */
	private var isOurs = false

	private var isPutOff = false

	init {
		val numbers = ViewConfiguration.get(sheet.context)
		slop = numbers.scaledTouchSlop
		slowest = numbers.scaledMinimumFlingVelocity
		fastest = numbers.scaledMaximumFlingVelocity.toFloat()
	}

	/** Asked before the sheet is put somewhere for another reason than the finger. If so, that is to be done with [Held.onRest]. */
	fun isBusy(): Boolean {
		val isBusy = isDragged || isRunning
		isPutOff = isPutOff || isBusy
		return isBusy
	}

	/**
	 * Each touch comes by here first, also one that something on the sheet has. True: the sheet takes it from there. [isOnBar]: it is on what lies over
	 * the top of the page: a button there is meant, and the page runs on until the finger moves it.
	 */
	fun intercepts(event: MotionEvent, isOnBar: Boolean = false): Boolean {
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				begin(event, isOnBar)
				return isDragged || !isOnBar && downY < held.stops.bar
			}
			MotionEvent.ACTION_MOVE -> follow(event)
			MotionEvent.ACTION_POINTER_UP -> change(event)
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> forget()
		}
		return isDragged
	}

	/** Those that nothing on the sheet has, or that were taken from there. */
	fun touch(event: MotionEvent): Boolean {
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> isOurs = true
			MotionEvent.ACTION_MOVE -> follow(event)
			MotionEvent.ACTION_POINTER_UP -> change(event)
			MotionEvent.ACTION_UP -> {
				follow(event)
				if (isDragged) {
					letGo(speed())
				} else if (isOurs && !isAside && event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() && downY < held.stops.head) {
					held.onHeadTapped()
				}
				forget()
			}
			MotionEvent.ACTION_CANCEL -> {
				if (isDragged) {
					letGo(0f)
				}
				forget()
			}
		}
		return true
	}

	/** Its [glide] has come to where it went. */
	fun onArrival() {
		if (!isDragged && !isRunning) {
			rest()
		}
	}

	/** The sheet is sent somewhere else, or something else is about to be on it: its page does not run on. */
	fun stopRun() {
		if (isRunning) {
			isRunning = false
			scroller.abortAnimation()
		}
	}

	/** The sheet is gone. */
	fun end() {
		isDragged = false
		isRunning = false
		scroller.abortAnimation()
		forget()
	}

	private fun begin(event: MotionEvent, isOnBar: Boolean) {
		if (isDragged) {
			// The end of that never came
			letGo(0f)
		}
		forget()
		pointer = event.getPointerId(0)
		downX = event.x
		downY = event.y + sheet.y
		tracker = VelocityTracker.obtain()
		track(event)
		// The last few steps of a way are no reason to take a tap for a stop
		if (!isOnBar && (glide.catchIt(slop) || isRunning && abs(scroller.finalY - scroller.currY) > slop)) {
			// What was to be done at the end of that way, which it does not get to now
			isPutOff = true
			take(sheet.y - downY)
		}
	}

	private fun follow(event: MotionEvent) {
		val index = event.findPointerIndex(pointer)
		if (index < 0) {
			return
		}
		track(event)
		val x = event.getX(index)
		val y = event.getY(index) + sheet.y
		if (!isDragged && !isAside) {
			val aside = abs(x - downX)
			val up = downY - y
			if (abs(up) > slop && abs(up) > aside) {
				// Less the way that told it from a tap, or it would jump
				take(sheet.y - downY + if (up > 0) slop else -slop)
			} else if (aside > slop) {
				isAside = true
			}
		}
		if (isDragged) {
			val stops = held.stops
			val to = (y + grip).coerceIn(stops.end.toFloat(), maxOf(stops.end, if (stops.isClosable) stops.room else stops.lowest).toFloat())
			// At the end of its way it stays there, and comes back with the finger at once
			grip = to - y
			held.moveTo(to.roundToInt())
		}
	}

	private fun take(grip: Float) {
		this.grip = grip
		start = sheet.y
		isDragged = true
		isRunning = false
		scroller.abortAnimation()
		sheet.parent?.requestDisallowInterceptTouchEvent(true)
	}

	/** Another finger goes on with it when the first one leaves. */
	private fun change(event: MotionEvent) {
		if (event.getPointerId(event.actionIndex) != pointer) {
			return
		}
		val other = if (event.actionIndex == 0) 1 else 0
		if (other >= event.pointerCount) {
			return
		}
		pointer = event.getPointerId(other)
		val y = event.getY(other) + sheet.y
		if (isDragged) {
			grip = sheet.y - y
		} else {
			downX = event.getX(other)
			downY = y
		}
		tracker?.clear()
	}

	private fun letGo(speed: Float) {
		isDragged = false
		val stops = held.stops
		val y = sheet.y
		LOG.info("Sheet: let go at ${y.roundToInt()}, ${speed.roundToInt()} pixels a second")
		if (y >= stops.full) {
			val goal = stops.next(start, y, speed, throwLeast)
			glide.push(speed) { if (goal == null) held.throwAway() else held.letGo(goal) }
			// It can have been let go right where it is to be, and has no way to go then
			if (sheet.y == goal?.toFloat()) {
				rest()
			}
			return
		}
		if (!stops.isFull) {
			held.letGo(y.roundToInt())
			// That is another of its heights, and it rests at the end of this
			isPutOff = true
		}
		if (abs(speed) > slowest) {
			run(speed, stops)
		} else {
			rest()
		}
	}

	/** The page goes on as every list on the phone does. */
	private fun run(speed: Float, stops: SheetStops) {
		isRunning = true
		scroller.fling(0, sheet.y.roundToInt(), 0, speed.roundToInt(), 0, 0, stops.end, stops.full)
		sheet.postOnAnimation(step)
	}

	private val step = object : Runnable {
		override fun run() {
			if (!isRunning) {
				return
			}
			// Less can be on the page by now than when it was let go
			if (scroller.computeScrollOffset() && scroller.currY >= held.stops.end) {
				held.moveTo(scroller.currY)
				sheet.postOnAnimation(this)
			} else {
				isRunning = false
				rest()
			}
		}
	}

	private fun rest() {
		if (isPutOff) {
			isPutOff = false
			held.onRest()
		}
	}

	private fun speed(): Float {
		val tracker = tracker ?: return 0f
		tracker.computeCurrentVelocity(1000, fastest)
		return tracker.getYVelocity(pointer)
	}

	/** The way of the finger over the screen: what the touches tell is seen from the sheet, which goes with it. */
	private fun track(event: MotionEvent) {
		val copy = MotionEvent.obtain(event)
		copy.offsetLocation(0f, sheet.y)
		tracker?.addMovement(copy)
		copy.recycle()
	}

	private fun forget() {
		tracker?.recycle()
		tracker = null
		pointer = MotionEvent.INVALID_POINTER_ID
		isAside = false
		isOurs = false
	}

	private companion object {
		val LOG = PlatformUtil.getLog(SheetHand::class.java)
	}
}
