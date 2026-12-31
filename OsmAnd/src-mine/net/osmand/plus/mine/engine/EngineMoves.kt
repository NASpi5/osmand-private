package net.osmand.plus.mine.engine

import android.animation.ValueAnimator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.core.util.Pair
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.base.MapViewTrackingUtilities
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.Zoom
import net.osmand.plus.views.Zoom.ComplexZoom
import net.osmand.util.MapUtils
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sinh
import kotlin.math.tan
import kotlin.math.tanh

/**
 * OsmAnd's own movements of the map while the new engine draws it: to a place, to a zoom, to a turn, after
 * the location.
 *
 * OsmAnd's thread for them (AnimateDraggingMapThread) takes a step every 15 ms, wherever the frames of the
 * screen fall, and where its own OpenGL renderer does not draw the map it zooms, then turns, then moves. Here
 * every frame of the screen gets its step, from the engine's frame callback and before the engine's camera
 * is set for that frame ([step]). The map moves, zooms and turns at once, a long way is flown (out, across
 * and in again), and the map goes after the location at an even pace from fix to fix, by the fixes' own clock.
 *
 * OsmAnd's map view has this in place of its thread while the engine draws the map
 * (setAnimatedDraggingThread), and its own thread back afterwards ([replaced]). Any thread may ask for a
 * movement; the steps are taken on the main thread.
 */
internal class EngineMoves(
	private val view: OsmandMapTileView,
	/** OsmAnd's own, which has the map back when no engine draws it. */
	val replaced: AnimateDraggingMapThread
) : AnimateDraggingMapThread(view) {

	/** What a frame changes of OsmAnd's picture of the map. Not a number: left as it is. */
	private class Frame {
		var x = Double.NaN
		var y = Double.NaN
		var zoom = Double.NaN
		var rotate = Double.NaN

		/** An angle the map is not put at, but goes after on the spring of its turn. */
		var turnTo = Double.NaN

		// A place that stays where it is on the screen while the map zooms
		var anchorLatitude = Double.NaN
		var anchorLongitude = Double.NaN
		var anchorX = 0f
		var anchorY = 0f

		fun clear() {
			x = Double.NaN
			y = Double.NaN
			zoom = Double.NaN
			rotate = Double.NaN
			turnTo = Double.NaN
			anchorLatitude = Double.NaN
			anchorLongitude = Double.NaN
		}
	}

	/**
	 * From one value to another in a time, along a curve. And then, for [runOn] milliseconds more, on from there
	 * by [on] a millisecond: the step after the location, which does not stand at its fix while the next is late.
	 */
	private class Span(val from: Double, val to: Double, val millis: Double, val curve: Int,
		val on: Double = 0.0, val runOn: Double = 0.0) {
		fun at(elapsed: Double): Double = when {
			elapsed < millis -> from + (to - from) * ease(curve, (elapsed / millis).coerceAtLeast(0.0))
			runOn > 0.0 -> to + on * (min(elapsed, millis + runOn) - millis)
			else -> to
		}

		fun isOver(elapsed: Double) = elapsed >= millis + runOn
	}

	/**
	 * How a step after the location goes: the time to its fix, the time of its turn, its way in a millisecond
	 * once it is past the fix and for how long it goes on like that, and how fast the phone travels (the way
	 * between its last two fixes in a millisecond, 0 where that is not known).
	 */
	private class Pace(val millis: Double, val turnMillis: Double, val onX: Double, val onY: Double,
		val runOn: Double, val travel: Double)

	/**
	 * A stretch of going after the location, in numbers: how evenly the map went from fix to fix. For the log,
	 * and for whoever tunes the engine on a phone ([EngineReport]). It began at [began], in the frames' time.
	 */
	private class Trip(val began: Long) {
		var fixes = 0

		/** Fixes the map was put at, without a step. */
		var atOnce = 0

		/** The slowest and the fastest of its steps, in times the speed of travel between the step's two fixes. */
		var slowest = Double.NaN
		var fastest = Double.NaN

		/** The map came to rest before the next fix: since when it rests (0: it is under way), how often, how long. */
		var restsSince = 0L
		var rests = 0
		var rested = 0L
		var turned = 0.0
		var zoomed = 0.0

		/** Frames of the screen while a step was under way, and those of them in which the map was put anywhere. */
		var frames = 0
		var shown = 0

		/** The frame before, if the map was under way after the location then, and the longest wait between two. */
		var frameAt = 0L
		var longest = 0L
	}

	/** A movement of the map's place and zoom, with a turn if it has one. */
	private abstract class Move(val name: String, val notify: Boolean, val finish: Runnable?) {
		/** The frame it began at, in the screen's time. */
		var began = NOT_BEGUN
		var frames = 0

		/** One of the steps after the location, a fix long: fingers on the map do not end it, a drag does. */
		var following = false

		/** Its zoom is one that OsmAnd began alone, taken on by a step after the location. */
		var carried = false

		// Where it ends, to the last digit; and what OsmAnd is told it is heading for
		var endLatitude = Double.NaN
		var endLongitude = Double.NaN
		var endBase = NO_ZOOM
		var endPart = 0.0
		var targetLatitude = 0.0
		var targetLongitude = 0.0
		var targetZoom = NO_ZOOM

		open val moves: Boolean get() = true
		open val zooms: Boolean get() = false
		open val turns: Boolean get() = false
		open val turnsTo: Float? get() = null

		/** How long it takes, if that is known. */
		open val millis: Double get() = 0.0

		/** Fills [frame] with where the map is at [now]. True at the end. */
		abstract fun at(now: Long, frame: Frame): Boolean

		/** Fingers zoom and turn the map now: it keeps to the place. */
		open fun leaveZoomAndTurn() = Unit

		protected fun millisSince(now: Long) = ((now - began) / 1e6).coerceAtLeast(0.0)
	}

	/** Straight to a place, a zoom and a turn at once, each in its own time. */
	private class Glide(name: String, notify: Boolean, finish: Runnable?) : Move(name, notify, finish) {
		var x: Span? = null
		var y: Span? = null
		var zoom: Span? = null
		var rotate: Span? = null

		/** Its turn is not where the map is put, but what the spring of the map's turn goes after. */
		var sprung = false

		/**
		 * Its zoom was on its way for so many milliseconds before this movement took it on, and had been for so
		 * many at the last frame: a step after the location goes on with the zoom of the step before, along
		 * the same curve.
		 */
		var zoomAhead = 0.0
		var zoomGone = 0.0

		// The place that stays under its spot of the screen while the zoom changes
		var anchorLatitude = Double.NaN
		var anchorLongitude = Double.NaN
		var anchorX = 0f
		var anchorY = 0f

		override val moves: Boolean get() = x != null
		override val zooms: Boolean get() = zoom != null
		override val turns: Boolean get() = rotate != null
		override val turnsTo: Float? get() = rotate?.to?.toFloat()
		override val millis: Double
			get() = max(max(x?.millis ?: 0.0, zoom?.millis ?: 0.0), rotate?.millis ?: 0.0)

		override fun at(now: Long, frame: Frame): Boolean {
			val elapsed = millisSince(now)
			val x = x
			val y = y
			if (x != null && y != null) {
				frame.x = x.at(elapsed)
				frame.y = y.at(elapsed)
				if (x.isOver(elapsed)) {
					this.x = null
					this.y = null
				}
			}
			val zoom = zoom
			if (zoom != null) {
				val gone = elapsed + zoomAhead
				zoomGone = gone
				frame.zoom = zoom.at(gone)
				if (!anchorLatitude.isNaN()) {
					frame.anchorLatitude = anchorLatitude
					frame.anchorLongitude = anchorLongitude
					frame.anchorX = anchorX
					frame.anchorY = anchorY
				}
				if (zoom.isOver(gone)) {
					this.zoom = null
				}
			}
			val rotate = rotate
			if (rotate != null) {
				if (sprung) {
					frame.turnTo = rotate.at(elapsed)
				} else {
					frame.rotate = rotate.at(elapsed)
				}
				if (rotate.isOver(elapsed)) {
					this.rotate = null
				}
			}
			return this.x == null && this.zoom == null && this.rotate == null
		}

		override fun leaveZoomAndTurn() {
			zoom = null
			rotate = null
			endBase = NO_ZOOM
		}

		/** A zoom that begins at [now], while the movement is on its way, to end at a zoom of its own. */
		fun takeZoom(span: Span, now: Long, base: Int, part: Double) {
			zoom = span
			zoomAhead = if (began == NOT_BEGUN) 0.0 else -millisSince(now)
			zoomGone = 0.0
			endBase = base
			endPart = part
			targetZoom = base
			carried = true
		}

		/** The time its zoom still has at [now], in milliseconds: 0 without a zoom on its way to an end of its own. */
		fun zoomMillisLeft(now: Long): Double {
			val zoom = zoom
			if (zoom == null || endBase == NO_ZOOM) {
				return 0.0
			}
			val gone = zoomAhead + if (began == NOT_BEGUN) 0.0 else millisSince(now)
			return (zoom.millis - gone).coerceAtLeast(0.0)
		}
	}

	/**
	 * A long way: out, across and in again, on the path of van Wijk and Nuij ("Smooth and efficient zooming
	 * and panning", 2003), which MapLibre flies too. [screen] is the longer side of the map and [way] how far
	 * it is, both in pixels at the zoom it starts with.
	 */
	private class Flight(
		notify: Boolean, finish: Runnable?,
		private val fromX: Double, private val fromY: Double, private val toX: Double, private val toY: Double,
		private val fromZoom: Double, private val toZoom: Double, screen: Double, way: Double
	) : Move("flight", notify, finish) {

		private val w0 = screen
		private val w1 = screen / 2.0.pow(toZoom - fromZoom)
		private val u1 = way
		private val r0 = if (way > 0) zoomOut(false) else Double.POSITIVE_INFINITY
		private val r1 = if (way > 0) zoomOut(true) else Double.POSITIVE_INFINITY

		/** No way to go to speak of: it only zooms. */
		private val onTheSpot = way < 1e-6 || !r0.isFinite() || !r1.isFinite()

		/** The length of the path, in screens times the rate of zooming. */
		private val length = if (onTheSpot) abs(ln(w1 / w0)) / RHO else (r1 - r0) / RHO

		override val millis = (length / FLIGHT_SPEED * 1000).coerceIn(FLIGHT_MILLIS_LEAST, FLIGHT_MILLIS_MOST)
		override val zooms: Boolean get() = true

		/** How far out the path is at one of its ends. */
		private fun zoomOut(atEnd: Boolean): Double {
			val b = (w1 * w1 - w0 * w0 + (if (atEnd) -1 else 1) * RHO2 * RHO2 * u1 * u1) /
					(2 * (if (atEnd) w1 else w0) * RHO2 * u1)
			// ln(sqrt(b * b + 1) - b), which loses its digits where b is large
			return -asinh(b)
		}

		/** The width of what shows after [s] of the path, in pixels at the zoom it starts with. */
		private fun widthAt(s: Double) =
			if (onTheSpot) w0 * exp((if (w1 < w0) -1 else 1) * RHO * s) else w0 * cosh(r0) / cosh(r0 + RHO * s)

		/** How much of the way lies behind after [s] of the path. */
		private fun wayAt(s: Double) = w0 * (cosh(r0) * tanh(r0 + RHO * s) - sinh(r0)) / RHO2 / u1

		override fun at(now: Long, frame: Frame): Boolean {
			val elapsed = millisSince(now)
			if (elapsed >= millis || length <= 0.0) {
				frame.x = toX
				frame.y = toY
				frame.zoom = toZoom
				return true
			}
			val part = ease(STANDARD, elapsed / millis)
			val s = part * length
			val gone = if (onTheSpot) part else wayAt(s).coerceIn(0.0, 1.0)
			frame.x = fromX + (toX - fromX) * gone
			frame.y = fromY + (toY - fromY) * gone
			frame.zoom = fromZoom + log2(w0 / widthAt(s))
			return false
		}
	}

	/** After a place that keeps changing, on a spring: the map keeps its speed when the place jumps. */
	private class Chase(private var x: Double, private var y: Double, private var toX: Double, private var toY: Double) :
		Move("chase", true, null) {

		private var speedX = 0.0
		private var speedY = 0.0
		private var last = NOT_BEGUN
		private var quiet = 0.0

		fun aim(x: Double, y: Double) {
			toX = this.x + wrapped(x - this.x)
			toY = y
			quiet = 0.0
		}

		override fun at(now: Long, frame: Frame): Boolean {
			val dt = if (last == NOT_BEGUN) 0.0 else ((now - last) / 1e9).coerceIn(0.0, MOST_STEP)
			last = now
			quiet += dt
			val omega = 2 / CHASE_SMOOTH
			val step = omega * dt
			val decay = 1 / (1 + step + 0.48 * step * step + 0.235 * step * step * step)
			val offsetX = x - toX
			val changeX = (speedX + omega * offsetX) * dt
			speedX = (speedX - omega * changeX) * decay
			x = toX + (offsetX + changeX) * decay
			val offsetY = y - toY
			val changeY = (speedY + omega * offsetY) * dt
			speedY = (speedY - omega * changeY) * decay
			y = toY + (offsetY + changeY) * decay
			frame.x = x
			frame.y = y
			return quiet > CHASE_QUIET
		}
	}

	/**
	 * The map turns to an angle that may keep changing (the compass, the way of travel), on a spring. [smooth]
	 * is the time it takes to come near, in seconds.
	 */
	private class Turn(private var angle: Double, var to: Float, var smooth: Double) {
		private var speed = 0.0
		var last = NOT_BEGUN

		/** It goes after the turn of the steps after the location, and ends with them: a tap does not end it. */
		var following = false

		fun at(now: Long, frame: Frame): Boolean {
			val dt = if (last == NOT_BEGUN) 0.0 else ((now - last) / 1e9).coerceIn(0.0, MOST_STEP)
			last = now
			val omega = 2 / smooth
			val step = omega * dt
			val decay = 1 / (1 + step + 0.48 * step * step + 0.235 * step * step * step)
			val offset = MapUtils.degreesDiff(angle, to.toDouble())
			val change = (speed + omega * offset) * dt
			speed = (speed - omega * change) * decay
			val left = (offset + change) * decay
			if (abs(left) < TURN_DONE && abs(speed) < TURN_DONE_SPEED) {
				// There, and at rest: should its aim move on, it starts from here
				angle = to.toDouble()
				speed = 0.0
				frame.rotate = angle
				return true
			}
			angle = to + left
			frame.rotate = angle
			return false
		}
	}

	private val app = view.application
	private val handler = Handler(Looper.getMainLooper())
	private val lock = Any()

	/** Asks the engine for a frame, at which it calls [step]. Null while no engine draws the map. */
	@Volatile
	private var wake: (() -> Unit)? = null

	/** What the engine's frames cost since this was last asked, to go with what is told of a trip. */
	@Volatile
	private var costs: (() -> String)? = null

	/** As with OsmAnd's thread: nothing moves while the map screen is not there. */
	@Volatile
	private var blocked = false

	// Under the lock
	private var move: Move? = null
	private var turn: Turn? = null
	private var frameAt = 0L

	/** The last frame at which a movement put the map somewhere: a frame in which nothing moved is not one. */
	private var movedAt = 0L
	private var toldAt = 0L
	private val frame = Frame()

	// The fix that the map last went after: when it was, by its own clock, and where; and how long before it the
	// fix before was. See paceTo
	private var fixTime = 0L
	private var fixSource: String? = null
	private var fixX = Double.NaN
	private var fixY = Double.NaN
	private var fixesApart = 0.0

	/** The stretch of going after the location that is under way. */
	private var trip: Trip? = null

	/** No fix has come for a while: the stretch is over. */
	private val tripOver = Runnable { closeTrip() }

	/** What the app's threads take of the processors over a stretch of going after the location. */
	private val load = EngineLoad()

	// The zoom the map showed when a zoom on its way was put at its end (stopAnimatingSync), and the frame that
	// was the last one then: until the next frame the engine still shows it
	private var seenZoom = Double.NaN
	private var seenFrame = 0L

	fun isFor(tileView: OsmandMapTileView) = tileView === view

	/**
	 * A move with an end is under way, a flight to a place or a glide: not the following of a place that keeps
	 * changing, which goes on for a whole trip.
	 */
	val isPassing: Boolean
		get() = synchronized(lock) { move.let { it != null && !it.following && it !is Chase } }

	/** The map's place or zoom is being moved, not only its turn. */
	val isUnderWay: Boolean
		get() = synchronized(lock) { move != null }

	/** The map is on a step after the location. */
	val isOnTrip: Boolean
		get() = synchronized(lock) { trip != null && move?.following == true }

	/**
	 * An engine draws the map: [wake] asks it for a frame, and [costs] tells what its frames cost while the map
	 * went after the location.
	 */
	fun attach(wake: () -> Unit, costs: (() -> String)? = null) {
		this.wake = wake
		this.costs = costs
	}

	/** No engine draws the map now: what moves it stops where it is, and OsmAnd's own thread is asked again. */
	fun detach() {
		closeTrip()
		wake = null
		end(turnToo = true, followingToo = true)
	}

	/** Out of use for good. */
	fun close() {
		detach()
		view.removeTouchListener(this)
	}

	// ---- A step for each frame ----

	/**
	 * A frame of the screen at [frameNanos]: the map goes on to where it is then. True while there is more to
	 * come. From the engine, on the main thread, before it sets its camera.
	 */
	fun step(frameNanos: Long): Boolean {
		var finished: Move? = null
		var tell = false
		var more = false
		synchronized(lock) {
			frameAt = frameNanos
			val move = move
			if (move == null && this.turn == null) {
				return false
			}
			frame.clear()
			if (move != null) {
				if (move.began == NOT_BEGUN) {
					move.began = frameNanos
				}
				move.frames++
				val over = move.at(frameNanos, frame)
				if (over) {
					finished = move
					this.move = null
				}
				if (move.notify && (over || frameNanos - toldAt >= TELL_NANOS)) {
					toldAt = frameNanos
					tell = true
				}
			}
			val aim = frame.turnTo
			if (!aim.isNaN()) {
				// The turn of a step after the location: the spring goes after it, see startMoving
				val after = this.turn
					?: Turn(view.rotate.toDouble(), aim.toFloat(), FOLLOW_TURN_SMOOTH).also { this.turn = it }
				after.to = aim.toFloat()
				after.smooth = FOLLOW_TURN_SMOOTH
				after.following = true
			}
			val turn = this.turn
			// At its aim the spring is done, unless that aim is one that moves on
			if (turn != null && turn.at(frameNanos, frame) && aim.isNaN()) {
				this.turn = null
			}
			if (move != null && move.following && finished == null && frame.zoom.isNaN() && frame.rotate.isNaN()
				&& !frame.x.isNaN() && !shows(frame.x, frame.y)) {
				// A step after the location that does not show yet: the map stays where it is, and nothing
				// is drawn for this frame
				frame.x = Double.NaN
			}
			val trip = trip
			if (trip != null && move != null && move.following) {
				trip.frames++
				if (trip.frameAt != 0L) {
					trip.longest = max(trip.longest, frameNanos - trip.frameAt)
				}
				trip.frameAt = frameNanos
				if (!frame.x.isNaN() || !frame.zoom.isNaN() || !frame.rotate.isNaN()) {
					trip.shown++
				}
				if (!frame.rotate.isNaN()) {
					trip.turned += abs(MapUtils.degreesDiff(frame.rotate, view.rotate.toDouble()))
				}
				if (!frame.zoom.isNaN()) {
					trip.zoomed += abs(within(frame.zoom) - fullZoomOf(view.currentRotatedTileBox))
				}
				if (finished != null) {
					// The step has run out, and no fix has come for the map to go on to
					trip.restsSince = frameNanos
					trip.frameAt = 0L
				}
			}
			put(frame)
			movedAt = frameNanos
			finished?.let { settle(it) }
			more = this.move != null || this.turn != null
		}
		if (tell) {
			view.notifyMapMovedByUser()
		}
		finished?.let { over(it, true) }
		return more
	}

	/**
	 * Whether a place is far enough from where the map is to show on the screen. A walk, a town seen from far
	 * off, a phone that lies on a table and whose fixes wander: the map goes after the location by a few pixels
	 * a second or less, and the engine drew its whole map anew for every frame of the screen, a hundred and
	 * twenty times a second for a movement of a twentieth of a pixel each. It now draws when the map is a
	 * quarter of a pixel on. Under the lock.
	 */
	private fun shows(x: Double, y: Double): Boolean {
		val box = view.currentRotatedTileBox
		val pixels = hypot(wrapped(x - xOf(box.longitude)), y - yOf(box.latitude)) * worldPixels(box, fullZoomOf(box))
		return pixels >= LEAST_SHIFT
	}

	/** A frame goes into OsmAnd's picture of the map. Under the lock. */
	private fun put(frame: Frame) {
		if (!frame.zoom.isNaN()) {
			val full = within(frame.zoom)
			val base = EngineCamera.baseOf(full, view.zoom)
			view.setZoomFromEngine(base, full - base)
		}
		if (!frame.rotate.isNaN()) {
			view.setRotateFromEngine(MapUtils.unifyRotationTo360(frame.rotate.toFloat()))
		}
		if (!frame.x.isNaN() && !frame.y.isNaN()) {
			view.setPlaceFromEngine(latitudeOf(frame.y), longitudeOf(frame.x))
		} else if (!frame.anchorLatitude.isNaN()) {
			// With the new zoom, another place is under the spot: the map moves by what lies between the two
			val box = view.rotatedTileBox
			val under = box.getLatLonFromPixel(frame.anchorX, frame.anchorY)
			val x = xOf(box.longitude) + wrapped(xOf(frame.anchorLongitude) - xOf(under.longitude))
			val y = yOf(box.latitude) + yOf(frame.anchorLatitude) - yOf(under.latitude)
			view.setPlaceFromEngine(latitudeOf(y), longitudeOf(x))
		}
	}

	/** Where a movement was going, to the last digit. Under the lock. */
	private fun settle(move: Move) {
		if (move.endBase != NO_ZOOM) {
			place(move.endBase, move.endPart)
		}
		if (!move.endLatitude.isNaN()) {
			view.setPlaceFromEngine(move.endLatitude, move.endLongitude)
		}
	}

	/** OsmAnd's zoom as it gives it, in whole levels and the rest, if the map can have it. Under the lock. */
	private fun place(base: Int, part: Double) {
		val full = within(base + part)
		if (full == base + part) {
			view.setZoomFromEngine(base, part)
		} else {
			val whole = EngineCamera.baseOf(full, view.zoom)
			view.setZoomFromEngine(whole, full - whole)
		}
	}

	private fun within(zoom: Double): Double {
		val least = view.minZoom.toDouble()
		return zoom.coerceIn(least, max(least, view.maxZoom.toDouble()))
	}

	/** A movement is over: at its end, or stopped on its way. Whoever waits for that is told. */
	private fun over(move: Move, arrived: Boolean) {
		handler.removeCallbacksAndMessages(move)
		if (arrived && !move.following && move !is Chase) {
			LOG.info("Map engine: moved by OsmAnd, ${move.name}, ${move.frames} frames in "
					+ "${if (move.began == NOT_BEGUN) 0 else (frameAt - move.began) / 1_000_000} ms")
		}
		move.finish?.run()
		if (arrived) {
			// OsmAnd looks at where the map has come to
			view.refreshMap()
		}
	}

	/**
	 * The screen goes while the map is on its way to a place: it is there at once. OsmAnd writes such a way down as a place to show once the screen is back, and for one of those
	 * all that is open makes room, the directions too.
	 */
	fun arrive() {
		synchronized(lock) {
			val move = move
			if (wake == null || move == null || move.following || move is Chase) {
				return
			}
			move.began = System.nanoTime() - ((move.millis + 1) * 1e6).toLong()
		}
		step(System.nanoTime())
	}

	/**
	 * What moves the map stops where it is. With [zoomToEnd] a zoom that OsmAnd began alone and that is on its
	 * way is put at its end, as OsmAnd's thread leaves a zoom it is told to stop: what OsmAnd reckons from there
	 * (a second press of a zoom button, a level on) starts at a whole level and not in the middle of one, and a
	 * zoom by speed that OsmAnd begins and stops in one breath (with the following of the location not
	 * animated) is made all the same. Not the zoom of a step that moves the map: a drag does not make it leap.
	 *
	 * [turnToo] is for a turn that was asked for by itself; the turn of the steps after the location ends with
	 * [springToo], which is when those steps end unless it is said otherwise. [handOver]: a step after the
	 * location ends for the next one to begin.
	 */
	private fun end(turnToo: Boolean, followingToo: Boolean, zoomToEnd: Boolean = false,
		springToo: Boolean = followingToo, handOver: Boolean = false) {
		var ended: Move? = null
		var settled = false
		synchronized(lock) {
			if (!handOver) {
				// The frames of a trip are no longer one after the other
				trip?.frameAt = 0L
			}
			val current = move
			if (current != null && (followingToo || !current.following)) {
				ended = current
				move = null
				if (zoomToEnd && current.zooms && (!current.moves || current.carried) && current.endBase != NO_ZOOM) {
					seenZoom = fullZoomOf(view.rotatedTileBox)
					seenFrame = frameAt
					place(current.endBase, current.endPart)
					settled = true
				}
			}
			val turning = turn
			if (turning != null && (if (turning.following) springToo else turnToo)) {
				turn = null
			}
		}
		ended?.let { over(it, false) }
		if (settled) {
			// The engine goes there at its next frame, unless a zoom that begins now takes it on from here
			wake?.invoke()
		}
	}

	private fun begin(next: Move) {
		var orphan = false
		synchronized(lock) {
			if (wake == null) {
				orphan = true
			} else {
				next.began = lastFrame()
				move = next
			}
		}
		if (orphan) {
			// The engine let go of the map this moment
			next.finish?.run()
			return
		}
		val millis = next.millis
		if (millis > 0) {
			// Should the screen's frames stop coming, whoever waits for the end is not left waiting
			handler.postAtTime({ overdue(next) }, next, SystemClock.uptimeMillis() + millis.toLong() + OVERDUE_MILLIS)
		}
		wake?.invoke()
	}

	private fun overdue(late: Move) {
		val still = synchronized(lock) { move === late }
		if (still) {
			step(System.nanoTime())
			view.refreshMap()
		}
	}

	/**
	 * The frame at which a movement last put the map somewhere, if that was just now: what begins then goes on
	 * from there, as a step after the location takes over from the one before it. A frame in which nothing moved
	 * (OsmAnd refreshes the map for other reasons too) is no such start: a movement that began within a few
	 * frames of one opened with a jump, as far along as the time since. Under the lock.
	 */
	private fun lastFrame(): Long = if (System.nanoTime() - movedAt < RECENT_NANOS) movedAt else NOT_BEGUN

	/** No movement at all is wanted, by OsmAnd's setting or the phone's. */
	private fun still(): Boolean = view.settings.DO_NOT_USE_ANIMATIONS.get()
			|| Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()

	/** There at once. */
	private fun jump(latitude: Double, longitude: Double, base: Int, part: Double, rotate: Float?, notify: Boolean,
		finish: Runnable?) {
		synchronized(lock) {
			view.setPlaceFromEngine(latitude, longitude)
			if (base != NO_ZOOM) {
				place(base, part)
			}
			if (rotate != null) {
				turn = null
				view.setRotateFromEngine(MapUtils.unifyRotationTo360(rotate))
			}
		}
		view.refreshMap()
		if (notify) {
			view.notifyMapMovedByUser()
		}
		finish?.run()
	}

	// ---- What OsmAnd asks for ----

	override fun toggleAnimations() {
		replaced.toggleAnimations()
		val allowed = app.settings.MAP_ACTIVITY_ENABLED || app.carNavigationSession != null
		blocked = !allowed
		if (!allowed) {
			end(turnToo = true, followingToo = true)
		}
	}

	override fun stopAnimating() {
		if (wake == null) {
			replaced.stopAnimating()
		} else {
			// A turn goes on to its end, as with OsmAnd's thread
			end(turnToo = false, followingToo = true, zoomToEnd = true)
		}
	}

	override fun stopAnimatingSync() {
		if (wake == null) {
			replaced.stopAnimatingSync()
		} else {
			end(turnToo = false, followingToo = true, zoomToEnd = true)
		}
	}

	override fun isAnimating(): Boolean =
		if (wake == null) replaced.isAnimating else synchronized(lock) { move != null || turn != null }

	override fun isAnimatingMapMove(): Boolean =
		if (wake == null) replaced.isAnimatingMapMove else synchronized(lock) { move?.moves == true }

	override fun isAnimatingMapZoom(): Boolean =
		if (wake == null) replaced.isAnimatingMapZoom else synchronized(lock) { move?.zooms == true }

	override fun isAnimatingMapRotation(): Boolean =
		if (wake == null) replaced.isAnimatingMapRotation else synchronized(lock) { turn != null || move?.turns == true }

	/** The engine's map lies flat. */
	override fun isAnimatingMapTilt(): Boolean = wake == null && replaced.isAnimatingMapTilt

	override fun isUserAnimationsActive(): Boolean = wake == null && replaced.isUserAnimationsActive

	override fun isFollowing(): Boolean =
		if (wake == null) replaced.isFollowing else synchronized(lock) { move is Chase }

	override fun getTargetRotate(): Float =
		if (wake == null) replaced.targetRotate
		else synchronized(lock) { move?.turnsTo ?: turn?.to ?: AnimateDraggingMapThread.TARGET_NO_ROTATION.toFloat() }

	override fun getTargetIntZoom(): Int =
		if (wake == null) replaced.targetIntZoom else synchronized(lock) { move?.targetZoom ?: NO_ZOOM }

	override fun getTargetLatitude(): Double =
		if (wake == null) replaced.targetLatitude else synchronized(lock) { move?.targetLatitude ?: view.latitude }

	override fun getTargetLongitude(): Double =
		if (wake == null) replaced.targetLongitude else synchronized(lock) { move?.targetLongitude ?: view.longitude }

	/** To a place and a zoom: straight there if it is near, flown if it is far, at once if it is too far for that. */
	override fun startMoving(finalLat: Double, finalLon: Double, endZoom: Int, endZoomFloatPart: Float,
		notifyListener: Boolean, allowAnimationJoin: Boolean, startAnimationCallback: Runnable?,
		finishAnimationCallback: Runnable?) {
		if (wake == null) {
			replaced.startMoving(finalLat, finalLon, endZoom, endZoomFloatPart, notifyListener, allowAnimationJoin,
				startAnimationCallback, finishAnimationCallback)
			return
		}
		if (blocked) {
			return
		}
		end(turnToo = false, followingToo = true)
		startAnimationCallback?.run()
		val box = view.rotatedTileBox
		val fromZoom = fullZoomOf(box)
		val toZoom = within(endZoom + endZoomFloatPart.toDouble())
		val fromX = xOf(box.longitude)
		val fromY = yOf(box.latitude)
		val toX = fromX + wrapped(xOf(finalLon) - fromX)
		val toY = yOf(finalLat)
		val screen = max(box.pixWidth, box.pixHeight).toDouble()
		val way = hypot(toX - fromX, toY - fromY) * worldPixels(box, fromZoom)
		val sameZoom = abs(toZoom - fromZoom) < SAME_ZOOM
		val next: Move? = when {
			screen <= 0 || still() || way > FAR_SCREENS * screen || sameZoom && way < SAME_PLACE -> null
			sameZoom && way <= NEAR_SCREENS * screen -> {
				val millis = (GLIDE_MILLIS + GLIDE_MILLIS_A_SCREEN * way / screen).coerceAtMost(GLIDE_MILLIS_MOST)
				Glide("glide", notifyListener, finishAnimationCallback).also {
					it.x = Span(fromX, toX, millis, OUT)
					it.y = Span(fromY, toY, millis, OUT)
				}
			}
			else -> Flight(notifyListener, finishAnimationCallback, fromX, fromY, toX, toY, fromZoom, toZoom, screen, way)
		}
		if (next == null) {
			jump(finalLat, finalLon, endZoom, endZoomFloatPart.toDouble(), null, notifyListener, finishAnimationCallback)
			return
		}
		next.endLatitude = finalLat
		next.endLongitude = finalLon
		next.endBase = endZoom
		next.endPart = endZoomFloatPart.toDouble()
		next.targetLatitude = finalLat
		next.targetLongitude = finalLon
		next.targetZoom = endZoom
		begin(next)
	}

	/**
	 * After the location, a fix at a time: on to the new fix at an even pace, a little longer than the fixes
	 * are apart, so the map is still under way when the next one comes and never stands waiting for it. The
	 * map turns with the way of travel, and takes the zoom of the speed, on the way. How long a step takes
	 * and what the map does when the next fix is late: [paceTo].
	 */
	override fun startMoving(finalLat: Double, finalLon: Double, zoomParams: Pair<ComplexZoom, Float>?,
		pendingRotation: Boolean, finalRotation: Float?, elevationAngle: Float, movingTime: Long,
		notifyListener: Boolean, finishAnimationCallback: Runnable?, noZoom: Boolean) {
		if (wake == null) {
			replaced.startMoving(finalLat, finalLon, zoomParams, pendingRotation, finalRotation, elevationAngle,
				movingTime, notifyListener, finishAnimationCallback, noZoom)
			return
		}
		if (blocked) {
			return
		}
		// A zoom that is on its way goes on with this step, and so does the spring of the map's turn: see below
		val before = synchronized(lock) { move as? Glide }
		end(turnToo = false, followingToo = true, springToo = false, handOver = true)
		val box = view.rotatedTileBox
		val zoomTo = zoomParams?.first
		val fromZoom = fullZoomOf(box)
		val toZoom = if (zoomTo != null) within(zoomTo.base + zoomTo.floatPart.toDouble()) else fromZoom
		val turnTo = finalRotation?.takeIf { !pendingRotation && app.mapViewTrackingUtilities.allowRotationAfterReset() }
		val fromX = xOf(box.longitude)
		val fromY = yOf(box.latitude)
		val toX = fromX + wrapped(xOf(finalLon) - fromX)
		val toY = yOf(finalLat)
		// Every fix is taken note of, also one the map is put at without a step
		val pace = paceTo(fromX, fromY, toX, toY, movingTime)
		if (movingTime == 0L || movingTime > AnimateDraggingMapThread.SKIP_ANIMATION_TIMEOUT || still()
			|| !box.containsLatLon(finalLat, finalLon)) {
			onFix(false, Double.NaN)
			// A zoom that this fix cuts short is put at its end
			val cut = before?.takeIf {
				zoomTo == null && !view.isMultiTouch && it.zoomMillisLeft(System.nanoTime()) > 0.0
			}
			jump(finalLat, finalLon, zoomTo?.base ?: cut?.endBase ?: NO_ZOOM,
				zoomTo?.floatPart?.toDouble() ?: cut?.endPart ?: 0.0, turnTo, notifyListener, finishAnimationCallback)
			return
		}
		// How fast the step goes, in times the speed of travel: of a step that shows, where that speed is known
		val way = hypot(toX - fromX, toY - fromY)
		onFix(true, if (pace.travel > 0.0 && way * worldPixels(box, fromZoom) >= 1.0) way / pace.millis / pace.travel
			else Double.NaN)
		val next = Glide("follow", notifyListener, finishAnimationCallback)
		next.following = true
		next.x = Span(fromX, toX, pace.millis, LINEAR, pace.onX, pace.runOn)
		next.y = Span(fromY, toY, pace.millis, LINEAR, pace.onY, pace.runOn)
		// Fingers that zoom and turn the map keep that to themselves
		val hands = view.isMultiTouch
		if (zoomTo != null && !hands && abs(toZoom - fromZoom) > SAME_ZOOM) {
			// The zoom of the speed. OsmAnd reckons it every 4.5 s at most and in steps of a third of a level
			// and more, to be made in a second: leaving town, the map lurched to another scale at two levels a
			// second, at a moment nothing on the road explained. It drifts there, slow at both ends, in three
			// times that: over the steps after the fixes to come, which take it on from this one (below)
			val millis = max(zoomParams?.second?.toDouble() ?: 0.0, 1.0) * SPEED_ZOOM_STRETCH
			next.zoom = Span(fromZoom, toZoom, millis, BOTH)
			next.endBase = zoomTo.base
			next.endPart = zoomTo.floatPart.toDouble()
		} else if (zoomTo == null && !hands && before != null) {
			// A fix has no zoom of its own, and ended one that was on its way where it was: a press of a zoom
			// button on a trip came to a part of its level, and so would the zoom of the speed. The zoom goes
			// on to its end along its own curve, from where it was at the last frame
			val span = before.zoom
			if (span != null && before.zoomMillisLeft(System.nanoTime()) > 0.0) {
				next.zoom = span
				next.zoomAhead = before.zoomGone
				next.zoomGone = before.zoomGone
				next.endBase = before.endBase
				next.endPart = before.endPart
				next.carried = before.carried || !before.following
			}
		}
		if (turnTo != null && !hands) {
			// The turn to the way of travel is even from fix to fix, as the way is: through a bend the map
			// turns at one rate. But the map is not put at that angle. A turn that sets off at its full rate
			// and stops dead shows, a quarter turn at 80 degrees a second where the bearing is the route's:
			// the spring of the map's turn goes after the angle, sets off and comes to rest gently, and is as
			// even in between. The angle goes on from where it was for the step before, not from where the
			// map is behind it, or the spring would slow down and catch up at every fix
			val from = synchronized(lock) { turn?.to?.toDouble() } ?: box.rotate.toDouble()
			val angle = MapUtils.degreesDiff(turnTo.toDouble(), from)
			if (abs(angle) > LEAST_TURN) {
				next.rotate = Span(from, from + angle, pace.turnMillis, LINEAR)
				next.sprung = true
			}
		}
		next.targetLatitude = finalLat
		next.targetLongitude = finalLon
		next.targetZoom = zoomTo?.base ?: box.zoom
		begin(next)
	}

	/**
	 * How the step from [fromX], [fromY] to a fix at [x], [y] goes. OsmAnd tells how long ago the fix before
	 * was handed over ([movingTime]), and the step took that long and a little longer. But fixes are a second
	 * apart by the satellites' clock and reach the app unevenly, and the map moved as unevenly: after a fix
	 * that came 0.3 s late it stood for 0.4 s and then went at twice the speed of travel. And when the map came
	 * back to the location during a trip, the newest fix was handed over once more, at whatever moment: the
	 * step after it, and the one after that, went by the time since, some at seven times the speed of travel.
	 *
	 * So the step takes as long as the fix is after the one before by its own clock, and a little longer
	 * ([FOLLOW_STRETCH]). After a fix or two that were missed it takes as long as fixes came apart before, not
	 * as long as the gap. Where the map has more of a way to make up than that covers, it does so at no more than
	 * [FASTEST] times the speed of travel, over some steps. And at its fix it does not stop: it goes on at the
	 * speed of travel, the way the last two fixes lie, for [RUN_ON_MILLIS] at most, which a fix that is late
	 * finds it doing. A fix with no time of its own, or one that is no successor of the fix before (the same one
	 * again, the first after a long silence), is paced by OsmAnd's time, but not shorter than fixes come apart,
	 * and stops at its fix. Reckoned through for fixes that are late, missed and handed over twice: the map
	 * keeps between 0.9 and 1.8 times the speed of travel, where it had gone from standing to ten times.
	 *
	 * The map goes on past a fix only where it carries the location's icon at its centre, which it does from
	 * the pace of a vehicle on (PointLocationLayer). At a walk the icon stays at its fix, and the map would slide
	 * on under it.
	 */
	private fun paceTo(fromX: Double, fromY: Double, x: Double, y: Double, movingTime: Long): Pace {
		val fix = app.locationProvider.lastKnownLocation
		val time = fix?.time ?: 0L
		val source = fix?.provider
		val carries = fix != null && !MapViewTrackingUtilities.isSmallSpeedForAnimation(fix)
		return synchronized(lock) {
			val between = if (time > 0L && fixTime > 0L) (time - fixTime).toDouble() else 0.0
			// Fixes of two sources have two clocks (the satellites', the phone's for OsmAnd's own fixes in a
			// tunnel): the time between them says nothing of the speed, and the map ran on past the car
			val pace = if (between >= LEAST_APART && between <= MOST_APART && !fixX.isNaN() && source == fixSource) {
				// The shorter of the last two times between fixes: a gap is not how far apart fixes come
				val apart = if (fixesApart > 0.0) min(between, fixesApart) else between
				fixesApart = between
				val turnMillis = max(apart, LEAST_STEP) * FOLLOW_STRETCH
				val onX = wrapped(x - fixX) / between
				val onY = (y - fixY) / between
				val speed = hypot(onX, onY)
				val millis = if (speed > 0.0) {
					max(turnMillis, min(hypot(x - fromX, y - fromY) / (FASTEST * speed), LONGEST * turnMillis))
				} else {
					turnMillis
				}
				Pace(millis, turnMillis, onX, onY, if (carries && speed > 0.0) RUN_ON_MILLIS else 0.0, speed)
			} else {
				val apart = if (time > 0L && fixesApart > 0.0) max(movingTime.toDouble(), fixesApart)
					else movingTime.toDouble()
				val millis = max(apart, LEAST_STEP) * FOLLOW_STRETCH
				Pace(millis, millis, 0.0, 0.0, 0.0, 0.0)
			}
			fixTime = time
			fixSource = source
			fixX = x
			fixY = y
			pace
		}
	}

	/**
	 * A fix has come for the map to go after: with a step that goes at [pace] times the speed of travel (not a
	 * number where that is not known), or, not [stepped], by putting the map there at once. What a stretch of
	 * such fixes was like is told when no fix has come for [TRIP_REST_MILLIS], and every [TRIP_FIXES] fixes on
	 * the way: [told].
	 */
	private fun onFix(stepped: Boolean, pace: Double) {
		val now = System.nanoTime()
		var over: String? = null
		var begins = false
		synchronized(lock) {
			var trip = trip
			if (trip != null && trip.fixes >= TRIP_FIXES) {
				over = told(trip, now)
				trip = null
			}
			if (trip == null && stepped) {
				trip = Trip(now)
				begins = true
			}
			this.trip = trip
			if (trip != null) {
				trip.fixes++
				if (trip.restsSince != 0L) {
					trip.rests++
					trip.rested += now - trip.restsSince
					trip.restsSince = 0L
				}
				if (!stepped) {
					trip.atOnce++
					trip.frameAt = 0L
				} else if (!pace.isNaN() && trip.fixes > 1) {
					// Not the first step, which begins wherever the map was
					trip.slowest = if (trip.slowest.isNaN()) pace else min(trip.slowest, pace)
					trip.fastest = if (trip.fastest.isNaN()) pace else max(trip.fastest, pace)
				}
			}
		}
		handler.removeCallbacks(tripOver)
		handler.postDelayed(tripOver, TRIP_REST_MILLIS)
		// In this order: what the threads took is read for the stretch that ends, then from there for the next
		over?.let { tell(it) }
		if (begins) {
			load.begin(counted = true)
		}
	}

	/** The stretch of going after the location that is under way ends here, and is told. */
	fun closeTrip() {
		handler.removeCallbacks(tripOver)
		val over = synchronized(lock) {
			val trip = trip
			this.trip = null
			if (trip != null) told(trip, System.nanoTime()) else null
		}
		over?.let { tell(it) }
	}

	/** What a stretch of going after the location was like. Null for one too short to tell of. Under the lock. */
	private fun told(trip: Trip, now: Long): String? {
		if (trip.fixes < TRIP_LEAST) {
			return null
		}
		// Up to where the map last moved, not through the wait for a fix that did not come
		val until = if (trip.restsSince != 0L) trip.restsSince else now
		return String.format(Locale.US, "went after the location for %d ms, %d fixes, %d of them at once; "
				+ "a step at %.2f to %.2f times the speed of travel; at rest before the next fix %d times, "
				+ "%d ms in all; turned by %.0f degrees, zoomed by %.2f levels; %d frames, %d of them moved the "
				+ "map, %.1f ms between two at most",
			(until - trip.began) / 1_000_000, trip.fixes, trip.atOnce,
			if (trip.slowest.isNaN()) 0.0 else trip.slowest, if (trip.fastest.isNaN()) 0.0 else trip.fastest,
			trip.rests, trip.rested / 1_000_000, trip.turned, trip.zoomed, trip.frames, trip.shown,
			trip.longest / 1e6)
	}

	/**
	 * To the log and to the report, with what the engine's frames cost meanwhile and what the app's threads
	 * took of the processors ([EngineLoad], which answers on the main thread a moment later).
	 */
	private fun tell(told: String) {
		load.end { took ->
			val all = told + (costs?.invoke() ?: "") + took
			LOG.info("Map engine: $all")
			EngineReport.onTrip(all)
		}
	}

	/**
	 * The step after the location that is on its way takes a zoom on and goes on to its fix, as the step after
	 * the next fix takes it on from there. Ended for the zoom, map and icon stood until that fix came. False
	 * without such a step.
	 */
	private fun zoomWithStep(zoomEnd: Int, zoomPart: Double): Boolean {
		val toZoom = within(zoomEnd + zoomPart)
		synchronized(lock) {
			val step = move as? Glide
			if (step == null || !step.following || !step.moves) {
				return false
			}
			val fromZoom = fullZoomOf(view.rotatedTileBox)
			if (abs(toZoom - fromZoom) < SAME_ZOOM) {
				return false
			}
			val millis = (ZOOM_MILLIS_A_LEVEL * abs(toZoom - fromZoom)).coerceIn(ZOOM_MILLIS_LEAST, ZOOM_MILLIS_MOST)
			step.takeZoom(Span(fromZoom, toZoom, millis, OUT), System.nanoTime(), zoomEnd, zoomPart)
		}
		wake?.invoke()
		return true
	}

	/** To a zoom, about the middle of the map or about [zoomingLatLon], which then stays where it is on the screen. */
	override fun startZooming(zoomEnd: Int, zoomPart: Double, zoomingLatLon: LatLon?, notifyListener: Boolean) {
		if (wake == null) {
			replaced.startZooming(zoomEnd, zoomPart, zoomingLatLon, notifyListener)
			return
		}
		if (blocked) {
			return
		}
		if (zoomingLatLon == null && !notifyListener && !still() && zoomWithStep(zoomEnd, zoomPart)) {
			return
		}
		// The map goes on turning to the way of travel while it zooms
		end(turnToo = false, followingToo = true, springToo = false)
		val box = view.rotatedTileBox
		// From the zoom the map shows. After a zoom that was put at its end this moment (stopAnimatingSync, at
		// a second press of a zoom button) that is not yet the zoom OsmAnd has: the map goes on from where it is
		val fromZoom = synchronized(lock) {
			val seen = seenZoom
			seenZoom = Double.NaN
			if (!seen.isNaN() && seenFrame == frameAt) seen else fullZoomOf(box)
		}
		val toZoom = within(zoomEnd + zoomPart)
		if (still() || abs(toZoom - fromZoom) < SAME_ZOOM) {
			synchronized(lock) { place(zoomEnd, zoomPart) }
			view.refreshMap()
			if (notifyListener) {
				view.notifyMapMovedByUser()
			}
			return
		}
		val millis = (ZOOM_MILLIS_A_LEVEL * abs(toZoom - fromZoom)).coerceIn(ZOOM_MILLIS_LEAST, ZOOM_MILLIS_MOST)
		val next = Glide("zoom", notifyListener, null)
		next.zoom = Span(fromZoom, toZoom, millis, OUT)
		next.endBase = zoomEnd
		next.endPart = zoomPart
		if (zoomingLatLon != null) {
			next.anchorLatitude = zoomingLatLon.latitude
			next.anchorLongitude = zoomingLatLon.longitude
			next.anchorX = box.getPixXFromLatLon(zoomingLatLon.latitude, zoomingLatLon.longitude)
			next.anchorY = box.getPixYFromLatLon(zoomingLatLon.latitude, zoomingLatLon.longitude)
		}
		next.targetLatitude = box.latitude
		next.targetLongitude = box.longitude
		next.targetZoom = zoomEnd
		begin(next)
	}

	/** To a place, a zoom and a turn at once, in a given time. */
	override fun animateToPreview(finalLat: Double, finalLon: Double, zoom: Zoom, finalRotation: Float,
		elevationAngle: Float, animationDuration: Long, notifyListener: Boolean) {
		if (wake == null) {
			replaced.animateToPreview(finalLat, finalLon, zoom, finalRotation, elevationAngle, animationDuration,
				notifyListener)
			return
		}
		if (!blocked) {
			end(turnToo = true, followingToo = true)
		}
		val box = view.rotatedTileBox
		if (animationDuration <= 0L || blocked || still() || box.pixWidth <= 0) {
			jump(finalLat, finalLon, zoom.baseZoom, zoom.zoomFloatPart.toDouble(), finalRotation, notifyListener, null)
			return
		}
		val millis = animationDuration.toDouble()
		val fromX = xOf(box.longitude)
		val fromZoom = fullZoomOf(box)
		val next = Glide("preview", notifyListener, null)
		next.x = Span(fromX, fromX + wrapped(xOf(finalLon) - fromX), millis, STANDARD)
		next.y = Span(yOf(box.latitude), yOf(finalLat), millis, STANDARD)
		next.zoom = Span(fromZoom, within(zoom.baseZoom + zoom.zoomFloatPart.toDouble()), millis, STANDARD)
		next.rotate = Span(box.rotate.toDouble(),
			box.rotate + MapUtils.degreesDiff(finalRotation.toDouble(), box.rotate.toDouble()), millis, STANDARD)
		next.endLatitude = finalLat
		next.endLongitude = finalLon
		next.endBase = zoom.baseZoom
		next.endPart = zoom.zoomFloatPart.toDouble()
		next.targetLatitude = finalLat
		next.targetLongitude = finalLon
		next.targetZoom = zoom.baseZoom
		begin(next)
	}

	/** After a place that keeps changing (a finger along a track's chart). */
	override fun followTarget(latitude: Double, longitude: Double) {
		if (wake == null) {
			replaced.followTarget(latitude, longitude)
			return
		}
		if (blocked || still()) {
			view.setLatLon(latitude, longitude, true)
			return
		}
		val known = synchronized(lock) {
			val chase = move as? Chase
			chase?.aim(xOf(longitude), yOf(latitude))
			chase != null
		}
		if (known) {
			wake?.invoke()
			return
		}
		end(turnToo = false, followingToo = true)
		val box = view.rotatedTileBox
		val fromX = xOf(box.longitude)
		begin(Chase(fromX, yOf(box.latitude), fromX + wrapped(xOf(longitude) - fromX), yOf(latitude)))
	}

	/** To an angle. Asked for again and again while the map turns with the compass: the turn then goes after it. */
	override fun startRotate(rotate: Float) {
		if (wake == null) {
			replaced.startRotate(rotate)
			return
		}
		if (blocked || rotate.isNaN()) {
			return
		}
		if (still()) {
			synchronized(lock) {
				turn = null
				view.setRotateFromEngine(MapUtils.unifyRotationTo360(rotate))
			}
			view.refreshMap()
			return
		}
		synchronized(lock) {
			// The turn of a movement gives way to this one
			(move as? Glide)?.rotate = null
			val turning = turn
			if (turning != null) {
				turning.to = rotate
				turning.smooth = TURN_SMOOTH
				turning.following = false
			} else {
				turn = Turn(view.rotate.toDouble(), rotate, TURN_SMOOTH).also { it.last = lastFrame() }
			}
		}
		wake?.invoke()
	}

	/** The engine's map glides on by itself when a finger lets go of it. */
	override fun startDragging(velocityX: Float, velocityY: Float, startX: Float, startY: Float, endX: Float,
		endY: Float, notifyListener: Boolean) {
		if (wake == null) {
			replaced.startDragging(velocityX, velocityY, startX, startY, endX, endY, notifyListener)
		}
	}

	/** The engine's map lies flat. */
	override fun startTilting(elevationAngle: Float, elevationTime: Float) {
		if (wake == null) {
			replaced.startTilting(elevationAngle, elevationTime)
		}
	}

	/** A finger on the map stops what moves it, but for the steps after the location: a tap does not hold those up. */
	override fun onTouchEvent(event: MotionEvent) {
		if (wake != null && event.actionMasked == MotionEvent.ACTION_DOWN) {
			end(turnToo = true, followingToo = false)
		}
	}

	/** Fingers zoom or turn the engine's map: what OsmAnd was zooming and turning it to is left. */
	fun onHands() {
		synchronized(lock) {
			move?.leaveZoomAndTurn()
			turn = null
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(EngineMoves::class.java)

		const val NOT_BEGUN = Long.MIN_VALUE
		const val NO_ZOOM = 0

		const val LINEAR = 0

		/** Off at full speed, slower and slower to the end. */
		const val OUT = 1

		/** Material's standard curve: off quickly, a long way to slow down. */
		const val STANDARD = 2

		/** Slow at both ends. */
		const val BOTH = 3

		/** Straight to a place within this many screens, in this time; further is flown. */
		const val NEAR_SCREENS = 1.5
		const val GLIDE_MILLIS = 250.0
		const val GLIDE_MILLIS_A_SCREEN = 300.0
		const val GLIDE_MILLIS_MOST = 700.0

		/** Further than this many screens the map is there at once: nothing of the way would be loaded. */
		const val FAR_SCREENS = 24.0

		/** The rate of zooming along a flight, as MapLibre has it, and its square. */
		const val RHO = 1.42
		const val RHO2 = RHO * RHO

		/** The speed of a flight along its path, a second. */
		const val FLIGHT_SPEED = 2.2
		const val FLIGHT_MILLIS_LEAST = 350.0
		const val FLIGHT_MILLIS_MOST = 1600.0

		const val ZOOM_MILLIS_A_LEVEL = 280.0
		const val ZOOM_MILLIS_LEAST = 180.0
		const val ZOOM_MILLIS_MOST = 600.0

		/** The zoom of the speed takes this many times as long as OsmAnd gives it. */
		const val SPEED_ZOOM_STRETCH = 3.0

		/** A step after the location takes this much longer than the fixes are apart. */
		const val FOLLOW_STRETCH = 1.1

		/** And no less than this, in milliseconds, as with OsmAnd's own thread. */
		const val LEAST_STEP = 250.0

		/** Two fixes this far apart by their own clock, in milliseconds, are one after the other. */
		const val LEAST_APART = 80.0
		const val MOST_APART = 5000.0

		/** Making up for a way it is behind, the map goes this many times the speed of travel at most... */
		const val FASTEST = 1.6

		/** ...unless a step would then take this many times as long as steps do. */
		const val LONGEST = 3.0

		/** Past its fix the map goes on at the speed of travel for this long at most, in milliseconds. */
		const val RUN_ON_MILLIS = 700.0

		/** Less of a turn is not worth one, in degrees. */
		const val LEAST_TURN = 0.1

		/** The springs: the time a turn and a chase take to come near, in seconds. */
		const val TURN_SMOOTH = 0.15

		/** And the turn after the way of travel, a little softer than one that was asked for. */
		const val FOLLOW_TURN_SMOOTH = 0.2
		const val TURN_DONE = 0.05
		const val TURN_DONE_SPEED = 1.0
		const val CHASE_SMOOTH = 0.8
		const val CHASE_QUIET = 4.0

		/** A frame that comes late does not make a spring leap. */
		const val MOST_STEP = 0.05

		const val SAME_ZOOM = 1e-3
		const val SAME_PLACE = 0.5

		/** A step after the location shows once the map is this far on, in pixels. */
		const val LEAST_SHIFT = 0.25

		/** A stretch of going after the location is over when no fix has come for this long, in milliseconds. */
		const val TRIP_REST_MILLIS = 5000L

		/** And is told every so many fixes on its way; one of fewer than [TRIP_LEAST] is not told at all. */
		const val TRIP_FIXES = 60
		const val TRIP_LEAST = 5

		/** Listeners hear of a movement this often, not at every frame. */
		const val TELL_NANOS = 100_000_000L
		const val RECENT_NANOS = 40_000_000L
		const val OVERDUE_MILLIS = 1000L

		const val MOST_LATITUDE = 85.0511

		fun ease(curve: Int, part: Double): Double = when (curve) {
			OUT -> 1 - (1 - part).pow(3)
			STANDARD -> standard(part)
			BOTH -> part * part * (3 - 2 * part)
			else -> part
		}.coerceIn(0.0, 1.0)

		/** The curve cubic-bezier(0.4, 0, 0.2, 1). */
		fun standard(part: Double): Double {
			// The point of the curve that is [part] along in time, by Newton's steps
			var u = part
			for (i in 0 until 6) {
				val away = 1 - u
				val time = 1.2 * away * away * u + 0.6 * away * u * u + u * u * u
				val slope = 1.2 * away * away - 1.2 * away * u + 2.4 * u * u
				u = (u - (time - part) / slope).coerceIn(0.0, 1.0)
			}
			return 3 * u * u - 2 * u * u * u
		}

		/** A place on the world's map as a part of its width and height, from the top left. */
		fun xOf(longitude: Double) = (MapUtils.checkLongitude(longitude) + 180.0) / 360.0

		fun yOf(latitude: Double): Double {
			val radians = Math.toRadians(latitude.coerceIn(-MOST_LATITUDE, MOST_LATITUDE))
			return (1 - ln(tan(radians) + 1 / cos(radians)) / PI) / 2
		}

		fun longitudeOf(x: Double) = MapUtils.checkLongitude(x * 360.0 - 180.0)

		fun latitudeOf(y: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y.coerceIn(0.0, 1.0)))))

		/** The shorter way round the world. */
		fun wrapped(dx: Double) = dx - round(dx)

		fun fullZoomOf(box: RotatedTileBox) = box.zoom + box.zoomAnimation + box.zoomFloatPart

		/** The width of the world's map in pixels at a zoom, as OsmAnd counts both. */
		fun worldPixels(box: RotatedTileBox, zoom: Double) = 256.0 * box.mapDensity * 2.0.pow(zoom)
	}
}
