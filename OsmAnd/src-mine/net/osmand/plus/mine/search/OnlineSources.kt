package net.osmand.plus.mine.search

import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.clientNameFor

/**
 * Whom the search asks online, once for the whole app: what each of them has said, how often it was asked of late and how long it wants to be left alone is still known to the
 * page that is made anew when the phone is turned.
 */
class OnlineSources(app: OsmandApplication) {

	/** They are asked about parts of the world that no map on the phone has. */
	val cover = MapCover(app)

	private val answers = OnlineAnswers { host -> clientNameFor(app, host) }
	val names = OnlineSearch(app, answers)
	val world = WorldPlaces(answers, cover::has)
	val photon = Photon(app, answers)
}
