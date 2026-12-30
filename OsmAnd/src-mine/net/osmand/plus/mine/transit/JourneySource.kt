package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import java.io.IOException

/** A service that plans trips by public transport. It is asked over the network, so never on the main thread. */
interface JourneySource {

	/** The same service, asked about its stops. */
	val stops: StopSource

	/** Whether it knows what runs around that place. */
	fun covers(place: LatLon): Boolean

	/** The best journeys, as the service puts them in order: none that is not as [wish] has it. [isWanted]: somebody still waits for them, if that takes several questions. */
	@Throws(IOException::class)
	fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, isWanted: () -> Boolean = { true }): List<Journey>

	/**
	 * What another question brings that the first one did not: with fewer changes, by other means. [known]: what came of those before,
	 * and [count]: how many further ones there were. Null once there is nothing left to ask.
	 */
	@Throws(IOException::class)
	fun others(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, known: List<Journey>, count: Int): List<Journey>?

	/** What leaves next for the end of that ride, by the same line and from the same stop, soonest first; null if the service does not say. */
	@Throws(IOException::class)
	fun departures(ride: Leg): List<Departure>?
}

/** The service answered, but not with what it was asked for. */
open class SourceException(val code: Int) : IOException("The service answered $code") {

	/** It has been asked too often. */
	val isBusy: Boolean get() = code == 429 || code == 420

	/** It knows of nothing like that. */
	val isNothingFound: Boolean get() = code == 404

	/** It cannot answer just now, and may in a while. */
	val isPassing: Boolean get() = isBusy || code in 502..504
}

/** It wants a key, and does not accept the one that it got. */
class KeyRefusedException(code: Int) : SourceException(code)

/** It answers nobody at the address that the question came from, as with those of Tor and of some VPNs. */
class AddressRefusedException(code: Int) : SourceException(code)
