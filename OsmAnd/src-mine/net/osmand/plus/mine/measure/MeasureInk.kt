package net.osmand.plus.mine.measure

/** The colours of a way that is measured: a dark line with a light edge, and on a dark map or a picture from above the other way round. */
internal enum class MeasureInk(val line: Int, val edge: Int) {
	DARK(0xFF22272E.toInt(), 0xFFFFFFFF.toInt()),
	LIGHT(0xFFFFFFFF.toInt(), 0xFF22272E.toInt());

	companion object {
		fun on(isDark: Boolean) = if (isDark) LIGHT else DARK
	}
}
