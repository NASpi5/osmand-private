package net.osmand.plus.mine.transit

import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * A railway station as two services know it: National Rail its trains, and [base] all the rest. Both are asked at once, and what one of them
 * tells is there before the other has answered. [base]: null where nobody else is asked. [say]: what is to be read if National Rail does not answer; null
 * if that is not worth a word.
 */
internal class StopsWithTrains(private val base: StopSource?, private val trains: RailStops, private val say: (IOException) -> Notice?) : StopSource {

	private val asking = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }

	/** What was told of a station lately: it stays until the newer answers are there, the one of the Tube and the one of the trains. */
	private val known = Kept<Both>(8, LATELY_MS)

	override val service: TransitService get() = (base ?: trains).service

	override val restMillis: Long get() = (base ?: trains).restMillis

	@Throws(IOException::class)
	override fun board(place: BoardPlace, tell: (Board) -> Unit) {
		val key = "${place.latLon.latitude}/${place.latLon.longitude}/${place.name}"
		val both = Both(tell, known.find(key))
		known.put(key, both)
		val question = asking.submit {
			try {
				trains.board(place) { both.hearOfTrains(it) }
			} catch (e: IOException) {
				both.hearNoTrains(e)
			}
		}
		val failure = try {
			// The letters of a railway station say nothing to anybody else
			base?.board(if (trains.isStation(place.stopId)) place.copy(stopId = null) else place, both::hear)
			null
		} catch (e: IOException) {
			e
		}
		try {
			question.get()
		} catch (e: ExecutionException) {
			throw IOException(e.cause)
		}
		if (!both.hasTold) {
			throw failure ?: both.failure ?: return tell(Board.NONE)
		}
	}

	/** What the two have told so far. */
	private inner class Both(private val tell: (Board) -> Unit, before: Both?) {

		@Volatile
		private var board: Board? = before?.board
		@Volatile
		private var ofTrains: Board? = before?.ofTrains
		@Volatile
		var failure: IOException? = null
			private set
		@Volatile
		var hasTold = false
			private set

		@Synchronized
		fun hear(told: Board) {
			board = told
			tellOn()
		}

		@Synchronized
		fun hearOfTrains(told: Board) {
			ofTrains = told
			tellOn()
		}

		@Synchronized
		fun hearNoTrains(error: IOException) {
			failure = error
			tellOn()
		}

		private fun tellOn() {
			tell(together() ?: return)
			hasTold = true
		}

		/** Trains by who knows more of them: those of London that are run like the Tube are TfL's. Null as long as neither of them knows the station. */
		private fun together(): Board? {
			val base = board
			val rail = ofTrains?.takeIf { it.stopName != null }
			val word = failure?.let(say)
			if (base?.stopName == null) {
				return rail?.with(word)
			}
			if (rail == null) {
				return base.with(word)
			}
			val own = base.lines.filter { it.mode in LIKE_THE_TUBE }.map { it.mode }.toSet()
			fun isOwn(company: String?) = COMPANIES[company].let { it != null && it in own }
			val rows = base.rows.filter { it.line.mode != RailStops.RAIL } + rail.rows.filter { !isOwn(it.line.lineId) }
			val lines = (base.lines + rail.lines.filter { line -> !isOwn(line.id) && base.lines.none { it.id == line.id || it.shortName == line.shortName } }).sortedWith(TflStops.LINE_ORDER)
			return Board(base.stopName, base.indicator, rows.sortedBy { it.departures.first().at }, lines, (base.notices + rail.notices).distinctBy { it.title to it.text }).with(word)
		}

		private fun Board.with(word: Notice?): Board = copy(notices = (notices + listOfNotNull(word)).sortedByDescending { it.weight })
	}

	override fun departures(line: LineAtStop): List<Departure>? = of(line)?.departures(line)

	override fun knowsRun(line: LineAtStop, departure: Departure): Boolean = of(line)?.knowsRun(line, departure) == true

	@Throws(IOException::class)
	override fun run(line: LineAtStop, departure: Departure, tell: (Run) -> Unit) {
		of(line)?.run(line, departure, tell)
	}

	/** Whose line that is. The rows of the board say it themselves. */
	private fun of(line: LineAtStop): StopSource? = if (trains.knows(line)) trains else base

	private companion object {
		const val LATELY_MS = 180_000L
		val LIKE_THE_TUBE = setOf("overground", "elizabeth-line")
		/** As National Rail calls them, and as TfL does. */
		val COMPANIES = mapOf("london-overground" to "overground", "elizabeth-line" to "elizabeth-line")
	}
}
