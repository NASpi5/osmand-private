package android.os

/** The clock of the phone, for a computer. */
object SystemClock {
	fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000

	fun sleep(millis: Long) = Thread.sleep(millis)
}
