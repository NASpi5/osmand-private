package net.osmand.plus.mine.engine

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.Window
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.OverScroller
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.RotatedTileBox
import net.osmand.plus.R
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.place.PinShape
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.transport.TransportLinesMenu
import net.osmand.plus.views.MapViewWithLayers
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.layers.MapControlsLayer
import net.osmand.plus.views.layers.MapInfoLayer
import net.osmand.plus.views.layers.RouteActionPoint
import net.osmand.plus.views.layers.base.OsmandMapLayer.MapGestureType
import net.osmand.util.MapUtils
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.constants.MapLibreConstants
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.RotateGestureDetector
import org.maplibre.android.gestures.ShoveGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.OnMapReadyCallback
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The new engine's map in one map screen: MapLibre's view under OsmAnd's layers, and all that keeps the two
 * in step. See [MapEngine].
 *
 * OsmAnd moves the map by changing its own picture of it (where the centre is, the zoom, the turn). The
 * engine follows at the next frame of the screen ([sync]). Fingers move the engine's map directly, and
 * OsmAnd's picture follows at once ([onEngineCamera]), so what OsmAnd draws over the map stays on it.
 * [shown] holds where the engine's camera is in OsmAnd's terms: what differs from it in OsmAnd's picture
 * is what OsmAnd has changed itself, and that goes to the engine.
 */
internal class EngineHost private constructor(
	private val container: MapViewWithLayers,
	private val tileView: OsmandMapTileView
) : EngineLink, EngineOverlays.Listener {

	/** Where the engine's camera is, as OsmAnd tells where the map is. */
	private class Shown {
		var latitude = Double.NaN
		var longitude = Double.NaN
		var zoom = 0
		var zoomAnimation = 0.0
		var zoomFloatPart = 0.0
		var rotate = 0f
		var centerX = 0
		var centerY = 0
		var width = 0
		var height = 0
		var mapDensity = 0.0

		val fullZoom get() = zoom + zoomAnimation + zoomFloatPart

		fun isFramedAs(box: RotatedTileBox) = centerX == box.centerPixelX && centerY == box.centerPixelY
				&& width == box.pixWidth && height == box.pixHeight && mapDensity == box.mapDensity

		fun isPlacedAs(box: RotatedTileBox) = latitude == box.latitude && longitude == box.longitude

		fun isZoomedAs(box: RotatedTileBox) = zoom == box.zoom && zoomAnimation == box.zoomAnimation
				&& zoomFloatPart == box.zoomFloatPart

		fun isTurnedAs(box: RotatedTileBox) = rotate == box.rotate

		fun take(box: RotatedTileBox) {
			latitude = box.latitude
			longitude = box.longitude
			zoom = box.zoom
			zoomAnimation = box.zoomAnimation
			zoomFloatPart = box.zoomFloatPart
			rotate = box.rotate
			centerX = box.centerPixelX
			centerY = box.centerPixelY
			width = box.pixWidth
			height = box.pixHeight
			mapDensity = box.mapDensity
		}

		val isKnown get() = !latitude.isNaN()

		/** Nothing is known of the camera: the next frame sets it. */
		fun forget() {
			latitude = Double.NaN
		}
	}

	private val app = tileView.application
	private val context: Context = container.context
	private val density = context.resources.displayMetrics.density
	private val handler = Handler(Looper.getMainLooper())
	private val choreographer: Choreographer = Choreographer.getInstance()
	private val layersView: View? = container.findViewById(R.id.MapLayersView)
	private val lifecycle: Lifecycle? = activityOf(context)?.lifecycle
	private val transport = TransportLinesMenu(app)
	private val images = EngineImages(context)

	/** The pictures that the style of now had from us before the map was told of what stands there with them. */
	private val drawnFirst = HashSet<String>()
	private val puck = EnginePuck(context)
	private val marks = EngineMarks(context)
	private val measure = EngineMeasure(context)
	private val otherRoutes by lazy(LazyThreadSafetyMode.NONE) { PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.otherRoutes }
	private val route = EngineRoute(app, { Traffic.times?.onMap(it) }, { otherRoutes?.lanesOn(it) ?: emptyList() }, { dark }) { source(it) }
	private val traffic = EngineTraffic(app, handler) { movedByHand }
	private val createdAt = SystemClock.uptimeMillis()

	/**
	 * Made while the app still starts ([MapViewWithLayers.onResume]): the map is on the screen before OsmAnd has
	 * read its own maps, and OsmAnd's layers and touches come once it has read its map styles.
	 */
	private val early = app.isApplicationInitializing
	private var layersSeen = false

	/** The theme of the style that is set, or on its way. */
	private var night = isNight()

	/** The style that is set, or on its way, lies over pictures from above: its names are the dark map's. */
	private var satellite = MapEngine.isSatellite(context)
	private val dark: Boolean get() = night || satellite

	/** What that style leaves out of its tiles: the best-known places, which have layers of their own. */
	private var leftOut = ""

	init {
		// The first style has them as the last run of the app left them
		KnownSigns(app).restore()
		PhoneLetters.begin(app)
	}

	/** How often a style has waited for the first letters of the phone's own font. */
	private var lettersAwaited = 0

	private var styleText: String? = readStyle(night)

	private val mapView = MapView(context, options())
	private val attribution = TextView(context)
	private var map: MapLibreMap? = null
	private var placeLayers = emptyArray<String>()
	private var detailLayers = emptyList<Layer>()

	private val shown = Shown()
	private val scheduled = AtomicBoolean()
	private var pushing = false
	private var touching = false

	// The map leans back while it follows a trip, and shows more of the road ahead than of what lies behind;
	// and two fingers side by side lean it back or set it level, as far as they are moved up or down.
	// OsmAnd's picture of the map is flat: the lean is the engine's alone. The camera is always given OsmAnd's
	// centre and the room around it on the screen, so the map leans about the spot OsmAnd has its centre at,
	// and there the two pictures agree. For the rest, what OsmAnd paints over the map is laid on it
	// (flatToScreen) and taps are moved to the flat picture (toFlat)
	private var lean = 0.0
	private var leanFrom = 0.0
	private var leanTo = 0.0
	private var leanSince = 0L
	private var leanShown = 0.0
	private var housesStand = false
	// Whether the tiles of this style have been laid out with their houses: see standHouses
	private var housesLaid = false
	// What two fingers last set, and whether they are at it; a trip has its own lean while it is followed
	private var handLean = 0.0
	private var shoving = false
	private var onTrip = false

	/**
	 * A finger took the map from following a trip, to look around: the map keeps the trip's lean under the
	 * finger and after it, until it follows again, the trip ends, or OsmAnd itself puts the map somewhere else.
	 */
	private var lookingAround = false
	private val flatOnScreen = Matrix()
	private val flatSpots = FloatArray(8)
	private val screenSpots = FloatArray(8)
	private val spotPlaces = DoubleArray(8)
	private val spotsOnScreen = DoubleArray(8)

	// The map glides on when a finger lets go of it, as far and as long as a list of the phone does. The
	// engine's own glide is short and stops hard, and takes a quick flick to start at all
	private val glide = OverScroller(context).apply { setFriction(ViewConfiguration.getScrollFriction() * GLIDE_FRICTION) }
	private val leastFling =
		maxOf(ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat(), LEAST_FLING_DP * density)
	private val mostFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
	private var gliding = false
	private var glideX = 0f
	private var glideY = 0f
	private var glided = 0
	// When the engine last moved its map without the glide: under fingers, or as it ends a pinch or a double tap
	private var handMovedAt = 0L
	private var speeds: VelocityTracker? = null
	// Where the finger was at its last moves, and when: a glide does not go against the way it went
	private val trailX = FloatArray(TRAIL)
	private val trailY = FloatArray(TRAIL)
	private val trailAt = LongArray(TRAIL)
	private var trailed = 0
	// One finger on the map: where it came down. And for one that zooms (a tap, then a drag), the zoom it began at
	private var oneFinger = false
	private var downX = 0f
	private var downY = 0f
	// The way the map still owes the finger that drags it ([owe])
	private var owedX = 0f
	private var owedY = 0f
	private var quickFrom = Double.NaN
	// And for two fingers that zoom, the zoom they began at
	private var pinchFrom = Double.NaN
	// The engine's own measures of when one finger zooms and when two fingers turn the map ([onTouchEvent])
	private var ownSlop = 0f
	private var ownTurn = 0f
	private var dragged = false
	private var dragToldAt = 0L
	private var fingersAt = 0L
	private var movedByHand = false

	/** What the app's threads take of the processors while the map is moved by hand. */
	private val handLoad = EngineLoad()
	private var movedAt = 0L
	private var movedAtFrame = 0

	// What a movement by hand costs, for the log: the engine's own frames, and the frames of the window with
	// OsmAnd's layers over the map, which are drawn anew as the map moves
	private var engineMillis = 0.0
	private var engineWorst = 0.0
	// What the engine says each frame of a move by hand took of the graphics chip: how many drawings, and
	// how many bytes of buffers were sent to it anew. The engine counts the bytes on and on, or, should a
	// version of it start from nought at each frame, by the frame: sentCounts tells which it has been
	private var draws = 0L
	private var drawsWorst = 0
	private var sentFirst = -1L
	private var sentLast = 0L
	private var sentSum = 0L
	private var sentCounts = true
	private var windowFrames = 0
	private var windowNanos = 0L
	private var windowWorst = 0L
	private var windowLate = 0
	private var framePeriod = 0L
	// How long those frames waited for the main thread, which had other work between them
	private var windowHeld = 0L
	private var windowHeldWorst = 0L
	// The signs of the map that were drawn at the moment a tile asked for them, on the main thread, while the
	// map moved: how many, how long in all, and the longest the main thread did nothing else
	private var signs = 0
	private var signsNanos = 0L
	private var signsRun = 0L
	private var signsWorst = 0L
	private var signsRunOpen = false
	private val signsRunEnd = Runnable {
		signsRunOpen = false
		signsWorst = maxOf(signsWorst, signsRun)
		signsRun = 0L
	}
	// The parts of those frames: touches, the glide, laying out, the layers' drawing, handing over to the screen
	private val windowParts = LongArray(PARTS.size)
	// And which of OsmAnd's layers the drawing goes to, each time they have all drawn
	private val layerNanos = HashMap<Class<*>, LongArray>()
	private var layerRounds = 0
	// When OsmAnd's layers that only set views (its widgets, its buttons) were last asked while the map moved,
	// and how the map was turned then
	private var widgetsAt = 0L
	private var widgetsAsked = 0
	private var buttonsAt = 0L
	private var buttonsTurn = 0f
	// When OsmAnd last moved the map a step itself (a flight to a place, the trip that is followed), since when
	// it has done so without a pause, and what its layers were asked meanwhile, for the log
	private var steppedAt = 0L
	private var steppingSince = 0L
	private var stepRounds = 0
	private var stepAsked = 0
	// The engine's frames while the map went after the location, for what is told of such a stretch (EngineMoves)
	private var tripFrames = 0
	private var tripMillis = 0.0
	private var tripHanded = 0.0
	private var tripWorst = 0.0
	private var tripLate = 0
	private var tripBudget = 0.0
	private var tripDraws = 0L
	private var askingLater = false
	// What the layers sheet tells of a movement by hand: the engine's frames while the map moved (not while a
	// finger held it still), and how long a move waited for the frame that shows it
	private var moveFrames = 0
	private var moveNanos = 0L
	private var frameAt = 0L
	private var pendingAt = 0L
	private var waitWorst = 0L
	private var watched: Window? = null
	// The frames a second the map's surface has asked the display for (0: left to the phone), the most the
	// display has (below 0: not looked up yet), and whether the log has it for this surface
	private var askedPace = 0f
	private var fastestPace = -1f
	private var toldPace = false
	private var rangeLeast = -1
	private var rangeMost = -1
	private var rangeDensity = 0.0

	// Where the engine's camera is now, by read()
	private val probe = DoubleArray(4)
	private val probed = DoubleArray(4)
	private var liveLatitude = 0.0
	private var liveLongitude = 0.0
	private var liveZoom = 0.0
	private var liveBearing = 0.0

	private var detailsAt = 0L
	private var detailsKnown = false

	// OsmAnd's layers ask for it from the thread they are drawn on
	@Volatile
	private var transitShown = false

	/** Public transport is chosen to show: its lines are read for what the map shows ([EngineTransit]). */
	val showsTransit: Boolean
		get() = transitShown
	private var bareShown = false
	private var cyclingShown = false
	private var placesShown = EngineOverlays.PlacesShown.ALL

	private var started = false
	private var resumed = false
	// A death of the app counts against the engine until a frame has been drawn and some seconds have gone by
	private var proving = false
	@Volatile
	private var destroyed = false
	private var frames = 0
	private var drawnInFull = false
	private var checkedStraight = false
	private var checkedTurned = false
	private var constrained = 0

	val isAlive get() = !destroyed

	/** Its screen shows, so it draws. One made while its screen is off draws nothing until then. */
	internal val isStarted get() = started

	private val pump = Choreographer.FrameCallback { frameNanos ->
		scheduled.set(false)
		try {
			// What OsmAnd moves itself and the glide after a finger go a step on, before the engine's camera
			// is set for this frame
			val moves = MapEngine.current === this && MapEngine.moves?.step(frameNanos) == true
			if (moves) {
				if (MapEngine.moves?.isUnderWay == true) {
					// Not for a turn alone (the compass turns the map): that leaves the map's place to the glide
					stopGlide()
				}
				val now = SystemClock.uptimeMillis()
				if (steppingSince == 0L) {
					steppingSince = now
					stepRounds = 0
					stepAsked = 0
				}
				steppedAt = now
			} else if (steppingSince != 0L) {
				LOG.info("Map engine: OsmAnd moved the map for ${steppedAt - steppingSince} ms, $stepRounds rounds of "
						+ "its layers, its widgets asked in $stepAsked of them")
				steppingSince = 0L
			}
			if (glideStep() || moves) {
				onMapRefresh()
			}
			pace()
			sync(frameNanos)
		} catch (e: RuntimeException) {
			LOG.error("Map engine: could not follow OsmAnd's map", e)
		}
	}

	private val cameraChanged = MapView.OnCameraDidChangeListener { onEngineCamera() }

	private val cameraChanging = MapView.OnCameraIsChangingListener { onEngineCamera() }

	private val frameDrawn = MapView.OnDidFinishRenderingFrameWithStatsListener { fully, stats ->
		frames++
		// The engine tells both in seconds
		val took = (stats.encodingTime + stats.renderingTime) * 1000
		if (!movedByHand && MapEngine.moves?.isOnTrip == true) {
			if (tripFrames == 0) {
				// What the screen gives a frame, at the pace it has on this stretch
				tripBudget = 1000.0 / (mapView.display?.refreshRate ?: 60f).coerceAtLeast(1f)
			}
			tripFrames++
			tripMillis += took
			tripHanded += stats.renderingTime * 1000
			tripWorst = maxOf(tripWorst, took)
			if (took > tripBudget) {
				tripLate++
			}
			tripDraws += stats.numDrawCalls
		}
		if (movedByHand) {
			engineMillis += took
			engineWorst = maxOf(engineWorst, took)
			draws += stats.numDrawCalls
			drawsWorst = maxOf(drawsWorst, stats.numDrawCalls)
			val sent = stats.bufferUpdateBytes
			if (sentFirst < 0L) {
				sentFirst = sent
			} else if (sent < sentLast) {
				sentCounts = false
			}
			sentLast = sent
			sentSum += sent
			val now = System.nanoTime()
			if (frameAt != 0L && now - frameAt < PAUSE_NANOS) {
				moveFrames++
				moveNanos += now - frameAt
			}
			frameAt = now
			if (pendingAt != 0L) {
				waitWorst = maxOf(waitWorst, now - pendingAt)
				pendingAt = 0L
			}
		}
		if (frames == 1) {
			LOG.info("Map engine: first frame after ${sinceCreated()} ms")
		}
		if (proving) {
			// The first frame since the map came to the screen: some seconds on, this start has worked
			proving = false
			handler.postDelayed(survived, SURVIVED_MILLIS)
		}
		if (fully && !drawnInFull && map?.style != null) {
			drawnInFull = true
			LOG.info("Map engine: drawn in full after ${sinceCreated()} ms, $frames frames")
		}
		if (fully && knownUntold && map?.style != null) {
			knownUntold = false
			handler.removeCallbacks(tellKnown)
			if (LOG.isTraceEnabled) {
				handler.postDelayed(tellKnown, KNOWN_TOLD_MILLIS)
			}
		}
		traffic.onFrame(fully)
		if (fully) {
			if (holesSince != 0L) {
				holesSince = 0L
				handler.removeCallbacks(lookForHoles)
				tellMissing(false)
			}
		} else if (holesSince == 0L) {
			// Tiles are on their way, as a rule. If they are still not there in a while, see why
			holesSince = SystemClock.uptimeMillis()
			handler.postDelayed(lookForHoles, HOLES_MILLIS)
		}
	}

	/**
	 * A part of the map on the screen has not been drawn for a while. Without a connection it will not be,
	 * nor with one that nothing comes through (EngineFetch tries on): the map screen says so, until the map
	 * is whole again or the connection is back.
	 */
	private fun tellHoles() {
		if (destroyed || holesSince == 0L) {
			return
		}
		val connected = app.settings.isInternetConnectionAvailable(true)
		// Without a connection traffic has parts missing where the map may have none: it goes, and then see
		if (connected || !traffic.giveWay()) {
			tellMissing(!connected || EngineFetch.isFailing)
		}
		if (started) {
			handler.postDelayed(lookForHoles, HOLES_MILLIS)
		}
	}

	private fun tellMissing(missing: Boolean) {
		if (MapEngine.missing.value != missing) {
			MapEngine.missing.value = missing
			LOG.info(if (missing) "Map engine: a part of the map is missing, and the phone has no connection"
				else "Map engine: no part of the map is missing for want of a connection any more")
		}
	}

	private val loadFailed = MapView.OnDidFailLoadingMapListener { message ->
		LOG.warn("Map engine: the map did not load: $message")
	}

	/** The side of a picture that is on no map, and how often signs have waited for the map to rest. */
	private var spareSide = 1
	private var signsWaited = 0
	private var laidOutAt = -SIGNS_AGAIN_MILLIS

	/**
	 * Signs came after a tile had asked for them. The first tile that asks for one waits for it, but may be gone from a map that moves before it comes.
	 * The next with the same need does not wait: the engine takes the sign for missing by then, and places had names without their signs for as long
	 * as that tile was there. So the tiles are laid out anew once the map rests, which the engine does when a picture has changed its size.
	 */
	private val layOutAnew = object : Runnable {
		override fun run() {
			val style = map?.style
			if (style == null || destroyed) {
				return
			}
			// Never under a finger. A map that follows a trip hardly ever rests: then it is done after a while, but not over and over
			val now = SystemClock.uptimeMillis()
			val isMoving = gliding || now - steppedAt < SIGNS_MILLIS
			if (movedByHand || isMoving && (++signsWaited < SIGNS_TRIES || now - laidOutAt < SIGNS_AGAIN_MILLIS)) {
				handler.postDelayed(this, SIGNS_MILLIS)
				return
			}
			signsWaited = 0
			laidOutAt = now
			spareSide = 3 - spareSide
			style.addImage(SPARE, spare())
			LOG.info("Map engine: its tiles are laid out anew, for signs that came after they had asked")
		}
	}

	private fun spare() = Bitmap.createBitmap(spareSide, spareSide, Bitmap.Config.ARGB_8888)

	private val imageMissing = MapView.OnStyleImageMissingListener { name ->
		val style = map?.style
		if (style != null && !destroyed) {
			try {
				val began = System.nanoTime()
				images.draw(name)?.let {
					style.addImage(name, it)
					handler.removeCallbacks(layOutAnew)
					handler.postDelayed(layOutAnew, SIGNS_MILLIS)
					// The next style that is loaded has it before a tile asks
					EngineSigns.onAsked(app, name)
					EngineImages.told(name)?.let { what -> LOG.info("Map engine: draws $what") }
					if (movedByHand) {
						val took = System.nanoTime() - began
						signs++
						signsNanos += took
						signsRun += took
						if (!signsRunOpen) {
							// The engine asks for all the signs of a tile before the main thread gets to anything else
							signsRunOpen = true
							handler.post(signsRunEnd)
						}
					}
				}
			} catch (e: RuntimeException) {
				LOG.warn("Map engine: could not draw an image of the map", e)
			}
		}
	}

	private val windowFrame = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
		if (movedByHand) {
			// What the main thread did for the frame: touches, the engine's glide and sync(), the layers' drawing
			val busy = metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
					metrics.getMetric(FrameMetrics.ANIMATION_DURATION) +
					metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
					metrics.getMetric(FrameMetrics.DRAW_DURATION) + metrics.getMetric(FrameMetrics.SYNC_DURATION)
			windowFrames++
			windowNanos += busy
			windowWorst = maxOf(windowWorst, busy)
			for (i in PARTS.indices) {
				windowParts[i] += metrics.getMetric(PARTS[i])
			}
			val held = metrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION)
			windowHeld += held
			windowHeldWorst = maxOf(windowHeldWorst, held)
			// Late is a frame that missed the time Android gave it, which is more than one turn of a fast screen.
			// Before Android 12 that time is not told: one turn of the screen stands in
			val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				metrics.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0L } ?: framePeriod
			} else {
				framePeriod
			}
			if (metrics.getMetric(FrameMetrics.TOTAL_DURATION) > allowed) {
				windowLate++
			}
		}
	}

	// Drawn once, kept: the same signs come back as the map moves
	private val keepImages = MapView.OnCanRemoveUnusedStyleImageListener { false }

	private val survived = Runnable { MapEngine.started(app, true) }

	private val rested = Runnable { onEngineRest() }

	// Since when a part of the map on the screen has not been drawn, 0 while the map is whole
	private var holesSince = 0L
	private val lookForHoles = Runnable { tellHoles() }

	/**
	 * How many of the best-known places have found room on the screen: told once the map has been drawn in full with them, and only to who has asked for it with "setprop log.tag.net.osmand
	 * VERBOSE". The screen stands until the engine answers, which has the most to do just then.
	 */
	private var knownUntold = false
	private val tellKnown = Runnable {
		val map = map
		if (!destroyed && map?.style != null) {
			val layers = detailLayers.map { it.id }.filter { it.startsWith(KNOWN_LAYERS) && it != KNOWN_DOTS }.toTypedArray()
			val area = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
			LOG.info("Map engine: ${map.queryRenderedFeatures(area, *layers).size} of the best-known places are on the screen")
		}
	}

	// A round of OsmAnd's layers after one in which some were left out: see skipsLayer()
	private val askAgain = Runnable {
		askingLater = false
		if (!destroyed) {
			layersView?.invalidate()
		}
	}

	private val noPicture = Runnable {
		if (frames == 0 && resumed) {
			LOG.warn("Map engine: no picture ${NO_PICTURE_MILLIS / 1000} s after the map came to the screen")
		}
	}

	private val sized = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
		if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
			// OsmAnd learns the size of its map when it next refreshes it
			tileView.refreshMap()
		}
	}

	private val memory = object : ComponentCallbacks2 {
		// The phone has gone dark or light: sync() sees to the map's style. OsmAnd's own refreshes of the map
		// did so only by the way, and none may come: the map stayed light on a dark phone (seen in a test)
		override fun onConfigurationChanged(newConfig: Configuration) {
			if (!destroyed) {
				onMapRefresh()
			}
		}

		override fun onLowMemory() {
			if (!destroyed) {
				mapView.onLowMemory()
			}
		}

		override fun onTrimMemory(level: Int) = Unit
	}

	private val lifecycleObserver = LifecycleEventObserver { _, event ->
		when (event) {
			Lifecycle.Event.ON_START -> start()
			Lifecycle.Event.ON_RESUME -> resume()
			Lifecycle.Event.ON_PAUSE -> pause()
			Lifecycle.Event.ON_STOP -> stop()
			Lifecycle.Event.ON_DESTROY -> destroy()
			else -> Unit
		}
	}

	private fun options(): MapLibreMapOptions {
		val options = MapLibreMapOptions.createFromAttributes(context)
			// A surface of its own under the window: the quickest way to the screen
			.textureMode(false)
			.compassEnabled(false)
			.logoEnabled(false)
			.attributionEnabled(false)
			.tiltGesturesEnabled(false)
			// Over the surface until the first frames are drawn: the colour of the map's ground, not black
			.foregroundLoadColor(groundOf(styleText, night))
			// Our pins and the map's own names do not write over each other
			.crossSourceCollisions(true)
		EngineCamera.firstPositionOf(tileView.rotatedTileBox, density)?.let { options.camera(it) }
		return options
	}

	private fun show() {
		mapView.onCreate(null)
		// OsmAnd's layers view speaks for the map
		mapView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
		container.addView(mapView, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
		// Its touches come from OsmAnd's layers view, in onTouchEvent(). Before that view is up, while the app
		// starts, the touches would come here: a finger does nothing to the map then
		mapView.setOnTouchListener { _, _ -> true }
		showAttribution()
		mapView.addOnCameraDidChangeListener(cameraChanged)
		mapView.addOnCameraIsChangingListener(cameraChanging)
		mapView.addOnDidFinishRenderingFrameListener(frameDrawn)
		mapView.addOnDidFailLoadingMapListener(loadFailed)
		mapView.addOnStyleImageMissingListener(imageMissing)
		mapView.addOnCanRemoveUnusedStyleImageListener(keepImages)
		// The map itself comes once its surface is there
		mapView.getMapAsync(OnMapReadyCallback { onMap(it) })
		layersView?.addOnLayoutChangeListener(sized)
		app.registerComponentCallbacks(memory)
		watchFrames()
		val lifecycle = lifecycle
		if (lifecycle != null) {
			// Tells at once what the activity has been through already
			lifecycle.addObserver(lifecycleObserver)
		} else {
			start()
			resume()
		}
		LOG.info(if (early) "Map engine: attached, the app still starts" else "Map engine: attached")
	}

	private fun showAttribution() {
		val margin = (ATTRIBUTION_MARGIN_DP * density).toInt()
		attribution.setText(R.string.mine_engine_attribution)
		attribution.setTextSize(TypedValue.COMPLEX_UNIT_SP, ATTRIBUTION_SP)
		attribution.maxLines = 1
		colourAttribution()
		val params = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
		params.marginStart = margin
		params.bottomMargin = margin
		container.addView(attribution, 1, params)
		// Above the system's bar when the map runs under it
		ViewCompat.setOnApplyWindowInsetsListener(attribution) { view, insets ->
			val bottom = margin + insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
			val placed = view.layoutParams as FrameLayout.LayoutParams
			if (placed.bottomMargin != bottom) {
				placed.bottomMargin = bottom
				view.layoutParams = placed
			}
			insets
		}
	}

	/** How high the line of credits stands at the bottom of the map: what else shows there goes above it. */
	val creditsHeight: Int
		get() = if (attribution.height > 0) attribution.height + (ATTRIBUTION_MARGIN_DP * density / 2).toInt() else 0

	/**
	 * A tap on the line that names where the map comes from tells the rest: whose the tiles and the data
	 * are, and the licence of the engine, which asks to be shown with what is built from it. True if the
	 * tap was on that line.
	 */
	fun tapOnAttribution(tappedX: Float, tappedY: Float): Boolean {
		val reach = ATTRIBUTION_REACH_DP * density
		val tapped = toScreen(tappedX, tappedY)
		val x = tapped.x
		val y = tapped.y
		if (destroyed || attribution.width == 0 || x < attribution.left - reach || x > attribution.right + reach
			|| y < attribution.top - reach || y > attribution.bottom + reach) {
			return false
		}
		val activity = activityOf(context) ?: return false
		AlertDialog.Builder(activity)
			.setTitle(R.string.mine_engine_about_title)
			.setMessage(context.getString(R.string.mine_engine_about)
					+ (if (Traffic.isOn(app)) "\n" + context.getString(R.string.mine_engine_about_traffic) else "") + "\n\n"
					+ context.getString(R.string.mine_engine_licence))
			.setPositiveButton(R.string.shared_string_ok, null)
			.show()
		return true
	}

	/** The frames of the window are timed while fingers move the map, see [onEngineRest]. */
	private fun watchFrames() {
		val window = activityOf(context)?.window ?: return
		try {
			window.addOnFrameMetricsAvailableListener(windowFrame, handler)
			watched = window
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: the frames of the window are not timed", e)
		}
	}

	private fun colourAttribution() {
		val credits = context.getString(
			if (satellite) R.string.mine_engine_attribution_satellite else R.string.mine_engine_attribution)
		attribution.text = if (!Traffic.isOn(app)) credits else
			context.getString(R.string.mine_engine_attribution_traffic, credits)
		attribution.setTextColor(if (dark) ATTRIBUTION_ON_DARK else ATTRIBUTION_ON_LIGHT)
		attribution.setShadowLayer(ATTRIBUTION_HALO_DP * density, 0f, 0f,
			if (dark) ATTRIBUTION_HALO_ON_DARK else ATTRIBUTION_HALO_ON_LIGHT)
	}

	private fun onMap(ready: MapLibreMap) {
		if (destroyed) {
			return
		}
		map = ready
		// The view lies under OsmAnd's layers and gets its touches from them, in onTouchEvent()
		mapView.isClickable = false
		mapView.isLongClickable = false
		mapView.isFocusable = false
		mapView.isFocusableInTouchMode = false
		// The glide after a finger is our own, see glideOn()
		ready.uiSettings.isFlingVelocityAnimationEnabled = false
		// A turn ends where two fingers leave it. The engine's own turn after them adds its step at each frame
		// of the screen, so on a screen of 120 frames a second it went twice as far and twice as fast as on one
		// of 60: tens of degrees on, faster than the fingers had turned, and the map did not stay as it was put
		ready.uiSettings.isRotateVelocityAnimationEnabled = false
		// Two fingers zoom and turn the map in one go, as in Google Maps. With the engine, whichever of the two
		// began first shut the other out until the fingers lifted (a pinch could not also turn the map), or
		// broke it off (a turn stopped the zoom). What each now asks of the other is set where the fingers
		// come down (onTouchEvent) and where a pinch or a turn begins (below)
		ready.uiSettings.isDisableRotateWhenScaling = false
		ready.uiSettings.isIncreaseScaleThresholdWhenRotating = false
		ownSlop = ready.gesturesManager.standardScaleGestureDetector.spanSinceStartThreshold
		ownTurn = ready.gesturesManager.rotateGestureDetector.angleThreshold
		// A drag begins where Android stops taking the touch for a tap, as OsmAnd's own map has it. The engine
		// begins it after half that way: a tap that slid a little was a drag as well, which ended the
		// following of the location in the middle of a trip, and a tap all the same
		ready.gesturesManager.moveGestureDetector.moveThreshold =
			ViewConfiguration.get(context).scaledTouchSlop.toFloat()

		ready.addOnMoveListener(object : MapLibreMap.OnMoveListener {
			// What follows the location lets go of the map, and a search offers the new area
			override fun onMoveBegin(detector: MoveGestureDetector) {
				if (onTrip) {
					// The map of a trip is dragged as it leans: see leanOn()
					lookingAround = true
				}
				// A drag takes the map from whatever OsmAnd was moving it to
				tileView.animatedDraggingThread.stopAnimating()
				tileView.notifyMapMovedByUser()
				dragToldAt = SystemClock.uptimeMillis()
				dragged = true
				owe(ready, detector)
			}

			override fun onMove(detector: MoveGestureDetector) {
				payOwed(ready, detector)
				// Navigation counts its seconds back to the location from the finger's last move, not from its
				// first: a drag that lasted longer had the map taken from under the finger
				val now = SystemClock.uptimeMillis()
				if (now - dragToldAt >= DRAG_TOLD_MILLIS) {
					dragToldAt = now
					tileView.notifyMapMovedByUser()
				}
			}

			// Again, so that navigation counts its seconds back to the location from here
			override fun onMoveEnd(detector: MoveGestureDetector) = tileView.notifyMapMovedByUser()
		})
		ready.addOnScaleListener(object : MapLibreMap.OnScaleListener {
			override fun onScaleBegin(detector: StandardScaleGestureDetector) {
				MapEngine.moves?.onHands()
				quickFrom = if (detector.pointersCount == 1) ready.zoom else Double.NaN
				pinchFrom = if (detector.pointersCount > 1) ready.zoom else Double.NaN
				// A pinch that began before any turn: the map turns under it only for fingers that go well
				// round each other. No hand keeps its angle while it spreads
				val turn = ready.gesturesManager.rotateGestureDetector
				if (detector.pointersCount > 1 && !turn.isInProgress) {
					turn.angleThreshold = TURN_IN_PINCH
				}
				// A map that follows the location is zoomed about it and goes on following
				if (!isFollowingLocation()) {
					tileView.notifyMapMovedByUser()
				}
			}

			override fun onScale(detector: StandardScaleGestureDetector) = Unit

			override fun onScaleEnd(detector: StandardScaleGestureDetector) {
				if (!quickFrom.isNaN()) {
					LOG.info(String.format(Locale.US, "Map engine: one finger zoomed by %+.2f levels",
						ready.zoom - quickFrom))
					quickFrom = Double.NaN
				}
				if (!pinchFrom.isNaN()) {
					LOG.info(String.format(Locale.US, "Map engine: two fingers zoomed by %+.2f levels",
						ready.zoom - pinchFrom))
					pinchFrom = Double.NaN
				}
			}
		})

		// The turn is the host's own, in place of the engine's listener. The engine let a turn begin only in a
		// moment in which the fingers went round each other at 40 degrees a second or more: fingers that turned
		// slowly never turned the map. A turn now begins by how far the fingers have gone round (the angle set
		// in onTouchEvent and where a pinch begins), however slowly, and follows them step by step
		ready.gesturesManager.setRotateGestureListener(object : RotateGestureDetector.OnRotateGestureListener {
			private var bearing = 0.0

			override fun onRotateBegin(detector: RotateGestureDetector): Boolean {
				if (!ready.uiSettings.isRotateGesturesEnabled) {
					return false
				}
				val manager = ready.gesturesManager
				if (!manager.moveGestureDetector.isInProgress && !manager.standardScaleGestureDetector.isInProgress
					&& !manager.shoveGestureDetector.isInProgress) {
					ready.cancelTransitions()
				}
				// The way the map is turned now, as the camera's last change told it
				bearing = liveBearing
				MapEngine.moves?.onHands()
				MapEngine.onTurnedByHand?.invoke()
				// A turn that began before any pinch: the map is zoomed under it only by fingers that go well
				// apart or together, as the engine has it. A pinch that is under way goes on
				val pinch = ready.gesturesManager.standardScaleGestureDetector
				if (!pinch.isInProgress) {
					pinch.spanSinceStartThreshold = 2 * PINCH_IN_TURN_DP * density
				}
				return true
			}

			override fun onRotate(detector: RotateGestureDetector, sinceLast: Float, sinceFirst: Float): Boolean {
				bearing += sinceLast
				// About the place the map follows, or else about the middle of the fingers
				val about = ready.uiSettings.focalPoint ?: detector.focalPoint
				ready.setFocalBearing(bearing, about.x, about.y, 0)
				return true
			}

			// The map stays as the fingers left it: no turning on
			override fun onRotateEnd(detector: RotateGestureDetector, velocityX: Float, velocityY: Float,
				angularVelocity: Float) = Unit
		})
		ready.addOnShoveListener(object : MapLibreMap.OnShoveListener {
			override fun onShoveBegin(detector: ShoveGestureDetector) {
				MapEngine.moves?.onHands()
				shoving = true
			}

			// The engine has leant its map by so much for each pixel the fingers went, and does not tell how
			// far it leans until the camera next comes to rest: the same sum is done here
			override fun onShove(detector: ShoveGestureDetector) =
				leanByHand(lean - SHOVE_DEGREES * detector.deltaPixelSinceLast)

			override fun onShoveEnd(detector: ShoveGestureDetector) {
				shoving = false
				if (lean < LEAST_LEAN && lean > 0.0) {
					// Nearly level is meant as level
					if (!onTrip) {
						handLean = 0.0
					}
					leanFrom = lean
					leanTo = 0.0
					leanSince = SystemClock.uptimeMillis()
				}
				// The camera is set once more, should the sum here be a hair off the engine's
				leanShown = Double.NaN
				LOG.info(String.format(Locale.US, "Map engine: leant by hand to %.0f degrees", leanTo))
				onMapRefresh()
				// More of the country far off shows on a map that leans further: a movement by hand as well,
				// of which the camera's rest does not tell
				MapEngine.onMovedByHand?.invoke()
			}
		})

		val nightNow = isNight()
		val satelliteNow = MapEngine.isSatellite(context)
		if (nightNow != night || satelliteNow != satellite) {
			night = nightNow
			satellite = satelliteNow
			styleText = null
		}
		loadStyle(ready)
		LOG.info("Map engine: map ready after ${sinceCreated()} ms")
		shown.forget()
		onMapRefresh()
	}

	// ---- OsmAnd moves the map ----

	override fun onMapRefresh() {
		if (!destroyed && scheduled.compareAndSet(false, true)) {
			choreographer.postFrameCallback(pump)
		}
	}

	/** This map is the one on the screen (again): the engine's camera goes where OsmAnd has the map. */
	fun onTaken() {
		shown.forget()
		onMapRefresh()
	}

	/**
	 * Once a frame at most, the one that begins at [frameNanos]: takes the engine's camera to where OsmAnd has
	 * the map, if that has changed.
	 */
	private fun sync(frameNanos: Long) {
		val map = map
		if (destroyed || map == null) {
			return
		}
		val nightNow = isNight()
		val satelliteNow = MapEngine.isSatellite(context)
		if (nightNow != night || satelliteNow != satellite) {
			night = nightNow
			satellite = satelliteNow
			loadStyle(map)
		}
		val now = SystemClock.uptimeMillis()
		if (now - detailsAt >= DETAILS_MILLIS) {
			// OsmAnd's own screens change these too, and refresh the map when they do
			detailsAt = now
			showDetails(false)
		}
		var box = tileView.rotatedTileBox
		if (box.pixWidth <= 0 || box.pixHeight <= 0) {
			return
		}
		if (keepZoomRange(map, box)) {
			// The engine may have come back into the new limits, and OsmAnd's picture with it
			box = tileView.rotatedTileBox
		}
		if (lookingAround && shown.isKnown && !shown.isPlacedAs(box) && !isFollowingLocation()) {
			// Not a finger: OsmAnd has put the map somewhere else (the whole route, a place that was looked for)
			lookingAround = false
		}
		// The lean goes by the time of the frame, as all that moves the map does: by the time this happens to
		// run, in whole milliseconds, its steps were uneven
		if (!shoving && leanOn(frameNanos / 1e6)) {
			// On its way: another step at the next frame
			onMapRefresh()
		}
		if (shown.isFramedAs(box) && shown.isPlacedAs(box) && shown.isZoomedAs(box) && shown.isTurnedAs(box)
			&& lean == leanShown) {
			return
		}
		if (!shown.isPlacedAs(box)) {
			// OsmAnd has put the map somewhere: it does not glide away from there
			stopGlide()
		}
		val position = EngineCamera.positionOf(box, mapView.pixelRatio, lean) ?: return
		leanShown = lean
		measure.follow(box.latitude, box.longitude, position.zoom, farthest(box))
		pushing = true
		try {
			if (position == map.cameraPosition) {
				// The engine takes a camera it last heard of as done, even after fingers moved the map
				map.moveCamera(CameraUpdateFactory.newCameraPosition(
					CameraPosition.Builder(position).zoom(position.zoom + NUDGE).build()))
			}
			map.moveCamera(CameraUpdateFactory.newCameraPosition(position))
		} finally {
			pushing = false
		}
		shown.take(box)
		if (box.pixWidth == mapView.width && box.pixHeight == mapView.height && read(map, box) && isHeld(box)
			&& lean == 0.0) {
			check(map, box)
		}
		layersView?.invalidate()
	}

	/**
	 * A step of the lean towards what it should be at [now], in milliseconds of the frames' clock: that of a
	 * trip while the map follows one, and what two fingers last set when it does so no longer. True while it is
	 * on its way.
	 *
	 * A finger that drags the map of a trip to look around does not end that lean. It did: the map tipped level
	 * about the location's spot near the bottom of the screen while the finger was on it, and what was under
	 * the finger ran up the screen by a third of its height; and it tipped back when the map went back to the
	 * location. Now it leans until OsmAnd shows something else on it, or the trip ends.
	 */
	private fun leanOn(now: Double): Boolean {
		val underWay = app.routingHelper.isFollowingMode
		val following = isFollowingLocation()
		if (!underWay || following) {
			lookingAround = false
		}
		val trip = underWay && (following || lookingAround)
		if (trip != onTrip) {
			onTrip = trip
			val wanted = if (trip) TRIP_LEAN else handLean
			if (wanted != leanTo) {
				leanFrom = lean
				leanTo = wanted
				leanSince = now.toLong()
			}
			LOG.info(when {
				trip -> "Map engine: leans back to follow the trip"
				wanted > 0.0 -> "Map engine: leans as it did before the trip"
				else -> "Map engine: level again"
			})
		}
		if (lean == leanTo) {
			return false
		}
		val done = ((now - leanSince) / LEAN_MILLIS).coerceIn(0.0, 1.0)
		// Slow at both ends
		lean = if (done >= 1.0) leanTo else leanFrom + (leanTo - leanFrom) * done * done * (3 - 2 * done)
		standHouses()
		if (lean == leanTo) {
			LOG.info(String.format(Locale.US, "Map engine: the lean has come to %.0f degrees", lean))
		}
		return lean != leanTo
	}

	/** Two fingers have leant the map back and it stays so: not the lean of a trip, which ends with it. */
	val leansByHand: Boolean
		get() = !destroyed && !onTrip && handLean > 0.0

	/**
	 * Leans the map back as two fingers would, but slowly: for a map that turns with the phone. It holds as a
	 * lean by hand does. False, and nothing done, on a trip and where the map leans as far already.
	 */
	fun leanBack(): Boolean {
		if (destroyed || onTrip || handLean >= PHONE_LEAN) {
			return false
		}
		handLean = PHONE_LEAN
		leanFrom = lean
		leanTo = handLean
		leanSince = SystemClock.uptimeMillis()
		LOG.info("Map engine: leans back to turn with the phone")
		onMapRefresh()
		return true
	}

	/** Sets a map level that two fingers leant back. False if there is none: nothing is done. */
	fun setLevel(): Boolean {
		if (!leansByHand) {
			return false
		}
		handLean = 0.0
		leanFrom = lean
		leanTo = 0.0
		leanSince = SystemClock.uptimeMillis()
		LOG.info("Map engine: set level by the compass")
		onMapRefresh()
		return true
	}

	/**
	 * Two fingers have leant the engine's map back or set it level: that is its lean now. It holds until they
	 * change it; set during a trip, until the map follows the trip no longer.
	 */
	private fun leanByHand(tilt: Double) {
		if (destroyed || !tilt.isFinite()) {
			return
		}
		lean = tilt.coerceIn(0.0, MOST_LEAN)
		leanTo = lean
		leanShown = lean
		if (!onTrip) {
			handLean = lean
		}
		standHouses()
		// What OsmAnd paints over the map lies on it another way now
		layersView?.invalidate()
	}

	/**
	 * While the map leans back: how OsmAnd's flat picture of the map lies on the screen. What OsmAnd's layers
	 * paint over the map by that picture is laid on the map with it. Null on a level map.
	 */
	override fun flatToScreen(): Matrix? {
		val map = map
		if (destroyed || map == null || leanShown == 0.0) {
			return null
		}
		val box = tileView.rotatedTileBox
		val x = box.centerPixelX.toFloat()
		val y = box.centerPixelY.toFloat()
		// Four spots around the middle, where they are in each picture
		for (corner in 0 until 4) {
			val spotX = x + if (corner == 0 || corner == 3) -FLAT_SPOT_PX else FLAT_SPOT_PX
			val spotY = y + if (corner < 2) -FLAT_SPOT_PX else FLAT_SPOT_PX
			val place = box.getLatLonFromPixel(spotX, spotY)
			flatSpots[2 * corner] = spotX
			flatSpots[2 * corner + 1] = spotY
			spotPlaces[2 * corner] = place.latitude
			spotPlaces[2 * corner + 1] = place.longitude
		}
		try {
			map.projection.toScreenLocations(spotPlaces, spotsOnScreen)
		} catch (e: RuntimeException) {
			return null
		}
		for (index in 0 until 8) {
			if (!spotsOnScreen[index].isFinite()) {
				return null
			}
			screenSpots[index] = spotsOnScreen[index].toFloat()
		}
		return if (flatOnScreen.setPolyToPoly(flatSpots, 0, screenSpots, 0, 4)) flatOnScreen else null
	}

	/**
	 * The buildings stand up on a map that leans back, and lie flat on one seen from above.
	 *
	 * The style has their layer hidden, so that a map which never leans makes nothing for it. To the engine a
	 * layer that is shown or hidden means every tile of the map is laid out anew, all its layers, while the map
	 * leans back: that is paid once, the first time. From then on the layer stays, and the houses come and go
	 * by how much of them shows through, which costs no more than the fade: a trip that is left to look around
	 * and taken up again no longer lays the map out twice. A layer that shows nothing draws nothing.
	 */
	private fun standHouses() {
		val stand = lean > 0.0 || leanTo > 0.0
		if (stand == housesStand) {
			return
		}
		val houses = map?.style?.getLayer(HOUSES_LAYER) ?: return
		if (stand && !housesLaid) {
			houses.setProperties(PropertyFactory.visibility(Property.VISIBLE))
			housesLaid = true
		}
		houses.setProperties(PropertyFactory.fillExtrusionOpacity(if (stand) HOUSES_SHOW else 0f))
		housesStand = stand
	}

	/** OsmAnd's zoom limits are the engine's: fingers stop where OsmAnd's buttons do. True when they changed. */
	private fun keepZoomRange(map: MapLibreMap, box: RotatedTileBox): Boolean {
		val least = tileView.minZoom
		val most = tileView.maxZoom
		val mapDensity = box.mapDensity
		if (least == rangeLeast && most == rangeMost && mapDensity == rangeDensity) {
			return false
		}
		rangeLeast = least
		rangeMost = most
		rangeDensity = mapDensity
		val ratio = mapView.pixelRatio
		map.setMinZoomPreference(EngineCamera.zoomOf(least.toDouble(), mapDensity, ratio).coerceIn(LEAST_ZOOM, MOST_ZOOM))
		map.setMaxZoomPreference(EngineCamera.zoomOf(most.toDouble(), mapDensity, ratio).coerceIn(LEAST_ZOOM, MOST_ZOOM))
		return true
	}

	/**
	 * After the camera was set and read back: true when the engine is where it was sent. If it did not go all
	 * the way (the end of the world, the end of its zooms), OsmAnd's picture comes back to where the engine
	 * is, so the two do not drift apart.
	 */
	private fun isHeld(box: RotatedTileBox): Boolean {
		val x = box.getPixXFromLatLon(liveLatitude, liveLongitude)
		val y = box.getPixYFromLatLon(liveLatitude, liveLongitude)
		val held = hypot(x - box.centerPixelX, y - box.centerPixelY) <= HELD_PX
				&& abs(liveZoom - box.fullZoom) <= HELD_ZOOM
				&& EngineCamera.apart(liveBearing, EngineCamera.bearingOf(box.rotate)) <= HELD_TURN
		if (held) {
			return true
		}
		val base = EngineCamera.baseOf(liveZoom, box.zoom)
		val rotate = EngineCamera.rotateOf(liveBearing)
		tileView.setPlaceFromEngine(liveLatitude, liveLongitude)
		tileView.setZoomFromEngine(base, liveZoom - base)
		tileView.setRotateFromEngine(rotate)
		shown.latitude = liveLatitude
		shown.longitude = liveLongitude
		shown.zoom = base
		shown.zoomAnimation = 0.0
		shown.zoomFloatPart = liveZoom - base
		shown.rotate = EngineCamera.keptOf(rotate)
		if (constrained++ % CONSTRAINED_LOGGED == 0) {
			LOG.info("Map engine: the map does not go that far, OsmAnd follows it back")
		}
		return false
	}

	/** In the log, once straight and once turned: how far the engine's map is from where OsmAnd has it. */
	private fun check(map: MapLibreMap, box: RotatedTileBox) {
		val turned = abs(box.rotate) > CHECK_TURNED
		if (if (turned) checkedTurned else checkedStraight) {
			return
		}
		if (turned) checkedTurned = true else checkedStraight = true
		val x = box.centerPixelX.toFloat()
		val y = box.centerPixelY.toFloat()
		val beside = box.getLatLonFromPixel(x + CHECK_PX, y)
		val centre = map.projection.toScreenLocation(LatLng(box.latitude, box.longitude))
		val side = map.projection.toScreenLocation(LatLng(beside.latitude, beside.longitude))
		LOG.info(String.format(Locale.US,
			"Map engine: camera check at zoom %.2f turned %.0f: centre off by %.1f px, %d px beside it off by %.1f px",
			box.fullZoom, box.rotate, hypot(centre.x - x, centre.y - y),
			CHECK_PX.toInt(), hypot(side.x - (x + CHECK_PX), side.y - y)))
	}

	// ---- Fingers move the map ----

	override fun onTouchEvent(event: MotionEvent): Boolean {
		val map = map
		if (destroyed || map == null) {
			return false
		}
		val ui = map.uiSettings
		val action = event.actionMasked
		if (action == MotionEvent.ACTION_DOWN) {
			touching = true
			pace()
			shoving = false
			// A finger stops a map that glides
			map.cancelTransitions()
			stopGlide()
			dragged = false
			// One finger that zooms (a tap, then a drag) begins as the engine has it
			if (ownSlop > 0f) {
				map.gesturesManager.standardScaleGestureDetector.spanSinceStartThreshold = ownSlop
			}
			// What a second finger of the touch before left behind is not this touch's
			fingersAt = 0L
			trailed = 0
			oneFinger = true
			downX = event.x
			downY = event.y
			owedX = 0f
			owedY = 0f
			speeds?.recycle()
			speeds = VelocityTracker.obtain()
			ui.isRotateGesturesEnabled = tileView.mapGestureAllowed(MapGestureType.TWO_POINTERS_ROTATION)
			ui.isTiltGesturesEnabled = tileView.mapGestureAllowed(MapGestureType.TWO_POINTERS_TILT)
			ui.isDoubleTapGesturesEnabled = tileView.mapGestureAllowed(MapGestureType.DOUBLE_TAP_ZOOM_IN)
			ui.isQuickZoomGesturesEnabled = tileView.mapGestureAllowed(MapGestureType.DOUBLE_TAP_ZOOM_CHANGE)
			// A tap with two fingers zooms out, unless a layer of OsmAnd's keeps it for itself (its ruler, which
			// shows the distance between the two fingers then)
			map.gesturesManager.multiFingerTapGestureDetector.isEnabled =
				tileView.mapGestureAllowed(MapGestureType.TWO_POINTERS_ZOOM_OUT)
			ui.isScrollGesturesEnabled = true
			// A map that follows the location is zoomed about it, by a double tap too
			ui.focalPoint = if (isFollowingLocation()) centreOnScreen() else null
		} else if (action == MotionEvent.ACTION_POINTER_DOWN && isFollowingLocation()) {
			// Two fingers zoom and turn such a map about the location, and do not drag it away
			ui.focalPoint = centreOnScreen()
			ui.isScrollGesturesEnabled = false
		} else if (action == MotionEvent.ACTION_POINTER_DOWN) {
			// And any other about the place between them: also one that followed the location when the first
			// finger came down, and was dragged away by it since
			ui.focalPoint = null
		}
		if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
			fingersAt = event.eventTime
			oneFinger = false
		}
		if (action == MotionEvent.ACTION_POINTER_DOWN && ownSlop > 0f) {
			// Two fingers: a pinch begins once they have gone this much apart or together, however slowly
			// (dimens.xml of res-mine takes the engine's least speed away). Soon enough for a slow pinch to
			// zoom from its start, and not before two fingers side by side have had the way to lean the map
			// (16 dp up or down): a pinch that has begun keeps the lean out. The detector's measure is twice
			// the distance between the fingers. A turn begins as the engine has it
			map.gesturesManager.standardScaleGestureDetector.spanSinceStartThreshold = 2 * PINCH_BEGINS_DP * density
			// Before a pinch has begun, a turn needs more than the engine's 3 degrees: fingers that part a little
			// off the line between them, or lean the map with one ahead of the other, are no turn
			map.gesturesManager.rotateGestureDetector.angleThreshold = maxOf(ownTurn, TURN_BEGINS)
		}
		speeds?.addMovement(event)
		if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
			val at = trailed++ % TRAIL
			trailX[at] = event.x
			trailY[at] = event.y
			trailAt[at] = event.eventTime
		}
		val given = quickened(event, map)
		mapView.onTouchEvent(given)
		if (given !== event) {
			given.recycle()
		}
		if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
			touching = false
			ui.isScrollGesturesEnabled = true
			if (action == MotionEvent.ACTION_UP) {
				glideOn(event)
			}
			speeds?.recycle()
			speeds = null
			pace()
		}
		return event.pointerCount > 1 || map.gesturesManager.standardScaleGestureDetector.isInProgress
	}

	/**
	 * The engine begins to drag the map from where the finger is when it first hears that it moves, and the
	 * way the finger went before that is lost: the few dp that tell a drag from a tap, and more when the app
	 * was busy as the finger came down (a tenth of a second and 100 px in run 51743044669). The map would lie
	 * that far behind the finger for all of the drag. That way is owed to the finger and paid as it goes on
	 * ([payOwed]): at once it would be a jump at the start of every slow drag. Only what a busy app has lost
	 * is paid at once: there the map is behind for all to see.
	 */
	private fun owe(map: MapLibreMap, detector: MoveGestureDetector) {
		owedX = 0f
		owedY = 0f
		if (!oneFinger || detector.pointersCount != 1) {
			return
		}
		val now = detector.focalPoint
		val x = now.x - downX
		val y = now.y - downY
		if (hypot(x, y) > OWED_AT_ONCE_DP * density) {
			map.scrollBy(x, y)
		} else {
			owedX = x
			owedY = y
		}
	}

	/**
	 * With each step of the finger the map goes half a step more, towards where the finger is: the place
	 * that was touched is under the finger again after twice the way that was owed, a finger's width.
	 */
	private fun payOwed(map: MapLibreMap, detector: MoveGestureDetector) {
		val owed = hypot(owedX, owedY)
		if (owed < 0.5f || !oneFinger || detector.pointersCount != 1) {
			return
		}
		val step = hypot(detector.lastDistanceX, detector.lastDistanceY)
		val share = minOf(1f, OWED_A_STEP * step / owed)
		val x = owedX * share
		val y = owedY * share
		map.scrollBy(x, y)
		owedX -= x
		owedY -= y
	}

	/**
	 * The event as the engine gets it. One finger zooms the map after a tap, down to come closer and up to go
	 * further off, and the engine gives it four levels for a way as long as the screen is high: slow under a
	 * thumb, and a third of what MapLibre's own map for iOS gives (a level for each 75 points). Such a finger
	 * is given to the engine as if it had gone further from where it came down, so that the map zooms by a
	 * level for each [ONE_FINGER_DP_A_LEVEL]. From its first move on, not only once the engine zooms: the
	 * engine counts the finger's way from where it came down, and a quick finger would make the map jump.
	 */
	private fun quickened(event: MotionEvent, map: MapLibreMap): MotionEvent {
		// The engine drags the map with one finger unless that finger has come down again right after a tap
		// (or two fingers lean the map): by this it tells the finger that zooms
		if (!oneFinger || event.pointerCount != 1 || map.gesturesManager.moveGestureDetector.isEnabled) {
			return event
		}
		val rate = Resources.getSystem().displayMetrics.heightPixels /
				(MapLibreConstants.QUICK_ZOOM_MAX_ZOOM_CHANGE * ONE_FINGER_DP_A_LEVEL * density)
		if (rate <= 1.0) {
			return event
		}
		// Not within the first dp of its way: by them the engine tells a second tap from a finger that zooms,
		// and a tap that slides by a millimetre is a tap. A way three times as long was none to the engine, and
		// the double tap zoomed nothing
		val way = event.y - downY
		val own = QUICK_OWN_DP * density
		if (abs(way) <= own) {
			return event
		}
		val given = MotionEvent.obtain(event)
		given.setLocation(event.x, downY + (if (way > 0f) 1f else -1f) * (own + (abs(way) - own) * rate.toFloat()))
		return given
	}

	/**
	 * The finger that dragged the map has let go of it: the map glides on at the finger's speed and slows down
	 * as a list of the phone does. Not after two fingers, which seldom leave at the same moment and speed.
	 */
	private fun glideOn(event: MotionEvent) {
		val speeds = speeds ?: return
		if (!dragged || event.eventTime - fingersAt < AFTER_FINGERS_MILLIS) {
			return
		}
		speeds.computeCurrentVelocity(1000, mostFling)
		val finger = event.getPointerId(event.actionIndex)
		val x = speeds.getXVelocity(finger)
		val y = speeds.getYVelocity(finger)
		if (hypot(x, y) < leastFling) {
			// A finger that rests before it lifts, as a rule. And a swipe whose last moves reached a busy
			// phone late: Android takes a finger that sent nothing for 40 ms to have stopped
			LOG.info("Map engine: does not glide on, the finger left at ${hypot(x, y).roundToInt()} px a second")
			return
		}
		if (isAgainstFinger(event, x, y)) {
			LOG.info("Map engine: does not glide on against the finger's way")
			return
		}
		// One way along the finger's line, as two would each stop in their own time and bend it
		val speed = hypot(x, y)
		glide.fling(0, 0, speed.roundToInt(), 0, 0, Int.MAX_VALUE, 0, 0)
		glideX = x / speed
		glideY = y / speed
		glided = 0
		gliding = true
		LOG.info("Map engine: glides on from ${speed.roundToInt()} px a second, for ${glide.finalX} px")
		onMapRefresh()
	}

	/**
	 * Whether a speed points back along the way the finger went in its last tenth of a second. Android's
	 * tracker fits a curve through the finger's last moves, and for a finger that brakes hard before it lifts
	 * (or whose moves reach a busy phone in a bunch) the curve can point back where it came from: the map
	 * would jump back as the finger lets go.
	 */
	private fun isAgainstFinger(event: MotionEvent, speedX: Float, speedY: Float): Boolean {
		var first = -1
		for (i in 0 until minOf(trailed, TRAIL)) {
			if (event.eventTime - trailAt[i] <= TRAIL_MILLIS && (first < 0 || trailAt[i] < trailAt[first])) {
				first = i
			}
		}
		if (first < 0) {
			return false
		}
		val wayX = event.x - trailX[first]
		val wayY = event.y - trailY[first]
		return hypot(wayX, wayY) >= 1f && wayX * speedX + wayY * speedY < 0f
	}

	/** A frame of the glide: the engine's map goes on, and OsmAnd hears of it as of a finger's move. True while it lasts. */
	private fun glideStep(): Boolean {
		val map = map
		if (!gliding || destroyed || map == null) {
			return false
		}
		if (!glide.computeScrollOffset()) {
			gliding = false
			return false
		}
		val way = glide.currX - glided
		glided = glide.currX
		if (way != 0) {
			map.scrollBy(way * glideX, way * glideY)
		}
		gliding = !glide.isFinished
		return gliding
	}

	private fun stopGlide() {
		if (gliding) {
			gliding = false
			glide.forceFinished(true)
		}
	}

	/**
	 * Whether the map is under way by itself so that it shows, with no finger on it: it glides on after a
	 * finger, or the engine still zooms it on after a pinch or a double tap. A finger that comes down then is
	 * there to stop the map: see [MapEngine.movesByItself]. Not the last of a glide, which creeps for a moment
	 * before it stands: a tap then is meant for what is under the finger.
	 */
	fun movesByItself(): Boolean =
		!touching && (gliding && glide.currVelocity > GLIDE_SHOWS
			|| SystemClock.uptimeMillis() - handMovedAt < MOVING_MILLIS)

	/**
	 * While the map moves by hand, glides on or flies to a place, its surface asks the display for the most
	 * frames a second it has (120 on a Pixel). Left to itself, Android goes by how fast a surface has drawn
	 * so far, and a display that rests at 60 stays there for a move that no finger began. At rest the surface
	 * asks for nothing, and neither while the map only follows a trip: the phone saves its battery as it
	 * sees fit.
	 */
	private fun pace() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || destroyed) {
			return
		}
		val moving = touching || movedByHand || gliding
				|| steppingSince != 0L && MapEngine.moves?.isPassing == true
		val pace = if (moving) fastest() else 0f
		if (pace == askedPace) {
			return
		}
		val surface = surfaceView()?.holder?.surface
		if (surface == null || !surface.isValid) {
			return
		}
		try {
			surface.setFrameRate(pace, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
			askedPace = pace
			if (!toldPace) {
				toldPace = true
				LOG.info("Map engine: asks the display for ${pace.roundToInt()} frames a second while the map moves")
			}
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: could not ask the display for its pace", e)
			// And is not asked again
			fastestPace = 0f
		}
	}

	/** The most frames a second the display has for a picture as large as it shows now, 0 if it cannot be told. */
	private fun fastest(): Float {
		if (fastestPace < 0f) {
			val display = mapView.display ?: return 0f
			val mode = display.mode
			fastestPace = display.supportedModes
				.filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
				.maxOfOrNull { it.refreshRate } ?: 0f
		}
		return fastestPace
	}

	/** The view MapLibre draws the map in: its first child, unless the map is drawn in a texture. */
	private fun surfaceView(): SurfaceView? {
		for (i in 0 until mapView.childCount) {
			(mapView.getChildAt(i) as? SurfaceView)?.let { return it }
		}
		return null
	}

	private fun isFollowingLocation() = app.mapViewTrackingUtilities.isMapLinkedToLocation

	private fun centreOnScreen(): PointF {
		val box = tileView.rotatedTileBox
		return PointF(box.centerPixelX.toFloat(), box.centerPixelY.toFloat())
	}

	/**
	 * The engine's camera has moved, and OsmAnd did not move it: fingers did, or the glide after them.
	 * OsmAnd's picture of the map follows, but for what OsmAnd has changed itself since the last frame
	 * (navigation moves a map while fingers zoom it): that still goes to the engine at the next frame.
	 */
	private fun onEngineCamera() {
		val map = map
		if (pushing || destroyed || map == null || MapEngine.current !== this) {
			return
		}
		val box = tileView.rotatedTileBox
		if (!shown.isKnown || box.pixWidth != mapView.width || box.pixHeight != mapView.height || !shown.isFramedAs(box)) {
			// The camera has not been set from OsmAnd's picture yet, or the size of the map is changing: OsmAnd's
			// picture goes first, the engine follows it
			onMapRefresh()
			return
		}
		if (!read(map, box)) {
			return
		}
		measure.follow(liveLatitude, liveLongitude, EngineCamera.zoomOf(liveZoom, box.mapDensity, mapView.pixelRatio), farthest(box))
		val placedByApp = !shown.isPlacedAs(box)
		val zoomedByApp = !shown.isZoomedAs(box)
		val turnedByApp = !shown.isTurnedAs(box)
		var moved = false

		if (abs(liveZoom - shown.fullZoom) > ZOOM_NOISE) {
			val base = EngineCamera.baseOf(liveZoom, shown.zoom)
			shown.zoom = base
			shown.zoomAnimation = 0.0
			shown.zoomFloatPart = liveZoom - base
			if (!zoomedByApp) {
				tileView.setZoomFromEngine(base, liveZoom - base)
				// Navigation leaves a zoom chosen by hand alone for a while
				app.mapViewTrackingUtilities.setZoomTime(System.currentTimeMillis())
				moved = true
			}
		}
		if (EngineCamera.apart(liveBearing, EngineCamera.bearingOf(shown.rotate)) > TURN_NOISE) {
			val rotate = EngineCamera.rotateOf(liveBearing)
			shown.rotate = EngineCamera.keptOf(rotate)
			if (!turnedByApp) {
				tileView.setRotateFromEngine(rotate)
				moved = true
			}
		}
		if (placedByApp) {
			shown.latitude = liveLatitude
			shown.longitude = liveLongitude
		} else if (abs(box.getPixXFromLatLon(liveLatitude, liveLongitude) - box.centerPixelX) > PLACE_NOISE
			|| abs(box.getPixYFromLatLon(liveLatitude, liveLongitude) - box.centerPixelY) > PLACE_NOISE) {
			// The box still has the place that was shown: how far the map has moved from it on the screen
			shown.latitude = liveLatitude
			shown.longitude = liveLongitude
			tileView.setPlaceFromEngine(liveLatitude, liveLongitude)
			moved = true
		}
		if (placedByApp || zoomedByApp || turnedByApp) {
			onMapRefresh()
		}
		if (moved) {
			if (!movedByHand) {
				movedByHand = true
				handLoad.begin()
				movedAt = SystemClock.uptimeMillis()
				movedAtFrame = frames
				engineMillis = 0.0
				engineWorst = 0.0
				draws = 0L
				drawsWorst = 0
				sentFirst = -1L
				sentLast = 0L
				sentSum = 0L
				sentCounts = true
				windowFrames = 0
				windowNanos = 0L
				windowWorst = 0L
				windowLate = 0
				windowHeld = 0L
				windowHeldWorst = 0L
				signs = 0
				signsNanos = 0L
				signsRun = 0L
				signsWorst = 0L
				windowParts.fill(0L)
				layerNanos.values.forEach { it[0] = 0L }
				layerRounds = 0
				widgetsAsked = 0
				moveFrames = 0
				moveNanos = 0L
				frameAt = 0L
				pendingAt = 0L
				waitWorst = 0L
				framePeriod = (1e9 / (mapView.display?.refreshRate ?: 60f).coerceAtLeast(1f)).toLong()
			}
			if (pendingAt == 0L) {
				pendingAt = System.nanoTime()
			}
			if (!gliding) {
				handMovedAt = SystemClock.uptimeMillis()
			}
			// The movement has come this far: what the threads took is told up to its last move
			handLoad.mark()
			// What OsmAnd draws over the map moves with it
			layersView?.invalidate()
			handler.removeCallbacks(rested)
			handler.postDelayed(rested, REST_MILLIS)
		}
	}

	/** How far one can see from the middle of the map at the most, in dp. A map that leans shows more of it, up to the horizon. */
	private fun farthest(box: RotatedTileBox): Double =
		hypot(box.pixWidth.toDouble(), box.pixHeight.toDouble()) / mapView.pixelRatio * (if (lean == 0.0) 1 else LEANING_SHOWS)

	/** Fills the live fields with where the engine's camera is, in OsmAnd's terms. False if it cannot be told. */
	private fun read(map: MapLibreMap, box: RotatedTileBox): Boolean {
		val x = box.centerPixelX.toDouble()
		val y = box.centerPixelY.toDouble()
		probe[0] = x
		probe[1] = y
		probe[2] = x
		probe[3] = y - PROBE_PX
		map.projection.fromScreenLocations(probe, probed)
		val zoom = map.zoom
		if (!probed[0].isFinite() || !probed[1].isFinite() || !probed[2].isFinite() || !probed[3].isFinite()
			|| !zoom.isFinite()) {
			return false
		}
		liveLatitude = probed[0]
		liveLongitude = MapUtils.checkLongitude(probed[1])
		liveZoom = EngineCamera.fullZoomOf(zoom, box.mapDensity, mapView.pixelRatio)
		// Up on the screen from the centre is the way the map is turned
		liveBearing = EngineCamera.direction(probed[0], probed[1], probed[2], probed[3])
		return true
	}

	/**
	 * The map that fingers moved has come to rest: a pause after the last move, with no finger on it. (The
	 * engine's own word for rest comes after every camera OsmAnd sets too.) OsmAnd refreshes what depends
	 * on where the map is.
	 */
	private fun onEngineRest() {
		if (!movedByHand || destroyed) {
			return
		}
		if (touching) {
			handler.postDelayed(rested, REST_MILLIS)
			return
		}
		movedByHand = false
		val engineFrames = frames - movedAtFrame
		val lasted = SystemClock.uptimeMillis() - movedAt - REST_MILLIS
		// Frames closer than a pause to the one before tell how fast the engine draws. Where there are none
		// (an emulator that takes half a second for a frame), all the frames of the movement do
		val perSecond = when {
			moveNanos > 0L -> (moveFrames * 1e9 / moveNanos).roundToInt()
			lasted > 0L -> (engineFrames * 1000.0 / lasted).roundToInt()
			else -> 0
		}
		// The display may have gone faster for the move (pace()): the most it came to counts
		val ofScreen = maxOf(if (framePeriod > 0L) (1e9 / framePeriod).roundToInt() else 0,
			(mapView.display?.refreshRate ?: 0f).roundToInt())
		val waited = (waitWorst / 1e6).roundToInt()
		if (engineFrames > 0) {
			MapEngine.lastMove = intArrayOf(perSecond, ofScreen, waited)
		}
		// Of the first frame only what came after it is known where the engine counts on and on
		val sent = if (sentCounts) maxOf(sentLast - sentFirst, 0L) else sentSum
		val told = String.format(Locale.US, "moved by hand, %d frames in %d ms, %.1f ms each, %.1f ms at most, "
				+ "%d drawings a frame, %d at most, %d kB a frame sent to the graphics chip; "
				+ "with OsmAnd's layers %d frames, %.1f ms each, %.1f ms at most, %d late; "
				+ "while it moved %d frames a second of %d, a move waited %d ms for its frame at most; "
				+ "the map is turned by %.1f",
			engineFrames, lasted,
			if (engineFrames > 0) engineMillis / engineFrames else 0.0, engineWorst,
			if (engineFrames > 0) draws / engineFrames else 0L, drawsWorst,
			if (engineFrames > 0) sent / 1024 / engineFrames else 0L,
			windowFrames, if (windowFrames > 0) windowNanos / 1e6 / windowFrames else 0.0, windowWorst / 1e6, windowLate,
			perSecond, ofScreen, waited, MapUtils.unifyRotationTo360(tileView.rotatedTileBox.rotate))
		LOG.info("Map engine: $told")
		val cost = costs()
		if (cost != null) {
			LOG.info("Map engine: $cost")
		}
		// For whoever tunes the engine on this phone: the layers sheet copies it. What the threads took of the
		// processors meanwhile comes a moment later, and is counted over the movement, not over the rest
		// after it by which its end is known
		handLoad.end { took ->
			if (took.isNotEmpty()) {
				LOG.info("Map engine: in that movement" + took.removePrefix(";"))
			}
			EngineReport.onMove(told + took, cost)
		}
		// A map turned by hand comes back turned that way
		app.mapViewTrackingUtilities.checkAndUpdateManualRotationMode()
		tileView.refreshMap()
		MapEngine.onMovedByHand?.invoke()
		pace()
	}

	/**
	 * Where the main thread's time went in the movement by hand that has ended: the parts of its frames, and
	 * the layers of OsmAnd that took most of the drawing. What is slow here holds the finger's next move up.
	 * Null where no frame of the window was timed.
	 */
	private fun costs(): String? {
		if (windowFrames == 0 || layerRounds == 0) {
			return null
		}
		val parts = PART_NAMES.indices.joinToString(", ") {
			String.format(Locale.US, "%s %.1f", PART_NAMES[it], windowParts[it] / 1e6 / windowFrames)
		}
		val all = layerNanos.values.sumOf { it[0] }
		val most = layerNanos.entries.sortedByDescending { it.value[0] }.take(MOST_LAYERS).joinToString(", ") {
			String.format(Locale.US, "%s %.2f", it.key.simpleName, it.value[0] / 1e6 / layerRounds)
		}
		val drawn = if (signs == 0) "" else String.format(Locale.US, "; %d signs of the map drawn when a tile "
				+ "asked, %.1f ms in all, %.1f ms without a break at most", signs, signsNanos / 1e6,
			maxOf(signsWorst, signsRun) / 1e6)
		return String.format(Locale.US, "a frame of that took ms: %s; it waited %.1f for the main thread, %.1f at "
				+ "most; OsmAnd's layers %.2f ms in each of %d rounds, its widgets asked in %d of them, most: %s%s",
			parts, windowHeld / 1e6 / windowFrames, windowHeldWorst / 1e6, all / 1e6 / layerRounds, layerRounds,
			widgetsAsked, most, drawn)
	}

	/** What the engine's frames cost while the map went after the location, since this was last asked. */
	internal fun tripCosts(): String {
		val told = if (tripFrames == 0) {
			"; the engine drew no frame"
		} else {
			// Of a frame's time, the handing over waits for the graphics chip and the screen; the rest is the
			// engine's own work on a processor: what is to be drawn where, and the orders for it
			String.format(Locale.US, "; the engine drew %d frames, %.1f ms each, %.1f of that to hand the frame "
					+ "over, %.1f ms at most, %d of them took longer than the screen's %.1f ms, %d drawings a frame",
				tripFrames, tripMillis / tripFrames, tripHanded / tripFrames, tripWorst, tripLate, tripBudget,
				tripDraws / tripFrames)
		}
		tripFrames = 0
		tripMillis = 0.0
		tripHanded = 0.0
		tripWorst = 0.0
		tripLate = 0
		tripDraws = 0L
		return told
	}

	/** The engine's numbers on this phone as text, for [done] on the main thread: [EngineReport]. */
	fun report(done: (String) -> Unit) {
		EngineReport.make(app, mapView.display, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fastest() else 0f, done)
	}

	// ---- The style and what shows on the map ----

	private fun isNight() = app.daynightHelper.isNightMode(app.settings.applicationMode, ThemeUsageContext.MAP)

	private fun readStyle(night: Boolean): String {
		val text = context.resources.openRawResource(
			if (satellite) R.raw.mapsand_satellite else if (night) R.raw.mapsand_dark else R.raw.mapsand_light)
			.bufferedReader().use { it.readText() }
		leftOut = EngineOverlays.knownLeftOut
		return if (leftOut.isEmpty()) text else text.replace(NOTHING_LEFT_OUT, leftOut)
	}

	/** The colour of the map's ground in a style: its first background. */
	private fun groundOf(style: String?, night: Boolean): Int {
		val fallback = if (night) GROUND_DARK else GROUND_LIGHT
		if (style == null) {
			return fallback
		}
		val named = style.indexOf("\"background-color\"")
		val start = if (named < 0) -1 else style.indexOf('#', named)
		if (start < 0 || start + 7 > style.length) {
			return fallback
		}
		return try {
			Color.parseColor(style.substring(start, start + 7))
		} catch (e: IllegalArgumentException) {
			fallback
		}
	}

	private fun loadStyle(map: MapLibreMap) {
		if (PhoneLetters.isBeingMade && !PhoneLetters.areThere && lettersAwaited < LETTERS_TRIES) {
			// The first start after the app was installed: in a moment the map can be written in them
			lettersAwaited++
			handler.postDelayed({
				if (!destroyed) {
					loadStyle(map)
				}
			}, LETTERS_MILLIS)
			return
		}
		val forNight = night
		val forSatellite = satellite
		val text = PhoneLetters.into(styleText ?: readStyle(forNight))
		styleText = null
		placeLayers = emptyArray()
		detailLayers = emptyList()
		puck.forget()
		route.forget()
		marks.forget()
		measure.forget()
		traffic.forget()
		colourAttribution()
		map.setStyle(Style.Builder().fromJson(text), Style.OnStyleLoaded { onStyle(it, forNight, forSatellite) })
	}

	private fun onStyle(style: Style, forNight: Boolean, forSatellite: Boolean) {
		if (destroyed || forNight != night || forSatellite != satellite) {
			return
		}
		val places = ArrayList<String>()
		val details = ArrayList<Layer>()
		val layers = style.layers
		for (layer in layers) {
			val id = layer.id
			val ofPlaces = id.startsWith(PLACE_LAYERS)
			// What answers a tap: the signs of places, and the names of towns, their parts, countries and lakes
			if (ofPlaces || id == AIRPORT_LAYER || id.startsWith(NAME_LAYERS) || id == WATER_LAYER) {
				places.add(id)
			}
			if (ofPlaces || id.startsWith(TRANSIT_LAYERS) || id.startsWith(CYCLING_LAYERS)) {
				details.add(layer)
			}
		}
		placeLayers = places.toTypedArray()
		detailLayers = details
		// The signs this style asked for in earlier days are drawn for it before its tiles ask
		EngineSigns.onStyle(app, style, forNight || forSatellite)
		style.addImage(SPARE, spare())
		drawnFirst.clear()
		drawFirst(EngineImages.COMMON)
		// What our layers had on the map before this style, or before this engine
		onLines()
		onJourney()
		onTransit()
		onSaved()
		onPois()
		onStops()
		onMarkers()
		onTracks()
		onTrackPoints()
		onOutline()
		onTimes()
		onKnown()
		onPins()
		traffic.addTo(style, forNight || forSatellite)
		showDetails(true)
		// As the style has them, lying flat
		housesStand = false
		housesLaid = false
		standHouses()
		// OsmAnd's layers tell where the location is and which route shows when they next draw
		puck.addTo(style)
		marks.addTo(style)
		measure.addTo(style, forNight || forSatellite)
		layersView?.invalidate()
		LOG.info("Map engine: style loaded, ${if (forSatellite) "satellite" else if (forNight) "dark" else "light"}, "
				+ "${layers.size} layers, "
				+ "${places.size} of places, after ${sinceCreated()} ms"
				+ (if (PhoneLetters.areThere) ", in the phone's own letters" else ""))
	}

	override fun onLines() {
		source(LINES_SOURCE)?.setGeoJson(EngineOverlays.lines)
	}

	override fun onJourney() {
		val source = source(JOURNEY_SOURCE) ?: return
		drawFirst(EngineOverlays.journeyPictures)
		source.setGeoJson(EngineOverlays.journey)
		LOG.info("Map engine: signs of a journey on the map, ${EngineOverlays.journeyCount}")
	}

	override fun onTransit() {
		source(TRANSIT_SOURCE)?.setGeoJson(EngineOverlays.transit)
	}

	override fun onSaved() {
		val source = source(SAVED_SOURCE) ?: return
		drawFirst(EngineOverlays.savedPictures)
		source.setGeoJson(EngineOverlays.saved)
		LOG.info("Map engine: saved places on the map, ${EngineOverlays.savedCount}")
	}

	override fun onPins() {
		val source = source(PINS_SOURCE) ?: return
		drawFirst(EngineOverlays.pinsPictures)
		source.setGeoJson(EngineOverlays.pins)
	}

	override fun onPois() {
		val source = source(POIS_SOURCE) ?: return
		drawFirst(EngineOverlays.poisPictures)
		source.setGeoJson(EngineOverlays.pois)
		LOG.info("Map engine: places of the chosen kinds on the map, ${EngineOverlays.poisCount}")
	}

	override fun onStops() {
		val source = source(STOPS_SOURCE) ?: return
		source.setGeoJson(EngineOverlays.stops)
		LOG.info("Map engine: stops of public transport on the map, ${EngineOverlays.stopsCount}, " +
				"${EngineOverlays.stopsWithSign} of them of buses, with a sign")
	}

	override fun onMarkers() {
		val source = source(MARKERS_SOURCE) ?: return
		drawFirst(EngineOverlays.markersPictures)
		source.setGeoJson(EngineOverlays.markers)
		LOG.info("Map engine: markers on the map, ${EngineOverlays.markersCount}")
	}

	override fun onTracks() {
		val source = source(TRACKS_SOURCE) ?: return
		if (EngineOverlays.tracksCount > 0) {
			drawFirst(EngineImages.TRACK_ENDS)
		}
		source.setGeoJson(EngineOverlays.tracks)
		LOG.info("Map engine: tracks on the map, ${EngineOverlays.tracksCount} lines")
	}

	override fun onTrackPoints() {
		val source = source(TRACK_POINTS_SOURCE) ?: return
		drawFirst(EngineOverlays.trackPointsPictures)
		source.setGeoJson(EngineOverlays.trackPoints)
		LOG.info("Map engine: places along tracks on the map, ${EngineOverlays.trackPointsCount}")
	}

	override fun onOutline() {
		source(OUTLINE_SOURCE)?.setGeoJson(EngineOverlays.outline)
	}

	override fun onMeasured() = measure.show(EngineOverlays.measured)

	override fun onTimes() {
		val source = source(TIMES_SOURCE) ?: return
		drawFirst(EngineOverlays.timesPictures)
		source.setGeoJson(EngineOverlays.times)
		LOG.info("Map engine: times of ways on the map, ${EngineOverlays.timesCount}")
	}

	/**
	 * What our own layers put on the map has its pictures before the map is told of it. One that is asked for only as the map comes to draw it takes some frames to
	 * get there. A map that stands still does not draw these: the bubbles kept the times of before. And one that flies to what was searched for had
	 * the names of the places and no pins, see [layOutAnew].
	 */
	private fun drawFirst(names: Set<String>) {
		val style = map?.style ?: return
		val drawn = HashMap<String, Bitmap>()
		for (name in names) {
			if (drawnFirst.add(name)) {
				images.draw(name)?.let {
					drawn[name] = it
					EngineSigns.onAsked(app, name)
				}
			}
		}
		if (drawn.isNotEmpty()) {
			style.addImages(drawn)
		}
	}

	/** Something the next frame looks at has changed (the kind of map): a frame is asked for. */
	fun refresh() = onMapRefresh()

	/**
	 * Others than this style was loaded with: closer up its tiles have most of them as well, at a spot some metres off, and there it goes on with
	 * the tiles alone. The next style leaves them out.
	 */
	override fun onKnown() {
		val source = source(KNOWN_SOURCE) ?: return
		source.setGeoJson(EngineOverlays.known)
		val isOnce = leftOut == EngineOverlays.knownLeftOut
		for (layer in detailLayers) {
			if (layer.id.startsWith(KNOWN_LAYERS)) {
				layer.maxZoom = if (isOnce) ALL_ZOOMS else TWICE_ZOOM
			}
		}
		if (EngineOverlays.knownCount > 0) {
			LOG.info("Map engine: ${EngineOverlays.knownCount} of the best-known places come first on the map"
					+ if (isOnce) "" else ", up to zoom ${TWICE_ZOOM.toInt()}")
			knownUntold = true
		}
	}

	override fun onDetails() = showDetails(true)

	/** Live traffic was switched on or off, or its key has changed. */
	fun onTraffic() {
		if (!destroyed) {
			colourAttribution()
			traffic.onSetting()
			// The layers button tells whether anything is on
			tileView.refreshMap()
		}
	}

	/** OsmAnd's location layer, whenever it draws: see [EnginePuck.show]. */
	fun showLocation(latitude: Double, longitude: Double, atCentre: Boolean, pixelsPerMetre: Double, animate: Boolean,
		accuracy: Float, heading: Float?, headingWithMap: Boolean, compass: Int, bearing: Float?, withMap: Boolean,
		rest: Drawable?, moving: Drawable?, beam: Bitmap?, colour: Int, scale: Float): Boolean =
		!destroyed && puck.show(latitude, longitude, atCentre, pixelsPerMetre, animate, accuracy, heading, headingWithMap,
			compass, bearing, withMap, rest, moving, beam, colour, scale)

	/** OsmAnd's route layer, whenever it draws: see [EngineRoute.show]. */
	fun showRoute(planned: RouteCalculationResult, projection: Location?, start: Int, colour: Int): Boolean =
		!destroyed && route.show(planned, projection, start, colour)

	/** OsmAnd's route layer, when it has worked out the arrows of a route that the engine has: [EngineRoute.showTurns]. */
	fun showTurns(arrows: List<List<RouteActionPoint>>?) {
		if (!destroyed) {
			route.showTurns(arrows)
		}
	}

	/** OsmAnd's route layer, whenever it draws a route that the engine has: see [EngineRoute.hasTurns]. */
	fun hasTurns(planned: RouteCalculationResult): Boolean = !destroyed && route.hasTurns(planned)

	/** OsmAnd's route layer, whenever it draws a route that the engine has: see [EngineRoute.turnsDue]. */
	fun turnsDue(planned: RouteCalculationResult, current: Int, zoom: Int): Boolean =
		!destroyed && route.turnsDue(planned, current, zoom)

	/**
	 * While the map leans back: the spot of OsmAnd's flat picture of the map that shows what is under a spot
	 * of the screen. Null on a level map, where the two are one, and above the horizon.
	 */
	fun toFlat(x: Float, y: Float): PointF? {
		val map = map
		if (destroyed || map == null || leanShown == 0.0) {
			return null
		}
		return try {
			val place = map.projection.fromScreenLocation(PointF(x, y))
			val longitude = MapUtils.checkLongitude(place.longitude)
			val box = tileView.rotatedTileBox
			PointF(box.getPixXFromLatLon(place.latitude, longitude), box.getPixYFromLatLon(place.latitude, longitude))
		} catch (e: RuntimeException) {
			null
		}
	}

	/** The other way: where the map shows what OsmAnd's flat picture has at a spot. The spot itself on a level map. */
	private fun toScreen(x: Float, y: Float): PointF = onScreen(x, y) ?: PointF(x, y)

	/** As [toScreen], and null on a level map, where the two are one. */
	fun onScreen(x: Float, y: Float): PointF? {
		val map = map
		if (destroyed || map == null || leanShown == 0.0) {
			return null
		}
		return try {
			val place = tileView.rotatedTileBox.getLatLonFromPixel(x, y)
			map.projection.toScreenLocation(LatLng(place.latitude, place.longitude))
		} catch (e: RuntimeException) {
			null
		}
	}

	/** OsmAnd's layer of the open place's pin, whenever it draws: see [EngineMarks.showPin]. */
	fun showPin(latitude: Double, longitude: Double, width: Int, height: Int): Boolean =
		!destroyed && marks.showPin(latitude, longitude, width, height)

	/** OsmAnd's layer of a route's ends, whenever it draws: see [EngineMarks.showRouteEnds]. */
	fun showRouteEnds(start: TargetPoint?, stops: List<TargetPoint>, end: TargetPoint?, scale: Float): Boolean =
		!destroyed && marks.showRouteEnds(start, stops, end, scale)

	override fun onLayersDrawn() {
		if (!destroyed) {
			puck.drawn()
			route.drawn()
			marks.drawn()
		}
		if (!layersSeen) {
			layersSeen = true
			// From then on fingers move the map
			val starting = if (app.isApplicationInitializing) ", the app still starts" else ""
			LOG.info("Map engine: OsmAnd's layers are over the map after ${sinceCreated()} ms$starting")
		}
		if (movedByHand) {
			layerRounds++
		}
		if (steppingSince != 0L) {
			stepRounds++
		}
	}

	override fun onLayerDrawn(layer: Any, nanos: Long) {
		if (movedByHand) {
			val sum = layerNanos.getOrPut(layer.javaClass) { LongArray(1) }
			sum[0] += nanos
		}
	}

	/**
	 * OsmAnd's widgets and buttons are views of their own. Their layers draw nothing and set them at every
	 * frame, which took up to 5 ms of each frame of a moving map (seen in the log of costs). While the map
	 * moves, by hand or by OsmAnd (a flight to a place, the trip that is followed), they are asked some times
	 * a second, and once more after the last time they were left out.
	 */
	override fun skipsLayer(layer: Any): Boolean {
		val widgets = layer is MapInfoLayer
		if (!widgets && layer !is MapControlsLayer) {
			return false
		}
		val now = SystemClock.uptimeMillis()
		val moving = movedByHand || now - steppedAt < STEP_MILLIS
		if (widgets) {
			if (moving && now - widgetsAt < VIEWS_MILLIS) {
				askLater()
				return true
			}
			widgetsAt = now
			if (movedByHand) {
				widgetsAsked++
			}
			if (steppingSince != 0L) {
				stepAsked++
			}
		} else {
			val turn = tileView.rotate
			// The compass turns with the map, at each frame
			if (moving && now - buttonsAt < VIEWS_MILLIS && turn == buttonsTurn) {
				askLater()
				return true
			}
			buttonsAt = now
			buttonsTurn = turn
		}
		return false
	}

	/** A layer was left out of a round: all are asked again soon, should the map have stopped by then. */
	private fun askLater() {
		if (!askingLater) {
			askingLater = true
			handler.postDelayed(askAgain, VIEWS_MILLIS)
		}
	}

	private fun source(id: String): GeoJsonSource? =
		if (destroyed) null else map?.style?.getSourceAs<GeoJsonSource>(id)

	/**
	 * Public transport lines and cycleways show as OsmAnd's settings say, so there is one switch for both
	 * engines. During a search the places of the map itself stay away, but for stations, and beside a route all but the best known.
	 */
	private fun showDetails(always: Boolean) {
		// While the app starts OsmAnd may not have read its map styles, which say what there is to show: the
		// details come with the first frame after that
		if (destroyed || map?.style == null
			|| (app.isApplicationInitializing && !app.appInitializer.isRenderersInitialized)) {
			return
		}
		val transit = transport.isShowAnyTransport
		val bare = transit && EngineTransit.isBare(tileView.rotatedTileBox)
		val cycling = app.routeLayersHelper.isCycleRoutesEnabled
		val places = EngineOverlays.placesShown
		if (!always && detailsKnown && transit == transitShown && bare == bareShown && cycling == cyclingShown
			&& places == placesShown) {
			return
		}
		if (places != placesShown) {
			LOG.info("Map engine: places of the map itself: $places")
		}
		detailsKnown = true
		transitShown = transit
		bareShown = bare
		cyclingShown = cycling
		placesShown = places
		for (layer in detailLayers) {
			val id = layer.id
			val show = when {
				id.startsWith(BARE_TRANSIT_LAYERS) -> bare
				id.startsWith(TRANSIT_LAYERS) -> transit
				id.startsWith(CYCLING_LAYERS) -> cycling
				id.startsWith(STATION_LAYERS) -> true
				id == BEST_KNOWN_LAYER -> places != EngineOverlays.PlacesShown.NONE
				else -> places == EngineOverlays.PlacesShown.ALL
			}
			layer.setProperties(PropertyFactory.visibility(if (show) Property.VISIBLE else Property.NONE))
		}
	}

	/**
	 * The place of the map's own that shows nearest to a spot on the screen, within a fingertip: a sign with
	 * or without a name (a car park, a cash machine), or the name of a town, a part of one, a country or a lake.
	 */
	fun placeAt(tapped: PointF): TappedPlace? {
		val map = map
		if (destroyed || map == null || map.style == null || placeLayers.isEmpty()) {
			return null
		}
		// OsmAnd's layers hear of a tap on a map that leans back by their flat picture of it
		val point = toScreen(tapped.x, tapped.y)
		val reach = TAP_REACH_DP * density
		val area = RectF(point.x - reach, point.y - reach, point.x + reach, point.y + reach)
		var isUnder = true
		val features = try {
			// What is drawn under the finger itself goes before what is only near: the name of a sign that was
			// tapped, not the suburb whose name starts beside it
			map.queryRenderedFeatures(point, *placeLayers).ifEmpty {
				isUnder = false
				map.queryRenderedFeatures(area, *placeLayers)
			}
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: could not ask the map what is at a tap", e)
			return null
		}
		var nearest: TilePlace? = null
		var nearestDistance = Float.MAX_VALUE
		var isOnName = false
		for (feature in features) {
			val at = feature.geometry() as? Point ?: continue
			if (abs(at.latitude()) > 90.0) {
				continue
			}
			val onScreen = map.projection.toScreenLocation(LatLng(at.latitude(), at.longitude()))
			// The sign of a place stands over it, on its foot: the finger is on the head
			val aside = onScreen.x - point.x
			val under = onScreen.y - point.y
			val overHead = under - PinShape.SIGN.height * density
			val distance = min(hypot(aside, under), hypot(aside, overHead))
			if (distance < nearestDistance) {
				nearestDistance = distance
				// The room that a sign keeps free around itself counts as under the finger as well. Its name is in the line of its middle
				isOnName = isUnder && distance > PinShape.SIGN.radius * density && min(abs(under), abs(overHead)) < NAME_DP * density
				// The tiles number a thing as OpenStreetMap does, times ten, plus 1 for a node, 2 for a way, 3 for a relation
				val number = feature.id()
				val id = number?.toLongOrNull() ?: number?.toDoubleOrNull()?.toLong() ?: 0L
				val group = textOf(feature, "class").orEmpty()
				nearest = TilePlace(id, textOf(feature, "subclass") ?: group, group, textOf(feature, "name").orEmpty(),
					textOf(feature, "name:latin").orEmpty(), textOf(feature, "name_en").orEmpty(), at.latitude(), at.longitude())
			}
		}
		return nearest?.let { TappedPlace(it, if (isOnName) 0f else nearestDistance) }
	}

	private fun textOf(feature: Feature, key: String): String? = try {
		if (feature.hasProperty(key)) feature.getStringProperty(key)?.takeIf { it.isNotBlank() } else null
	} catch (e: RuntimeException) {
		null
	}

	// ---- With the activity ----

	private fun start() {
		if (destroyed || started) {
			return
		}
		started = true
		EngineFetch.onDrawing(true)
		// From here on the engine draws: if the app dies now, it is not tried again (MapEngine.read)
		proving = MapEngine.starting(app)
		// A new surface, which has asked for nothing yet
		askedPace = 0f
		toldPace = false
		mapView.onStart()
		traffic.onStart()
		if (holesSince != 0L) {
			handler.removeCallbacks(lookForHoles)
			handler.postDelayed(lookForHoles, HOLES_MILLIS)
		}
	}

	private fun resume() {
		if (destroyed || resumed) {
			return
		}
		start()
		resumed = true
		mapView.onResume()
		if (frames == 0) {
			handler.removeCallbacks(noPicture)
			handler.postDelayed(noPicture, NO_PICTURE_MILLIS)
		}
		// The settings of the map may have changed on another screen
		showDetails(false)
		onMapRefresh()
	}

	private fun pause() {
		if (destroyed || !resumed) {
			return
		}
		resumed = false
		mapView.onPause()
	}

	private fun stop() {
		if (destroyed || !started) {
			return
		}
		pause()
		started = false
		EngineFetch.onDrawing(false)
		traffic.onStop()
		mapView.onStop()
		// Nothing asks about the connection while the map is off the screen
		handler.removeCallbacks(lookForHoles)
		// Off the screen in good order: this start is not held against the engine
		handler.removeCallbacks(survived)
		proving = false
		MapEngine.started(app, false)
	}

	fun destroy() {
		if (destroyed) {
			return
		}
		stop()
		stopGlide()
		speeds?.recycle()
		speeds = null
		destroyed = true
		EngineFetch.onMap(false)
		// Gone in good order: this start is not held against the engine
		MapEngine.started(app, false)
		lifecycle?.removeObserver(lifecycleObserver)
		app.unregisterComponentCallbacks(memory)
		try {
			watched?.removeOnFrameMetricsAvailableListener(windowFrame)
		} catch (e: RuntimeException) {
			// Not watched any more
		}
		watched = null
		layersView?.removeOnLayoutChangeListener(sized)
		choreographer.removeFrameCallback(pump)
		handler.removeCallbacksAndMessages(null)
		holesSince = 0L
		tellMissing(false)
		MapEngine.released(this, container, tileView)
		EngineSigns.onGone(map?.style)
		map = null
		placeLayers = emptyArray()
		detailLayers = emptyList()
		puck.forget()
		route.close()
		marks.forget()
		measure.forget()
		traffic.forget()
		try {
			mapView.onDestroy()
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: the map did not close cleanly", e)
		}
		container.removeView(mapView)
		container.removeView(attribution)
		LOG.info("Map engine: detached")
	}

	private fun sinceCreated() = SystemClock.uptimeMillis() - createdAt

	companion object {
		private val LOG = PlatformUtil.getLog(EngineHost::class.java)

		/** The sources and layers of the style, as mine-style/make_style.py names them. */
		private const val HOUSES_LAYER = "building-3d"
		/** How much of a standing house shows, as the style has it: a little of what is behind shows through. */
		private const val HOUSES_SHOW = 0.8f
		private const val LINES_SOURCE = "mapsand-lines"
		private const val JOURNEY_SOURCE = "mapsand-journey"
		private const val TRANSIT_SOURCE = "mapsand-transit"
		private const val SAVED_SOURCE = "mapsand-saved"
		private const val PINS_SOURCE = "mapsand-pins"
		private const val POIS_SOURCE = "mapsand-pois"
		private const val STOPS_SOURCE = "mapsand-stops"
		private const val MARKERS_SOURCE = "mapsand-markers"
		private const val TRACKS_SOURCE = "mapsand-tracks"
		private const val TRACK_POINTS_SOURCE = "mapsand-track-points"
		private const val OUTLINE_SOURCE = "mapsand-outline"
		private const val TIMES_SOURCE = "mapsand-times"
		private const val KNOWN_SOURCE = "mapsand-known"
		private const val PLACE_LAYERS = "poi-"
		private const val KNOWN_LAYERS = "poi-known"
		private const val KNOWN_DOTS = "poi-known-dot"
		private const val BEST_KNOWN_LAYER = "poi-known-top"
		/** The condition of the layers of places while nothing is left out of them (make_style.py, NOTHING_LEFT_OUT). */
		private const val NOTHING_LEFT_OUT = "[\"match\",[\"id\"],[0],false,true]"
		/** Two signs of one place are apart from here on. */
		private const val TWICE_ZOOM = 15f
		private const val ALL_ZOOMS = 30f
		private const val KNOWN_TOLD_MILLIS = 2000L
		private const val STATION_LAYERS = "poi-stations"
		private const val AIRPORT_LAYER = "airport-name"
		/** The names of towns, their parts, states and countries, and of lakes and seas. */
		private const val NAME_LAYERS = "place-"
		private const val WATER_LAYER = "water-name"
		private const val TRANSIT_LAYERS = "transit-"

		/** Of those the rails of the map's own tiles, where the app knows no lines ([EngineTransit]). */
		private const val BARE_TRANSIT_LAYERS = "transit-tiles-"
		private const val CYCLING_LAYERS = "cycle-"

		/** The grounds of the two styles, for when a style does not tell. */
		private const val GROUND_LIGHT = 0xFFF7F6F4.toInt()
		private const val GROUND_DARK = 0xFF212A33.toInt()

		private const val ATTRIBUTION_SP = 10f
		private const val ATTRIBUTION_MARGIN_DP = 6f
		private const val ATTRIBUTION_REACH_DP = 10f
		private const val ATTRIBUTION_HALO_DP = 1.5f
		private const val ATTRIBUTION_ON_LIGHT = 0xCC3C4043.toInt()
		private const val ATTRIBUTION_ON_DARK = 0xCCE8EAED.toInt()
		private const val ATTRIBUTION_HALO_ON_LIGHT = 0xCCFFFFFF.toInt()
		private const val ATTRIBUTION_HALO_ON_DARK = 0xCC000000.toInt()

		/** What the engine can zoom to at all. */
		private const val LEAST_ZOOM = 0.0
		private const val MOST_ZOOM = 25.5

		/** Too little to see: makes a camera differ from the one the engine remembers. */
		private const val NUDGE = 1e-6

		/** How far up from the centre the direction of the map is read, in pixels. */
		private const val PROBE_PX = 200.0

		/** Less than this is the arithmetic, not a finger: of a zoom level, of a degree, of a pixel. */
		private const val ZOOM_NOISE = 1e-6
		private const val TURN_NOISE = 0.01
		private const val PLACE_NOISE = 0.05f

		/** Within this the engine has gone where it was sent: the engine counts its pixels in whole points. */
		private const val HELD_PX = 3f
		private const val HELD_ZOOM = 1e-3
		private const val HELD_TURN = 0.1
		private const val CONSTRAINED_LOGGED = 200

		private const val CHECK_PX = 300f
		private const val CHECK_TURNED = 10f

		private const val TAP_REACH_DP = 14f

		/** Half the height of a name of two lines. */
		private const val NAME_DP = 14f

		/**
		 * Two fingers: a pinch begins when their distance has changed by so many dp, and under a turn that
		 * began first by so many. A turn under a pinch that began first begins after so many degrees.
		 */
		private const val PINCH_BEGINS_DP = 12f
		private const val PINCH_IN_TURN_DP = 36f
		private const val TURN_IN_PINCH = 15f
		private const val TURN_BEGINS = 8f
		private const val DETAILS_MILLIS = 1000L

		/** A map that fingers moved is at rest when it has not moved for this long. */
		private const val REST_MILLIS = 150L

		/** So often, and so long each time, the first map after the app was installed waits for its letters. */
		private const val LETTERS_TRIES = 16
		private const val LETTERS_MILLIS = 50L

		/** A glide this fast shows, in pixels a second; and the engine moved its map itself within this time. */
		private const val GLIDE_SHOWS = 150f
		private const val MOVING_MILLIS = 60L

		/** The finger's last moves that are kept, and how far back they tell the way it went. */
		private const val TRAIL = 16
		private const val TRAIL_MILLIS = 100L

		/** A part of the map that is not drawn after so long is looked into: tiles come sooner than this. */
		private const val HOLES_MILLIS = 3000L

		/** While the map moves, OsmAnd's layers that only set views are asked this often. */
		private const val VIEWS_MILLIS = 100L

		/** OsmAnd moves the map while its steps come closer than this. */
		private const val STEP_MILLIS = 50L

		/** No frame for this long in a movement by hand: the finger held the map still, the engine was not slow. */
		private const val PAUSE_NANOS = 100_000_000L

		// The parts of a frame of the window that the main thread works on, and their names in the log
		private val PARTS = intArrayOf(FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION,
			FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION, FrameMetrics.SYNC_DURATION)
		private val PART_NAMES = arrayOf("touches", "animations", "layout", "drawing", "sync")
		private const val MOST_LAYERS = 6

		/** The glide after a finger: a little further than a list goes, from this speed on (dp a second). */
		private const val GLIDE_FRICTION = 0.85f
		private const val LEAST_FLING_DP = 80f

		/** One finger that zooms takes the map a level closer or further off for each so many dp of its way. */
		private const val ONE_FINGER_DP_A_LEVEL = 75f

		/**
		 * The engine takes a second tap for a tap while it has not gone further than this from where it came
		 * down, and for a finger that zooms from there on (mapbox_defaultScaleSpanSinceStartThreshold).
		 */
		private const val QUICK_OWN_DP = 7f

		/**
		 * The way a drag has lost before it began is paid back by so much of each step of the finger. More
		 * than so many dp of it is paid at once: a drag is told from a tap after 8 dp, and a fast finger
		 * goes some dp more in the frame in which that is found.
		 */
		private const val OWED_A_STEP = 0.5f
		private const val OWED_AT_ONCE_DP = 24f

		/** While a finger drags the map, OsmAnd is told so this often, in milliseconds. */
		private const val DRAG_TOLD_MILLIS = 500L

		/** No glide when a second finger was on the map this short a time before the last one left. */
		private const val AFTER_FINGERS_MILLIS = 300L
		private const val NO_PICTURE_MILLIS = 10_000L

		/** A start that the app is still alive after for this long has worked. */
		private const val SURVIVED_MILLIS = 5000L

		/** So long after the last sign that was asked for, on a map that rests or has moved by itself for so many times that; and the picture for it. */
		private const val SIGNS_MILLIS = 1000L
		private const val SIGNS_TRIES = 8
		private const val SIGNS_AGAIN_MILLIS = 120_000L
		private const val SPARE = "mapsand-spare"

		/** How far the map leans back while it follows a trip, in degrees, and how long it takes to. */
		private const val TRIP_LEAN = 48.0
		/** And while it turns with the phone. */
		private const val PHONE_LEAN = 45.0
		private const val LEAN_MILLIS = 700L
		/** As far as two fingers lean it (the engine's own limit), and from where down they mean level. */
		private const val MOST_LEAN = 60.0
		/** How many times as far as on a level map one can see a line on one that leans. What is beyond that is close to the horizon. */
		private const val LEANING_SHOWS = 4
		private const val LEAST_LEAN = 4.0
		/** MapLibreConstants.SHOVE_PIXEL_CHANGE_FACTOR: the degrees for each pixel two fingers go up. */
		private const val SHOVE_DEGREES = 0.1f
		/** How far from the map's middle the two pictures of the map are compared, to lay one on the other. */
		private const val FLAT_SPOT_PX = 200f

		private const val TILES_KEPT_BYTES = 1024L * 1024 * 1024
		private var tilesKept = false

		/** Makes the engine's map in [container]. Throws when the engine cannot start on this phone. */
		fun create(container: MapViewWithLayers, tileView: OsmandMapTileView): EngineHost {
			MapLibre.getInstance(tileView.application)
			EngineFetch.install(tileView.application)
			keepTiles(tileView.application)
			val host = EngineHost(container, tileView)
			EngineFetch.onMap(true)
			try {
				host.show()
			} catch (e: Throwable) {
				host.destroy()
				throw e
			}
			return host
		}

		/**
		 * The tiles and names of what the map has shown are kept on the phone up to [TILES_KEPT_BYTES], where the
		 * engine keeps 50 MB by itself: the parts of the world looked at before draw at once, and without a
		 * connection too. Said once, when the engine first starts.
		 */
		private fun keepTiles(context: Context) {
			if (tilesKept) {
				return
			}
			tilesKept = true
			try {
				OfflineManager.getInstance(context).setMaximumAmbientCacheSize(TILES_KEPT_BYTES,
					object : OfflineManager.FileSourceCallback {
						override fun onSuccess() = Unit

						override fun onError(message: String) {
							LOG.warn("Map engine: could not make room to keep more of the map: $message")
						}
					})
			} catch (e: RuntimeException) {
				LOG.warn("Map engine: could not make room to keep more of the map", e)
			}
		}

		private fun activityOf(context: Context): ComponentActivity? {
			var current: Context? = context
			while (current is ContextWrapper) {
				if (current is ComponentActivity) {
					return current
				}
				current = current.baseContext
			}
			return null
		}
	}
}
