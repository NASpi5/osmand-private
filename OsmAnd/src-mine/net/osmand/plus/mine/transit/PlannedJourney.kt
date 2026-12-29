package net.osmand.plus.mine.transit

/** The journey of the directions whose page is open. Nobody is on it yet. */
internal class PlannedJourney(private val choice: Choice, private val planner: TransitPlanner) : JourneyAbout {

	private val state get() = planner.state

	override val journey: Journey get() = choice.journey
	override val from: String get() = state.from
	override val to: String get() = state.to
	override val isFromHere: Boolean get() = state.isFromHere
	override val now: Long get() = state.now
	override val askedAt: Long get() = state.askedAt
	override val progress: Progress? get() = null
	override val next: Leg? get() = journey.firstRide

	override fun due(ride: Leg): Departure = if (ride === next) choice.first(ride) else ride.departure

	override fun after(ride: Leg): List<Departure> = choice.after(ride)

	override fun look(leg: Leg) = planner.look(leg)

	override fun lookAtEnd(isStart: Boolean) = planner.lookAtEnd(isStart)

	override fun knows(ride: Leg, departure: Departure): Boolean = planner.knows(ride, departure)

	override fun openRun(ride: Leg, departure: Departure) = planner.openRun(choice, ride, departure)

	override fun distance(metres: Int): String = planner.distance(metres)
}
