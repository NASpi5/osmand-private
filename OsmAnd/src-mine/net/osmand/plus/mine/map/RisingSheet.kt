package net.osmand.plus.mine.map

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where a [RisingSheet] comes to rest: at the foot of the screen, at half of it, or under the search bar. */
enum class SheetHeight { LOW, HALF, FULL }

/**
 * A sheet that comes up over the map, and leaves the map that it does not cover free to be moved and tapped. Material has
 * none of that kind: its modal sheet takes every touch, and its standard one wants the map inside of it.
 *
 * A finger moves it by its head, or by the list in it: that list moves by itself only once the sheet is all the way
 * up, and takes the sheet down again when it is pulled down at its beginning.
 *
 * [halfShare]: how much of the height of the screen it covers at half, or what goes by that name. [onGone]: it has left the screen.
 */
class RisingSheet(val halfShare: Float = HALF_SHARE, private val onGone: () -> Unit) {

	/** Where it rests, or is on its way to. */
	var height by mutableStateOf(SheetHeight.HALF)
		private set

	/** False when it is out of the screen, or on its way there. */
	var isShown by mutableStateOf(false)
		private set

	/** How far down the screen its upper edge is, in pixels. */
	var top by mutableFloatStateOf(Float.MAX_VALUE)
		private set

	/** How much of the way from the half of the screen up to the search bar it has gone. */
	val fullness: Float
		get() {
			// Read in any case: who is drawn by it hears of a change only that way
			val top = top
			return if (room == 0f) 0f else ((half - top) / (half - full).coerceAtLeast(1f)).coerceIn(0f, 1f)
		}

	/** For the views that stand on its edge: they stay below when it goes higher than half of the screen. */
	val edge: Float get() = top.coerceAtLeast(half)

	/** How far it has gone below half of the screen: what lies at the foot of that goes down with it. */
	val sunk: Float get() = (top - half).coerceIn(0f, room)

	/** Moves the sheet by what the list in it does not take of a finger's way. */
	val scrolling: NestedScrollConnection = Scrolling()

	/** Runs its movements, from the composition that it is in. */
	var scope: CoroutineScope? = null

	/** Pixels to a dp. */
	var density = 1f

	private var room = 0f
	private var low = 0f
	private var half = 0f
	private var full = 0f
	private var glide: Job? = null

	/** Where a finger took it. NaN while none has it. */
	private var start = Float.NaN

	private val stop: Float
		get() = if (!isShown) room else stopOf(height)

	/** Where its upper edge comes to rest at that [height], in pixels from the top of the screen. 0 before it was ever there. */
	fun stopOf(height: SheetHeight): Float = when (height) {
		SheetHeight.LOW -> low
		SheetHeight.HALF -> half
		SheetHeight.FULL -> full
	}

	/** Tells it the height of the screen, how much of the sheet shows when it is low, and where the search bar ends. In pixels. */
	fun measure(room: Float, foot: Float, bar: Float) {
		val first = this.room == 0f
		val isTurned = this.room != room
		this.room = room
		low = room - foot
		// In a window that is hardly higher than its head all three are one
		half = (room * (1 - halfShare)).coerceAtMost(low)
		full = bar.coerceAtMost(half)
		if (first) {
			top = room
			glide()
		} else if (isTurned && glide?.isActive != true || top > room) {
			top = stop
		} else {
			// There is more or less to read on it when it is low
			glide()
		}
	}

	/** Up from the foot of the screen, to where it was or was told to go meanwhile. */
	fun show() {
		if (!isShown) {
			isShown = true
			glide()
		}
	}

	fun hide() {
		if (isShown) {
			isShown = false
			glide()
		}
	}

	fun moveTo(height: SheetHeight) {
		if (this.height != height) {
			this.height = height
			if (isShown) {
				glide()
			}
		}
	}

	/** Moves it with the finger. Tells how much of the way it has gone along. */
	fun drag(by: Float): Float {
		if (!isShown) {
			return 0f
		}
		glide?.cancel()
		val before = top
		if (start.isNaN()) {
			start = before
		}
		top = (before + by).coerceIn(full, low)
		return top - before
	}

	/** The finger has let go at that speed, in pixels a second: it goes where it was thrown, on or back. As OsmAnd's sheets do, see [SheetStops]. */
	fun release(speed: Float) {
		if (!isShown) {
			return
		}
		val stops = SheetStops(full.roundToInt(), half.roundToInt(), low.roundToInt(), end = full.roundToInt(), room = room.roundToInt(), head = 0, bar = 0,
			isFull = height == SheetHeight.FULL, isClosable = false)
		val goal = stops.next(if (start.isNaN()) top else start, top, speed, SheetStops.THROW_LEAST_DP * density)
		start = Float.NaN
		height = SheetHeight.entries.minByOrNull { abs(stopOf(it) - (goal ?: stops.lowest)) } ?: height
		glide(speed)
	}

	/** [speed]: that of the finger that let it go. Null: none did, and it is there sooner. */
	private fun glide(speed: Float? = null) {
		glide?.cancel()
		val scope = scope
		if (scope == null || room == 0f) {
			return
		}
		val target = stop
		glide = scope.launch {
			if (top != target) {
				animate(top, target, speed ?: 0f, spring(stiffness = if (speed == null) BY_ITSELF else Spring.StiffnessMediumLow)) { value, _ ->
					// Thrown hard, it would go past the bar and come back
					top = value.coerceIn(full, room)
				}
			}
			if (!isShown) {
				onGone()
			}
		}
	}

	private inner class Scrolling : NestedScrollConnection {

		override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
			if (source == NestedScrollSource.UserInput && available.y < 0) Offset(0f, drag(available.y)) else Offset.Zero

		override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
			if (source == NestedScrollSource.UserInput && available.y > 0) Offset(0f, drag(available.y)) else Offset.Zero

		override suspend fun onPreFling(available: Velocity): Velocity {
			// The finger has brought it all the way to one of them: the rest of its speed is for the list
			val reached = SheetHeight.entries.firstOrNull { abs(top - stopOf(it)) < 1f }
			if (reached != null) {
				height = reached
				start = Float.NaN
				return Velocity.Zero
			}
			release(available.y)
			return available
		}
	}

	companion object {
		/** Of the height of the screen, what it covers at half. */
		const val HALF_SHARE = 0.5f

		/** On a screen on its side there is map to both sides of it. */
		const val WIDEST_DP = 640f

		// A third of a second, and half a second after a finger: the same as OsmAnd's two sheets take, see SheetGlide
		private const val BY_ITSELF = 900f
	}
}
