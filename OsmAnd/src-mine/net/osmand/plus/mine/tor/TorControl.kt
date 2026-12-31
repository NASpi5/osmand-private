package net.osmand.plus.mine.tor

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** What a program and its Tor say to each other: a line there, and an answer of one or more lines back (Tor's control-spec). For one thread. */
class TorControl(input: InputStream, private val output: OutputStream) {

	private val lines = input.bufferedReader(Charsets.UTF_8)

	/** Tor is to do this. Fails if it does not want to. */
	@Throws(IOException::class)
	fun tell(line: String) {
		say(line)
	}

	/** What Tor knows of each of these [names]. */
	@Throws(IOException::class)
	fun ask(vararg names: String): Map<String, String> = say("GETINFO " + names.joinToString(" ")).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }

	private fun say(line: String): List<String> {
		output.write("$line\r\n".toByteArray())
		output.flush()
		val told = mutableListOf<String>()
		while (true) {
			val answer = lines.readLine() ?: throw EOFException("Tor is gone")
			// A number of three digits, a sign that says whether more comes, and the words
			if (answer.length < 4) {
				throw IOException("Tor says something else: $answer")
			}
			told.add(answer.substring(4))
			when (answer[3]) {
				' ' -> if (answer[0] == '2') return told else throw IOException("Tor does not want to: $answer")
				// Some lines more of the same, up to one with a dot
				'+' -> while ((lines.readLine() ?: throw EOFException("Tor is gone")) != ".") Unit
			}
		}
	}
}
