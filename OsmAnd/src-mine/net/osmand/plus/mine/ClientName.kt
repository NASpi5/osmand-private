package net.osmand.plus.mine

import net.osmand.plus.OsmandApplication
import net.osmand.plus.Version

/**
 * What the app calls itself to a service that asks its clients who they are: its name, its version, and the public home of
 * its source, by which its owner can be reached. That address names its owner, so it goes only to the two that want one of
 * every app: Wikipedia, and Transitous unless that is switched off.
 */
fun clientName(app: OsmandApplication): String =
	"Mapsand/${Version.getAppVersion(app).ifEmpty { "0" }} (https://github.com/NASpi5/osmand-private)"

/** The same for whatever service is at that [host]: all but Wikipedia learn only which app it is, the same for every phone. */
fun clientNameFor(app: OsmandApplication, host: String): String =
	if (host == "wikipedia.org" || host.endsWith(".wikipedia.org")) clientName(app) else PLAIN_CLIENT_NAME

const val PLAIN_CLIENT_NAME = "Mapsand, a map app for Android"
