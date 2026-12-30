package net.osmand.plus.mine

import net.osmand.plus.OsmandApplication
import net.osmand.plus.Version
import okhttp3.OkHttp

/**
 * What the app calls itself to a service that asks its clients who they are: its name, its version, and the public home of
 * its source, by which its owner can be reached. That address names its owner, so it goes only to the two that want one of
 * every app: Wikipedia, and Transitous unless that is switched off.
 */
fun clientName(app: OsmandApplication): String =
	"Mapsand/${Version.getAppVersion(app).ifEmpty { "0" }} (https://github.com/NASpi5/osmand-private)"

/**
 * The same for whatever service is at that [host]. Those of OpenStreetMap and Wikimedia have it in their rules that an app names itself. Who does not ask for a name gets none: few
 * people have this app, and by its name one of them could be told from all others.
 */
fun clientNameFor(app: OsmandApplication, host: String): String = when {
	host == "wikipedia.org" || host.endsWith(".wikipedia.org") -> clientName(app)
	host in NAMELESS -> NO_NAME
	else -> PLAIN_CLIENT_NAME
}

const val PLAIN_CLIENT_NAME = "Mapsand, a map app for Android"

/** What a great many apps say, by the library that they go online with. */
const val NO_NAME = "okhttp/${OkHttp.VERSION}"

private val NAMELESS = setOf("photon.komoot.io", "api.postcodes.io")
