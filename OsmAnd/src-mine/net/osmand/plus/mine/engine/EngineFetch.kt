package net.osmand.plus.mine.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.NO_NAME
import net.osmand.plus.mine.PLAIN_CLIENT_NAME
import net.osmand.plus.mine.privacy.DoorClient
import net.osmand.plus.mine.privacy.DoorShutException
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.net.ProxySelector
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException

/**
 * What the engine fetches is asked for again when the connection fails under it.
 *
 * MapLibre gives a tile up at its first failure: the tile's loader drops the request with the first answer,
 * a failure included (TileLoader.loadFromNetwork), and the tile's place on the map stays blank until the map
 * has moved away and come back. On a phone requests fail now and then: in a train, at the edge of a network,
 * between Wi-Fi and the mobile network. So a request that fails is made again here, underneath MapLibre:
 * after half a second, then one, two, four and eight, then every fifteen, until it goes through or MapLibre
 * no longer wants it (the tile has left the screen). MapLibre sees a request that took long, and the map
 * fills in by itself. A server that answers with a failure of its own (500 and up) is asked four times more.
 *
 * A pause ends early when something says that the connection works again: another request has been answered,
 * or the phone tells of a network ([works]). Without that every blank square waited out the rest of its own
 * quarter of a minute after a tunnel, and held one of the client's twenty places for that long, behind which
 * the tiles asked for since then queued.
 *
 * Not while an area is being saved: that download tries again by itself, and its sheet says that it waits.
 * It does so after a failure that MapLibre takes for one of the connection, and never after any other, so
 * every failure is given to it as that kind ([asConnection]).
 * And nothing of this happens with no connection at all: MapLibre does not ask then, and asks when there is
 * one again.
 *
 * How the app goes online is chosen on the page on privacy (privacy.OnlineDoor), and there the map can be told to ask
 * for nothing at all. As long as nothing is to go out, requests wait here.
 *
 * A request is asked for again only while a map is on the screen: a map that is off the screen still wants
 * its tiles, and a trip with the screen off would ask every fifteen seconds for hours with nobody to see it.
 * Such requests wait here until a map is back on the screen, and end once no map is left at all.
 */
internal object EngineFetch {

	private val LOG = PlatformUtil.getLog(EngineFetch::class.java)

	/** The pauses before a request is made again, in milliseconds; the last one from then on. */
	private val PAUSES = longArrayOf(500, 1000, 2000, 4000, 8000, 15000)

	/** A request that has failed so often is not a slip of the network any more. */
	private const val MANY_GOES = 3

	/** A server that answers with a failure of its own is asked so many times over, and no more. */
	private const val SERVER_GOES = 4

	/** The log gets a line of a kind this often at most, in milliseconds: every tile on the screen fails at once. */
	private const val TELL_MILLIS = 5000L

	/** A request whose map is off the screen looks this often whether it is back, in milliseconds. */
	private const val OFF_SCREEN_STEP_MILLIS = 1000L

	/** And one that is not to go out looks this often whether it may by now, in milliseconds. */
	private const val DOOR_STEP_MILLIS = 500L

	/**
	 * A request ends so many of its pauses early on word that the connection works: one that fails all the
	 * same has a reason of its own, and goes on at its own pace.
	 */
	private const val EARLY_GOES = 3

	/** No address answers a call for so long on a connection that is there in name only, in seconds. */
	private const val CONNECT_SECONDS = 5L

	/** Who has the map: the style names it. */
	private const val TILES_HOST = "tiles.openfreemap.org"

	private const val HTTP_FORBIDDEN = 403

	private val installed = AtomicBoolean()
	private val asking = AtomicInteger()
	private val maps = AtomicInteger()
	private val drawing = AtomicInteger()
	private val failing = AtomicInteger()
	// Raised by all that says the connection works: an answer, a network the phone has got or found good
	private val works = AtomicInteger()
	private val failureToldAt = AtomicLong()
	private val successToldAt = AtomicLong()
	private val earlyToldAt = AtomicLong()

	/**
	 * The map's server has turned a request away that did not tell which app asks, and has been told since. As long as it asks for no name it gets none. komoot's search began to turn such
	 * requests away at the end of 2026, and an app without its map would be worse than one that tells its name.
	 */
	@Volatile
	private var isNamed = false

	private lateinit var client: DoorClient

	/**
	 * Requests have failed several times over and are still tried: the phone says it has a connection, and
	 * nothing comes through it. The map says so where a part of it is missing (EngineHost.tellHoles).
	 */
	val isFailing: Boolean get() = failing.get() > 0

	/** A request is under way: made, and neither answered nor given up. */
	val isAsking: Boolean get() = asking.get() > 0

	/** A map of the engine is there ([alive]) or gone. From EngineHost. */
	fun onMap(alive: Boolean) {
		if (alive) maps.incrementAndGet() else maps.decrementAndGet()
	}

	/** A map of the engine has come to the screen ([draws]) or left it. From EngineHost. */
	fun onDrawing(draws: Boolean) {
		if (draws) drawing.incrementAndGet() else drawing.decrementAndGet()
	}

	// As the client MapLibre makes for itself otherwise: 20 requests to a host at a time. A call that no
	// address answers is given up sooner than by the client's own measure (10 s): it is made again anyway
	private fun makeClient(app: OsmandApplication): OkHttpClient.Builder {
		val dispatcher = Dispatcher()
		dispatcher.maxRequestsPerHost = 20
		return OkHttpClient.Builder().dispatcher(dispatcher).connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
			.addInterceptor(Again(app))
	}

	/**
	 * Once, before the engine fetches anything. The client itself is made at the first request, on the thread
	 * that asks, as MapLibre makes its own: making it reads the phone's certificates, and the main thread has
	 * no time for that while the app starts.
	 */
	fun install(context: Context) {
		if (installed.compareAndSet(false, true)) {
			val app = context.applicationContext as OsmandApplication
			client = DoorClient(app.onlineDoor) { makeClient(app) }
			HttpRequestUtil.setOkHttpClient(object : Call.Factory {
				// MapLibre would say which app this is, and which release of it
				override fun newCall(request: Request): Call =
					client.get().newCall(request.newBuilder().header("User-Agent", NO_NAME).build())
			})
			app.onlineDoor.onChange { works.incrementAndGet() }
			watch(app)
		}
	}

	/** The phone tells when it has a network again, or has found one good: requests that wait are made at once. */
	private fun watch(context: Context) {
		try {
			val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
			manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
				// Told on one thread of the system's
				private var good = false

				override fun onAvailable(network: Network) {
					good = false
					works.incrementAndGet()
				}

				// This comes with every change of the signal as well: only a network newly found good counts
				override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
					val now = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
					if (now && !good) {
						works.incrementAndGet()
					}
					good = now
				}
			})
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: the phone does not tell of its network", e)
		}
	}

	private class Again(private val app: OsmandApplication) : Interceptor {

		private val door = app.onlineDoor

		override fun intercept(chain: Interceptor.Chain): Response {
			if (Traffic.isAsked(chain.request().url)) {
				// Live traffic: made once and with its key, and of no account for the map itself
				return Traffic.fetch(chain)
			}
			// Whether this request is among those that fail and fail
			val counted = BooleanArray(1)
			asking.incrementAndGet()
			try {
				return fetch(chain, counted)
			} finally {
				asking.decrementAndGet()
				if (counted[0]) {
					failing.decrementAndGet()
				}
			}
		}

		private fun fetch(chain: Interceptor.Chain, counted: BooleanArray): Response {
			// What MapLibre gives up is the call it has made, also where this one has taken over from it
			val wanted = chain.request().tag(Call::class.java) ?: chain.call()
			val began = System.nanoTime()
			var go = 1
			var early = 0
			var way: ProxySelector? = null
			while (true) {
				if (!waitForDoor(chain, wanted, counted)) {
					throw DoorShutException(door.whyShut())
				}
				// OkHttp keeps to the connection that a call was once made by. Where the way online is another one since then, another call goes on with the request: MapLibre
				// asks for a tile only once, and the map had holes until one had left them behind. The download of an area asks again by itself
				val now = door.selector
				if (way != null && way !== now) {
					if (EngineAreas.isSaving) {
						throw SocketException("Another way online by now")
					}
					return client.get().newCall(chain.request().newBuilder().tag(Call::class.java, wanted).build()).execute()
				}
				way = now
				try {
					val response = proceed(chain)
					if (response.code >= 500 && go <= SERVER_GOES && !EngineAreas.isSaving) {
						// The server is unwell, or something between it and the phone: a few goes more, then
						// MapLibre gets the answer as it is
						response.close()
						throw IOException("answer ${response.code}")
					}
					// All of the answer is read here: a connection that breaks in the middle of it has failed
					// as well
					val body = response.body
					val whole = if (body == null) response else
						response.newBuilder().body(body.bytes().toResponseBody(body.contentType())).build()
					if (go > 1) {
						val millis = (System.nanoTime() - began) / 1_000_000
						tell(successToldAt, "a request went through at go $go, after $millis ms")
					}
					if (whole.isSuccessful) {
						EngineAreas.onFetched()
					}
					// An answer, whatever it says: the connection works, and the requests that wait are made
					works.incrementAndGet()
					return whole
				} catch (e: IOException) {
					if (wanted.isCanceled()) {
						throw e
					}
					if (EngineAreas.isSaving) {
						throw asConnection(e)
					}
					// Without the address: it names the tile, and so the place
					tell(failureToldAt, "a request failed (${e.javaClass.simpleName}), and is made again")
					// Nothing came back at all, for seconds: that is no slip of the network either
					if ((go >= MANY_GOES || e is SocketTimeoutException) && !counted[0]) {
						counted[0] = true
						failing.incrementAndGet()
					}
					val waited = pause(wanted, PAUSES[minOf(go - 1, PAUSES.size - 1)], early < EARLY_GOES)
					if (waited == GIVEN_UP) {
						throw e
					}
					if (waited == EARLY) {
						early++
						tell(earlyToldAt, "the connection works again, a request that waited is made at once")
					}
					go++
				}
			}
		}

		private fun proceed(chain: Interceptor.Chain): Response {
			val request = chain.request()
			if (request.url.host != TILES_HOST) {
				return chain.proceed(request)
			}
			val named = request.newBuilder().header("User-Agent", PLAIN_CLIENT_NAME).build()
			if (isNamed) {
				return chain.proceed(named)
			}
			val response = chain.proceed(request)
			if (response.code != HTTP_FORBIDDEN) {
				return response
			}
			response.close()
			return chain.proceed(named).also {
				if (it.isSuccessful) {
					isNamed = true
					LOG.info("Map engine: the map's server wants to know who asks, and is told")
				}
			}
		}

		/**
		 * Waits while the app is not to go online, or the map is to ask for nothing. That counts as failing: the map says that parts of it are missing.
		 * False once MapLibre has given the request up, or no map is left that could want it. The download of an area waits by itself, and is asked for by name:
		 * it goes on where the map itself is not to ask.
		 */
		private fun waitForDoor(chain: Interceptor.Chain, wanted: Call, counted: BooleanArray): Boolean {
			val isMap = chain.request().url.host == TILES_HOST
			while (true) {
				val why = door.whyShut()
				if (why == null && (!isMap || MapEngine.isFetching(app) || EngineAreas.isSaving)) {
					return true
				}
				if (!counted[0]) {
					counted[0] = true
					failing.incrementAndGet()
					why?.let(door::refuse)
				}
				if (EngineAreas.isSaving || wanted.isCanceled() || maps.get() <= 0) {
					return false
				}
				try {
					Thread.sleep(if (drawing.get() <= 0) OFF_SCREEN_STEP_MILLIS else DOOR_STEP_MILLIS)
				} catch (e: InterruptedException) {
					Thread.currentThread().interrupt()
					return false
				}
			}
		}

		/**
		 * A failure as MapLibre takes for one of the connection, after which the download of an area asks
		 * again. Any other it takes for final (HttpRequestImpl.getFailureType): a stream that the server
		 * resets or an answer cut short on a train, and the download waited for that one tile for ever.
		 */
		private fun asConnection(e: IOException): IOException = when (e) {
			is SocketException, is UnknownHostException, is ProtocolException, is SSLException,
			is InterruptedIOException -> e
			else -> SocketException(e.message).apply { initCause(e) }
		}

		/**
		 * Waits, in steps, and for as long as no map is on the screen: [GIVEN_UP] once MapLibre has given the
		 * request up, or no map is left that could want it. [EARLY] when the wait ended before its time on
		 * word that the connection works ([mayEndEarly]), with a map on the screen; [WAITED] otherwise.
		 */
		private fun pause(wanted: Call, millis: Long, mayEndEarly: Boolean): Int {
			val until = System.nanoTime() + millis * 1_000_000
			val worked = works.get()
			while (System.nanoTime() < until || drawing.get() <= 0) {
				if (wanted.isCanceled() || maps.get() <= 0) {
					return GIVEN_UP
				}
				if (mayEndEarly && drawing.get() > 0 && works.get() != worked) {
					return EARLY
				}
				try {
					Thread.sleep(if (drawing.get() <= 0) OFF_SCREEN_STEP_MILLIS else 100)
				} catch (e: InterruptedException) {
					Thread.currentThread().interrupt()
					return GIVEN_UP
				}
			}
			return if (wanted.isCanceled()) GIVEN_UP else WAITED
		}

		private companion object {
			const val GIVEN_UP = 0
			const val WAITED = 1
			const val EARLY = 2
		}

		private fun tell(toldAt: AtomicLong, text: String) {
			val now = System.currentTimeMillis()
			val last = toldAt.get()
			if (now - last >= TELL_MILLIS && toldAt.compareAndSet(last, now)) {
				LOG.info("Map engine: $text")
			}
		}
	}
}
