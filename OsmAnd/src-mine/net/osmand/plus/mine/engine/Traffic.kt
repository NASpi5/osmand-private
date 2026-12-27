package net.osmand.plus.mine.engine

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Where live traffic comes from: TomTom's traffic tiles, which tell for each road how fast its cars go against
 * how fast they could. TomTom gives a key to whoever asks for one. The owner of the phone types it in (the
 * layers sheet), and it stays on the phone. Without a key there is no traffic, and TomTom hears nothing.
 *
 * The engine never sees the key: its requests carry none, and it is added here, on their way out. So it is in
 * none of the engine's logs, some of which write addresses, and in no file of its cache.
 */
internal object Traffic {

	/** What there is to say of the traffic, for the layers sheet. */
	enum class State { OFF, LOADING, SHOWN, NO_CONNECTION, NO_ANSWER, KEY_REFUSED, USED_UP }

	/**
	 * The requests for one set of lines ([EngineTraffic]): how many were made, how many have no answer yet, how
	 * many brought a tile, and why others did not.
	 */
	class Turn internal constructor(val number: Int) {
		val asked = AtomicInteger()
		val open = AtomicInteger()
		val good = AtomicInteger()

		/** The state a request failed with, or null. */
		@Volatile
		var failure: State? = null
			internal set
	}

	private const val PREFERENCES = "mapsand_traffic"
	private const val ON = "on"
	private const val KEY = "key"

	/** Another address in place of TomTom's: only the test writes one, which has a server of its own. */
	private const val ADDRESS = "address"
	private const val TOMTOM = "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf"

	/** In the engine's addresses, to know its requests for traffic and their turn. It goes no further than here. */
	private const val TURN = "mapsand-turn"

	private val turns = ConcurrentHashMap<Int, Turn>()
	private val made = AtomicInteger()

	@Volatile
	private var key: String? = null

	/** Read by the layers sheet, set by the map ([EngineTraffic]) on the main thread. */
	val state = mutableStateOf(State.OFF)

	fun isOn(context: Context): Boolean = hasKey(context) && preferences(context).getBoolean(ON, false)

	fun setOn(context: Context, on: Boolean) = preferences(context).edit().putBoolean(ON, on).apply()

	fun hasKey(context: Context): Boolean = keyOf(context).isNotEmpty()

	/** An empty one takes the key off the phone. */
	fun setKey(context: Context, typed: String) {
		// A key is letters and digits: what else came along with a paste is not part of it
		val clean = typed.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
		key = clean
		preferences(context).edit().apply { if (clean.isEmpty()) remove(KEY) else putString(KEY, clean) }.apply()
	}

	private fun keyOf(context: Context): String =
		key ?: preferences(context).getString(KEY, null).orEmpty().also { key = it }

	private fun preferences(context: Context): SharedPreferences =
		(context.applicationContext ?: context).getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** A new set of lines is about to be asked for. */
	fun begin(): Turn {
		val turn = Turn(made.incrementAndGet())
		turns[turn.number] = turn
		return turn
	}

	/** The lines are gone from the map: an answer that still comes is not counted. */
	fun end(turn: Turn) {
		turns.remove(turn.number)
	}

	/** The address of the tiles as the engine gets it: without the key, and with the turn. */
	fun address(context: Context, turn: Turn): String =
		(preferences(context).getString(ADDRESS, null) ?: TOMTOM) + "?" + TURN + "=" + turn.number

	/** The engine's request with this address is one for traffic. */
	fun isAsked(url: HttpUrl): Boolean = url.queryParameter(TURN) != null

	/**
	 * Makes a request for traffic, with the key. It is made once: what fails is asked for again with the next
	 * turn. The map under it does not wait for it, and is not said to lack a part.
	 */
	fun fetch(chain: Interceptor.Chain): Response {
		val asked = chain.request()
		val turn = asked.url.queryParameter(TURN)?.toIntOrNull()?.let { turns[it] }
		turn?.asked?.incrementAndGet()
		turn?.open?.incrementAndGet()
		try {
			val address = asked.url.newBuilder().query(null).addQueryParameter("key", key.orEmpty()).build()
			val response = chain.proceed(asked.newBuilder().url(address).build())
			// All of it is read here: an answer that breaks off is none. And it is given on as the answer to
			// the request the engine made, which has no key
			val answer = response.newBuilder().request(asked)
			response.body?.let { answer.body(it.bytes().toResponseBody(it.contentType())) }
			when {
				response.isSuccessful || response.code == NOT_MODIFIED -> turn?.good?.incrementAndGet()
				response.code == FORBIDDEN || response.code == UNAUTHORISED -> turn?.failure = State.KEY_REFUSED
				response.code == TOO_MANY -> turn?.failure = State.USED_UP
				else -> turn?.failure = State.NO_ANSWER
			}
			return answer.build()
		} catch (e: IOException) {
			// The engine no longer wants it: that is no failure
			if (!chain.call().isCanceled()) {
				turn?.failure = State.NO_ANSWER
			}
			throw e
		} finally {
			turn?.open?.decrementAndGet()
		}
	}

	private const val NOT_MODIFIED = 304
	private const val UNAUTHORISED = 401
	private const val FORBIDDEN = 403
	private const val TOO_MANY = 429
}
