package net.osmand.plus.mine.transit

import java.util.Locale

/**
 * As on Google's badges: a long railway's initials ("London North Eastern Railway" is LNER, "Great Western Railway" GWR), any
 * other name in full.
 */
fun shortLineName(name: String, mode: String): String {
	val words = name.split(' ').filter { it.isNotEmpty() }
	return if (mode == "national-rail" && words.size >= 3 && words.last().startsWith("Railway")) {
		words.joinToString("") { it.take(1) }.uppercase(Locale.UK)
	} else {
		name
	}
}

/** How people say it: "Victoria" is the Victoria line, and "24" is bus 24. */
fun lineTitle(name: String, mode: String): String = when (mode) {
	"bus" -> "Bus $name"
	"river-bus" -> "River bus $name"
	"tube", "overground", "elizabeth-line" -> if (name.endsWith("line", ignoreCase = true)) name else "$name line"
	else -> name
}
