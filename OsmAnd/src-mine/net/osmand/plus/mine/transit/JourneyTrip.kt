package net.osmand.plus.mine.transit

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.util.MapUtils
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * The journey by public transport that somebody is on. It knows step by step what there is to do next, by where the phone is and below the ground by the clock,
 * and asks how the buses and the trains ahead of one go. That goes on while the app is not on the screen, for [JourneyService] keeps it alive. There
 * [JourneyNotice] tells the steps, and over the map [FollowSheet] does.
 */
class JourneyTrip(private val app: OsmandApplication, private val sources: TransitSources) {

	/** Where it goes, and who planned it. */
	private class Goal(val place: LatLon, val source: JourneySource, val wish: TransitWish) {
		val frequent = if (source.stops.service == TransitService.TRANSITOUS) FREQUENT_ANYWHERE else FREQUENT
	}

	/** The [journey] as it is known by now, and how far one is on it. [hitch]: what stands in the way, and at which part of it. */
	class Step(val journey: Journey, val progress: Progress, val hitch: Pair<Hitch, Int>?) {
		/** There is something else to do than [before]. */
		fun isNew(before: Step?): Boolean = before == null || !progress.isAs(before.progress) || hitch != before.hitch
	}

	/** Null while nobody is on one. */
	var step by mutableStateOf<Step?>(null)
		private set
	var from by mutableStateOf("")
		private set
	var to by mutableStateOf("")
		private set

	/** What the clock says: how many minutes are left is counted from it. */
	var now by mutableLongStateOf(System.currentTimeMillis())
		private set

	/** When somebody last told how what is ahead goes. */
	var askedAt by mutableLongStateOf(0L)
		private set

	/** Another way is looked for. */
	var isSearching by mutableStateOf(false)
		private set

	/** Told when there is something else to do, when it is another journey, and when nobody is on one any more. */
	var onStep: () -> Unit = {}

	/** Where it goes to. */
	val end: LatLon? get() = goal?.place

	/** Who planned it. */
	internal val source: JourneySource? get() = goal?.source

	val isOn: Boolean get() = followed != null

	private val main = Handler(Looper.getMainLooper())

	/** One works out what there is to do, the other asks: that takes seconds. */
	private val looker by lazy { Executors.newSingleThreadExecutor() }
	private val asker by lazy { Executors.newSingleThreadExecutor() }
	private val notice by lazy { JourneyNotice(app, this) }
	private var service: JourneyService? = null

	private var followed: FollowedJourney? = null
	private var over: JourneyEnd? = null
	private var goal: Goal? = null

	/** Where the phone was last, as the service has it. */
	private var fix: Fix? = null

	/** The one that is asked about just now. */
	private var asking: FollowedJourney? = null
	private var askAt = 0L
	private var laterAskedAt = 0L

	/** Somebody drives to the station, or from it, and OsmAnd tells them the way. */
	private var isLed = false

	private val tick = object : Runnable {
		override fun run() {
			main.postDelayed(this, TICK_MS)
			look()
		}
	}

	/**
	 * Sets off on that [journey], in place of the one before. [due]: what is known already of what leaves first, [place]: where it goes to, [source]: who planned
	 * it and [wish]: how.
	 */
	internal fun begin(journey: Journey, due: List<Departure>, from: String, to: String, place: LatLon, source: JourneySource, wish: TransitWish) {
		end()
		val goal = Goal(place, source, wish)
		this.goal = goal
		this.from = from
		this.to = to
		fix = null
		LOG.info("Journey: it begins, ${journey.rides} rides, ${journey.minutes} min")
		follow(journey, goal, 0, false)
		followed?.let { followed ->
			followed.ride?.takeIf { sources.of(journey.legs[it], source).source.service != TransitService.NATIONAL_RAIL }?.let { followed.hear(it, due, now) }
			step = Step(followed.journey, followed.progress, followed.hitch)
		}
		JourneyService.start(app)
		tick.run()
	}

	/** Nobody is on it any more. */
	fun end() {
		if (followed == null) {
			return
		}
		LOG.info("Journey: it ends, at ${step?.progress?.doing} ${step?.progress?.index}")
		main.removeCallbacks(tick)
		followed = null
		over = null
		goal = null
		step = null
		isSearching = false
		service?.end()
		service = null
		notice.end()
		onStep()
	}

	private fun follow(journey: Journey, goal: Goal, index: Int, isAboard: Boolean) {
		// What is known of its trains already holds until there is more
		val known = (journey.plan ?: journey).legs.map { if (it.isWalk) null else sources.trainOf(it, isAsking = false) }
		val next = FollowedJourney(journey, goal.frequent, known, index, isAboard)
		followed = next
		over = JourneyEnd(next.journey, goal.frequent)
		now = System.currentTimeMillis()
		step = Step(next.journey, next.progress, next.hitch)
		isSearching = false
		askedAt = now
		askAt = 0
		laterAskedAt = 0
	}

	/** The service runs, and wants to have the notification that it stands for. */
	internal fun attach(service: JourneyService) {
		this.service = service
		service.follow(restsUntil())
	}

	internal fun notification() = notice.build()

	/** Where the phone is by now. */
	internal fun hear(place: Location) {
		fix = Fix(LatLon(place.latitude, place.longitude), place.accuracy, System.currentTimeMillis())
	}

	/** Works out where one is by now, and what there is to do there. */
	internal fun look() {
		val followed = followed ?: return
		if (giveWay()) {
			return
		}
		val now = System.currentTimeMillis()
		val here = place(now)
		looker.execute {
			val progress = followed.update(now, here)
			val next = Step(followed.journey, progress, followed.hitch)
			main.post {
				if (this.followed === followed) {
					hear(followed, next)
				}
			}
		}
	}

	/** While OsmAnd leads somebody along a route they are on no journey any more, unless that is the way to its station or from it. True if it is over with that. */
	fun giveWay(): Boolean {
		val isFollowing = app.routingHelper.isFollowingMode
		isLed = isFollowing && (isLed || step?.let { isWayOf(it.journey.legs[it.progress.index]) } == true)
		if (followed == null || !isFollowing || isLed) {
			return false
		}
		end()
		return true
	}

	/** OsmAnd leads to where that part of the journey goes by car. */
	private fun isWayOf(leg: Leg): Boolean {
		val to = app.routingHelper.finalLocation ?: return false
		return leg.isDriven && leg.to.place.let { it == null || MapUtils.getDistance(it, to) < AT_STATION_M }
	}

	/** Another way from here, or from where one gets off: the one that is there first takes the place of this one. */
	fun searchAnew() {
		val followed = followed ?: return
		val goal = goal ?: return
		if (isSearching) {
			return
		}
		isSearching = true
		val now = System.currentTimeMillis()
		val here = place(now)?.place
		// Where no stop is near the end none will be there for this one either, and none near the start as long as one has not come to the first. Not for who is in the last taxi already: it
		// is not to turn round
		val legs = followed.journey.legs
		val ride = followed.ride
		val isToDrive = ride != null && (followed.progress.index until ride).any { legs[it].isDriven }
		val driven = if (isToDrive) followed.journey.driven else followed.journey.driven - TripEnd.START
		val wish = if (ride != null && TripEnd.DESTINATION in driven) goal.wish.copy(driven = driven) else goal.wish
		asker.execute {
			val found = runCatching { OtherWay(goal.source, goal.place, wish) { sources.withTrains(it) { true } }.find(followed, here, now) }
			main.post {
				if (this.followed === followed) {
					isSearching = false
					val way = found.getOrNull()
					LOG.info("Journey: another way, " + (way?.let { "${it.journey.rides} rides, ${it.journey.minutes} min" } ?: found.exceptionOrNull()?.let(::nameOf) ?: "there is none"))
					if (way == null) {
						app.showShortToastMessage(if (found.isFailure) R.string.mine_transit_failed else R.string.mine_follow_none)
					} else {
						follow(way.journey, goal, way.index, way.isAboard)
						onStep()
						look()
					}
				}
			}
		}
	}

	/** What leaves after the bus or the train of that part, as far as it is known. */
	fun after(index: Int): List<Departure> = followed?.after(index).orEmpty()

	/** By the service, which knows it with the screen off too, or as the map has it. */
	private fun place(now: Long): Fix? {
		val heard = fix
		val shown = if (app.settings.MAP_ACTIVITY_ENABLED) app.locationProvider.lastKnownLocation else null
		return if (shown == null || heard != null && now - heard.at < SILENT_MS) heard else Fix(LatLon(shown.latitude, shown.longitude), shown.accuracy, minOf(now, shown.time))
	}

	private fun hear(followed: FollowedJourney, next: Step) {
		val isNew = next.isNew(step)
		val progress = next.progress
		now = System.currentTimeMillis()
		step = next
		if (isNew) {
			LOG.info("Journey: ${progress.doing} ${progress.index}" + (if (progress.isByClock) ", by the clock" else "") + (next.hitch?.let { ", ${it.first} ${it.second}" } ?: ""))
		}
		if (over?.isOver(now, next.journey, progress, next.hitch, followed.ride, isNew) == true) {
			return end()
		}
		service?.let {
			// Without it nobody would take the notification away again
			notice.refresh()
			it.follow(restsUntil())
		}
		if (isNew) {
			onStep()
		}
		ask(followed)
	}

	/** Before it begins, and while one waits for the first train of the morning, there is nothing to be seen, and the phone may sleep until then. 0: it is under way. */
	private fun restsUntil(): Long {
		val step = step ?: return 0
		val progress = step.progress
		val legs = step.journey.legs
		val now = System.currentTimeMillis()
		val isBefore = legs.take(progress.index).all { it.isStep } && (progress.doing == Doing.LEAVE || progress.doing == Doing.WAIT)
		val next = when {
			isBefore -> step.journey.start.at.time
			// By how long that wait is in all: shortly before the train the phone is to wake up, and not an hour before
			progress.doing == Doing.WAIT && !progress.isAstray && !progress.isLeft ->
				legs[progress.index].from.at.time.takeIf { progress.index > 0 && it - legs[progress.index - 1].to.at.time > LONG_WAIT_MS }
			else -> null
		}
		return next?.minus(NEAR_MS)?.takeIf { it > now } ?: 0
	}

	/** How it goes on from here, asked for again and again: the nearer that is the more often. */
	private fun ask(followed: FollowedJourney) {
		val goal = goal ?: return
		if (asking != null || isSearching || now < askAt || followed.ride == null) {
			return
		}
		asking = followed
		asker.execute {
			var isHeard = false
			val answer = runCatching {
				followed.ride?.let { index ->
					isHeard = askAfter(followed, goal, index)
					askAhead(followed, goal, index)
				}
			}
			main.post {
				asking = null
				if (this.followed === followed) {
					val error = answer.exceptionOrNull()
					askAt = System.currentTimeMillis() + if (error is SourceException && error.isBusy) BUSY_MS else restOf(followed, goal)
					if (isHeard) {
						askedAt = System.currentTimeMillis()
					}
					if (error != null) {
						LOG.info("Journey: no news of it, ${nameOf(error)}")
					}
					look()
				}
			}
		}
	}

	/** The rides after the one at [index] are asked for less often, and only if one could miss them. */
	@Throws(IOException::class)
	private fun askAhead(followed: FollowedJourney, goal: Goal, index: Int) {
		val now = System.currentTimeMillis()
		if (now - laterAskedAt > LATER_REST_MS) {
			laterAskedAt = now
			val legs = followed.journey.legs
			for (later in index + 1..legs.lastIndex) {
				if (!legs[later].isWalk && legs[later].mode !in goal.frequent && legs[later].from.at.time - now < AHEAD_MS) {
					askAfter(followed, goal, later)
				}
			}
		}
	}

	/** Whether anybody had something to say of that ride. */
	@Throws(IOException::class)
	private fun askAfter(followed: FollowedJourney, goal: Goal, index: Int): Boolean {
		val ride = followed.journey.legs[index]
		val of = sources.of(ride, goal.source)
		if (of.source.service == TransitService.NATIONAL_RAIL) {
			val news = sources.askTrain(ride) ?: return false
			followed.hear(index, news)
			return true
		}
		val counted = followed.countedOn(index)
		// Transitous has each of its buses and trains by a number of its own, live or not. TfL has to be asked first what leaves there
		val isKnown = followed.isBegun(index) || of.source.service == TransitService.TRANSITOUS && counted.run != null
		val due = if (isKnown) null else of.source.departures(of.line)
		val next = if (isKnown) counted else followed.hear(index, due.orEmpty(), System.currentTimeMillis())
		if (next == null || !of.source.knowsRun(of.line, next)) {
			return due != null
		}
		var isHeard = due != null
		of.source.run(of.line, next) {
			isHeard = true
			followed.hear(index, next, it)
		}
		return isHeard
	}

	private fun restOf(followed: FollowedJourney, goal: Goal): Long {
		val index = followed.ride ?: return FAR_MS
		val ride = followed.journey.legs[index]
		val until = ride.from.at.time - System.currentTimeMillis()
		return if (followed.isBegun(index) || until < SOON_MS) max(NEAR_REST_MS, sources.of(ride, goal.source).source.restMillis) else if (until < LATER_MS) LATER_REST_MS else FAR_MS
	}

	/** The words of other errors can hold the address, and with it the stops. */
	private fun nameOf(error: Throwable): String = (error as? SourceException)?.message ?: error.javaClass.simpleName

	private companion object {
		val LOG = PlatformUtil.getLog(JourneyTrip::class.java)
		const val TICK_MS = 5_000L
		/** As long after a fix of the service the one of the map is not better. */
		const val SILENT_MS = 15_000L
		/** So long before one has to go the phone looks where it is. */
		const val NEAR_MS = 15 * 60_000L
		const val LONG_WAIT_MS = 60 * 60_000L
		/** So near to a station its car park may be. */
		const val AT_STATION_M = 1000.0
		const val NEAR_REST_MS = 30_000L
		const val LATER_REST_MS = 120_000L
		const val FAR_MS = 300_000L
		const val BUSY_MS = 120_000L
		const val SOON_MS = 20 * 60_000L
		const val LATER_MS = 45 * 60_000L
		/** National Rail knows nothing of what leaves later than that. */
		const val AHEAD_MS = 2 * 3600_000L
	}
}
