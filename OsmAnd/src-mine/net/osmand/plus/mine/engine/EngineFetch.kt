package net.osmand.plus.mine.engine

import net.osmand.PlatformUtil
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
 * Not while an area is being saved: that download tries again by itself, and its sheet says that it waits.
 * And nothing of this happens with no connection at all: MapLibre does not ask then, and asks when there is
 * one again.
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

	private val installed = AtomicBoolean()
	private val failing = AtomicInteger()
	private val failureToldAt = AtomicLong()
	private val successToldAt = AtomicLong()

	/**
	 * Requests have failed several times over and are still tried: the phone says it has a connection, and
	 * nothing comes through it. The map says so where a part of it is missing (EngineHost.tellHoles).
	 */
	val isFailing: Boolean get() = failing.get() > 0

	// As the client MapLibre makes for itself otherwise: 20 requests to a host at a time
	private val client by lazy {
		val dispatcher = Dispatcher()
		dispatcher.maxRequestsPerHost = 20
		OkHttpClient.Builder().dispatcher(dispatcher).addInterceptor(Again()).build()
	}

	/**
	 * Once, before the engine fetches anything. The client itself is made at the first request, on the thread
	 * that asks, as MapLibre makes its own: making it reads the phone's certificates, and the main thread has
	 * no time for that while the app starts.
	 */
	fun install() {
		if (installed.compareAndSet(false, true)) {
			HttpRequestUtil.setOkHttpClient(object : Call.Factory {
				override fun newCall(request: Request): Call = client.newCall(request)
			})
		}
	}

	private class Again : Interceptor {

		override fun intercept(chain: Interceptor.Chain): Response {
			// Whether this request is among those that fail and fail
			val counted = BooleanArray(1)
			try {
				return fetch(chain, counted)
			} finally {
				if (counted[0]) {
					failing.decrementAndGet()
				}
			}
		}

		private fun fetch(chain: Interceptor.Chain, counted: BooleanArray): Response {
			val began = System.nanoTime()
			var go = 1
			while (true) {
				try {
					val response = chain.proceed(chain.request())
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
					return whole
				} catch (e: IOException) {
					if (chain.call().isCanceled() || EngineAreas.isSaving) {
						throw e
					}
					// Without the address: it names the tile, and so the place
					tell(failureToldAt, "a request failed (${e.javaClass.simpleName}), and is made again")
					if (go >= MANY_GOES && !counted[0]) {
						counted[0] = true
						failing.incrementAndGet()
					}
					if (!pause(chain, PAUSES[minOf(go - 1, PAUSES.size - 1)])) {
						throw e
					}
					go++
				}
			}
		}

		/** Waits, in steps: false once MapLibre has given the request up. */
		private fun pause(chain: Interceptor.Chain, millis: Long): Boolean {
			val until = System.nanoTime() + millis * 1_000_000
			while (System.nanoTime() < until) {
				if (chain.call().isCanceled()) {
					return false
				}
				try {
					Thread.sleep(100)
				} catch (e: InterruptedException) {
					Thread.currentThread().interrupt()
					return false
				}
			}
			return !chain.call().isCanceled()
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
