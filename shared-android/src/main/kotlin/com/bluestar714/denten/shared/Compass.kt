package com.bluestar714.denten.shared

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import denten.smoothHeading
import denten.turnBetween
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 端末が向いている方角(真北が 0、時計回り) */
data class Heading(val degrees: Double, val reliable: Boolean = true)

/** コンパスの無い端末では、歩いている向き(GPS)で代用する。 */
class Compass(context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val _heading = MutableStateFlow<Heading?>(null)
    val heading: StateFlow<Heading?> = _heading.asStateFlow()
    private var smooth: Double? = null
    private var declination = 0f
    private var reliable = true

    fun start() {
        sensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() {
        sensors.unregisterListener(this)
        smooth = null
        _heading.value = null
    }

    fun onLocation(l: Location) {
        declination = GeomagneticField(l.latitude.toFloat(), l.longitude.toFloat(), l.altitude.toFloat(), System.currentTimeMillis()).declination
        if (sensor == null && l.hasBearing() && l.hasSpeed() && l.speed > 0.7f) _heading.value = Heading(l.bearing.toDouble())
    }

    override fun onSensorChanged(e: SensorEvent) {
        val r = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(r, e.values)
        val azimuth = Math.toDegrees(SensorManager.getOrientation(r, FloatArray(3))[0].toDouble()) + declination
        val v = smoothHeading(smooth, azimuth).also { smooth = it }
        val last = _heading.value
        // 画面の描き直しを減らすため、2度以上動いたときだけ知らせる
        if (last == null || last.reliable != reliable || abs(turnBetween(last.degrees, v)) >= 2) _heading.value = Heading(v, reliable)
    }

    override fun onAccuracyChanged(s: Sensor, accuracy: Int) {
        reliable = accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
    }
}
