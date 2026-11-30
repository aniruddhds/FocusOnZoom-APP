package com.example.myapp

import android.app.Activity
import android.graphics.ImageFormat
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.sqrt

// Reads lens details for the back cameras and shows them on screen. It never opens the camera.
class ZoomProbeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(32, 32, 32, 32)
            text = buildReport()
        }
        setContentView(ScrollView(this).apply { addView(text) })
    }

    private fun buildReport(): String {
        val out = StringBuilder()
        val manager = getSystemService(CAMERA_SERVICE) as CameraManager
        out.appendLine("Android API ${Build.VERSION.SDK_INT}")
        out.appendLine()

        for (id in manager.cameraIdList) {
            val c = manager.getCameraCharacteristics(id)
            if (c.get(CameraCharacteristics.LENS_FACING) != CameraMetadata.LENS_FACING_BACK) continue
            describe(manager, id, out)

            // Physical lenses behind a logical back camera (Android 10 and newer).
            if (Build.VERSION.SDK_INT >= 29) {
                for (physId in c.physicalCameraIds) {
                    runCatching { describe(manager, physId, out, indent = "  ") }
                        .onFailure { out.appendLine("  $physId: ${it.javaClass.simpleName}") }
                }
            }
            out.appendLine()
        }
        return out.toString()
    }

    private fun describe(
        manager: CameraManager,
        id: String,
        out: StringBuilder,
        indent: String = ""
    ) {
        val c = manager.getCameraCharacteristics(id)
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val isLogical = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in caps

        out.appendLine("${indent}Camera $id ${if (isLogical) "(logical)" else "(lens)"}")

        val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        out.appendLine("$indent  focal length (mm): ${focal?.joinToString { "%.2f".format(it) } ?: "none"}")

        val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (size != null && focal != null && focal.isNotEmpty()) {
            // 35mm equivalent = focal length x 43.27 / sensor diagonal (both in mm).
            val diagonal = sqrt(size.width * size.width + size.height * size.height)
            val equiv = focal.map { it * 43.27f / diagonal }
            out.appendLine("$indent  35mm equivalent: ${equiv.joinToString { "%.1f".format(it) }}")
            out.appendLine("$indent  sensor (mm): %.2f x %.2f".format(size.width, size.height))
        }

        val active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        if (active != null) {
            out.appendLine("$indent  active array: ${active.width()} x ${active.height()}")
        }

        val maxZoom = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
        if (maxZoom != null) out.appendLine("$indent  max digital zoom: %.1f".format(maxZoom))

        if (Build.VERSION.SDK_INT >= 30) {
            val zoomRange = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zoomRange != null) {
                out.appendLine("$indent  zoom ratio range: %.2f .. %.2f".format(zoomRange.lower, zoomRange.upper))
            }
        }

        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val yuv = map?.getOutputSizes(ImageFormat.YUV_420_888)
        val has4k = yuv?.any { it.width == 3840 && it.height == 2160 } ?: false
        out.appendLine("$indent  4K YUV output: $has4k")
    }
}