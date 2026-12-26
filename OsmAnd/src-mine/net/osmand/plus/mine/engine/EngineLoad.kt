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
import kotlin.math.abs

/**
 * What the app's threads took of the phone's processors over a stretch of time, for the report: which thread
 * is the busy one says where a map that stutters loses its time, in the app's own drawing (main, RenderThread),
 * in the engine's drawing or in its work on tiles.
 *
 * How much they took together is read from the process's own clock at both ends of the stretch: one call each,
 * which costs nothing. Which thread took it, the kernel tells for each thread in a file of its own (/proc):
 * some hundred small files, read on a thread of their own that stands behind all other work. All of them are
 * read at the end of a stretch, when the map rests. Where a stretch begins with a finger on the map, only the
 * few threads that were the busiest of late are read: nothing is to take a processor for long at the moment
 * the finger's moves come in. One of these for each kind of stretch that is told of.
 */
internal class EngineLoad {

	// On the worker alone: all the threads' counts when they were last read, the few that were read where the
	// stretch began, and which few those are
	private var all: Sample? = null
	private var from: Sample? = null
	private var busiest = IntArray(0)

	private val lock = Any()
	private var beganAt = 0L
	private var usedAtBegin = 0L
	private var markedAt = 0L
	private var usedAtMark = 0L

	/**
	 * A stretch begins here. [counted]: every thread's count is read now, for a stretch that does not begin
	 * with a finger on the map (a trip's, which begins with a fix).
	 */
	fun begin(counted: Boolean = false) {
		val used = Process.getElapsedCpuTime()
		synchronized(lock) {
			beganAt = System.nanoTime()
			usedAtBegin = used
			markedAt = 0L
		}
		worker.execute {
			from = when {
				!counted -> sampled(busiest)
				// The stretch before this one has just ended, and all was read for it: that holds here too
				else -> all?.takeIf { abs(used - it.used) <= SLACK_MILLIS } ?: sampled(null)?.also { all = it }
			}
		}
	}

	/** The stretch has come this far: it is told up to here, unless it comes further. */
	fun mark() {
		synchronized(lock) {
			if (beganAt != 0L) {
				markedAt = System.nanoTime()
				usedAtMark = Process.getElapsedCpuTime()
			}
		}
	}

	/**
	 * The stretch that began with [begin] ends here, or where [mark] was last called (a movement is told of
	 * a moment after it has ended). [done] gets, on the main thread, what the threads took meanwhile, as a part
	 * of a sentence that begins with a semicolon; nothing where that cannot be told.
	 */
	fun end(done: (String) -> Unit) {
		var seconds = 0.0
		var took = 0L
		var usedBefore = 0L
		synchronized(lock) {
			if (beganAt != 0L) {
				if (markedAt == 0L) {
					markedAt = System.nanoTime()
					usedAtMark = Process.getElapsedCpuTime()
				}
				seconds = (markedAt - beganAt) / 1e9
				took = usedAtMark - usedAtBegin
				usedBefore = usedAtBegin
				beganAt = 0L
			}
		}
		worker.execute {
			val began = from
			from = null
			var told = ""
			if (seconds > 0.0) {
				val earlier = all
				val now = sampled(null)
				told = told(began, now, seconds, took, usedBefore)
				if (now != null) {
					// The busiest since the reading before this one: the next stretch that begins with a finger
					// reads those
					busiest = busiest(earlier, now)
					all = now
				}
			}
			main.post { done(told) }
		}
	}

	/** What each thread had used by then (its name and the ticks it ran), and the whole process in milliseconds. */
	private class Sample(val used: Long, val threads: Map<Int, Pair<String, Long>>)

	companion object {
		private val LOG = PlatformUtil.getLog(EngineLoad::class.java)

		private const val TASKS = "/proc/self/task"

		// What follows the name in a thread's line, counted from its state: the time it ran in the app's own
		// code and in the kernel's, in the kernel's ticks
		private const val OWN_TIME = 11
		private const val KERNEL_TIME = 12

		/** So many kinds of thread are named, the busiest first. */
		private const val MOST_NAMED = 6

		/** So many threads are read where a stretch begins with a finger. */
		private const val MOST_READ = 16

		/**
		 * What the app may have used between the stretch's beginning and the reading for it, in milliseconds
		 * of a processor, for the threads still to be named: more than that, and more than a quarter of what
		 * the stretch took, and the reading came too late to tell of the stretch.
		 */
		private const val SLACK_MILLIS = 40L

		private val DIGITS = Regex("[0-9]+")
		private val SEPARATORS = Regex("[-_ #:.]+")

		/** One for all: the readings are done in the order they were asked for, and behind all other work. */
		private val worker = Executors.newSingleThreadExecutor { work ->
			Thread({
				Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
				work.run()
			}, "mapsand-load").apply { isDaemon = true }
		}
		private val main = Handler(Looper.getMainLooper())

		/** The counts of [only] these threads, or of all. */
		private fun sampled(only: IntArray?): Sample? = try {
			sample(only)
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: what the threads took could not be read", e)
			null
		}

		private fun sample(only: IntArray?): Sample? {
			val used = Process.getElapsedCpuTime()
			val tasks = only?.map { it.toString() } ?: File(TASKS).list()?.toList() ?: return null
			val threads = HashMap<Int, Pair<String, Long>>(tasks.size * 2)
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
				threads[id] = Pair(line.substring(open + 1, close), ticks)
			}
			return Sample(used, threads)
		}

		/** What a thread ran between two readings. One that began meanwhile has used what it has. */
		private fun ran(from: Sample?, id: Int, now: Pair<String, Long>): Long {
			val earlier = from?.threads?.get(id)
			return if (earlier != null && earlier.first == now.first && now.second >= earlier.second) {
				now.second - earlier.second
			} else {
				now.second
			}
		}

		private fun busiest(from: Sample?, to: Sample): IntArray =
			to.threads.entries.map { it.key to ran(from, it.key, it.value) }.filter { it.second > 0L }
				.sortedByDescending { it.second }.take(MOST_READ).map { it.first }.toIntArray()

		/**
		 * [took]: what the process used over the stretch's [seconds], in milliseconds. [usedBefore]: what it
		 * had used when the stretch began, by which the reading [from] is known to be of then or not.
		 */
		private fun told(from: Sample?, to: Sample?, seconds: Double, took: Long, usedBefore: Long): String {
			if (took < 0L) {
				return ""
			}
			val share = 100.0 * took / 1000.0 / seconds
			val all = String.format(Locale.US, "; the app's threads took %.0f%% of one processor", share)
			val ticksASecond = Os.sysconf(OsConstants._SC_CLK_TCK)
			if (from == null || to == null || from.threads.isEmpty() || took == 0L || ticksASecond <= 0L
				|| from.used - usedBefore > maxOf(SLACK_MILLIS, took / 4)) {
				return all
			}
			// Threads of one kind count as one: the engine's workers, a pool of the app's. Only those that were
			// read where the stretch began: the rest is what is left of the whole
			val kinds = HashMap<String, Long>()
			val own = Process.myPid()
			var read = 0L
			for ((id, earlier) in from.threads) {
				val now = to.threads[id] ?: continue
				if (now.first != earlier.first || now.second <= earlier.second) {
					continue
				}
				val kind = if (id == own) "main" else kindOf(now.first)
				kinds[kind] = (kinds[kind] ?: 0L) + now.second - earlier.second
				read += now.second - earlier.second
			}
			if (read == 0L) {
				return all
			}
			// The counts run a moment past the stretch (they are read after it has ended), so they can come to
			// more than the whole: then each kind has its part of the whole
			val whole = took * ticksASecond / 1000.0
			val scale = if (read > whole) whole / read else 1.0
			val named = kinds.entries.sortedByDescending { it.value }.take(MOST_NAMED).joinToString(", ") {
				String.format(Locale.US, "%s %.0f%%", it.key, 100.0 * it.value * scale / ticksASecond / seconds)
			}
			val others = 100.0 * (whole - read * scale) / ticksASecond / seconds
			return "$all, most: $named" + if (from.threads.size < to.threads.size && others >= 1.0) {
				String.format(Locale.US, ", other threads %.0f%%", others)
			} else {
				""
			}
		}

		/** A thread's name without its number: "Worker 3" and "Worker 4" are one kind. */
		private fun kindOf(name: String): String {
			val kind = name.replace(DIGITS, "").replace(SEPARATORS, " ").trim()
			return kind.ifEmpty { "unnamed" }
		}
	}
}
