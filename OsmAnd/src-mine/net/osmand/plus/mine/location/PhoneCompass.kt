package net.osmand.plus.mine.location

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * The compass of the map: by Android's rotation vector, which has the gyroscope in it, so it follows at once and does not tremble. OsmAnd's orientation sensor was given up by Android long ago, and is
 * wrong as soon as the phone is held upright: see [Pointing].
 *
 * [screenTurn]: as Display.getRotation has it. [isCalm]: whether the values are to be evened out. [onTurn] hears which way the phone points, in degrees from the magnetic north. All of
 * it on the main thread, sixteen times a second.
 */
class PhoneCompass(private val screenTurn: () -> Int, private val isCalm: () -> Boolean, private val onTurn: (Float) -> Unit) : SensorEventListener {

	private val pointing = Pointing()
	private val pose = FloatArray(9)
	private val vector = FloatArray(4)

	var isOn = false
		private set

	/** How sure it is: SensorManager.SENSOR_STATUS_ACCURACY_HIGH and so on. That is the word of the magnetic sensor, as Android says nothing of it with the rotation vector. */
	var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
		private set

	/** False on a phone without a rotation vector. */
	fun start(sensors: SensorManager): Boolean {
		val held = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
		isOn = held != null && sensors.registerListener(this, held, SensorManager.SENSOR_DELAY_UI)
		if (isOn) {
			pointing.forget()
			sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
		}
		return isOn
	}

	fun stop(sensors: SensorManager) {
		isOn = false
		sensors.unregisterListener(this)
	}

	override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

	override fun onSensorChanged(event: SensorEvent) {
		if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
			accuracy = event.accuracy
		} else if (isOn && event.values.size >= 3) {
			// Some phones cannot take the fifth number, which says how sure it is
			val given = minOf(event.values.size, vector.size)
			System.arraycopy(event.values, 0, vector, 0, given)
			SensorManager.getRotationMatrixFromVector(pose, if (given == vector.size) vector else event.values)
			pointing.read(pose, screenTurn(), event.timestamp, isCalm())?.let(onTurn)
		}
	}
}
