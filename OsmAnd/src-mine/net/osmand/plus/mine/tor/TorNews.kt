package net.osmand.plus.mine.tor

/** How Tor is, as the app sees it. */
enum class TorStage {
	/** It does not run: the app does not go online by it, or nobody has had the app on the screen for a while. */
	OFF,
	/** On its way, as far as is known. */
	CONNECTS,
	/** It does not get on: the network that the phone is in may let nobody through to it. */
	STUCK,
	/** It waits until the phone has a network. */
	OFFLINE,
	READY,
	/** It could not be started, or has gone down again and again. */
	FAILED
}

/** [percent]: how far it has come with what it needs to know, at a start. [port]: where it takes questions on this phone, 0 while it takes none. It does take some at once after a change of network, and answers a little later. */
data class TorNews(val stage: TorStage, val percent: Int? = null, val port: Int = 0)

/** What Tor says of itself, by these names. */
internal const val TOR_PHASE = "status/bootstrap-phase"
internal const val TOR_LISTENERS = "net/listeners/socks"
internal const val TOR_CIRCUIT = "status/circuit-established"
internal const val TOR_READ = "traffic/read"

private val PROGRESS = Regex("""\bPROGRESS=(\d+)""")
private val LISTENER = Regex(""""127\.0\.0\.1:(\d+)"""")
private const val WHOLE = 100

/**
 * What [told] comes to. [isAsked]: somebody has asked something since Tor began with its connections: it makes no way where nobody wants to go, and all is well then. [isLate]: it has not got on for long.
 */
internal fun torNewsOf(told: Map<String, String>, isAsked: Boolean, isLate: Boolean): TorNews {
	val phase = told[TOR_PHASE].orEmpty()
	val percent = PROGRESS.find(phase)?.groupValues?.get(1)?.toIntOrNull() ?: 0
	val port = LISTENER.find(told[TOR_LISTENERS].orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 0
	val isThrough = told[TOR_CIRCUIT] == "1"
	// At a start it knows no way yet, and a question would wait for as long as that takes
	val open = if (percent == WHOLE) port else 0
	return when {
		open != 0 && (isThrough || !isAsked) -> TorNews(TorStage.READY, port = open)
		isLate || phase.startsWith("WARN") && "RECOMMENDATION=warn" in phase -> TorNews(TorStage.STUCK, percent.takeIf { it < WHOLE }, open)
		else -> TorNews(TorStage.CONNECTS, percent.takeIf { it < WHOLE }, open)
	}
}
