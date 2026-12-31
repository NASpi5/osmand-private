package net.osmand.plus.mine.tor

import java.net.InetSocketAddress

/** How the app gets at Tor. */
interface TorWay {

	/** How it is just now. Whoever draws this draws it anew once it is otherwise. */
	val news: TorNews

	/** Where it takes questions, or null while it takes none. */
	fun spot(): InetSocketAddress?

	/** Whether the app goes online by it from now on. */
	fun choose(isChosen: Boolean)

	/** A question goes there, or would if it could. */
	fun want()

	/** Other connections, and by that other addresses for the services to see. If it does not run: another try. */
	fun renew()
}
