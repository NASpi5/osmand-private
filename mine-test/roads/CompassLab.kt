package net.osmand.plus.mine.location

import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.system.exitProcess

/** Which way the phone is pointed, held in one way and another, and how that follows it when it turns. */
private class CompassLab {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	/** The pose of a phone whose owner looks to [way], its upper edge raised by [pitch] from the table, then leant over to the right by [lean]. As Android has it: a row for the east, one for the north, one for the sky. */
	private fun pose(way: Double, pitch: Double, lean: Double = 0.0): FloatArray {
		val (sinWay, cosWay) = sin(Math.toRadians(way)) to cos(Math.toRadians(way))
		val (sinPitch, cosPitch) = sin(Math.toRadians(pitch)) to cos(Math.toRadians(pitch))
		val across = doubleArrayOf(cosWay, -sinWay, 0.0)
		val along = doubleArrayOf(sinWay * cosPitch, cosWay * cosPitch, sinPitch)
		val out = doubleArrayOf(-sinWay * sinPitch, -cosWay * sinPitch, cosPitch)
		val (sinLean, cosLean) = sin(Math.toRadians(lean)) to cos(Math.toRadians(lean))
		// Turned about the axis that comes out of the screen, clockwise for who looks at it
		return FloatArray(9) {
			val row = it / 3
			when (it % 3) {
				0 -> across[row] * cosLean - along[row] * sinLean
				1 -> across[row] * sinLean + along[row] * cosLean
				else -> out[row]
			}.toFloat()
		}
	}

	private fun off(found: Float?, wanted: Double): Double = if (found == null) 999.0 else abs(MapUtils.degreesDiff(found.toDouble(), wanted))

	private fun points(what: String, wanted: Double, pose: FloatArray, screenTurn: Int = 0, most: Double = 0.5) {
		val found = Pointing().read(pose, screenTurn, 1)
		check(what, off(found, wanted) <= most && found!! in 0f..360f, found)
	}

	fun run() {
		for (way in listOf(0.0, 45.0, 135.0, 200.0, 359.0)) {
			for (pitch in listOf(0.0, 30.0, 60.0, 80.0, 90.0, 100.0)) {
				points("looking to $way, the phone raised by $pitch", way, pose(way, pitch))
			}
			// On its side: the right edge is up, then the left one, and the phone upside down
			points("to $way, lying on the table for a wide screen", way, pose(way, 0.0, -90.0), 1)
			points("to $way, held upright for a wide screen", way, pose(way, 85.0, -90.0), 1)
			points("to $way, for a wide screen the other way", way, pose(way, 40.0, 90.0), 3)
			points("to $way, upside down", way, pose(way, 40.0, 180.0), 2)
		}
		points("upright and leant over", 70.0, pose(70.0, 88.0, 25.0), most = 3.0)
		points("above the head of somebody who lies", 70.0, pose(250.0, 180.0))
		check("over the head it points nowhere", Pointing().read(pose(70.0, 125.0), 0, 1) == null, Pointing().read(pose(70.0, 125.0), 0, 1))

		// Sixteen values a second, as Android gives them for what is on the screen
		val step = 60_000_000L
		fun follow(seconds: Double, noise: Double, way: (Double) -> Double): List<Double> {
			val pointing = Pointing()
			val random = Random(7)
			return (0..(seconds * 1e9 / step).toInt()).map { number ->
				val at = number * step / 1e9
				off(pointing.read(pose(way(at) + (random.nextDouble() - 0.5) * 2 * noise, 50.0), 0, 1 + number * step), way(at))
			}
		}
		val rest = follow(20.0, 1.0) { 0.0 }
		check("at rest it hardly trembles", rest.drop(5).max() < 0.7, rest.max())
		val slow = follow(12.0, 0.2) { 340 + it * 5 }
		check("it follows a slow turn, past the north", slow.max() < 2, slow.max())
		val quick = follow(4.0, 0.2) { (it.coerceIn(1.0, 2.0) - 1) * 90 }
		check("and a quick one", quick.max() < 10, quick.max())
		check("and is there with its end", quick.drop((2.12e9 / step).toInt()).max() < 3, quick.drop((2.12e9 / step).toInt()).max())
		val raw = Pointing().run { read(pose(10.0, 0.0), 0, 1, false); read(pose(40.0, 0.0), 0, step, false) }
		check("as it comes, if that is wanted", off(raw, 40.0) < 0.5, raw)
		val rested = Pointing().run { read(pose(10.0, 0.0), 0, 1); read(pose(190.0, 0.0), 0, step * 100) }
		check("after a rest it begins anew", off(rested, 190.0) < 0.5, rested)

		println("$right right, $wrong wrong")
		if (wrong > 0) {
			exitProcess(1)
		}
	}
}

fun main() = CompassLab().run()
