package net.osmand.plus.mine

import net.osmand.plus.OsmandApplication
import net.osmand.plus.Version

/**
 * What the app calls itself to a service that asks its clients who they are: its name, its version, and the public home of
 * its source, by which its owner can be reached. That address names its owner, so it goes to nobody without their yes:
 * Wikipedia has it, and Transitous once its switch is on.
 */
fun clientName(app: OsmandApplication): String =
	"Mapsand/${Version.getAppVersion(app).ifEmpty { "0" }} (https://github.com/NASpi5/osmand-private)"
