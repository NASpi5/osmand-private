package net.osmand.plus.mine.transit

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.BackOnline
import net.osmand.plus.mine.directions.AskedTime
import net.osmand.plus.mine.directions.MapFit
import net.osmand.plus.mine.directions.ModeTabs
import net.osmand.plus.mine.directions.RouteTrouble
import net.osmand.plus.mine.directions.TimeWindow
import net.osmand.plus.mine.distanceText
import net.osmand.plus.mine.map.keptComposeView
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.mine.search.MapCover
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard
import net.osmand.plus.utils.AndroidUtils
import net.osmand.util.MapUtils
import java.io.IOException
import java.util.Date
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * A way to go: the journeys that take the same lines from the same stops, at several times. One row, as in Google Maps. [frequent]: what goes so often there that
 * nobody minds which one it is.
 */
class Choice(journeys: List<Journey>, private val frequent: Set<String>) {

	@Volatile
	var journeys = journeys
		private set

	/** The next of them: see [keepUp]. */
	var journey by mutableStateOf(journeys.firstOrNull { !it.isBroken } ?: journeys.first())
		private set

	/** What somebody has told of those that leave next, besides what the journeys have. Not every service does. */
	private var heard = emptyList<Departure>()

	/** What leaves next for the first ride, soonest first: as the journeys have it, until more is known. */
	var departures by mutableStateOf(known())
		private set

	/** Who told of those, if it was not the service that planned the journeys. */
	private var teller by mutableStateOf<TransitService?>(null)

	/** The way by a later bus or train than any that was planned, and which one that is. */
	private var later: Pair<Departure, Journey>? = null

	/** What leaves next is known, as far as anybody knows it. */
	var isHeard = false

	/** Who else than that service has told something of this way. */
	val tellers: List<TransitService> get() = listOfNotNull(teller) + journey.legs.mapNotNull { it.teller }

	/** What the service says that is [due] now. A bus that a journey counts on is held against the timetable. [teller]: who says it, if that is another one. */
	fun hear(due: List<Departure>, teller: TransitService?) {
		if (due.isEmpty()) {
			return
		}
		this.teller = teller
		heard = due
		departures = known()
		// The way by a later one is as late as that is by now
		later?.takeIf { it.second === journey }?.let { (one, _) -> departures.firstOrNull { it.isSameAs(one) }?.let(::goBy) }?.let { journey = it }
	}

	private fun known(): List<Departure> {
		if (heard.isEmpty()) {
			return journeys.mapNotNull { it.firstRide?.departure }
		}
		val counted = journeys.mapNotNull { it.firstRide }.filter { it.mode == Leg.BUS }.map { it.from }
		val live = heard.map { departure ->
			val same = counted.minByOrNull { abs(it.at.time - departure.at.time) }?.takeIf { abs(it.at.time - departure.at.time) < SAME_BUS_MS }
			if (same == null) departure else departure.copy(punctuality = Punctuality.of(departure.at, same.planned), planned = same.planned)
		}
		// Nobody knows yet where a bus is that comes later than those
		val last = live.maxOf { it.at.time }
		return live + journeys.mapNotNull { it.firstRide }.filter { it.from.at.time > last + SAME_BUS_MS }
			.map { if (it.teller == null) it.departure.copy(punctuality = Punctuality.PLANNED) else it.departure }
	}

	/** The same way as it was known [before] the service was asked anew: what was told of it holds until there is more. */
	fun takeOver(before: Choice) = hear(before.heard, before.teller)

	/** One of its journeys as it is by now. */
	fun renew(before: Journey, newer: Journey) {
		journeys = if (journeys.any { it === before }) journeys.map { if (it === before) newer else it } else journeys + newer
		departures = known()
		if (journey === before) {
			journey = newer
		}
	}

	/** Another journey than the next one, by a bus or a train that was chosen. */
	fun turnTo(other: Journey) {
		if (other !in journeys) {
			journeys = journeys + other
			departures = known()
		}
		journey = other
	}

	/** Those that one can still catch, setting off [now]. */
	fun reachable(now: Long): List<Departure> = departures.filter { !it.isCancelled && (it.isHeld || it.at.time >= atStop(journey, now)) }

	/** The departure of the journey's first ride, as it is known by now. */
	fun first(ride: Leg): Departure = departures.filter { it.punctuality != Punctuality.PLANNED || it.isCancelled }.map { it to apart(it, ride) }.filter { it.second < SAME_BUS_MS }
		.minByOrNull { it.second }?.first ?: ride.departure

	/** What leaves after that. */
	fun after(ride: Leg): List<Departure> = first(ride).at.time.let { first -> departures.filter { !it.isCancelled && it.at.time > first + 60_000L } }

	/** By the timetable where both have it: a late train is far from where the journey had it. */
	private fun apart(departure: Departure, ride: Leg): Long {
		val planned = ride.from.planned
		return if (departure.planned != null && planned != null) abs(departure.planned.time - planned.time) else abs(departure.at.time - ride.from.at.time)
	}

	/**
	 * Goes on to the next journey once the ride of one has left for who sets off [now], or a train of it does not come. False if nothing leaves any more that
	 * one can catch.
	 */
	fun keepUp(now: Long): Boolean {
		val left = journeys.filter { next -> next.firstRide.let { it == null || it.from.isHeld || it.from.at.time >= atStop(next, now) } }
		val planned = left.firstOrNull { !it.isBroken }
		// A service plans only a few of them. Others can leave before the next of those, and buses and the Tube go on after the last
		val ride = planned?.firstRide
		val sooner = reachable(now).firstOrNull()?.takeIf { planned == null || ride != null && it.at.time < first(ride).at.time - SAME_BUS_MS }
		journey = sooner?.let(::goBy) ?: planned ?: left.firstOrNull() ?: return false
		return true
	}

	/** The way by that [departure]; null if nobody knows how it goes on from there. */
	private fun goBy(departure: Departure): Journey? = later?.takeIf { it.first == departure }?.second
		?: journeys.filter { !it.isBroken }.minByOrNull { abs(it.start.at.time - departure.at.time) }?.goingBy(departure, frequent)?.also { later = departure to it }

	private fun atStop(journey: Journey, now: Long): Long = now + journey.wayToRide - HURRY_MS

	private companion object {
		const val SAME_BUS_MS = 150_000L
		const val HURRY_MS = 60_000L
	}
}

/** How far OsmAnd's own search is: it knows the lines that are on the phone's maps, but no times. */
enum class OwnLines { LOOKED_FOR, FOUND, NONE }

/** What the card of public transport shows. [asked]: for when. */
class TransitState(private val asked: AskedTime) {
	/** Nobody plans trips there, for Transitous is switched off. */
	var isOffered by mutableStateOf(false)
	/** Transitous plans the trip, not TfL. */
	var isTransitous by mutableStateOf(false)
	/** The trip has stops on the way, which no journey is planned by. */
	var hasStops by mutableStateOf(false)
	/** No service has a journey to show, so what the phone finds itself comes under the card. Null: that is not looked for. */
	var ownLines by mutableStateOf<OwnLines?>(null)
	var loading by mutableStateOf(false)
	var choices by mutableStateOf(emptyList<Choice>())
	var trouble by mutableStateOf<RouteTrouble?>(null)
	/** The one that is on the map. */
	var selected by mutableStateOf<Choice?>(null)
	/** Its page is there in place of the list. */
	var isOpened by mutableStateOf(false)
	/** When the service was asked for what is there, by the phone's clock. */
	var askedAt by mutableLongStateOf(0L)
	val time: TripTime get() = asked.time
	/** What the clock says: how many minutes are left is counted from it. */
	var now by mutableLongStateOf(System.currentTimeMillis())
	var night by mutableStateOf(false)
	var from by mutableStateOf("")
	/** The trip sets off where the phone is. */
	var isFromHere by mutableStateOf(true)
	var to by mutableStateOf("")
}

/**
 * Trips by public transport on the directions sheet: planned by TfL around London, and elsewhere by [Transitous] unless that is
 * switched off. OsmAnd's own search knows no times, and mostly finds nothing: it has its turn where neither of them can help.
 *
 * The journeys are asked for as soon as directions are planned, so that the tab has its time beside those of the other ways to
 * travel. The card has them once the tab is chosen, and only then one is on the map.
 */
class TransitPlanner(private val activity: MapActivity, private val sources: TransitSources, private val layer: TransitLayer, private val journeyTrip: JourneyTrip,
	private val asked: AskedTime, private val timeWindow: TimeWindow, private val lastFix: LastFix, private val cover: MapCover, private val mapFit: MapFit,
	private val chooseStart: () -> Unit) : ModeTabs.TransitTime {

	/** The trip that the journeys are for. [isSure]: the phone knew where it is, or somebody has said where the trip begins. */
	private class Trip(val from: LatLon, val to: LatLon, val source: JourneySource, val isSure: Boolean) {

		/** One of its journeys, for what the clocks say at both ends. */
		@Volatile
		var sample: Journey? = null

		fun isTo(other: Trip): Boolean = source === other.source && MapUtils.getDistance(to, other.to) < MOVED_M

		fun isLike(other: Trip): Boolean = isTo(other) && MapUtils.getDistance(from, other.from) < MOVED_M
	}

	val state = TransitState(asked)

	private val app = activity.getApp()
	val options = TransitOptions(activity, ::askAnew)

	/** Two, so that a new trip does not wait for the further questions about the one before. */
	private val executor: ExecutorService = Executors.newFixedThreadPool(2)
	private val listener: ExecutorService = Executors.newSingleThreadExecutor()

	/** For the trains of the journeys. National Rail is slow at times and bears one question a second, so nothing else waits behind these. */
	private val follower: ExecutorService = Executors.newSingleThreadExecutor()

	/** The [request] whose trains it is asking after; 0: none. */
	private var followed = 0

	/** There are more journeys by now than when it began. */
	private var isFollowedAgain = false
	private val main = Handler(Looper.getMainLooper())
	private val view = lazy { keptComposeView(activity) { TransitCardUi(this) } }
	private val card by lazy { TransitCard(activity, this) }

	private var trip: Trip? = null

	/** The number of the last question. Those that ask look at it too: what nobody waits for any more needs no further one. */
	@Volatile
	private var request = 0
	private var loadedAt = 0L
	private var heardAt = 0L

	/** One of the ways could not be caught any more: there are fewer than there were. */
	private var isThin = false

	/** The service has answered that there is no journey. */
	private var isNone = false

	/** It has none, or was not to be reached: for this trip OsmAnd looks through the lines on the phone. It has done so before the phone was turned, if it still has some. */
	private var isLeftToPhone = ownLines() != null

	/** It was not to be reached: it is asked again once it can be. */
	private val backOnline = BackOnline(app, activity.lifecycle, ::loadMissed)

	/** The tab is chosen, so one of the journeys belongs on the map. */
	private var isShown = false
	private var isTicking = false

	/** Told when the page of a journey takes the place of the list, and when the list is there again. */
	var onPage: (Boolean) -> Unit = {}

	/** Told what is to be there when a ride of the journey is tapped: where that bus or train goes, and those after it. */
	var onRun: (RunPage) -> Unit = {}

	/** Told when somebody has set off: the directions are of no use any more. */
	var onSetOff: () -> Unit = {}

	/** A time that has gone with its trip takes the journeys with it all the same: see [stop] and [prepare]. */
	private val onTime = AskedTime.Listener { isAsked -> if (isAsked) askAnew() }

	init {
		asked.addListener(onTime)
	}

	/** The card for the sheet, once public transport is chosen. */
	fun card(night: Boolean): BaseCard {
		state.night = night
		state.now = System.currentTimeMillis()
		isShown = true
		prepare()
		if (isLeftToPhone && state.choices.isNotEmpty() && app.routingHelper.isRoutePlanningMode) {
			// They came while one of the phone's own lines was looked at
			takeBack()
		}
		state.ownLines = if (isPlanning) null else ownLines()
		leaveOutLeft()
		showSelected()
		if (!isTicking) {
			isTicking = true
			if (state.choices.isNotEmpty() && !state.loading && isOlderThan(FRESH_MS)) {
				// They are for when the directions were opened, and most of them were to set off just then
				load()
			}
			main.post(tick)
		}
		return card
	}

	/** Whether that card has all there is. If not, what OsmAnd finds on the phone is under it. */
	val isPlanning: Boolean get() = !state.isOffered && !isLeftToPhone

	private fun ownLines(): OwnLines? = app.transportRoutingHelper.run {
		if (isRouteBeingCalculated) OwnLines.LOOKED_FOR else routes?.let { if (it.isEmpty()) OwnLines.NONE else OwnLines.FOUND }
	}

	private fun loadMissed() {
		if (!app.routingHelper.isRoutePlanningMode) {
			// Somebody has set off by a line of the phone's own
			backOnline.follow(false)
		} else if (isShown && state.trouble != null && !state.loading) {
			load()
		}
	}

	/** Nobody online has a journey to show. What is on the phone has no times, but it leads there too. */
	private fun leaveToPhone() {
		if (isLeftToPhone) {
			return
		}
		LOG.info("Public transport: the phone looks for lines of its own")
		isLeftToPhone = true
		if (app.routingHelper.isPublicTransportMode) {
			app.transportRoutingHelper.recalculateRouteDueToSettingsChange()
			activity.mapRouteInfoMenu.updateMenu()
		}
	}

	/** The service has journeys again, or another trip is asked for: what the phone has found itself goes. But not while somebody goes by one of its lines. */
	private fun takeBack() {
		if (app.routingHelper.run { isFollowingMode || isPauseNavigation } && app.transportRoutingHelper.activeRoute != null) {
			return
		}
		if (isLeftToPhone) {
			isLeftToPhone = false
			if (app.routingHelper.isPublicTransportMode) {
				app.transportRoutingHelper.clearCurrentRoute(app.targetPointsHelper.pointToNavigate?.latLon)
			}
		}
	}

	/** Called while directions are planned, whatever the way of travel: the journeys of a trip are asked for once. */
	override fun prepare() {
		val targets = app.targetPointsHelper
		val end = targets.pointToNavigate ?: return
		val start = targets.pointToStart
		// Without a name it is a spot on the map, or OsmAnd is still looking up what is there
		state.from = if (start == null) app.getString(R.string.mine_your_location)
			else start.onlyName.ifEmpty { app.getString(R.string.mine_dropped_pin) }
		val wasFromHere = state.isFromHere
		state.isFromHere = start == null
		state.to = end.onlyName.ifEmpty { app.getString(R.string.mine_dropped_pin) }
		state.hasStops = targets.intermediatePoints.isNotEmpty()
		val from = start?.latLon ?: lastFix.get()
		val source = if (from == null) null else sources.between(from, end.latLon)
		state.isOffered = from != null && source == null
		state.isTransitous = source?.stops?.service == TransitService.TRANSITOUS
		if (source == null) {
			// OsmAnd's own lines are what there is
			isLeftToPhone = false
		}
		if (from == null || source == null) {
			val isSaid = trip == null && state.trouble != null
			if (from != null || !isSaid) {
				trip = null
				forget()
			}
			if (from == null && !isSaid) {
				state.trouble = RouteTrouble(app.getString(R.string.mine_way_no_start), app.getString(R.string.mine_transit_no_start_about),
					app.getString(R.string.mine_choose_start), act = chooseStart)
			}
			return
		}
		val next = Trip(from, end.latLon, source, isSure = start != null || hasFix)
		val before = trip
		if (before != null && before.isLike(next)) {
			// The sheet is brought up to date often: after a failure it asks again only now and then
			val isDue = if (state.choices.isEmpty()) state.trouble == null || SystemClock.elapsedRealtime() - loadedAt > (if (isNone && state.isTransitous) NONE_MS else RETRY_MS) else isOld()
			if (isDue && !state.loading) {
				load()
			}
			return
		}
		if (before != null && wasFromHere && state.isFromHere && before.isTo(next) && before.isSure) {
			// The phone is on its way. What is there is good enough until the new journeys are, and those come one a minute at most, also where there are none yet
			if (!state.loading && !state.isOpened && SystemClock.elapsedRealtime() - loadedAt > SOON_MS) {
				trip = next.also { it.sample = before.sample }
				load()
			}
			return
		}
		trip = next
		forget()
		load()
	}

	/** The phone knows where it is, and not only where it was. */
	private val hasFix: Boolean get() = app.locationProvider.lastKnownLocation != null

	/** Whether one of ours plans a trip between these places: OsmAnd's search would only cost time then. */
	fun plans(from: LatLon, to: LatLon): Boolean {
		if (app.routingHelper.run { isFollowingMode && !isRoutePlanningMode }) {
			// A trip that is on, or goes on after a new start of the app, is one by the phone's own lines
			return false
		}
		val isLeft = isLeftToPhone && trip.let { it == null || MapUtils.getDistance(it.to, to) < MOVED_M }
		return !isLeft && sources.between(from, to) != null
	}

	/** What the user was told that Transitous gets, it may have. */
	fun turnOnTransitous() {
		sources.transitous.isOn = true
		LOG.info("Public transport: Transitous is on")
		// What OsmAnd found on the phone is on the map no longer
		app.transportRoutingHelper.clearCurrentRoute(app.targetPointsHelper.pointToNavigate?.latLon)
		prepare()
		activity.mapRouteInfoMenu.updateMenu()
	}

	/** Where the journey on the map is, so the sheet can fit the map to it. */
	fun rect(): QuadRect? {
		val journey = state.selected?.journey ?: return null
		val rect = QuadRect(0.0, 0.0, 0.0, 0.0)
		for (leg in journey.legs) {
			for (point in leg.path) {
				MapUtils.insetLatLonRect(rect, point.latitude, point.longitude)
			}
		}
		trip?.let {
			MapUtils.insetLatLonRect(rect, it.from.latitude, it.from.longitude)
			MapUtils.insetLatLonRect(rect, it.to.latitude, it.to.longitude)
		}
		return if (rect.left == 0.0 && rect.right == 0.0) null else rect
	}

	/** What the quickest journey takes. */
	override val minutes: Int? get() = state.choices.filter { !it.journey.isBroken }.ifEmpty { state.choices }.minOfOrNull { it.journey.minutes }

	override val isComing: Boolean get() = state.loading

	override val hasNone: Boolean get() = isNone && state.trouble != null && state.ownLines != OwnLines.FOUND

	override val isWished: Boolean get() = !options.wish.isNone

	/** OsmAnd's own search, where none of ours plans the trip, has its own options. */
	override fun openOptions(night: Boolean): Boolean {
		if (!state.isOffered) {
			options.open(night, !state.isTransitous)
		}
		return !state.isOffered
	}

	/** Asks again. What is there stays until the answer has come. */
	fun load() {
		val trip = trip?.let(::fromHere) ?: return
		this.trip = trip
		val time = state.time
		val wish = options.wish
		val id = ++request
		val began = SystemClock.elapsedRealtime()
		// If the last time brought nothing, the word on that stays where it is until the answer has come: its button says that somebody is asked again
		state.loading = true
		executor.execute {
			if (id != request) {
				// It has waited behind others, and nobody waits for it any more
				return@execute
			}
			fun questions(at: TripTime) = JourneySearch(trip.source, trip.from, trip.to, at, wish) { id == request }
			val at = trip.sample?.let { time.there(it) } ?: time
			var search = questions(at)
			val result = runCatching {
				var found = search.first()
				val sample = found.firstOrNull()
				if (sample != null) {
					trip.sample = sample
					val there = time.there(sample)
					if (there.at != at.at && id == request) {
						// Nobody knew before that the clocks are others there
						search = questions(there)
						found = search.first()
					}
				}
				// What is known of their trains already is there from the start
				found.map { sources.withTrains(it, null) }
			}
			val took = SystemClock.elapsedRealtime() - began
			// Without a map of both ends OsmAnd would look for minutes, through all lines that it knows, and find nothing
			val canPhone = result.getOrNull().isNullOrEmpty() && cover.has(trip.from) && cover.has(trip.to)
			main.post {
				if (id == request) {
					loaded(result, took, canPhone)
				}
			}
			var known = result.getOrNull().orEmpty()
			while (known.isNotEmpty() && id == request) {
				val others = runCatching { search.more(known)?.map { sources.withTrains(it, null) } }.getOrNull() ?: break
				known = known + others
				main.post {
					if (id == request && others.isNotEmpty()) {
						add(others)
					}
				}
			}
		}
	}

	/** The same trip from where the phone is by now, if that is where it begins: the sheet can be there for long, and the train that somebody sits in goes on. */
	private fun fromHere(trip: Trip): Trip {
		val here = if (state.isFromHere) lastFix.get() else null
		if (here == null || MapUtils.getDistance(here, trip.from) < MOVED_M || sources.between(here, trip.to) !== trip.source) {
			return trip
		}
		return Trip(here, trip.to, trip.source, hasFix).also { it.sample = trip.sample }
	}

	/** For another time, or by other means: what is there says nothing about that. */
	private fun askAnew() {
		// Where the trip starts is not known yet: that is said already
		trip ?: return
		clear()
		load()
		fitSheet()
	}

	/** Asks when to travel. */
	fun askTime() = timeWindow.open(hasLast = true, state.night)

	/** On the map with it, and its page takes the place of the list. */
	fun open(choice: Choice) {
		mapFit.release()
		state.selected = choice
		state.now = System.currentTimeMillis()
		if (state.time.at == null) {
			choice.keepUp(state.now)
		}
		turnPage(true)
		showSelected()
	}

	/** Back to the list. */
	fun closePage() {
		turnPage(false)
		leaveOutLeft()
	}

	private fun turnPage(isOpened: Boolean) {
		if (state.isOpened == isOpened) {
			return
		}
		state.isOpened = isOpened
		onPage(isOpened)
		fitSheet()
	}

	/** A walk of the journey, or a ride: the sheet goes down, and the map shows that part alone. */
	fun look(leg: Leg) {
		val part = QuadRect(0.0, 0.0, 0.0, 0.0)
		for (point in leg.path.ifEmpty { listOfNotNull(leg.from.place, leg.to.place) }) {
			MapUtils.insetLatLonRect(part, point.latitude, point.longitude)
		}
		if (part.left != 0.0 || part.right != 0.0) {
			mapFit.look(part, isLow = true)
		}
	}

	/** Where the trip begins, or ends. */
	fun lookAtEnd(isStart: Boolean) {
		val trip = trip ?: return
		mapFit.look(if (isStart) trip.from else trip.to, END_METRES, isLow = true)
	}

	/** Whether somebody can set off on it: from where the phone is, and today. */
	fun canSetOff(journey: Journey): Boolean = state.isFromHere && journey.firstRide != null && !journey.isBroken
		&& journey.end.at.time > state.now && journey.start.at.time < state.now + SET_OFF_MS

	/** Somebody is on the way: from here on it is [JourneyTrip] that has the journey. */
	fun setOff() {
		val trip = trip ?: return
		val choice = state.selected ?: return
		// It tells what to do next also while the app is not on the screen
		AndroidUtils.requestNotificationPermissionIfNeeded(activity)
		journeyTrip.begin(choice.journey, choice.departures, state.from, state.to, trip.to, trip.source, options.wish)
		onSetOff()
	}

	/** Whether anybody tells where that bus or train goes: see [openRun]. */
	fun knows(ride: Leg, departure: Departure): Boolean = trip?.let { sources.of(ride, it.source) }?.let { it.source.knowsRun(it.line, departure) } == true

	/** Where that bus or train goes, and those of the same line that leave before and after it. */
	fun openRun(choice: Choice, ride: Leg, departure: Departure) {
		val of = sources.of(ride, (trip ?: return).source)
		onRun(RunPage(of.source, of.line, departure, if (ride === choice.journey.firstRide) choice.departures else emptyList(), ride))
	}

	/** Whether the journey can go by that [departure] instead: it has not left, and one is at the stop by then. */
	fun reaches(ride: Leg?, departure: Departure, now: Long): Boolean {
		val legs = state.selected?.journey?.legs.orEmpty()
		val index = legs.indexOfFirst { ride != null && it.isAs(ride) }
		val before = legs.take(maxOf(index, 0))
		return index >= 0 && (departure.isHeld || departure.at.time >= if (before.all { it.isWalk }) now else before.last().to.at.time)
	}

	/** The journey goes by that [departure] instead, and from there on as the service has it then. [done] hears whether there is such a journey. */
	fun take(ride: Leg, departure: Departure, done: (Boolean) -> Unit) {
		val trip = trip ?: return done(false)
		val choice = state.selected ?: return done(false)
		val journey = choice.journey.let { it.plan ?: it }
		val index = journey.legs.indexOfFirst { it.isAs(ride) }
		val before = journey.legs.take(maxOf(index, 0))
		val isFirst = before.all { it.isWalk }
		val from = if (isFirst) trip.from else ride.from.place ?: before.last().to.place
		if (index < 0 || from == null) {
			return done(false)
		}
		if (isFirst) {
			choice.journeys.firstOrNull { it.firstRide?.departure?.isSameAs(departure) == true }?.let { known ->
				turnTo(choice, known)
				return done(true)
			}
		}
		val at = departure.planned ?: departure.at
		val time = TripTime(Date(at.time - (if (isFirst) journey.walkBefore + 1L else 1L) * 60_000L), false)
		val wish = wishFor(if (isFirst) journey.driven else journey.driven - TripEnd.START)
		val id = request
		listener.execute {
			val found = runCatching { trip.source.journeys(from, trip.to, time, wish) }.getOrNull().orEmpty().firstOrNull { next ->
				next.firstRide?.let { it.isAs(ride) && abs((it.from.planned ?: it.from.at).time - at.time) < SAME_MS } == true
			}?.let { sources.withTrains(if (isFirst) it else joined(journey, before, it), null) }
			main.post {
				val isFound = found != null && id == request && state.selected === choice
				if (found != null && isFound) {
					turnTo(choice, found)
				}
				done(isFound)
			}
		}
	}

	/** To ask for a journey again that is known: with a car at the same ends, or without one. */
	private fun wishFor(driven: Set<TripEnd>): TransitWish = options.wish.copy(isOnFoot = driven.isEmpty(), driven = driven)

	/** The journey up to one of its stops, and from there on as another one has it. */
	private fun joined(journey: Journey, before: List<Leg>, rest: Journey): Journey {
		val legs = before + rest.legs.dropWhile { it.isWalk }
		val fare = journey.fare.takeIf { legs.filter { !it.isWalk }.map { it.lineId } == journey.legs.filter { !it.isWalk }.map { it.lineId } }
		return Journey(legs, fare, journey.isUnsure || rest.isUnsure, journey.isChangeUnsure || rest.isChangeUnsure, isByHand = true)
	}

	private fun turnTo(choice: Choice, journey: Journey) {
		choice.turnTo(journey)
		state.now = System.currentTimeMillis()
		LOG.info("Public transport: the journey goes by another one, ${journey.rides} rides, ${journey.minutes} min")
		showSelected()
		// Its other trains may never have been asked after
		follow(request)
	}

	/** The journey in words, for whoever is to know when one comes. */
	fun share() {
		val journey = state.selected?.journey ?: return
		// Where the phone is says nothing to others
		val from = if (state.isFromHere) journey.start.address ?: journey.firstRide?.from?.name else null
		val text = JourneyText(app).write(journey, from ?: state.from, state.to)
		val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
		AndroidUtils.startActivityIfSafe(activity, Intent.createChooser(send, app.getString(R.string.mine_share)))
	}

	/** Lowers the sheet so the chosen journey shows on the map. False when there is none. */
	fun showOnMap(): Boolean {
		if (state.selected == null) {
			return false
		}
		activity.mapRouteInfoMenu.openMenuHeaderOnly()
		// After the sheet has gone down, so the journey fits the map left above it
		main.postDelayed({ fitMap() }, SHEET_MOVE_MS)
		return true
	}

	/**
	 * Called as the map changes: the journey leaves the map with the sheet or the transport mode, and comes
	 * back with them, also after the sheet was briefly away while it changed height. [away]: the sheet has left
	 * the whole map to the journey, or its place to that of something on the map.
	 */
	fun followMenu(away: Boolean) {
		if (isShown && isOnScreen(away)) {
			showSelected()
		} else {
			layer.show(null)
		}
	}

	private fun isOnScreen(away: Boolean) = app.routingHelper.isPublicTransportMode && (away || activity.mapRouteInfoMenu.isVisible)

	fun detach() {
		backOnline.follow(false)
		asked.removeListener(onTime)
		main.removeCallbacksAndMessages(null)
		executor.shutdownNow()
		listener.shutdownNow()
		follower.shutdownNow()
		layer.show(null)
	}

	/** The directions are left: nothing is asked for any more. The journeys are there again if they are opened for the same trip. */
	override fun stop() {
		isShown = false
		request++
		state.loading = false
		backOnline.follow(false)
		turnPage(false)
		if (state.time.at != null) {
			// The next trip is one for now
			clear()
		}
		layer.show(null)
	}

	/** Not the journeys of the trip before. */
	private fun forget() {
		request++
		isNone = false
		state.loading = false
		backOnline.follow(false)
		takeBack()
		clear()
	}

	private fun clear() {
		turnPage(false)
		state.choices = emptyList()
		state.selected = null
		state.trouble = null
		layer.show(null)
	}

	/** While the card is there: the minutes go down, what is due is asked for again, and the journeys too once they are old. */
	private val tick = object : Runnable {
		override fun run() {
			if (!isShown || trip == null || !app.routingHelper.isRoutePlanningMode || !app.routingHelper.isPublicTransportMode) {
				isTicking = false
				return
			}
			main.postDelayed(this, TICK_MS)
			// Not while the page of a bus lies over it either
			if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !isOnScreen(false) || !view.value.isShown) {
				return
			}
			state.now = System.currentTimeMillis()
			if (state.isOpened && !state.loading && isSoon(state.selected?.journey) && SystemClock.elapsedRealtime() - loadedAt > SOON_MS) {
				renew()
			}
			if (!state.loading && state.choices.isEmpty() && !isNone && SystemClock.elapsedRealtime() - loadedAt > SOON_MS) {
				// The service was busy, or not to be reached: it may be by now, and somebody waits for it
				load()
			}
			if (!state.loading && state.choices.isNotEmpty()) {
				leaveOutLeft()
				if (isOld()) {
					load()
				} else if (SystemClock.elapsedRealtime() - heardAt > HEAR_MS) {
					hear()
				}
			}
		}
	}

	/** It is under way or about to be, so that there may be news of it. */
	private fun isSoon(journey: Journey?): Boolean =
		journey != null && journey.start.at.time - state.now < NEWS_MS && journey.end.at.time > state.now

	/** The journey whose page is open is asked for again: the same one as it is by now. Nothing else changes under the eyes of who reads it. */
	private fun renew() {
		val trip = trip ?: return
		val choice = state.selected ?: return
		val journey = choice.journey
		if (journey.isByHand) {
			return
		}
		val wish = wishFor(journey.driven)
		// For the minute before it begins: the first one that is found then. If its train is late, that is by the timetable
		val time = TripTime(Date((journey.plan ?: journey).start.at.time - 60_000L), false)
		val id = request
		loadedAt = SystemClock.elapsedRealtime()
		listener.execute {
			val newer = runCatching { trip.source.journeys(trip.from, trip.to, time, wish) }.getOrNull().orEmpty()
				.firstOrNull { it.lines == journey.lines && it.isAsAt(journey) }?.let { sources.withTrains(it, null) } ?: return@execute
			main.post {
				if (id == request && choice.journey === journey) {
					choice.renew(journey, newer)
					state.askedAt = System.currentTimeMillis()
					state.now = state.askedAt
					LOG.info("Public transport: news of the open journey, ${newer.legs.count { !it.isWalk && it.from.isLive }} rides live")
					if (state.selected === choice) {
						showSelected()
					}
				}
			}
		}
	}

	/** The journeys for now are to be asked for again. */
	private fun isOld(): Boolean = isOlderThan(if (isThin) SOON_MS else OLD_MS)

	/** Not under the eyes of somebody who reads how one of them goes on. */
	private fun isOlderThan(millis: Long): Boolean = state.time.at == null && !state.isOpened && SystemClock.elapsedRealtime() - loadedAt > millis

	/**
	 * What nobody can catch any more is no way to go now, once it is known what else leaves there: most of the journeys were to set off when they were asked
	 * for. If that is all there is, it stays until newer ones have come.
	 */
	private fun leaveOutLeft() {
		if (state.time.at != null || state.isOpened) {
			return
		}
		val before = state.selected?.journey
		val left = state.choices.filter { it.keepUp(state.now) || !it.isHeard }
		if (left.size < state.choices.size) {
			isThin = true
			if (left.any { it.journey.firstRide != null }) {
				state.choices = left
				if (state.selected !in left) {
					state.selected = left.first()
				}
				fitSheet()
			}
		}
		val next = state.selected?.journey
		if (next !== before && isOnScreen(false)) {
			showSelected()
			if (next?.lines != before?.lines) {
				fitMap()
			}
		}
	}

	/** Asks what leaves next for each of the ways to go, if it is about now, and where the trains of the journeys are. */
	private fun hear() {
		val source = trip?.source ?: return
		val choices = state.choices
		val id = request
		heardAt = SystemClock.elapsedRealtime()
		if (state.time.at == null) {
			listener.execute { hearOf(source, choices, id, ofTrains = false) }
		}
		follow(id)
	}

	/** Asks after the trains of the journeys, one question after the other. While it does, another call only makes it go on. */
	private fun follow(id: Int) {
		if (!sources.rail.isOn) {
			return
		}
		if (followed == id) {
			isFollowedAgain = true
			return
		}
		val source = trip?.source ?: return
		followed = id
		isFollowedAgain = false
		follower.execute {
			if (state.time.at == null) {
				hearOf(source, state.choices, id, ofTrains = true)
			}
			followTrains(id)
			main.post {
				if (followed == id) {
					followed = 0
					if (isFollowedAgain && id == request) {
						follow(id)
					}
				}
			}
		}
	}

	/** The next journey of each way first, and then those after it: one of them may have to stand in for a train that does not come. */
	private fun followTrains(id: Int) {
		val trains = ArrayList<Leg>()
		val done = HashSet<Journey>()
		for (count in 1..MOST_FOLLOWED) {
			for (choice in state.choices) {
				val journey = (listOf(choice.journey) + choice.journeys).distinct().take(count).firstOrNull { it !in done } ?: continue
				val newer = sources.withTrains(journey) { id == request }
				done += journey
				if (newer !== journey) {
					done += newer
					trains += newer.legs.filter { it.teller != null }
					main.post {
						if (id == request) {
							choice.renew(journey, newer)
							if (choice.journey === newer && state.isOpened && choice === state.selected) {
								state.askedAt = System.currentTimeMillis()
							}
						}
					}
				}
			}
		}
		if (trains.isNotEmpty()) {
			LOG.info("Public transport: ${trains.size} trains of the journeys are known, ${trains.count { it.from.punctuality == Punctuality.LATE }} of them late, " +
				"${trains.count { it.isCancelled }} do not come, ${trains.count { it.isMissed }} are missed")
			main.post {
				if (id == request) {
					state.now = System.currentTimeMillis()
					leaveOutLeft()
				}
			}
		}
	}

	/** What leaves next: asked for once for the ways that begin with the same ride. [ofTrains]: only for those by a train that National Rail knows, or only for all others. */
	private fun hearOf(source: JourneySource, choices: List<Choice>, id: Int, ofTrains: Boolean) {
		val known = HashMap<String, List<Departure>?>()
		var count = 0
		for (choice in choices) {
			val ride = choice.journey.firstRide ?: continue
			val of = sources.of(ride, source)
			if (ofTrains != (of.source !== source.stops) || id != request) {
				continue
			}
			count++
			val key = "${ride.lineId}/${ride.from.stopId}/${if (ride.mode == Leg.BUS) ride.direction else ride.to.stopId}"
			if (key !in known) {
				known[key] = try {
					if (ofTrains) of.source.departures(of.line) else source.departures(ride)
				} catch (e: IOException) {
					if (!ofTrains && e is SourceException && e.isBusy) {
						main.post {
							heardAt = SystemClock.elapsedRealtime() + REST_MS
							choices.forEach { it.isHeard = true }
						}
						return
					}
					null
				}
			}
			val due = known[key].orEmpty()
			main.post {
				if (id == request) {
					choice.hear(due, of.source.service.takeIf { ofTrains })
					choice.isHeard = true
				}
			}
		}
		if (count == 0 && ofTrains) {
			return
		}
		main.post {
			if (id == request) {
				val live = choices.flatMap { it.departures }.filter { it.punctuality != Punctuality.PLANNED }
				LOG.info("Public transport: $count ways asked after, ${live.size} departures live, " +
					"${live.count { it.punctuality != Punctuality.LIVE }} of them held against the timetable")
				state.now = System.currentTimeMillis()
				leaveOutLeft()
			}
		}
	}

	/** [canPhone]: the phone has maps for the trip, if the service has nothing for it. */
	private fun loaded(result: Result<List<Journey>>, took: Long, canPhone: Boolean) {
		val journeys = result.getOrNull().orEmpty()
		val before = state.selected?.journey?.lines
		val isNew = state.choices.isEmpty()
		state.loading = false
		loadedAt = SystemClock.elapsedRealtime()
		isNone = journeys.isEmpty() && result.exceptionOrNull().let { it == null || (it as? SourceException)?.isNothingFound == true }
		state.askedAt = System.currentTimeMillis()
		// The words of other errors can hold the address, and with it the trip
		LOG.info("Public transport: ${journeys.size} journeys in $took ms, " +
			"${journeys.sumOf { it.legs.count { leg -> !leg.isWalk && leg.from.isLive } }} live" +
			journeys.flatMap { it.legs }.filter { !it.isWalk }.map { it.mode }.distinct().joinToString("+").let { if (it.isEmpty()) "" else ", by $it" } +
			result.exceptionOrNull()?.let { ", " + ((it as? SourceException)?.message ?: it.javaClass.simpleName) }.orEmpty())
		if (result.exceptionOrNull() is AddressRefusedException && turnToOther()) {
			return
		}
		if (journeys.isEmpty()) {
			// Journeys that are there say more than that newer ones did not come
			val error = result.exceptionOrNull()
			if (isNew || result.isSuccess) {
				clear()
				state.trouble = troubleOf(error)
				// By the phone nothing goes by what somebody wants of the journeys, so not where that is why there are none
				if (canPhone && !(isNone && isWished)) {
					leaveToPhone()
				}
			}
			backOnline.follow(error != null && error !is SourceException)
		} else {
			state.trouble = null
			backOnline.follow(false)
			val known = state.choices
			state.choices = choicesOf(journeys).onEach { next -> known.firstOrNull { it.journey.lines == next.journey.lines }?.let(next::takeOver) }
			val same = state.choices.firstOrNull { it.journey.lines == before }
			state.selected = same ?: state.choices.first()
			if (same == null) {
				turnPage(false)
			}
			state.now = System.currentTimeMillis()
			heardAt = 0
			isThin = false
			// Not under the eyes of who looks at one of those, or goes by it
			if (isLeftToPhone && app.routingHelper.isRoutePlanningMode && activity.fragmentsHelper.chooseRouteFragment == null) {
				takeBack()
				activity.mapRouteInfoMenu.updateMenu()
			}
		}
		if (isShown && isOnScreen(false)) {
			showSelected()
			if (isNew) {
				fitMap()
			}
			hear()
		}
		fitSheet()
	}

	/** Whoever was asked turns the app away: another one knows the trip as well, or may be switched on. False if there is none. */
	private fun turnToOther(): Boolean {
		val from = trip ?: return false
		if (sources.between(from.from, from.to) === from.source) {
			return false
		}
		prepare()
		if (state.isOffered && app.routingHelper.isPublicTransportMode) {
			// The lines on the phone have not been looked through for it yet
			app.transportRoutingHelper.recalculateRouteDueToSettingsChange()
		}
		activity.mapRouteInfoMenu.updateMenu()
		return true
	}

	/** Further journeys go under those that are there, but for a tour of the town by bus. One on foot stays the last. */
	private fun add(others: List<Journey>) {
		val known = state.choices.map { it.journey.lines }
		// Once the last train has left there is no quicker way than the buses of the night
		val longest = if (state.time.isLast) Double.MAX_VALUE else (state.choices.minOfOrNull { it.journey.minutes } ?: return) * LONGER + LONGER_BY
		val more = choicesOf(others).filter { it.journey.lines !in known && it.journey.minutes <= longest }
		if (more.isEmpty()) {
			return
		}
		state.choices = (state.choices + more).sortedBy { it.journey.firstRide == null }.take(MOST)
		if (isShown && isOnScreen(false)) {
			hear()
		}
		fitSheet()
	}

	/**
	 * Those that are there first come first, where a change is worth some minutes, and more or a walk too if somebody minds those; for a
	 * time to be there, those that leave last.
	 */
	private fun choicesOf(journeys: List<Journey>): List<Choice> {
		val arriving = state.time.arriving
		val isLast = state.time.isLast
		val route = options.wish.route
		val frequent = if (state.isTransitous) FREQUENT_ANYWHERE else FREQUENT
		val change = if (route == RouteWish.FEWER_CHANGES) MUCH_CHANGE_MS else CHANGE_MS
		// To leave some minutes later is no gain for who walks them in the end
		val walk = if (route == RouteWish.LESS_WALKING) WALK_MS else if (isLast) 60_000L else 0L
		return journeys.groupBy { it.lines }.values
			.map { same -> Choice(if (arriving) same.sortedByDescending { it.start.at } else same.sortedBy { it.start.at }, frequent) }
			.sortedWith(compareBy({ it.journey.isBroken }, { it.journey.firstRide == null }, {
				val worth = it.journey.rides * change + it.journey.walk * walk
				if (arriving) worth - it.journey.start.at.time else worth + it.journey.end.at.time
			}))
			.take(MOST)
	}

	private fun showSelected() {
		if (isShown) {
			layer.show(state.selected?.journey)
		}
	}

	private fun fitMap() {
		activity.mapRouteInfoMenu.findMenuFragment()?.get()?.fitRouteToMap()
	}

	/** The sheet measures its cards once: this one has another height now. */
	private fun fitSheet() {
		if (view.isInitialized() && view.value.isAttachedToWindow) {
			card.setLayoutNeeded()
		}
	}

	/** Called from the card once the parts of a journey are written, or folded up. */
	fun resized() = fitSheet()

	private fun troubleOf(error: Throwable?): RouteTrouble = when {
		error != null && (error !is SourceException || !error.isNothingFound) -> sourceTrouble(app, error, R.string.mine_transit_failed, ::load)
		isWished -> RouteTrouble(app.getString(R.string.mine_transit_none), app.getString(R.string.mine_transit_none_so),
			app.getString(R.string.mine_way_options), R.drawable.mine_ic_options) { openOptions(state.night) }
		else -> RouteTrouble(app.getString(R.string.mine_transit_none),
			app.getString(if (state.isTransitous) R.string.mine_transit_none_transitous else R.string.mine_transit_none_tfl),
			app.getString(R.string.mine_transit_retry), R.drawable.mine_ic_refresh, act = ::load)
	}

	/** How far a walk is, in the units of the settings. */
	fun distance(metres: Int): String = distanceText(app, metres)

	internal fun view(): View = view.value.also { (it.parent as? ViewGroup)?.removeView(it) }

	private companion object {
		val LOG = PlatformUtil.getLog(TransitPlanner::class.java)

		/** A start or end that moved less than this keeps the journeys. */
		const val MOVED_M = 150.0
		const val RETRY_MS = 30_000L
		/** Where there was no journey there is none a moment later either. */
		const val NONE_MS = 600_000L
		const val SHEET_MOVE_MS = 350L
		const val TICK_MS = 10_000L
		const val HEAR_MS = 30_000L
		const val REST_MS = 120_000L
		/** Journeys are asked for again after that, and sooner once the first of them has left. */
		const val OLD_MS = 180_000L
		const val SOON_MS = 60_000L
		/** So old they still do when somebody comes to look at them. */
		const val FRESH_MS = 45_000L
		/** Nobody knows more than the timetable of what leaves later than that. */
		const val NEWS_MS = 40 * 60_000L
		/** So long before it begins somebody can say that they go that way. */
		const val SET_OFF_MS = 3 * 3600_000L
		/** So much around the start or the end is shown at a tap on it. */
		const val END_METRES = 180.0
		const val CHANGE_MS = 120_000L
		/** For somebody who wants fewer of them. */
		const val MUCH_CHANGE_MS = 30 * 60_000L
		/** Each minute on foot, for somebody who wants less of that. */
		const val WALK_MS = 5 * 60_000L
		const val MOST = 8
		/** So many journeys of each way have their trains looked for. */
		const val MOST_FOLLOWED = 3
		/** Nobody takes one that is so many times and minutes longer than the quickest. */
		const val LONGER = 1.6
		const val LONGER_BY = 10
		/** One that leaves so soon before or after is the one that was chosen. */
		const val SAME_MS = 150_000L
	}
}

/** The card OsmAnd's directions sheet adds: our journeys, drawn by Compose. */
class TransitCard(mapActivity: MapActivity, private val planner: TransitPlanner) : MapBaseCard(mapActivity) {

	override fun getCardLayoutId(): Int = 0

	override fun inflate(ctx: Context): View = planner.view()

	override fun updateContent() = Unit
}
