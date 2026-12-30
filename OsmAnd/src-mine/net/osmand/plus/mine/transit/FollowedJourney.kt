package net.osmand.plus.mine.transit

import java.util.Date
import kotlin.math.abs
import kotlin.math.max

/** Why one does not get there the way that the journey has it. */
enum class Hitch {
	/** A bus or a train of it does not come. */
	CANCELLED,
	/** It comes, and does not stop today where one is to get off. */
	PASSES,
	/** It leaves before one can be there. */
	MISSED,
	/** It has left, and one still stands there. */
	LEFT,
	/** The phone is not where the journey goes. */
	ASTRAY
}

/**
 * A journey while somebody is on it: what there is to do now, and when all that is still ahead is by what is known of it. It is told where the phone is and
 * what leaves the stops, and asks nobody itself: that is what [JourneyTrip] does, on a thread of its own.
 *
 * [frequent]: what goes so often there that one takes the next one. [known]: what is known of its rides already. [index], [isAboard]: somebody is that far
 * on it, and sits in what goes there.
 */
internal class FollowedJourney(given: Journey, private val frequent: Set<String>, known: List<RideNews?> = emptyList(), index: Int = 0, isAboard: Boolean = false) {

	private val plan = given.plan ?: given

	/** At the times that are known by now. */
	@Volatile
	var journey = given
		private set

	@Volatile
	var progress = Progress(if (isAboard) Doing.RIDE else Doing.LEAVE, index, 0f)
		private set

	private val tracker = JourneyTracker(given, index, isAboard)

	/** What is known of each of its rides. */
	private val news = Array(plan.legs.size) { known.getOrNull(it) }

	/** The last part that there is something to do in. */
	private val last = plan.legs.indexOfLast { !it.isStep }

	/** What one waited for before, if it left without anybody having seen one in it. */
	private var left: Departure? = null

	/** What leaves next for one of them, soonest first, and which one that is. */
	private var due: Pair<Int, List<Departure>> = -1 to emptyList()

	/** When the walk that is under way began, and when one is at the end of it. */
	private var begunAt = 0L
	private var ready: Long? = null

	private val isAboard: Boolean get() = progress.doing == Doing.RIDE || progress.doing == Doing.GET_OFF

	/** The ride that one sits in, or the next one; null if there is only a walk left. */
	val ride: Int? get() = progress.let { now -> if (now.doing == Doing.THERE) null else (now.index..plan.legs.lastIndex).firstOrNull { !plan.legs[it].isWalk } }

	/** One sits in it, or did. */
	fun isBegun(index: Int): Boolean = progress.index > index || progress.index == index && isAboard

	/** What there is to do at that time. [fix]: the last that is known of where the phone is. */
	@Synchronized
	fun update(now: Long, fix: Fix?): Progress {
		val before = progress
		progress = tracker.update(now, fix)
		if (progress.doing == Doing.THERE) {
			// All of it is as it was
			return progress
		}
		if (progress.doing == Doing.LEAVE && before.doing != Doing.LEAVE) {
			// Back where it begins, with time left: what one could have caught meanwhile leaves too early now
			plan.legs.forEachIndexed { i, leg -> if (leg.mode in frequent) news[i] = null }
		}
		val isOther = progress.index != before.index
		if (isOther) {
			left = null
		} else if (isAboard) {
			findLeft(now)
		}
		val then = ready.takeUnless { isOther }
		val next = readyAt(now, then)
		val isNew = isOther || (next == null) != (then == null)
		if (isNew) {
			begunAt = now
		}
		if (isNew || next != null && then != null && abs(next - then) > STEP_MS) {
			ready = next
			write()
		}
		if (progress.isLeft) {
			takeNext(now)
		}
		return progress
	}

	/** What stands in the way of it, and at which of its parts; null as long as one gets there so. */
	val hitch: Pair<Hitch, Int>?
		get() {
			val legs = journey.legs
			val progress = progress
			val index = progress.index
			if (progress.doing == Doing.THERE) {
				return null
			}
			if (progress.isLeft) {
				return Hitch.LEFT to index
			}
			for (i in index..legs.lastIndex) {
				val leg = legs[i]
				// Whatever is said of it, whoever sits in it has caught it
				val isCaught = i == index && isAboard
				when {
					leg.leavesOut -> return Hitch.PASSES to i
					isCaught -> continue
					leg.isCancelled -> return Hitch.CANCELLED to i
					leg.isMissed -> return Hitch.MISSED to i
				}
			}
			return if (progress.isAstray) Hitch.ASTRAY to index else null
		}

	/** The bus or the train that is waited for, as far as it is known. */
	@Synchronized
	fun countedOn(index: Int): Departure = news[index]?.departure ?: journey.legs[index].departure

	/** What leaves after that, as far as it is known. */
	@Synchronized
	fun after(index: Int): List<Departure> {
		val counted = countedOn(index).at.time
		return if (due.first != index) emptyList() else due.second.filter { !it.isCancelled && it.at.time > counted + SPARE_MS }
	}

	/**
	 * What the service has as [told] for a ride that is still ahead. Gives the one that the journey counts on from now on: how that goes is to be asked for
	 * next. Null if there is none.
	 */
	@Synchronized
	fun hear(index: Int, told: List<Departure>, now: Long): Departure? {
		val counted = countedOn(index)
		if (isBegun(index) || told.isEmpty()) {
			return counted
		}
		if (index == ride) {
			due = index to told
		}
		val isFrequent = plan.legs[index].mode in frequent
		val same = told.firstOrNull { it.isSameAs(counted) }
			?: told.minByOrNull { abs(it.at.time - counted.at.time) }?.takeIf { counted.run == null && abs(it.at.time - counted.at.time) < SAME_MS }
		val wasLive = news[index].let { it != null && it.departure.punctuality != Punctuality.PLANNED }
		if (same == null && index == progress.index && counted.at.time < now + SPARE_MS && (wasLive || !isFrequent)) {
			// It is not among them any more. Whoever sits in it is soon seen to, and who does not takes another one: see takeNext
			tracker.hasLeft = true
			return counted
		}
		if (!isFrequent) {
			same?.let { countOn(index, it) }
			return same ?: counted
		}
		val there = thereAt(index, now)
		val kept = same?.takeIf { it.isCaught(there - SPARE_MS) }
		// One before it only for who is there already, or surely will be
		val next = told.firstOrNull { it.isCaught(if (kept == null || index == progress.index) there - SPARE_MS / 2 else there) }
		val best = if (kept != null && (next == null || next.at >= kept.at)) kept else next
		if (best == null) {
			// All of them leave too soon: one of those that nobody knows of yet
			news[index] = null
			write()
		} else {
			countOn(index, best)
		}
		return best
	}

	/** Where the bus or the train that the journey counts on for a ride goes, and when it is there. */
	@Synchronized
	fun hear(index: Int, departure: Departure, run: Run) {
		if (progress.index > index || !countedOn(index).isSameAs(departure)) {
			// It is about another one by now
			return
		}
		if (index == progress.index && !isAboard && run.hasLeft) {
			tracker.hasLeft = true
		}
		val leg = plan.legs[index]
		val before = news[index]
		val off = leg.atStop().until?.let(run::indexOf)
		news[index] = RideNews(departure.asIn(run), off?.let { run.stops.subList(run.own + 1, it + 1) }, run.notices.filter { told -> leg.notices.none { it.text == told.text } },
			run.company, departure.towards, isAnother = before?.isAnother ?: !isPlanned(leg, departure))
		write()
	}

	/** What is known of a ride that is no other than the one of the plan, like a train of National Rail: see [LiveTrains.find]. */
	@Synchronized
	fun hear(index: Int, told: RideNews) {
		if (progress.index <= index) {
			news[index] = told
			write()
		}
	}

	private fun Departure.isCaught(from: Long): Boolean = !isCancelled && (isHeld || at.time >= from)

	private fun countOn(index: Int, departure: Departure) {
		val before = news[index]?.takeIf { it.departure.isSameAs(departure) }
		if (before == null && index == progress.index) {
			tracker.hasLeft = false
		}
		// Until somebody says where it is, its stops are as much later as it is
		val stops = before?.stops?.map { it.moved(departure.at.time - before.departure.at.time, it.isLive) }
		news[index] = RideNews(departure, stops, before?.notices.orEmpty(), before?.company, departure.towards, isAnother = before?.isAnother ?: !isPlanned(plan.legs[index], departure))
		write()
	}

	/** Whether it is the one that the journey was planned with. The Tube comes as it likes, and nobody holds it against a timetable. */
	private fun isPlanned(leg: Leg, departure: Departure): Boolean {
		val planned = leg.departure
		return if (leg.mode == Leg.BUS || departure.planned != null && planned.planned != null) departure.isSameAs(planned) || abs(departure.at.time - planned.at.time) < SAME_MS
			else leg.mode !in frequent && departure.isSameAs(planned)
	}

	/** What one waited for has left without one: on with the next one, where there is one every few minutes. */
	private fun takeNext(now: Long) {
		val index = progress.index
		if (plan.legs[index].mode !in frequent) {
			return
		}
		val counted = countedOn(index)
		val next = due.second.takeIf { due.first == index }.orEmpty().firstOrNull { it.isCaught(now - SPARE_MS / 2) && !it.isSameAs(counted) }
		left = counted
		tracker.leftBefore = counted.at.time
		countOn(index, next ?: Departure(Date(now), Punctuality.PLANNED))
		progress = Progress(Doing.WAIT, index, 0f)
	}

	/** Somebody sits in it by now, or in the one before it, if that stood there longer than anybody had told: whichever should have left at about this time. */
	private fun findLeft(now: Long) {
		val before = left ?: return
		left = null
		if (now - before.at.time < countedOn(progress.index).at.time - now) {
			countOn(progress.index, before)
		}
	}

	/** By when one can be at the stop. */
	private fun thereAt(index: Int, now: Long): Long = when {
		index == progress.index || index == 0 -> now
		// As the plan has it, whatever leaves before: there is no hurry
		progress.doing == Doing.LEAVE && plan.legs.take(index).all { it.isWalk } -> plan.legs[index - 1].to.at.time
		else -> journey.legs[index - 1].to.at.time
	}

	/** When one is at the end of the walk that is under way. [then]: as it was known before. */
	private fun readyAt(now: Long, then: Long?): Long? {
		if (progress.doing != Doing.WALK) {
			return null
		}
		val leg = plan.legs[progress.index]
		val lasts = max(LEAST_WALK_MS, leg.to.at.time - leg.from.at.time)
		if (progress.isByClock || progress.metres == 0) {
			// Out of sight it goes on as it did. At the end of the last one nobody sees one arrive: that is taken for granted some time after it, so its end stays where it is
			return if (then == null) now + ((1 - progress.share) * lasts).toLong() else if (progress.index == last) then else max(then, now)
		}
		// Whoever planned it knows best how fast one walks there, or drives
		val pace = if (leg.metres == 0) PACE else (leg.metres.toDouble() / lasts).let { if (leg.isDriven) it else it.coerceIn(SLOW, FAST) }
		return now + (progress.metres / pace).toLong()
	}

	private fun write() {
		val from = progress.index
		val known = news.toMutableList()
		val present = journey.legs[from]
		if (known[from] == null && !present.isWalk && present.from.at != plan.legs[from].from.at) {
			// Nobody says when it leaves: it does once one is there, as it was written before
			known[from] = RideNews(Departure(present.from.at, Punctuality.PLANNED), null, isAnother = true)
		}
		val legs = (journey.legs.take(from) + plan.legs.drop(from)).asOf(known, from, ready, begunAt, frequent)
		journey = Journey(legs, plan.fare, plan.isUnsure, plan.isChangeUnsure, plan.isByHand)
		tracker.journey = journey
	}

	private companion object {
		/** The times are in whole minutes. */
		const val SPARE_MS = 60_000L
		/** So far from when it should have been a bus can still be that one. */
		const val SAME_MS = 150_000L
		/** By so much the time at the end of a walk has to change before all that comes after it is worked out anew. */
		const val STEP_MS = 15_000L
		const val LEAST_WALK_MS = 60_000L
		/** Of somebody on foot, in metres a millisecond. */
		const val PACE = 0.0012
		const val SLOW = 0.0009
		const val FAST = 0.0016
	}
}
