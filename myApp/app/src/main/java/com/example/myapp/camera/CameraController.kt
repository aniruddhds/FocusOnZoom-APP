package com.example.myapp.camera

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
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

    // What the current session was built from, so focus changes can rebuild the repeating request.
    private var surfaces: List<Surface> = emptyList()
    private var template = CameraDevice.TEMPLATE_PREVIEW
    private var recording = false

    // Null means autofocus. A value means manual focus at that distance, in diopters (1 / metres).
    @Volatile private var focusDiopters: Float? = null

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

    // Pass null for autofocus, or a diopter value for manual focus.
    fun setFocusDiopters(diopters: Float?) {
        focusDiopters = diopters
        handler.post { runCatching { applyRequest() } }
    }

    fun startPreview(preview: Surface, onFail: (String) -> Unit) {
        execute(listOf(preview), CameraDevice.TEMPLATE_PREVIEW, record = false, onFail = onFail) {}
    }

    fun startRecording(preview: Surface, encoder: Surface, onFail: (String) -> Unit) {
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

    // Builds the repeating request from the current surfaces, template, and focus setting.
    private fun applyRequest() {
        val cam = device ?: return
        val s = session ?: return
        val request = cam.createCaptureRequest(template).apply {
            surfaces.forEach { addTarget(it) }
            if (recording) set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(30, 30))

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
        }.build()
        s.setRepeatingRequest(request, null, handler)
    }

    fun release() {
        session?.close()
        session = null
        device?.close()
        device = null
        thread.quitSafely()
    }
}