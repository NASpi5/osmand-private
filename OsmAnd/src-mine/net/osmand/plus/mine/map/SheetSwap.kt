package net.osmand.plus.mine.map

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.PathInterpolator
import androidx.annotation.IdRes
import androidx.fragment.app.Fragment
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.BaseFullScreenFragment
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.mapcontextmenu.MapContextMenuFragment
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenuFragment
import net.osmand.plus.utils.AndroidUtils
import kotlin.math.abs

/**
 * One sheet over the map becomes the next, as in Google Maps: that of a place becomes the directions and the other way round,
 * one place becomes another, the list of the places found one of them. The new sheet begins at the upper edge of the one before
 * it and goes to its own height from there. OsmAnd lets the old one slide out and the new one slide in, both past the foot of
 * the screen: for a while there was only the map, with all the buttons that it has without a sheet.
 *
 * With no sheet before it a sheet rises from the foot of the screen. OsmAnd's slide is as long as the screen is high, whatever
 * the height of the sheet, so that nothing of a low one was to be seen for the first half of it.
 */
class SheetSwap(private val activity: MapActivity, private val listEdge: (IntArray) -> Int?) {

	/** How many sheets are on their way, or go with a finger. */
	internal var gliding = 0

	/** What stands on a sheet's edge goes with it at each frame then. */
	val isGliding: Boolean get() = gliding > 0

	/** Not on a screen on its side: the sheets stand beside the map there. */
	internal val isUsed: Boolean
		get() = AndroidUiHelper.isOrientationPortrait(activity) && !activity.app.settings.DO_NOT_USE_ANIMATIONS.get()
			&& (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())

	/** The upper edge of the sheet that is to become the next one, in the window. Null: there is none. */
	private var edge: Int? = null
	private val spot = IntArray(2)

	/** Called when OsmAnd is about to open a sheet. True if that comes by a [SheetGlide]: OsmAnd has nothing to slide in then. */
	fun isComing(): Boolean {
		edge = null
		if (!isUsed) {
			return false
		}
		// The sheet that is on the screen was told to go, or is about to be, and its fragment is there until OsmAnd gets to that
		val fragments = activity.supportFragmentManager
		val directions = fragments.findFragmentByTag(MapRouteInfoMenuFragment.TAG) as? MapRouteInfoMenuFragment
		edge = leave(fragments.findFragmentByTag(MapContextMenuFragment.TAG), R.id.context_menu_top_shadow_all)
			?: leave(directions?.takeIf { it.isDismissing }, R.id.route_menu_top_shadow_all)
			?: listEdge(spot)
		return true
	}

	/** Where a sheet's edge is, whose place another one is about to take: it goes in that moment, without a slide of its own. */
	private fun leave(fragment: Fragment?, @IdRes top: Int): Int? {
		val sheet = fragment as? BaseFullScreenFragment ?: return null
		val view = sheet.view?.findViewById<View>(top)?.takeIf { it.isShown && it.height > 0 } ?: return null
		sheet.disableTransitionAnimation()
		view.getLocationInWindow(spot)
		// The page of one can be read far down
		return maxOf(spot[1], AndroidUtils.getStatusBarHeight(activity))
	}

	/** Where a new [sheet] begins, for its part [top] to be at the edge of the sheet before it. Null: at the foot of the screen. */
	internal fun beginning(sheet: View, top: View): Float? {
		val before = edge ?: return null
		edge = null
		(sheet.parent as View).getLocationInWindow(spot)
		return (before - spot[1] - top.top).toFloat()
	}
}

/**
 * Takes one [sheet] of OsmAnd's to where OsmAnd puts it: when it comes ([SheetSwap]), when what is on it needs more room or
 * less, and from where a finger has left it ([SheetHand]). OsmAnd puts it there in one step, or in 200 ms.
 *
 * [top]: the part of the sheet that is below its shadow; [foot]: what belongs to it at the foot of the screen; [contents]: what
 * there is to read on it; [isNew]: it opens, and was not there before a restart; [end]: called when it has got there; [step]: called for each step
 * that it takes by itself.
 */
class SheetGlide internal constructor(private val swap: SheetSwap, private val sheet: View, private val top: View, private val foot: View?,
	@IdRes private val contents: IntArray, private var isNew: Boolean, private val end: End, private val step: Runnable?) {

	/** [isCut]: what OsmAnd does after it has taken a sheet to another of its heights is still to be done. */
	fun interface End {
		fun onEnd(y: Int, isCut: Boolean)
	}

	private var animator: ValueAnimator? = null
	private var goal = 0
	private var isCut = false

	/** It has been somewhere. One that was there before a restart has not, and is put where it is to be. */
	private var isPlaced = false

	/** OsmAnd is taking the sheet to its [goal] until then. */
	private var leftUntil = 0L

	/** The way of a sheet that a finger or a tap has sent to its [goal]. */
	private var ride: Ride? = null

	/** How fast a finger has let it go, in pixels a second. Null: none did. */
	private var push: Float? = null

	/** It is on its way out of the screen. */
	val isLeaving: Boolean get() = ride?.gone != null

	/** Where it is to be: the end of the way that it is on, or [y], where it stands. */
	fun aimOr(y: Int): Int = if (ride != null || animator != null) goal else y

	/** Called where OsmAnd puts the sheet at [y]. False: it is to do so. */
	fun move(y: Int, isByFinger: Boolean): Boolean {
		val comes = isNew
		val hasFrom = isPlaced || comes
		isNew = false
		isPlaced = true
		if (isByFinger || !hasFrom || !swap.isUsed) {
			stop()
			return false
		}
		val isLeft = SystemClock.uptimeMillis() < leftUntil
		if ((animator != null || ride != null || isLeft) && goal == y) {
			return true
		}
		ride?.let {
			// What is on it takes more room by now, or less: it goes on to there, as fast as it is
			if (it.gone == null) {
				ride(y, it.speed, it.pull, null)
			}
			return true
		}
		stop()
		isCut = isLeft
		if (isLeft) {
			leftUntil = 0
			sheet.animate().cancel()
		}
		val before = if (comes) swap.beginning(sheet, top) else null
		if (before != null) {
			fadeIn()
		}
		val from = before ?: if (comes) (sheet.parent as View).height.toFloat() else sheet.y
		if (abs(from - y) < 1f) {
			return false
		}
		goal = y
		run(from, if (comes && before == null) COMING else MOVING)
		return true
	}

	/** Called where OsmAnd begins to take the sheet to [y] itself. */
	fun leave(y: Int) {
		stop()
		goal = y
		leftUntil = SystemClock.uptimeMillis() + OSMAND_MILLIS
	}

	/** A finger lets the sheet go at that [speed], in pixels a second: [send] has OsmAnd say to where, see [carry]. */
	fun push(speed: Float, send: () -> Unit) {
		push = speed
		send()
		push = null
	}

	/** After a finger or a tap OsmAnd has the sheet go to [y]. [gone]: that is out of the screen, and what is to be done once it is there. */
	fun carry(y: Int, gone: Runnable?) {
		val speed = push
		if (!isPlaced) {
			// It has not been laid out yet, and comes to the right height by itself
			gone?.run()
			return
		}
		val before = ride?.speed ?: 0f
		stop()
		goal = y
		isCut = true
		if (abs(sheet.y - y) < 1f || !swap.isUsed) {
			sheet.y = y.toFloat()
			finish(gone)
		} else {
			ride(y, speed ?: before, if (speed == null) PULL_AFTER_TAP else PULL_AFTER_FINGER, gone)
		}
	}

	/**
	 * Called when a finger comes down on the sheet. True if that was on its way, and has more than [least] pixels of it left: it stays where it is.
	 * One that comes, or makes room for what is on it, goes on until the finger moves it: a button on it can be meant.
	 */
	fun catchIt(least: Int): Boolean {
		if (ride == null || abs(sheet.y - goal) <= least) {
			return false
		}
		stop()
		return true
	}

	/** A finger has the sheet, or its page runs on. */
	var isHeld = false
		set(value) {
			if (field != value) {
				field = value
				swap.gliding += if (value) 1 else -1
			}
		}

	/** The sheet is as high as it takes to go up to [y]. On its way down it has to be as high as where it is. */
	fun reach(y: Int): Int = if (animator != null) minOf(y, sheet.y.toInt()) else y

	fun stop() {
		ride?.let {
			ride = null
			swap.gliding--
			it.stop()
		}
		val running = animator ?: return
		animator = null
		swap.gliding--
		foot?.translationY = 0f
		running.cancel()
	}

	private fun ride(y: Int, speed: Float, pull: Float, gone: Runnable?) {
		stop()
		goal = y
		swap.gliding++
		ride = Ride(Settling(sheet.y, y.toFloat(), speed, pull), pull, gone)
	}

	private fun finish(gone: Runnable?) {
		if (gone != null) gone.run() else end.onEnd(goal, isCut)
	}

	/**
	 * The sheet on its [way], from the frame that it was let go in: an animator of Android's begins one later, and the sheet stood still for that
	 * long between the finger and its own way.
	 */
	private inner class Ride(private val way: Settling, val pull: Float, val gone: Runnable?) : Choreographer.FrameCallback {

		private val start = AnimationUtils.currentAnimationTimeMillis()
		private val seconds: Float get() = (AnimationUtils.currentAnimationTimeMillis() - start) / 1000f

		val speed: Float get() = way.speedAt(seconds)

		init {
			Choreographer.getInstance().postFrameCallback(this)
		}

		fun stop() = Choreographer.getInstance().removeFrameCallback(this)

		override fun doFrame(frameTimeNanos: Long) {
			if (ride !== this) {
				return
			}
			val now = seconds
			sheet.y = way.at(now)
			step?.run()
			if (now < way.seconds) {
				Choreographer.getInstance().postFrameCallback(this)
			} else {
				ride = null
				swap.gliding--
				finish(gone)
			}
		}
	}

	private fun run(from: Float, easing: PathInterpolator) {
		place(from)
		swap.gliding++
		val running = ValueAnimator.ofFloat(from, goal.toFloat())
		animator = running
		running.duration = MILLIS
		running.interpolator = easing
		running.addUpdateListener {
			if (animator === it) {
				place(it.animatedValue as Float)
			}
		}
		running.addListener(object : AnimatorListenerAdapter() {
			override fun onAnimationEnd(animation: Animator) {
				if (animator === animation) {
					stop()
					end.onEnd(goal, isCut)
				}
			}
		})
		running.start()
	}

	private fun place(y: Float) {
		sheet.y = y
		// It comes up with a sheet that comes up
		foot?.translationY = maxOf(0f, y - goal)
		step?.run()
	}

	/** The sheet is that of before, and what is on it is new. */
	private fun fadeIn() {
		// Among its own: the sheet of before may still be there, with the same parts
		val whole = sheet.parent as View
		for (id in contents) {
			whole.findViewById<View>(id)?.apply {
				alpha = 0f
				animate().alpha(1f).setDuration(FADE_MILLIS).start()
			}
		}
	}

	private companion object {
		const val MILLIS = 300L
		const val FADE_MILLIS = 150L
		/** OsmAnd takes 200 ms, and a frame to begin. */
		const val OSMAND_MILLIS = 220L
		/** Of a [Settling]: half a second at rest, and a third of one. */
		const val PULL_AFTER_FINGER = 20f
		const val PULL_AFTER_TAP = 30f
		/** For what was at rest on the screen, and for what comes onto it. */
		val MOVING = PathInterpolator(0.2f, 0f, 0f, 1f)
		val COMING = PathInterpolator(0f, 0f, 0f, 1f)
	}
}
