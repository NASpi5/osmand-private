package net.osmand.plus.mine.transit

import android.os.SystemClock

/** What a service was asked for once, for as long as that is good: at most so many answers, the ones used last. */
internal class Kept<T>(private val most: Int, private val millis: Long = Long.MAX_VALUE) {

	private class Entry<T>(val value: T, val at: Long)

	private val entries = LinkedHashMap<String, Entry<T>>(16, 0.75f, true)

	/** The answer that is kept, or what [ask] gives. */
	fun get(key: String, ask: () -> T): T = find(key) ?: ask().also { put(key, it) }

	fun find(key: String): T? = synchronized(entries) { entries[key] }?.takeIf { SystemClock.elapsedRealtime() - it.at < millis }?.value

	fun clear() = synchronized(entries) { entries.clear() }

	fun put(key: String, value: T) = synchronized(entries) {
		entries[key] = Entry(value, SystemClock.elapsedRealtime())
		while (entries.size > most) {
			entries.remove(entries.keys.first())
		}
	}
}
