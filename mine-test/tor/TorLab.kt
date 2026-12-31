package net.osmand.plus.mine.tor

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * What Tor says and what the app makes of it; and then a Tor that this computer has, with the settings that the app gives its own one: it finds its way, answers for servers by their names only, comes to each by
 * another way, begins anew when it is told to, and ends. TorLabKt <the program tor, or nothing>
 */
private class TorLab(private val program: String?) {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	private fun phase(percent: Int, rest: String = "") = "NOTICE BOOTSTRAP PROGRESS=$percent TAG=any SUMMARY=\"Any PROGRESS=7\"$rest"

	private fun news(phase: String?, listeners: String?, circuit: String = "0", isAsked: Boolean = false, isLate: Boolean = false) =
		torNewsOf(listOfNotNull(phase?.let { TOR_PHASE to it }, listeners?.let { TOR_LISTENERS to it }, TOR_CIRCUIT to circuit).toMap(), isAsked, isLate)

	private fun words() {
		val here = "\"127.0.0.1:41234\""
		fun says(what: String, wanted: TorNews, found: TorNews) = check(what, found == wanted, found)
		says("it says nothing yet", TorNews(TorStage.CONNECTS, 0), news("", ""))
		says("half of it is there", TorNews(TorStage.CONNECTS, 50), news(phase(50), here))
		says("all is there", TorNews(TorStage.READY, port = 41234), news(phase(100), here, "1"))
		says("it answers at two places, one of them a file", TorNews(TorStage.READY, port = 41234), news(phase(100), "\"unix:/x/y\" $here", "1"))
		says("it does not get on, by its own word", TorNews(TorStage.STUCK, 10), news("WARN BOOTSTRAP PROGRESS=10 TAG=conn WARNING=\"No route to host\" REASON=NOROUTE COUNT=10 RECOMMENDATION=warn", here))
		says("one relay did not answer", TorNews(TorStage.CONNECTS, 10), news("WARN BOOTSTRAP PROGRESS=10 TAG=conn WARNING=\"Connection refused\" REASON=CONNECTREFUSED COUNT=1 RECOMMENDATION=ignore", here))
		says("it has not got on for long", TorNews(TorStage.STUCK, 45), news(phase(45), here, isLate = true))
		says("after another network, and nobody asks", TorNews(TorStage.READY, port = 41234), news(phase(100), here))
		says("after another network, and somebody asks", TorNews(TorStage.CONNECTS, port = 41234), news(phase(100), here, isAsked = true))
		says("that lasts", TorNews(TorStage.STUCK, port = 41234), news(phase(100), here, isAsked = true, isLate = true))
		says("the port is not open yet", TorNews(TorStage.CONNECTS), news(phase(100), "", "1"))
	}

	private fun lines() {
		fun <T> with(answer: String, what: TorControl.() -> T): Pair<Result<T>, String> {
			val said = ByteArrayOutputStream()
			val control = TorControl(ByteArrayInputStream(answer.toByteArray()), said)
			return runCatching { control.what() } to said.toString()
		}
		val (two, asked) = with("250-status/bootstrap-phase=NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"\r\n250-traffic/read=77\r\n250 OK\r\n") { ask(TOR_PHASE, TOR_READ) }
		check("two answers to one question", two.getOrNull() == mapOf(TOR_PHASE to "NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"", TOR_READ to "77") &&
			asked == "GETINFO status/bootstrap-phase traffic/read\r\n", two)
		val (long, _) = with("250+a=\r\nfirst\r\n250 OK\r\n.\r\n250-b=2\r\n250 OK\r\n") { ask("a", "b") }
		check("one of many lines", long.getOrNull()?.get("b") == "2", long)
		check("it does not want to", with("552 Unrecognized key\r\n") { ask("a") }.first.exceptionOrNull() is IOException, "")
		check("it is gone", with("250-a=1\r\n") { ask("a") }.first.exceptionOrNull() is IOException, "")
	}

	/** The app's control over a real one. */
	private fun real(program: String) {
		val home = Files.createTempDirectory("tor", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))).toFile()
		val data = File(home, "data").apply { mkdirs() }
		val socket = File(home, "socket")
		val settings = File(home, "torrc")
		// This computer has no log like a phone's
		settings.writeText(torSettings(data.path, socket.path, ProcessHandle.current().pid().toInt(), null).replace("syslog", "file ${File(home, "log").path}"))
		val process = ProcessBuilder(program, "-f", settings.path, "--defaults-torrc", "/dev/null").inheritIO().start()
		try {
			val from = System.nanoTime()
			fun millis() = (System.nanoTime() - from) / 1_000_000
			while (!socket.exists() && process.isAlive && millis() < 20_000) Thread.sleep(50)
			check("it comes up with these settings", process.isAlive && socket.exists(), "${millis()} ms")
			val channel = SocketChannel.open(StandardProtocolFamily.UNIX)
			channel.connect(UnixDomainSocketAddress.of(socket.toPath()))
			val control = TorControl(Channels.newInputStream(channel), Channels.newOutputStream(channel))
			control.tell("AUTHENTICATE")
			control.tell("TAKEOWNERSHIP")
			fun look(isAsked: Boolean = false) = torNewsOf(control.ask(TOR_PHASE, TOR_LISTENERS, TOR_CIRCUIT, TOR_READ), isAsked, false)
			val before = look()
			check("it waits until there is a network", before.port == 0 && before.stage == TorStage.CONNECTS, before)
			control.tell("SETCONF DisableNetwork=0")
			val begun = System.nanoTime()
			val seen = LinkedHashSet<Int>()
			var news = look()
			while (news.stage != TorStage.READY && System.nanoTime() - begun < 240_000_000_000) {
				news.percent?.let(seen::add)
				Thread.sleep(100)
				news = look()
			}
			check("it finds its way", news.stage == TorStage.READY, "$news after ${(System.nanoTime() - begun) / 1_000_000} ms by $seen")
			val first = ask(news.port, "https://check.torproject.org/api/ip")
			check("who is asked sees an address of Tor's", first?.contains("\"IsTor\":true") == true, first)
			// Some turn Tor away
			val others = listOf("https://api.ipify.org", "https://ifconfig.me/ip", "https://icanhazip.com").map { ask(news.port, it)?.trim()?.takeIf { told -> ADDRESS.matches(told) } }
			val all = others + first?.let { Regex(""""IP":"([^"]+)"""").find(it)?.groupValues?.get(1) }
			check("two servers see two addresses, as a rule", all.filterNotNull().toSet().size > 1, all)
			val isRefused = try {
				Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", news.port))).use { it.connect(InetSocketAddress("1.1.1.1", 443), 20_000) }
				false
			} catch (e: IOException) {
				true
			}
			check("a server whose name was looked up already is not asked", isRefused, isRefused)
			val read = control.ask(TOR_READ)[TOR_READ]
			check("it tells how much has come", (read?.toLongOrNull() ?: 0) > 100_000, read)

			control.tell("SETCONF DisableNetwork=1")
			val without = look()
			check("without a network it takes no questions", without.port == 0, without)
			control.tell("SETCONF DisableNetwork=0")
			val anew = look()
			check("it takes some at once when it begins anew", anew.port != 0, anew)
			val asked = System.nanoTime()
			val second = ask(anew.port, "https://check.torproject.org/api/ip")
			check("and answers them", second?.contains("\"IsTor\":true") == true, "$second after ${(System.nanoTime() - asked) / 1_000_000} ms")
			check("and says so", look(isAsked = true).stage == TorStage.READY, look(isAsked = true))
			control.tell("SIGNAL SHUTDOWN")
			channel.close()
			check("it ends when it is told to", process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0, process.info().totalCpuDuration().orElse(null))
			val log = File(home, "log").readText()
			println(log.lines().filter { "[warn]" in it || "[err]" in it }.joinToString("\n"))
		} finally {
			process.destroyForcibly()
			home.deleteRecursively()
		}
	}

	/** By the library that the map asks by, and Android itself in much the same way: it hands the names of servers over. A way through Tor may be a bad one now and then, so there is another try. */
	private fun ask(port: Int, address: String): String? = (1..3).firstNotNullOfOrNull { askOnce(port, address) }

	private fun askOnce(port: Int, address: String): String? = try {
		val client = OkHttpClient.Builder().proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))).callTimeout(60, TimeUnit.SECONDS).build()
		client.newCall(Request.Builder().url(address).header("User-Agent", "map-app-test/1.0").build()).execute().use { answer -> answer.body?.string()?.takeIf { answer.isSuccessful } }
	} catch (e: IOException) {
		println("  $address: $e")
		null
	}

	fun run() {
		words()
		lines()
		if (program != null) {
			real(program)
		}
		println("$right right, $wrong wrong")
		exitProcess(if (wrong == 0) 0 else 1)
	}

	private companion object {
		val ADDRESS = Regex("""[0-9a-fA-F.:]{7,45}""")
	}
}

fun main(arguments: Array<String>) = TorLab(arguments.firstOrNull()).run()
