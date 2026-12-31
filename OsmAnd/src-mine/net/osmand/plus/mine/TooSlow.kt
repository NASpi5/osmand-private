package net.osmand.plus.mine

import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.privacy.DoorShutException
import java.net.ConnectException
import java.net.SocketTimeoutException

/** A server was reached, and has not got to the end of its answer in time. Without a connection it would not have been. */
internal val Throwable.isTooSlow: Boolean get() = this is SocketTimeoutException && "connect" !in message.orEmpty()

/** The server does not take the call though the phone is online: it is down, or keeps this phone out. What is thrown then is the same as without a connection, and asking again once there is one helps nobody. */
internal fun Throwable.isShutOut(app: OsmandApplication): Boolean = this is ConnectException && this !is DoorShutException && isSurelyOnline(app)
