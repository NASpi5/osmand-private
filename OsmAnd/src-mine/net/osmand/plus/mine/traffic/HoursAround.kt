package net.osmand.plus.mine.traffic

private const val HOURS = 7
private const val HOUR_MS = 3600_000L

/** Seven times an hour apart, as many of them before [at] as after it. Those that would be before [earliest] come after the others instead. */
internal fun hoursAround(at: Long, earliest: Long): List<Long> {
	val before = ((at - earliest) / HOUR_MS).coerceIn(0, HOURS / 2L)
	return List(HOURS) { at + (it - before) * HOUR_MS }
}
