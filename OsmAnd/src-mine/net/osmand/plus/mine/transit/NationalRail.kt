package net.osmand.plus.mine.transit

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.PLAIN_CLIENT_NAME
import net.osmand.plus.mine.isShutOut
import net.osmand.plus.mine.patience
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * National Rail knows where the trains of Great Britain are, and has that on the board of each station. It tells it to whoever has a key of their own, which costs
 * nothing (Rail Data Marketplace, "Live Departure Board"). The owner of the phone types theirs in on our settings page. It stays on the phone, goes to National Rail
 * alone, and is in no log. Without a key nothing is asked.
 *
 * National Rail wants to be named beside what it told: see [Credit].
 */
class NationalRail(private val app: OsmandApplication) : RailBoards {

	/** How it stands with the key, for the settings page. */
	enum class State { OFF, CHECKING, ON, KEY_REFUSED, TURNED_AWAY, NO_CONNECTION, NO_ANSWER }

	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
	private val main = Handler(Looper.getMainLooper())
	private val background = Executors.newSingleThreadExecutor()
	private val boards = Kept<RailBoard>(30, KEPT_MS)

	override val stations: RailStations by lazy { RailStations { app.resources.openRawResource(R.raw.mine_rail_stations).bufferedReader() } }

	private val reader by lazy { RailReader(stations) }

	internal val stops by lazy { RailStops(this) }

	@Volatile
	private var key: String = preferences.getString(KEY, null).orEmpty()

	@Volatile
	private var server: String = preferences.getString(ADDRESS, null) ?: SERVER

	/** Counts the keys and addresses: what comes of a question with the last one says nothing of this one. */
	@Volatile
	private var version = 0

	/** The key and the address that were there before, until it is known that the new ones are right. */
	private var before: Pair<String, String>? = null

	/** The next question goes out then: about one a second is what it bears. */
	private var turn = 0L

	/** The key is good for whole boards only: a subscription can be for one of the two questions. */
	@Volatile
	private var isWholeOnly = false

	/** What came of the last question. */
	var state by mutableStateOf(if (key.isEmpty()) State.OFF else State.ON)
		private set

	val isOn: Boolean get() = key.isNotEmpty()

	/** Where it is asked: the page of a subscription names its own address, which can differ. */
	val address: String get() = server

	init {
		if (isOn) {
			background.execute { stations }
		}
	}

	/** An empty [typed] key leaves the one that is there. An empty [address] is the usual one. The answer to a first question tells whether both are right. */
	fun set(typed: String, address: String) {
		before = before ?: (key to server)
		// What else came along with a paste is not part of it
		val clean = typed.filter { it in '!'..'~' }
		put(clean.ifEmpty { key }, baseOf(address).ifEmpty { SERVER })
		state = if (isOn) State.CHECKING else State.OFF
		if (isOn) {
			background.execute {
				val answer = runCatching { told { ask("$WHOLE_BOARD/$SOME_STATION?numRows=1") } }
				LOG.info("National Rail: the key was tried, " + (answer.exceptionOrNull()?.let { (it as? SourceException)?.message ?: it.javaClass.simpleName } ?: "it is good"))
			}
		}
	}

	/** What was [set] last does not count, unless it is known to be good: the key is there again that was there before, or none. */
	fun takeBack() {
		val (key, server) = before ?: return
		before = null
		put(key, server)
		state = if (isOn) State.ON else State.OFF
	}

	/** Whoever typed the last key does not see any more what comes of it. If there was one before, that is worth more than one that is refused, or is still being tried. */
	fun endTrial() {
		if (before?.first?.isNotEmpty() == true && (state == State.CHECKING || state == State.KEY_REFUSED)) {
			takeBack()
		}
	}

	/** It is off the phone from then on, and nothing is asked any more. */
	fun removeKey() {
		before = null
		put("", server)
		state = State.OFF
	}

	private fun put(key: String, server: String) {
		version++
		this.key = key
		this.server = server
		preferences.edit().apply {
			if (key.isEmpty()) remove(KEY) else putString(KEY, key)
			if (server == SERVER) remove(ADDRESS) else putString(ADDRESS, server)
		}.apply()
		boards.clear()
		isWholeOnly = false
	}

	@Throws(IOException::class)
	override fun board(station: RailStation, to: RailStation?, offset: Int, isWhole: Boolean): RailBoard {
		val what = (if (to == null) "" else "&filterCrs=${to.code}&filterType=to") + (if (offset == 0) "" else "&timeOffset=$offset")
		val whole = "$WHOLE_BOARD/${station.code}?numRows=${RailBoards.MOST_WHOLE}&timeWindow=$WINDOW_MIN$what"
		val wanted = if (isWhole || isWholeOnly) whole else "$BOARD/${station.code}?numRows=$MOST&timeWindow=$WINDOW_MIN$what"
		return boards.get(wanted) {
			val answer = told {
				try {
					ask(wanted)
				} catch (e: SourceException) {
					if (wanted == whole || e.isBusy || e is AddressRefusedException || e.code >= HttpURLConnection.HTTP_INTERNAL_ERROR) {
						throw e
					}
					ask(whole).also { isWholeOnly = true }
				}
			}
			reader.read(answer, System.currentTimeMillis())
		}
	}

	/** The settings page hears what comes of the question. */
	private fun told(question: () -> JSONObject): JSONObject {
		val asked = version
		return try {
			question().also { tell(asked, State.ON) }
		} catch (e: IOException) {
			tell(asked, when (e) {
				is KeyRefusedException -> State.KEY_REFUSED
				is AddressRefusedException -> State.TURNED_AWAY
				is SourceException -> State.NO_ANSWER
				else -> if (e.isShutOut(app)) State.NO_ANSWER else State.NO_CONNECTION
			})
			throw e
		}
	}

	private fun ask(wanted: String): JSONObject = try {
		read(wanted)
	} catch (e: SourceException) {
		if (e.code !in PASSING) {
			throw e
		}
		SystemClock.sleep(AGAIN_MS)
		read(wanted)
	}

	private fun read(wanted: String): JSONObject {
		if (!isOn) {
			throw IOException("National Rail is off")
		}
		waitTurn()
		val connection = URL("$server/$wanted").openConnection() as HttpURLConnection
		// The key goes where it was meant to go, and nowhere that sends it on
		connection.instanceFollowRedirects = false
		connection.connectTimeout = patience(CONNECT_MS)
		connection.readTimeout = patience(ANSWER_MS)
		connection.setRequestProperty("Accept", "application/json")
		connection.setRequestProperty("User-Agent", PLAIN_CLIENT_NAME)
		connection.setRequestProperty(KEY_HEADER, key)
		val code = connection.responseCode
		if (code != HttpURLConnection.HTTP_OK) {
			// What is said of a key is no page of the web. That comes from whoever stands before the service, and keeps Tor out
			val isPage = connection.contentType?.startsWith("text/html", ignoreCase = true) == true
			connection.errorStream?.use { it.readBytes() }
			throw when {
				code == HttpURLConnection.HTTP_FORBIDDEN && isPage -> AddressRefusedException(code)
				code in REFUSED -> KeyRefusedException(code)
				else -> SourceException(code)
			}
		}
		val text = connection.inputStream.bufferedReader().use { it.readText() }
		return try {
			JSONObject(text)
		} catch (e: JSONException) {
			// A page of the web: that address has no boards
			throw SourceException(NO_BOARD)
		}
	}

	private fun waitTurn() {
		val now = SystemClock.elapsedRealtime()
		val at = synchronized(this) { maxOf(now, turn).also { turn = it + GAP_MS } }
		if (at > now) {
			SystemClock.sleep(at - now)
		}
	}

	private fun tell(asked: Int, next: State) = main.post {
		if (isOn && asked == version) {
			state = next
			if (next == State.ON) {
				before = null
			}
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(NationalRail::class.java)
		/** Where one gets a key. */
		const val KEYS = "https://raildata.org.uk/"
		/** Who it all comes from. It asks for a link to that. */
		const val SITE = "https://www.nationalrail.co.uk/"
		private const val SERVER = "https://api1.raildata.org.uk/1010-live-departure-board-dep1_2/LDBWS/api/20220120"
		private const val PREFERENCES = "mapsand_rail"
		private const val KEY = "key"
		/** Another address in place of the usual one. */
		private const val ADDRESS = "address"
		private const val KEY_HEADER = "x-apikey"
		private const val BOARD = "GetDepartureBoard"
		private const val WHOLE_BOARD = "GetDepBoardWithDetails"
		/** One that always has a train. */
		private const val SOME_STATION = "VIC"
		private const val WINDOW_MIN = 120
		private const val MOST = 100
		private const val KEPT_MS = 25_000L
		private const val GAP_MS = 1_000L
		private const val AGAIN_MS = 2_000L
		private const val CONNECT_MS = 10_000
		/** It is slow at times. */
		private const val ANSWER_MS = 25_000
		private val PASSING = setOf(429, 502, 503, 504)
		private val REFUSED = setOf(401, 403)
		private const val NO_BOARD = 404
		private val QUESTION = Regex("/Get[A-Za-z]+(/[^/]*)?$")

		/** "https://.../GetDepartureBoard/{crs}?numRows=10", as it stands on the page of a subscription, without what is the question. */
		fun baseOf(address: String): String = address.trim().substringBefore('?').trimEnd('/').replace(QUESTION, "")
	}
}
