package net.osmand.plus.mine.engine

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import net.osmand.plus.mine.traffic.TomTom
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.mine.traffic.TomTomFamily
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Where live traffic on the map comes from: TomTom's traffic tiles, which tell for each road how fast its cars go
 * against how fast they could, for whoever has a key ([TomTom]). Without one there is no traffic, and TomTom hears
 * nothing.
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
	class Turn internal constructor(val number: Int, val family: TomTomFamily, internal val with: TomTom.Held?) {
		val asked = AtomicInteger()
		val open = AtomicInteger()
		val good = AtomicInteger()

		/** The state a request failed with, or null. */
		@Volatile
		var failure: State? = null
			internal set

		/** There are no tiles for this key where they were asked for: TomTom's other service may have them. */
		@Volatile
		var isRefused = false
			internal set
	}

	private const val ON = "on"

	/** In the engine's addresses, to know its requests for traffic and their turn. It goes no further than here. */
	private const val TURN = "mapsand-turn"

	private val turns = ConcurrentHashMap<Int, Turn>()
	private val made = AtomicInteger()

	/** Who has the key. Set once, when the app begins. */
	@Volatile
	var tomtom: TomTom? = null

	/** What it is like on the routes. */
	var times: TrafficTimes? = null

	/** Read by the layers sheet, set by the map ([EngineTraffic]) on the main thread. */
	val state = mutableStateOf(State.OFF)

	fun isOn(context: Context): Boolean = tomtom?.hasKey == true && preferences(context).getBoolean(ON, false)

	fun setOn(context: Context, on: Boolean) = preferences(context).edit().putBoolean(ON, on).apply()

	private fun preferences(context: Context) =
		(context.applicationContext ?: context).getSharedPreferences(TomTom.PREFERENCES, Context.MODE_PRIVATE)

	/** Which of TomTom's services has the tiles, as far as is known. Null: neither has, for this key. */
	val family: TomTomFamily? get() = tomtom?.families(TomTom.Service.MAP)?.firstOrNull()

	/** A new set of lines is about to be asked for. */
	fun begin(family: TomTomFamily): Turn {
		val turn = Turn(made.incrementAndGet(), family, tomtom?.held)
		turns[turn.number] = turn
		return turn
	}

	/** The lines are gone from the map: an answer that still comes is not counted. */
	fun end(turn: Turn) {
		turns.remove(turn.number)
	}

	/** What became of the lines: the next ones come from where the tiles are. */
	fun settled(turn: Turn) {
		val tomtom = tomtom ?: return
		val with = turn.with ?: return
		if (turn.good.get() > 0) {
			tomtom.accepted(TomTom.Service.MAP, turn.family, with)
		} else if (turn.isRefused) {
			tomtom.refused(TomTom.Service.MAP, turn.family, turn.failure == State.USED_UP, with)
		}
	}

	/** Why the lines did not come. A key that this service refuses can be one for TomTom's other, which only gives no more for now. */
	fun failureOf(turn: Turn): State? =
		if (turn.failure == State.KEY_REFUSED && tomtom?.isTired(TomTom.Service.MAP, turn.family.other) == true) State.USED_UP else turn.failure

	/** The address of the tiles as the engine gets it: without the key, and with the turn. */
	fun address(turn: Turn): String =
		tomtom?.server.orEmpty() + turn.family.tiles + "?" + turn.family.withTiles.joinToString("") { "${it.first}=${it.second}&" } + TURN + "=" + turn.number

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
			val address = asked.url.newBuilder().removeAllQueryParameters(TURN).addQueryParameter("key", (turn?.with ?: tomtom?.held)?.key.orEmpty()).build()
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
			if (response.code in NOT_HERE) {
				turn?.isRefused = true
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

	/** The key is none for this service, or the service is not there. The last one is TomTom's own word for that. */
	private val NOT_HERE = setOf(400, UNAUTHORISED, FORBIDDEN, 404, 410, TOO_MANY, 596)
}
