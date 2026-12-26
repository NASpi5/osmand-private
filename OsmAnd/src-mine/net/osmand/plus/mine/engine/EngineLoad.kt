package net.osmand.plus.mine.engine

import android.os.Handler
import android.os.Looper
import android.os.Process
import android.system.Os
import android.system.OsConstants
import net.osmand.PlatformUtil
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors

/**
 * What the app's threads took of the phone's processors over a stretch of time, for the report: which thread
 * is the busy one says where a map that stutters loses its time, in the app's own drawing (main, RenderThread),
 * in the engine's drawing or in its work on tiles. The kernel counts for each thread how long it ran (/proc);
 * that is read at both ends of a stretch on a thread of its own: some hundred small files are no work for the
 * main thread in the middle of a movement. One of these for each kind of stretch that is told of.
 */
internal class EngineLoad {

	/** Where the stretch began. Read and written on the worker alone. */
	private var from: Sample? = null

	/** A stretch begins here. */
	fun begin() {
		worker.execute { from = sampled() }
	}

	/**
	 * The stretch that began with [begin] ends here. [done] gets, on the main thread, what the threads took
	 * meanwhile, as a part of a sentence that begins with a semicolon; nothing where that cannot be told.
	 * The shares are of the time between the two ends, or of [millis] where the stretch is known to have been
	 * shorter than that (a movement is told of a moment after it has ended).
	 */
	fun end(millis: Long = 0L, done: (String) -> Unit) {
		worker.execute {
			val began = from
			from = null
			val ended = if (began == null) null else sampled()
			val told = if (began == null || ended == null) "" else told(began, ended, millis)
			main.post { done(told) }
		}
	}

	/** What each thread had used by [at]: its name and the ticks it ran. */
	private class Sample(val at: Long, val used: Map<Int, Pair<String, Long>>)

	companion object {
		private val LOG = PlatformUtil.getLog(EngineLoad::class.java)

		private const val TASKS = "/proc/self/task"

		// What follows the name in a thread's line, counted from its state: the time it ran in the app's own
		// code and in the kernel's, in the kernel's ticks
		private const val OWN_TIME = 11
		private const val KERNEL_TIME = 12

		/** So many kinds of thread are named, the busiest first. */
		private const val MOST_NAMED = 6

		private val DIGITS = Regex("[0-9]+")
		private val SEPARATORS = Regex("[-_ #:.]+")

		/** One for all: the ends of stretches are read in the order they came in. */
		private val worker = Executors.newSingleThreadExecutor {
			Thread(it, "mapsand-load").apply { isDaemon = true }
		}
		private val main = Handler(Looper.getMainLooper())

		private fun sampled(): Sample? = try {
			sample()
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: what the threads took could not be read", e)
			null
		}

		private fun sample(): Sample? {
			val tasks = File(TASKS).list() ?: return null
			val used = HashMap<Int, Pair<String, Long>>(tasks.size * 2)
			for (task in tasks) {
				val id = task.toIntOrNull() ?: continue
				val line = try {
					File("$TASKS/$task/stat").readText()
				} catch (e: IOException) {
					// A thread that ended meanwhile
					continue
				}
				// "id (name) state ...": a name may hold blanks and brackets, so the rest is read from its last
				// bracket on
				val open = line.indexOf('(')
				val close = line.lastIndexOf(')')
				if (open < 0 || close < open) {
					continue
				}
				val rest = line.substring(close + 1).trim().split(' ')
				if (rest.size <= KERNEL_TIME) {
					continue
				}
				val ticks = (rest[OWN_TIME].toLongOrNull() ?: continue) + (rest[KERNEL_TIME].toLongOrNull() ?: continue)
				used[id] = Pair(line.substring(open + 1, close), ticks)
			}
			return Sample(System.nanoTime(), used)
		}

		private fun told(from: Sample, to: Sample, millis: Long): String {
			val between = (to.at - from.at) / 1e9
			val seconds = if (millis > 0L && millis / 1000.0 < between) millis / 1000.0 else between
			val ticksASecond = Os.sysconf(OsConstants._SC_CLK_TCK)
			if (seconds <= 0.0 || ticksASecond <= 0L) {
				return ""
			}
			// Threads of one kind count as one: the engine's workers, a pool of the app's
			val kinds = HashMap<String, Long>()
			var all = 0L
			val own = Process.myPid()
			for ((id, now) in to.used) {
				val before = from.used[id]
				// A thread that began meanwhile has used what it has, and so has one whose number was given anew
				val took = if (before != null && before.first == now.first && now.second >= before.second) {
					now.second - before.second
				} else {
					now.second
				}
				if (took <= 0L) {
					continue
				}
				val kind = if (id == own) "main" else kindOf(now.first)
				kinds[kind] = (kinds[kind] ?: 0L) + took
				all += took
			}
			if (all == 0L) {
				return ""
			}
			val named = kinds.entries.sortedByDescending { it.value }.take(MOST_NAMED).joinToString(", ") {
				String.format(Locale.US, "%s %.0f%%", it.key, 100.0 * it.value / ticksASecond / seconds)
			}
			return String.format(Locale.US, "; the app's threads took %.0f%% of one processor, most: %s",
				100.0 * all / ticksASecond / seconds, named)
		}

		/** A thread's name without its number: "Worker 3" and "Worker 4" are one kind. */
		private fun kindOf(name: String): String {
			val kind = name.replace(DIGITS, "").replace(SEPARATORS, " ").trim()
			return kind.ifEmpty { "unnamed" }
		}
	}
}
