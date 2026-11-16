package com.example.mirage_app

import android.hardware.camera2.CameraCharacteristics
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera

/** Back-camera lens and sensor size, enough to turn image rows into ground distances. */
data class CameraOptics(
    val focalMm: Float,
    val sensorLongMm: Float,
    val sensorShortMm: Float,
    val fromDevice: Boolean,
) {
    /**
     * Focal length in pixels for a portrait PreviewView of [width]×[height] in FILL_CENTER mode.
     * Assumes the 4:3 preview stream (CameraX's default) covers the whole active sensor area.
     */
    fun focalPx(width: Double, height: Double): Double =
        focalMm * maxOf(height / sensorLongMm, width / sensorShortMm)

    companion object {
        /** A typical 26 mm-equivalent main camera, used until the real values are read. */
        val Fallback = CameraOptics(focalMm = 4.5f, sensorLongMm = 6.0f, sensorShortMm = 4.5f, fromDevice = false)

        @OptIn(ExperimentalCamera2Interop::class)
        fun of(camera: Camera): CameraOptics {
            val info = Camera2CameraInfo.from(camera.cameraInfo)
            val focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            val physical = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            if (focal == null || focal <= 0f || physical == null) return Fallback

            // The preview is read from the active array, which can be slightly smaller than the physical sensor.
            val pixels = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val active = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            var widthMm = physical.width
            var heightMm = physical.height
            if (pixels != null && active != null && pixels.width > 0 && pixels.height > 0) {
                widthMm *= active.width().toFloat() / pixels.width
                heightMm *= active.height().toFloat() / pixels.height
            }
            return CameraOptics(
                focalMm = focal,
                sensorLongMm = maxOf(widthMm, heightMm),
                sensorShortMm = minOf(widthMm, heightMm),
                fromDevice = true,
            )
        }
    }
}
