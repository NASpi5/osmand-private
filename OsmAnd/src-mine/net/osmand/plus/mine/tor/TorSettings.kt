package net.osmand.plus.mine.tor

/**
 * What the app's own Tor reads as it starts. It takes questions from this phone only, at a port that it picks itself, and none whose server was looked up already: that would have told somebody. Each server
 * is asked by a way of its own, so no two services see the same address. It begins without a network, and the app tells it once there is one. If nobody asks anything for ten minutes it rests, until somebody does.
 *
 * [data]: the folder with what it has learnt. [socket]: where it is told what to do. [owner]: the process that it ends with. [behind]: a SOCKS server that all of its own connections are to go by, for the tests.
 */
internal fun torSettings(data: String, socket: String, owner: Int, behind: String?): String = listOfNotNull(
	"DataDirectory $data",
	"ControlSocket $socket",
	"__OwningControllerProcess $owner",
	"DisableNetwork 1",
	"SocksPort 127.0.0.1:auto IsolateDestAddr",
	"SafeSocks 1",
	"ClientOnly 1",
	"NoExec 1",
	"DormantCanceledByStartup 1",
	"DormantClientTimeout 10 minutes",
	"Log notice syslog",
	behind?.let { "Socks5Proxy $it" }
).joinToString("\n", postfix = "\n")
