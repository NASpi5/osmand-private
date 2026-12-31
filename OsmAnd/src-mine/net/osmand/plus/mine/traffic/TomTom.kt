package net.osmand.plus.mine.traffic

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.PLAIN_CLIENT_NAME
import net.osmand.plus.mine.isShutOut
import net.osmand.plus.mine.patience
import net.osmand.util.MapUtils
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** TomTom said no, or something that is no answer. [reason]: its own word for it, if there is one. */
internal class TomTomException(val code: Int, val reason: String) : IOException("$code $reason".trim()) {

	/** The way that was asked about is none that it knows. */
	val isWayUnknown: Boolean get() = reason in NO_WAY

	/** Neither the key nor the question is wrong: more are of no use for now. */
	val isUsedUp: Boolean get() = code == TOO_MANY

	/** The service is not there for this key, or not at all. */
	val isRefused: Boolean get() = code in REFUSED

	private companion object {
		const val TOO_MANY = 429
		/** The last one is TomTom's own: no such service. */
		val REFUSED = setOf(401, 403, 404, 410, 596)
		val NO_WAY = setOf("MAP_MATCHING_FAILURE", "NO_ROUTE_FOUND", "CANNOT_RESTORE_BASEROUTE")
	}
}

/**
 * TomTom knows how fast the cars go on each road, and tells it to whoever has a key of their own, which costs nothing. The owner of the phone types theirs in, from the layers sheet
 * or our settings page. It is kept on the phone, goes to TomTom alone, and is in no log. Without a key TomTom hears nothing.
 *
 * It gives two things: pieces of the map with the traffic on them ([net.osmand.plus.mine.engine.Traffic]), and how long a way takes ([TrafficTimes]). For each there are two services
 * ([TomTomFamily]), and nobody says which of them a key is for: the one that takes it is remembered.
 */
class TomTom(private val app: OsmandApplication) {

	/** How it stands with the key, for who has typed it. */
	enum class State { OFF, CHECKING, ON, MAP_ONLY, TIMES_ONLY, KEY_REFUSED, USED_UP, NO_CONNECTION, NO_ANSWER }

	/** What it is asked for. */
	internal enum class Service(val remembered: String) { MAP("map_family"), TIMES("times_family") }

	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
	private val main = Handler(Looper.getMainLooper())
	private val background by lazy { Executors.newSingleThreadExecutor { Thread(it, "TomTom") } }
	private val reader = TrafficReader()

	/** A key, and the how-manieth it is since the app began: what comes of a question with the last one says nothing of the one that is there now. */
	internal class Held(val key: String, val number: Int)

	@Volatile
	internal var held = Held(preferences.getString(KEY, null).orEmpty(), 0)
		private set
	private val key: String get() = held.key

	/** Another in place of TomTom's: only the test writes one, which has a server of its own. */
	internal val server: String get() = preferences.getString(SERVER_KEY, null) ?: SERVER

	/** The key that was there before, until it is known that the new one is good. */
	private var before: String? = null

	/** Until when a service is not asked: it has said that the key is none for it, or that it gives no more for now. */
	private val silent = HashMap<Pair<Service, TomTomFamily>, Long>()

	/** The key is none for these. */
	private val refusing = HashSet<Pair<Service, TomTomFamily>>()

	/** When one last said that it gives no more for now. */
	private val tired = HashMap<Pair<Service, TomTomFamily>, Long>()

	/** The next question goes out then. */
	private var turn = 0L

	var state by mutableStateOf(if (key.isEmpty()) State.OFF else State.ON)
		private set

	val hasKey: Boolean get() = key.isNotEmpty()

	/** There is a key now, or none any more, or it is not to be used for driving times. */
	var onChange: () -> Unit = {}

	/** Driving times go by the traffic. TomTom gets where each drive that is planned or under way begins, ends and goes along. */
	var givesTimes: Boolean = preferences.getBoolean(TIMES, true)
		set(value) {
			field = value
			preferences.edit().putBoolean(TIMES, value).apply()
			onChange()
		}

	/** It can be asked how long a way takes. */
	internal val canTell: Boolean
		get() = hasKey && givesTimes && state != State.CHECKING && families(Service.TIMES).isNotEmpty() && app.settings.isInternetConnectionAvailable(true)

	/** A key as it was [typed]. The answers to two first questions tell what it is good for. */
	fun set(typed: String) {
		// A key is letters and digits: what else came along with a paste is not part of it
		val clean = typed.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
		before = before ?: key
		put(clean.ifEmpty { key })
		state = if (hasKey) State.CHECKING else State.OFF
		if (hasKey) {
			val asked = held
			background.execute { check(asked) }
		}
	}

	/** What was [set] last does not count, unless it is known to be good: the key is there again that was there before, or none. */
	fun takeBack() {
		val key = before ?: return
		before = null
		put(key)
		state = if (hasKey) State.ON else State.OFF
		onChange()
	}

	/** Whoever typed the last key does not see any more what comes of it. If there was one before, that is worth more than one that is refused, or is still being tried. */
	fun endTrial() {
		if (!before.isNullOrEmpty() && (state == State.CHECKING || state == State.KEY_REFUSED)) {
			takeBack()
		}
	}

	/** It is off the phone from then on, and nothing is asked any more. */
	fun removeKey() {
		before = null
		put("")
		state = State.OFF
		onChange()
	}

	private fun put(key: String) {
		held = Held(key, held.number + 1)
		synchronized(silent) {
			silent.clear()
			refusing.clear()
			tired.clear()
		}
		preferences.edit().apply {
			if (key.isEmpty()) remove(KEY) else putString(KEY, key)
			Service.values().forEach { remove(it.remembered) }
		}.apply()
	}

	private fun check(asked: Held) {
		val times = failureOf { ways(SOME_WAY) }
		val map = failureOf { tryMap() }
		LOG.info("TomTom: the key was tried, driving times: ${told(times, Service.TIMES)}, map: ${told(map, Service.MAP)}")
		val next = when {
			times == null || map == null -> goodFor()
			listOf(times, map).any { (it as? TomTomException)?.isUsedUp == true } -> State.USED_UP
			listOf(times, map).all { (it as? TomTomException)?.isRefused == true } -> State.KEY_REFUSED
			listOf(times, map).any { it is TomTomException || it?.isShutOut(app) == true } -> State.NO_ANSWER
			else -> State.NO_CONNECTION
		}
		main.post {
			if (asked === held && hasKey) {
				state = next
				if (next in GOOD) {
					before = null
				}
				onChange()
			}
		}
	}

	/** What the key is good for, as far as the services have said that it is not. */
	private fun goodFor(): State = synchronized(silent) {
		val (map, times) = listOf(Service.MAP, Service.TIMES).map { service -> TomTomFamily.values().any { (service to it) !in refusing } }
		if (map && times) State.ON else if (map) State.MAP_ONLY else if (times) State.TIMES_ONLY else State.KEY_REFUSED
	}

	/** A service has said yes or no since the key was typed: a key can be taken back at TomTom, too. */
	private fun judge() {
		val asked = held
		val next = goodFor()
		main.post {
			if (asked === held && hasKey && state != State.CHECKING && state != next) {
				state = next
			}
		}
	}

	private fun failureOf(question: () -> Unit): IOException? = try {
		question()
		null
	} catch (e: IOException) {
		e
	}

	private fun told(failure: IOException?, service: Service): String = when (failure) {
		null -> "given by " + families(service).firstOrNull()
		is TomTomException -> "refused, ${failure.message}"
		else -> failure.javaClass.simpleName
	}

	/** Those of a service that can be asked now, the one first that took the key the last time. */
	internal fun families(service: Service): List<TomTomFamily> {
		val first = preferences.getString(service.remembered, null)?.let { name -> TomTomFamily.values().firstOrNull { it.name == name } } ?: TomTomFamily.ORBIS
		val now = SystemClock.elapsedRealtime()
		return synchronized(silent) { listOf(first, first.other).filter { now >= (silent[service to it] ?: 0L) } }
	}

	/** One that has said that it gives no more for now, but not that the key is none for it. */
	internal fun isTired(service: Service, family: TomTomFamily): Boolean = synchronized(silent) {
		val one = service to family
		SystemClock.elapsedRealtime() < (silent[one] ?: 0L) && one !in refusing
	}

	/** [with]: the key that was sent. */
	internal fun accepted(service: Service, family: TomTomFamily, with: Held) {
		if (with !== held) {
			return
		}
		synchronized(silent) { refusing.remove(service to family) }
		if (preferences.getString(service.remembered, null) != family.name) {
			preferences.edit().putString(service.remembered, family.name).apply()
		}
		main.post {
			// Not while it is tried, when it can still be taken back. One that could not be tried when it was typed is good after all
			if (with === held && state != State.CHECKING) {
				before = null
			}
		}
		judge()
	}

	/** Not for ever: the service can have been wrong about a key. [isForNow]: it only has had enough. That can be for the second, or for the month. */
	internal fun refused(service: Service, family: TomTomFamily, isForNow: Boolean, with: Held) {
		if (with !== held) {
			return
		}
		val now = SystemClock.elapsedRealtime()
		val one = service to family
		synchronized(silent) {
			val isShort = isForNow && tired.put(one, now).let { it == null || now - it > TIRED_MS }
			silent[one] = now + if (isShort) SHORT_MS else REFUSED_MS
			if (!isForNow) {
				refusing.add(one)
			}
		}
		if (!isForNow) {
			judge()
		}
	}

	/** The way that was asked about, with its times, and then a faster one, if that was asked for and there is one. Not on the main thread. */
	@Throws(IOException::class)
	internal fun ways(question: TrafficQuestion): List<ToldWay> {
		val with = held
		var failure: IOException = IOException("TomTom is off")
		for (family in families(Service.TIMES)) {
			for (isLoose in listOf(false, true)) {
				try {
					val told = reader.read(ask(family, question, isLoose, with))
					accepted(Service.TIMES, family, with)
					return told
				} catch (e: JSONException) {
					failure = TomTomException(HttpURLConnection.HTTP_OK, "is no way")
				} catch (e: TomTomException) {
					failure = e
					if (e.isRefused || e.isUsedUp) {
						refused(Service.TIMES, family, e.isUsedUp, with)
					}
					if (e.isUsedUp || e.code >= HttpURLConnection.HTTP_INTERNAL_ERROR && !e.isRefused) {
						throw e
					}
				}
				// The same more freely, where the way is not on its map as it is on ours
				if ((failure as? TomTomException)?.isWayUnknown != true || question.body == null) {
					break
				}
			}
		}
		throw failure
	}

	private fun ask(family: TomTomFamily, question: TrafficQuestion, isLoose: Boolean, with: Held): JSONObject {
		val asked = question.asked(family, isLoose).joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }
		val answer = send("$server${family.routes.replace("{places}", question.places)}?$asked&key=${with.key}", question.body)
		return JSONObject(String(answer, Charsets.UTF_8))
	}

	/** A piece of the map, to see whether the key is good for those. */
	private fun tryMap() {
		val with = held
		var failure: IOException = IOException("TomTom is off")
		for (family in families(Service.MAP)) {
			val x = MapUtils.getTileNumberX(MAP_ZOOM.toFloat(), SOME_WAY.way.first().longitude).toInt()
			val y = MapUtils.getTileNumberY(MAP_ZOOM.toFloat(), SOME_WAY.way.first().latitude).toInt()
			val piece = family.tiles.replace("{z}", MAP_ZOOM.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())
			val asked = family.withTiles.joinToString("") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}&" }
			try {
				send("$server$piece?${asked}key=${with.key}", null)
				accepted(Service.MAP, family, with)
				return
			} catch (e: TomTomException) {
				failure = e
				if (e.isRefused || e.isUsedUp) {
					refused(Service.MAP, family, e.isUsedUp, with)
				}
			}
		}
		throw failure
	}

	/** What the address answers. It has the key in it: it goes into no log and no exception. */
	private fun send(address: String, body: String?): ByteArray {
		waitTurn()
		val connection = URL(address).openConnection() as HttpURLConnection
		// The key goes where it was meant to go, and nowhere that sends it on
		connection.instanceFollowRedirects = false
		connection.connectTimeout = patience(CONNECT_MS)
		connection.readTimeout = patience(ANSWER_MS)
		connection.setRequestProperty("User-Agent", PLAIN_CLIENT_NAME)
		if (body != null) {
			val bytes = body.toByteArray()
			connection.doOutput = true
			connection.setRequestProperty("Content-Type", "application/json")
			connection.setFixedLengthStreamingMode(bytes.size)
			connection.outputStream.use { it.write(bytes) }
			app.onlineDoor.sent.add(connection.url, body)
		}
		val code = connection.responseCode
		if (code != HttpURLConnection.HTTP_OK) {
			throw TomTomException(code, reasonOf(connection.errorStream?.use { it.readBytes() }))
		}
		return connection.inputStream.use { it.readBytes() }
	}

	/** Its word for what went wrong, such as NO_ROUTE_FOUND. What else it says can name places. */
	private fun reasonOf(answer: ByteArray?): String = try {
		val told = JSONObject(String(answer ?: ByteArray(0), Charsets.UTF_8))
		(told.optJSONObject("detailedError")?.optString("code") ?: told.optJSONObject("error")?.optString("code")).orEmpty().filter { it.isLetter() || it == '_' }.take(MOST_REASON)
	} catch (e: JSONException) {
		""
	}

	private fun waitTurn() {
		val now = SystemClock.elapsedRealtime()
		val at = synchronized(this) { maxOf(now, turn).also { turn = it + GAP_MS } }
		if (at > now) {
			SystemClock.sleep(at - now)
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TomTom::class.java)
		/** Where one gets a key. */
		const val KEYS = "https://my.tomtom.com/"
		private const val SERVER = "https://api.tomtom.com"
		internal const val PREFERENCES = "mapsand_traffic"
		private const val KEY = "key"
		private const val TIMES = "times"
		private const val SERVER_KEY = "server"
		/** What a key is tried with: a few streets in the middle of London. */
		private val SOME_WAY = TrafficQuestion(listOf(LatLon(51.50809, -0.12756), LatLon(51.51123, -0.11981)))
		private const val MAP_ZOOM = 12
		/** With one of these the key stays. */
		private val GOOD = setOf(State.ON, State.MAP_ONLY, State.TIMES_ONLY, State.USED_UP)
		private const val REFUSED_MS = 15 * 60_000L
		private const val SHORT_MS = 60_000L
		/** Again within this time: it is not for the second. */
		private const val TIRED_MS = 10 * 60_000L
		private const val GAP_MS = 220L
		private const val CONNECT_MS = 8_000
		private const val ANSWER_MS = 15_000
		private const val MOST_REASON = 40
	}
}
