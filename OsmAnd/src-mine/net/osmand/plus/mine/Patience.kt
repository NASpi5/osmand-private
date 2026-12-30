package net.osmand.plus.mine

/** The least time that an answer is waited for, in milliseconds: through Tor all takes longer. Set by [net.osmand.plus.mine.privacy.OnlineDoor]. */
@Volatile
internal var leastPatience = 0

/** How long to wait for a server that is given [millis] otherwise. */
internal fun patience(millis: Int): Int = maxOf(millis, leastPatience)
