package net.osmand.plus.mine.engine

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.Version
import org.maplibre.android.BuildConfig
import java.util.Locale
import kotlin.math.roundToInt

/**
 * How the engine's map moves on this phone, in numbers, for whoever tunes it: the layers sheet copies it. It
 * names the phone, its graphics chip and the paces of its screen, and tells of the last movements by hand
 * and of the last stretches of going after the location what the log tells, and what the location comes from.
 * Nothing in it says where the map or the phone was.
 */
internal object EngineReport {

	private val LOG = PlatformUtil.getLog(EngineReport::class.java)

	private const val MOST_MOVES = 12
	private const val MOST_TRIPS = 8
	private const val MOST_SEARCHES = 20
	private const val UNKNOWN = "not told"

	/** The last movements by hand, newest last. */
	private val moves = ArrayDeque<String>()

	/** The last stretches of going after the location, newest last. Under the lock of [moves]. */
	private val trips = ArrayDeque<String>()

	/** How long the last searches of the search page took, newest last. Under the lock of [moves]. */
	private val searches = ArrayDeque<String>()

	/** What OpenGL calls the graphics chip and its driver. Asked once, when a report is first made. */
	@Volatile
	private var chip: String? = null

	val hasMoves get() = synchronized(moves) { moves.isNotEmpty() || trips.isNotEmpty() || searches.isNotEmpty() }

	/** A search of the search page has ended: how long it took and how much it found, never what was typed. */
	fun onSearch(told: String) {
		synchronized(moves) {
			searches.addLast(told)
			while (searches.size > MOST_SEARCHES) {
				searches.removeFirst()
			}
		}
	}

	/** A movement by hand has ended: what the log says of it, and of what its frames cost. */
	fun onMove(told: String, costs: String?) {
		synchronized(moves) {
			moves.addLast(if (costs == null) told else "$told\n   $costs")
			while (moves.size > MOST_MOVES) {
				moves.removeFirst()
			}
		}
	}

	/** The map went after the location for a while: what the log says of it. */
	fun onTrip(told: String) {
		synchronized(moves) {
			trips.addLast(told)
			while (trips.size > MOST_TRIPS) {
				trips.removeFirst()
			}
		}
	}

	/**
	 * The report goes to [done] on the main thread. The graphics chip is asked of a context of its own, off
	 * the main thread and only here: nothing of this runs unless the report is asked for.
	 */
	fun make(app: OsmandApplication, display: Display?, asks: Float, done: (String) -> Unit) {
		val main = Handler(Looper.getMainLooper())
		Thread({
			val named = chipNamed()
			main.post { done(text(app, display, asks, named)) }
		}, "mapsand-report").start()
	}

	private fun chipNamed(): String {
		chip?.let { return it }
		val asked = try {
			askChip()
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: the graphics chip could not be asked", e)
			null
		}
		val named = asked ?: UNKNOWN
		chip = named
		return named
	}

	private fun text(app: OsmandApplication, display: Display?, asks: Float, chip: String): String {
		val told = synchronized(moves) { moves.toList() }
		val gone = synchronized(moves) { trips.toList() }
		val sought = synchronized(moves) { searches.toList() }
		val lines = ArrayList<String>()
		lines += "${Version.getFullVersion(app)}, ${BuildConfig.MAPLIBRE_VERSION_STRING} ${BuildConfig.FLAVOR}"
		val made = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			"${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}"
		} else {
			Build.HARDWARE
		}
		lines += "${Build.MANUFACTURER} ${Build.MODEL}, $made, Android ${Build.VERSION.RELEASE}"
		lines += "Graphics: $chip"
		if (display != null) {
			val mode = display.mode
			val paces = display.supportedModes
				.filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
				.map { it.refreshRate.roundToInt() }.distinct().sorted().joinToString(", ")
			lines += String.format(Locale.US,
				"Screen: %d x %d, %s frames a second, %d now; the map asks for %d while it moves",
				mode.physicalWidth, mode.physicalHeight, paces, display.refreshRate.roundToInt(), asks.roundToInt())
		}
		val location = app.locationProvider
		lines += "Location: ${location.describeLocation()}; GPS ${if (location.isGPSEnabled) "on" else "off"}, network ${if (location.isNetworkEnabled) "on" else "off"}"
		lines += "Moves by hand, newest last:"
		told.forEachIndexed { at, move -> lines += "${at + 1}. $move" }
		if (gone.isNotEmpty()) {
			lines += "After the location, newest last:"
			gone.forEachIndexed { at, trip -> lines += "${at + 1}. $trip" }
		}
		if (sought.isNotEmpty()) {
			lines += "Searches, newest last: " + sought.joinToString("; ")
		}
		val all = lines.joinToString("\n")
		LOG.info("Map engine: report made, ${told.size} moves, ${all.length} characters; graphics: $chip")
		return all
	}

	/** GL_RENDERER and GL_VERSION of a small context made for the question. Null if it cannot be asked. */
	private fun askChip(): String? {
		val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
		val version = IntArray(2)
		if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) {
			return null
		}
		var context = EGL14.EGL_NO_CONTEXT
		var surface = EGL14.EGL_NO_SURFACE
		try {
			val configs = arrayOfNulls<EGLConfig>(1)
			val found = IntArray(1)
			val wanted = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
				EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
			if (!EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, found, 0) || found[0] < 1) {
				return null
			}
			val config = configs[0] ?: return null
			context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
				intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
			surface = EGL14.eglCreatePbufferSurface(display, config,
				intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
			if (context == EGL14.EGL_NO_CONTEXT || surface == EGL14.EGL_NO_SURFACE
				|| !EGL14.eglMakeCurrent(display, surface, surface, context)) {
				return null
			}
			val renderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: return null
			return "$renderer, ${GLES20.glGetString(GLES20.GL_VERSION)}"
		} finally {
			EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
			if (surface != EGL14.EGL_NO_SURFACE) {
				EGL14.eglDestroySurface(display, surface)
			}
			if (context != EGL14.EGL_NO_CONTEXT) {
				EGL14.eglDestroyContext(display, context)
			}
			// The display itself is left as it is: the map and the app's own drawing use the same one
		}
	}
}
