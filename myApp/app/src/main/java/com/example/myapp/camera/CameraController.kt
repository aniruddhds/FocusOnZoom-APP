package com.example.myapp.camera

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.view.Surface

// The only class that talks to Camera2. Keeps the camera open and rebuilds requests when settings change.
class CameraController(context: Context) {

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null

    // What the current session was built from, so setting changes can rebuild the repeating request.
    private var surfaces: List<Surface> = emptyList()
    private var template = CameraDevice.TEMPLATE_PREVIEW
    private var recording = false

    // Frame rate used while recording. Preview runs without a fixed rate.
    @Volatile private var recordFps = 30

    // Null means autofocus. A value means manual focus at that distance, in diopters (1 / metres).
    @Volatile private var focusDiopters: Float? = null

    // Digital zoom ratio. 1.0 is the default framing, and the sensor is cropped as this rises.
    @Volatile private var zoomRatio = 1f

    // Exposure compensation index. 0 is the camera's normal brightness.
    @Volatile private var exposureIndex = 0

    // Manual ISO. Null means auto exposure. When set, the camera uses this ISO and a fixed shutter.
    @Volatile private var isoValue: Int? = null

    private val backId: String? by lazy {
        manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                CameraMetadata.LENS_FACING_BACK
        }
    }

    // The closest distance the lens can focus on, in diopters. Zero means manual focus is not supported.
    fun minFocusDiopters(): Float {
        val id = backId ?: return 0f
        return manager.getCameraCharacteristics(id)
            .get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
    }

    // The lowest and highest zoom ratios the back camera supports. Stays on the main lens throughout.
    fun zoomRange(): Pair<Float, Float> {
        val id = backId ?: return 1f to 1f
        val c = manager.getCameraCharacteristics(id)
        if (Build.VERSION.SDK_INT >= 30) {
            c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.let { return it.lower to it.upper }
        }
        val max = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        return 1f to max
    }

    // The lowest and highest exposure compensation indexes the camera supports. (0, 0) means none.
    fun exposureRange(): Pair<Int, Int> {
        val id = backId ?: return 0 to 0
        val range = manager.getCameraCharacteristics(id)
            .get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: return 0 to 0
        return range.lower to range.upper
    }

    // EV value of one index step, for example 0.33 when the camera steps in thirds of a stop.
    fun exposureStepEv(): Float {
        val id = backId ?: return 0f
        val step = manager.getCameraCharacteristics(id)
            .get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP) ?: return 0f
        return step.numerator.toFloat() / step.denominator.toFloat()
    }

    // The lowest and highest ISO the sensor supports. (0, 0) means none.
    fun isoRange(): Pair<Int, Int> {
        val id = backId ?: return 0 to 0
        val range = manager.getCameraCharacteristics(id)
            .get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) ?: return 0 to 0
        return range.lower to range.upper
    }

    // Pass null for autofocus, or a diopter value for manual focus.
    fun setFocusDiopters(diopters: Float?) {
        focusDiopters = diopters
        handler.post { runCatching { applyRequest() } }
    }

    fun setZoomRatio(ratio: Float) {
        zoomRatio = ratio
        handler.post { runCatching { applyRequest() } }
    }

    fun setExposureIndex(index: Int) {
        exposureIndex = index
        handler.post { runCatching { applyRequest() } }
    }

    // Pass null for auto exposure, or an ISO value for manual exposure.
    fun setIso(iso: Int?) {
        isoValue = iso
        handler.post { runCatching { applyRequest() } }
    }

    fun startPreview(preview: Surface, onFail: (String) -> Unit) {
        execute(listOf(preview), CameraDevice.TEMPLATE_PREVIEW, record = false, onFail = onFail) {}
    }

    // fps is the frame rate for this recording. It also sets the shutter for manual ISO.
    fun startRecording(preview: Surface, encoder: Surface, fps: Int, onFail: (String) -> Unit) {
        recordFps = fps
        execute(listOf(preview, encoder), CameraDevice.TEMPLATE_RECORD, record = true, onFail = onFail) {}
    }

    // Drops the encoder output and returns to preview only. onStopped runs once the new session is live.
    fun stopRecording(preview: Surface, onStopped: () -> Unit, onFail: (String) -> Unit) {
        execute(listOf(preview), CameraDevice.TEMPLATE_PREVIEW, record = false, onFail = onFail, onReady = onStopped)
    }

    private fun execute(
        surfaces: List<Surface>,
        template: Int,
        record: Boolean,
        onFail: (String) -> Unit,
        onReady: () -> Unit
    ) {
        this.surfaces = surfaces
        this.template = template
        this.recording = record

        val open = device
        if (open != null) {
            configure(open, onFail, onReady)
            return
        }

        val id = backId
        if (id == null) {
            onFail("No back camera found")
            return
        }

        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                device = camera
                configure(camera, onFail, onReady)
            }

            override fun onDisconnected(camera: CameraDevice) {
                camera.close()
                device = null
            }

            override fun onError(camera: CameraDevice, error: Int) {
                camera.close()
                device = null
                onFail("Camera error $error")
            }
        }, handler)
    }

    private fun configure(cam: CameraDevice, onFail: (String) -> Unit, onReady: () -> Unit) {
        session?.close()
        session = null

        cam.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                session = s
                try {
                    applyRequest()
                    onReady()
                } catch (e: Exception) {
                    onFail("Request failed: $e")
                }
            }

            override fun onConfigureFailed(s: CameraCaptureSession) {
                onFail("Session configure failed")
            }
        }, handler)
    }

    // A 180-degree shutter for the current frame rate: 1 / (2 x fps), clamped to what the sensor allows.
    // Preview has no fixed rate, so it uses 30 fps as the reference.
    private fun manualShutterNs(): Long {
        val fps = if (recording) recordFps else 30
        val target = 1_000_000_000L / (2L * fps)
        val id = backId ?: return target
        val range = manager.getCameraCharacteristics(id)
            .get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) ?: return target
        return target.coerceIn(range.lower, range.upper)
    }

    // Builds the repeating request from the current surfaces, template, focus, zoom, exposure, and ISO.
    private fun applyRequest() {
        val cam = device ?: return
        val s = session ?: return
        val iso = isoValue
        val request = cam.createCaptureRequest(template).apply {
            surfaces.forEach { addTarget(it) }
            if (recording) set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(recordFps, recordFps))

            val d = focusDiopters
            if (d == null) {
                set(
                    CaptureRequest.CONTROL_AF_MODE,
                    if (recording) CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            } else {
                set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                set(CaptureRequest.LENS_FOCUS_DISTANCE, d)
            }

            if (iso == null) {
                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureIndex)
            } else {
                // Manual exposure ignores exposure compensation, so it is left out here.
                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                set(CaptureRequest.SENSOR_SENSITIVITY, iso)
                set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualShutterNs())
            }

            if (Build.VERSION.SDK_INT >= 30) {
                set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
            }
        }.build()
        s.setRepeatingRequest(request, null, handler)
    }

    // Closes the camera without stopping the background thread, so it can reopen when the screen returns.
    fun stop() {
        session?.close()
        session = null
        device?.close()
        device = null
    }

    fun release() {
        stop()
        thread.quitSafely()
    }
}