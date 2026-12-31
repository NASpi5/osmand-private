package net.osmand.plus.mine.parking

import net.osmand.PlatformUtil
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.parking.ParkingPositionPlugin

/**
 * Where the car stands, or the bicycle, kept where OsmAnd keeps it: its widget knows of the same. Whoever parks can note down the floor and the bay, and until when
 * it may stand there; the phone tells when that time is nearly over.
 */
class ParkingSpot(private val app: OsmandApplication) {

	/** All that was known of one, for whoever wants it back. */
	class Kept(val at: LatLon, val since: Long, val until: Long, val note: String, val address: String?)

	private val parking: ParkingPositionPlugin? get() = PluginsHelper.getPlugin(ParkingPositionPlugin::class.java)
	private val alarms = ParkingAlarms(app)

	/** Null if nothing was left anywhere. */
	val point: FavouritePoint? get() = app.favoritesHelper.getSpecialPoint(SpecialPointType.PARKING)

	/** When it was left there; 0 if that is not known. */
	val since: Long get() = parking?.startParkingTime?.coerceAtLeast(0) ?: 0

	/** Until when it may stand there; 0 without a limit. */
	val until: Long get() = parking?.takeIf { it.parkingType }?.parkingTime?.coerceAtLeast(0) ?: 0

	val note: String get() = point?.description?.trim().orEmpty()

	/** All of that. Null if nothing was left anywhere. */
	val kept: Kept? get() = point?.let { Kept(LatLon(it.latitude, it.longitude), since, until, note, it.address) }

	/** It stands [at] this place from now on. What was noted at the one before does not hold here. */
	fun keep(at: LatLon) = keep(Kept(at, System.currentTimeMillis(), 0, "", null))

	fun keep(spot: Kept) {
		val parking = parking ?: return
		parking.setParkingPosition(spot.at.latitude, spot.at.longitude)
		parking.setParkingType(spot.until > 0)
		parking.setParkingTime(if (spot.until > 0) spot.until else NONE)
		parking.setParkingPickupDate(spot.since)
		point?.let {
			it.description = null
			it.address = spot.address
		}
		app.favoritesHelper.setParkingPoint(spot.at, spot.address, parking.parkingTime, false)
		write(spot.note)
		alarms.set(spot.until, spot.address.orEmpty())
		LOG.info("Parking: a spot is kept")
	}

	/** It may stand there until then, or as long as one likes with 0. */
	fun limit(until: Long) {
		val parking = parking ?: return
		val point = point ?: return
		parking.setParkingType(until > 0)
		parking.setParkingTime(if (until > 0) until else NONE)
		point.pickupDate = parking.parkingTime
		app.favoritesHelper.saveCurrentPointsIntoFile(true)
		alarms.set(until, point.address.orEmpty())
		LOG.info("Parking: ${if (until > 0) "limited, ${(until - System.currentTimeMillis()) / 60_000} min are left" else "without a limit"}")
	}

	fun write(note: String) {
		val point = point ?: return
		if (note != this.note) {
			point.description = note.ifEmpty { null }
			app.favoritesHelper.saveCurrentPointsIntoFile(true)
		}
	}

	/** The car is no longer there. Gives what was known of it. */
	fun forget(): Kept? {
		val kept = kept
		parking?.clearParkingPosition()
		alarms.set(0, "")
		LOG.info("Parking: the spot is gone")
		return kept
	}

	/** Somebody may have moved or deleted it among the saved places, and its street is found after a while: the alarms go by what there is. */
	fun follow() {
		val point = point
		val until = if (point == null) 0 else until
		val address = point?.address.orEmpty()
		if (until != alarms.until) {
			alarms.set(until, address)
		} else if (until > 0) {
			alarms.address = address
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(ParkingSpot::class.java)
		/** What OsmAnd has where there is no limit. */
		const val NONE = -1L
	}
}
