package net.osmand.plus.mine

import java.net.SocketTimeoutException

/** A server was reached, and has not got to the end of its answer in time. Without a connection it would not have been. */
internal val Throwable.isTooSlow: Boolean get() = this is SocketTimeoutException && "connect" !in message.orEmpty()
