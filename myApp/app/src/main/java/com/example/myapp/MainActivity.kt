package com.example.myapp

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.Surface
import android.view.SurfaceHolder
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.example.myapp.camera.CameraController
import com.example.myapp.camera.Recorder
import com.example.myapp.ui.AspectSurfaceView
import com.example.myapp.ui.FocusWheel
import com.example.myapp.ui.GridOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import com.example.myapp.ui.CropGuideOverlay

import android.view.KeyEvent

class MainActivity : ComponentActivity() {

    private lateinit var camera: CameraController
    private lateinit var root: FrameLayout
    private lateinit var recordButton: Button
    private lateinit var statusText: TextView
    private lateinit var timerText: TextView
    private lateinit var preview: AspectSurfaceView
    private lateinit var leftStack: LinearLayout
    private lateinit var focusToggle: Button
    private lateinit var focusWheel: FocusWheel
    private lateinit var focusReadout: TextView
    private lateinit var zoomToggle: Button
    private lateinit var zoomWheel: FocusWheel
    private lateinit var zoomReadout: TextView
    private lateinit var zoomPopup: LinearLayout
    private lateinit var isoToggle: Button
    private lateinit var isoWheel: FocusWheel
    private lateinit var isoReadout: TextView
    private lateinit var isoPopup: LinearLayout
    private lateinit var isoAutoButton: Button
    private lateinit var evLabel: TextView
    private lateinit var evSlider: SeekBar
    private lateinit var cropGuide: CropGuideOverlay
    private lateinit var gridOverlay: GridOverlay

    private var recorder: Recorder? = null
    private var pendingUri: Uri? = null
    private var pendingName: String? = null
    private var recordStartMs = 0L
    private var surfaceReady = false
    private var started = false
    private var permissionGranted = false

    // Focus state. minDiopters is the closest focus the lens supports (0 means no manual focus).
    private var minDiopters = 0f
    private var manualFocus = false

    // Zoom state. The wheel runs from the lowest to the highest zoom the camera supports.
    private var zoomMin = 1f
    private var zoomMax = 1f

    // ISO state. The wheel runs logarithmically from isoMin to isoMax. Auto is the default.
    private var isoMin = 0
    private var isoMax = 0
    private var manualIso = false

    // Only one of the side popups (zoom or ISO) can be open at a time. Null means none is open.
    private var openPopup: LinearLayout? = null

    // Exposure compensation state. evLower is the index at the left end of the slider.
    private var evSupported = false
    private var evLower = 0
    private var evStepEv = 0f

    // The whole EV value the slider last ticked on. Null while the slider is between whole numbers.
    private var lastWholeEv: Int? = null

    private val timerHandler = Handler(Looper.getMainLooper())
    private val timerTick = object : Runnable {
        override fun run() {
            timerText.text = formatHms(SystemClock.elapsedRealtime() - recordStartMs)
            timerHandler.postDelayed(this, 500)
        }
    }

    // Hides the status pill with a fade once its display time runs out.
    private val statusHandler = Handler(Looper.getMainLooper())
    private val fadeOutStatus = Runnable {
        statusText.animate()
            .alpha(0f)
            .setDuration(600)
            .withEndAction { statusText.visibility = View.GONE }
            .start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        camera = CameraController(this)
        minDiopters = camera.minFocusDiopters()
        val zoomRange = camera.zoomRange()
        zoomMin = zoomRange.first
        zoomMax = zoomRange.second
        val evRange = camera.exposureRange()
        evLower = evRange.first
        evSupported = evRange.second > evRange.first
        evStepEv = camera.exposureStepEv()
        val isoRange = camera.isoRange()
        isoMin = isoRange.first
        isoMax = isoRange.second

        // The preview fills the whole screen. AspectSurfaceView letterboxes it to 16:9.
        preview = AspectSurfaceView(this)
        preview.holder.setFixedSize(1920, 1080)
        preview.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                maybeStart()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
                // The preview went away (for example, the settings screen opened). Release the camera
                // so it can reopen cleanly when the surface returns.
                if (started) {
                    started = false
                    camera.stop()
                }
            }
        })

        // Controls sit on top of the preview. Padding keeps them clear of system bars and camera cutouts.
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setOnApplyWindowInsetsListener { v, insets ->
                val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout else null
                val minPad = dp(16)
                v.setPadding(
                    maxOf(minPad, insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0),
                    maxOf(dp(2), insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0),
                    maxOf(minPad, insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0),
                    maxOf(minPad / 2, insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
                )
                insets
            }
        }

        // Top bar: status on the left, exposure slider in the centre, settings on the right.
        val topBar = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }

        statusText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            pill(this, dp(8), dp(4))
        }
        topBar.addView(
            statusText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.TOP
            )
        )

        evLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            pill(this, dp(8), dp(4))
        }
        evSlider = SeekBar(this).apply {
            max = evRange.second - evLower
            progress = -evLower // index 0, which is no compensation
            isEnabled = evSupported
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onExposureSliderChanged(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeekBar) {}
            })
        }
        val evGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                evLabel,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                evSlider,
                LinearLayout.LayoutParams(dp(280), LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(dp(8), 0, 0, 0) }
            )
        }
        topBar.addView(
            evGroup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            )
        )
        updateEvLabel(0)

        // Settings button, pinned to the top right.
        val settingsButton = Button(this).apply {
            text = "SET"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            pill(this, dp(12), dp(6))
            setOnClickListener {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }
        topBar.addView(
            settingsButton,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            )
        )

        overlay.addView(
            topBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // Middle row: empty space on the left, and the focus column pinned to the right edge.
        val middleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        middleRow.addView(
            View(this),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        )

        focusReadout = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            pill(this, dp(10), dp(4))
        }

        focusWheel = FocusWheel(this).apply {
            value = 1f
            background = roundedBackground("#66000000")
            onChange = { v -> onFocusDragged(v) }
        }

        val focusColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        focusColumn.addView(
            focusReadout,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        focusColumn.addView(
            focusWheel,
            LinearLayout.LayoutParams(dp(56), dp(380)).apply { setMargins(0, dp(8), 0, dp(8)) }
        )
        middleRow.addView(
            focusColumn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        )

        overlay.addView(
            middleRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        // Bottom bar: left half holds ISO, ZOOM and AF/MF stacked, the centre holds the timer, right half holds REC.
        recordButton = Button(this).apply {
            text = "REC"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(32), dp(12), dp(32), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E53935"))
                cornerRadius = dp(28).toFloat()
            }
            setOnClickListener { toggleRecord() }
        }

        isoToggle = Button(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            pill(this, dp(12), dp(6))
            setOnClickListener { togglePopup(isoPopup) }
        }

        zoomToggle = Button(this).apply {
            text = "ZOOM"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            pill(this, dp(12), dp(6))
            setOnClickListener { togglePopup(zoomPopup) }
        }

        focusToggle = Button(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            pill(this, dp(12), dp(6))
            setOnClickListener { toggleFocusMode() }
        }

        timerText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.MONOSPACE
            text = "00:00:00"
            pill(this, dp(12), dp(6))
        }

        leftStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }
        leftStack.addView(
            isoToggle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(8)) }
        )
        leftStack.addView(
            zoomToggle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(8)) }
        )
        leftStack.addView(
            focusToggle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val leftHalf = FrameLayout(this)
        leftHalf.addView(
            leftStack,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.START
            )
        )
        bottomBar.addView(
            leftHalf,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        timerText.translationY = dp(10).toFloat()
        bottomBar.addView(
            timerText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val rightHalf = FrameLayout(this)
        rightHalf.addView(
            recordButton,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END
            )
        )
        bottomBar.addView(
            rightHalf,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        overlay.addView(
            bottomBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // Zoom popup: a readout and a transparent wheel. Hidden until ZOOM is tapped.
        zoomReadout = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            text = "1.0x"
            pill(this, dp(10), dp(4))
        }
        zoomWheel = FocusWheel(this).apply {
            value = 0f
            onChange = { v -> onZoomDragged(v) }
        }
        zoomPopup = popupColumn(zoomReadout, zoomWheel)

        // ISO popup: same size and place as the zoom popup. Tapping the readout switches AUTO and manual.
        isoReadout = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            pill(this, dp(10), dp(4))
        }
        isoWheel = FocusWheel(this).apply {
            value = 0f
            onChange = { v -> onIsoDragged(v) }
        }
        isoAutoButton = Button(this).apply {
            text = "AUTO"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            pill(this, dp(12), dp(6))
            setOnClickListener { setIsoAuto() }
        }
        isoPopup = popupColumn(isoReadout, isoWheel).apply {
            addView(
                isoAutoButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(8), 0, 0) }
            )
        }
        // Root stacks: black background, preview, thirds grid, controls, then the popups on top.
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(
            preview,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )
        gridOverlay = GridOverlay(this)
        root.addView(
            gridOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        // Crop guides sit above the grid and below the controls, so the shading never covers buttons.
        cropGuide = CropGuideOverlay(this)
        root.addView(
            cropGuide,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            zoomPopup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.BOTTOM
            )
        )
        root.addView(
            isoPopup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.BOTTOM
            )
        )

        // Tapping any empty part of the screen closes an open popup. Buttons and wheels consume their own taps.
        root.isClickable = true
        root.setOnClickListener { if (openPopup != null) hidePopups() }

        setContentView(root)
        updateFocusUi()
        updateZoomUi()
        updateIsoUi()

        showStatus("Starting camera...", 4000)

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            permissionGranted = true
            maybeStart()
        } else {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            permissionGranted = true
            maybeStart()
        } else {
            showStatus("Camera permission denied.", 10_000)
        }
    }

    private fun maybeStart() {
        if (!permissionGranted || !surfaceReady || started) return
        started = true
        camera.startPreview(preview.holder.surface) { message ->
            runOnUiThread { showStatus(message, 8_000) }
        }
    }

    // ---- Popups (zoom and ISO share one space, so only one is open at a time) ----

    // A popup is a readout above a transparent wheel. Hidden until its button opens it.
    private fun popupColumn(readout: TextView, wheel: FocusWheel): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            addView(
                readout,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                wheel,
                LinearLayout.LayoutParams(dp(56), dp(150)).apply { setMargins(0, dp(8), 0, 0) }
            )
        }

    private fun togglePopup(popup: LinearLayout) {
        if (openPopup === popup) hidePopups() else showPopup(popup)
    }

    private fun showPopup(popup: LinearLayout) {
        positionPopups()
        zoomPopup.visibility = if (popup === zoomPopup) View.VISIBLE else View.GONE
        isoPopup.visibility = if (popup === isoPopup) View.VISIBLE else View.GONE
        openPopup = popup
    }

    private fun hidePopups() {
        zoomPopup.visibility = View.GONE
        isoPopup.visibility = View.GONE
        openPopup = null
    }

    // Places both popups just above the left button stack, shifted right so they aren't flush with the edge.
    private fun positionPopups() {
        val rootLoc = IntArray(2)
        val stackLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        leftStack.getLocationInWindow(stackLoc)
        val left = stackLoc[0] - rootLoc[0] + dp(40)
        val bottom = root.height - (stackLoc[1] - rootLoc[1]) + dp(8)
        for (popup in listOf(zoomPopup, isoPopup)) {
            val lp = popup.layoutParams as FrameLayout.LayoutParams
            lp.leftMargin = left
            lp.bottomMargin = bottom
            popup.layoutParams = lp
        }
    }

    // ---- ISO ----

    private fun onIsoDragged(v: Float) {
        manualIso = true
        camera.setIso(isoFromWheel(v))
        updateIsoUi()
    }

    // Returns to automatic exposure. Dragging the ISO wheel switches back to manual.
    private fun setIsoAuto() {
        manualIso = false
        camera.setIso(null)
        updateIsoUi()
    }
    // Wheel value 0 is the lowest ISO and 1 is the highest. Logarithmic, rounded to the nearest 10.
    private fun isoFromWheel(v: Float): Int {
        if (isoMax <= isoMin) return isoMin
        val raw = isoMin * Math.pow(isoMax.toDouble() / isoMin, v.toDouble())
        return (Math.round(raw / 10.0) * 10).toInt().coerceIn(isoMin, isoMax)
    }

    // Keeps the ISO button, popup readout, and EV slider in step with the current ISO mode.
    private fun updateIsoUi() {
        val supported = isoMax > isoMin
        isoToggle.isEnabled = supported
        val value = "ISO ${isoFromWheel(isoWheel.value)}"
        isoToggle.text = if (manualIso) value else "ISO AUTO"
        isoReadout.text = if (manualIso) value else "AUTO"
        // Exposure compensation has no effect while ISO is manual, so the EV slider is turned off then.
        evSlider.isEnabled = evSupported && !manualIso
    }

    // ---- Exposure compensation ----

    private fun onExposureSliderChanged(progress: Int) {
        val index = progress + evLower
        camera.setExposureIndex(index)
        updateEvLabel(index)

        // Tick when the slider lands on a whole EV value. Leaving a whole number resets the state,
        // so returning to the same number ticks again.
        val ev = index * evStepEv
        val whole = Math.round(ev)
        val onWhole = abs(ev - whole) < 0.05f

        if (!onWhole) {
            lastWholeEv = null
        } else if (whole != lastWholeEv) {
            lastWholeEv = whole.toInt()
            evSlider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    // Shows the exposure value in EV, for example "EV +0.7". Index 0 is no compensation.
    private fun updateEvLabel(index: Int) {
        evLabel.text = String.format(Locale.US, "EV %+.1f", index * evStepEv)
    }

    // ---- Zoom ----

    private fun onZoomDragged(v: Float) {
        val ratio = zoomFromWheel(v)
        zoomReadout.text = String.format(Locale.US, "%.1fx", ratio)
        camera.setZoomRatio(ratio)
    }

    // Maps the wheel to zoom on a logarithmic scale, so equal drags feel like equal zoom steps.
    private fun zoomFromWheel(v: Float): Float {
        if (zoomMax <= zoomMin) return zoomMin
        return (zoomMin * Math.pow((zoomMax / zoomMin).toDouble(), v.toDouble())).toFloat()
    }

    private fun updateZoomUi() {
        zoomToggle.isEnabled = zoomMax > zoomMin
        zoomReadout.text = String.format(Locale.US, "%.1fx", zoomFromWheel(zoomWheel.value))
    }

    // ---- Focus ----

    // Switches between autofocus and manual. The wheel only appears in manual mode.
    private fun toggleFocusMode() {
        manualFocus = !manualFocus
        camera.setFocusDiopters(if (manualFocus) diopters(focusWheel.value) else null)
        updateFocusUi()
    }

    private fun onFocusDragged(v: Float) {
        if (manualFocus) camera.setFocusDiopters(diopters(v))
        updateReadout()
    }

    // Shows or hides the wheel and readout, and labels the toggle with the current mode.
    private fun updateFocusUi() {
        val fixed = minDiopters <= 0f
        focusToggle.isEnabled = !fixed
        focusToggle.text = if (manualFocus) "MF" else "AF"
        focusWheel.visibility = if (manualFocus && !fixed) View.VISIBLE else View.GONE
        focusReadout.visibility = if (manualFocus || fixed) View.VISIBLE else View.GONE
        updateReadout()
    }

    private fun updateReadout() {
        focusReadout.text = if (minDiopters <= 0f) {
            "fixed focus"
        } else {
            formatDistance(diopters(focusWheel.value))
        }
    }

    // Wheel value 0 is the nearest focus and 1 is infinity. Diopters are 1 / distance in metres.
    private fun diopters(v: Float): Float = (1f - v) * minDiopters

    private fun formatDistance(d: Float): String {
        if (d <= 0f) return "\u221E"
        val metres = 1f / d
        return if (metres < 1f) {
            String.format(Locale.US, "%.0f cm", metres * 100f)
        } else {
            String.format(Locale.US, "%.2f m", metres)
        }
    }

    // ---- Recording ----

    private fun toggleRecord() {
        if (recorder == null) startRecording() else stopRecording()
    }

    private fun startRecording() {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "camprobe_$stamp.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/camprobe")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            showStatus("Could not create file in Movies", 8_000)
            return
        }
        val pfd = contentResolver.openFileDescriptor(uri, "rw")
        if (pfd == null) {
            showStatus("Could not open file for writing", 8_000)
            contentResolver.delete(uri, null, null)
            return
        }

        val fps = AppSettings.frameRate(this).fps
        val rec = Recorder(pfd, recordingOrientationHint(),fps)
        val encoderSurface = try {
            rec.prepare()
        } catch (e: Exception) {
            showStatus("Recorder failed: $e", 8_000)
            pfd.close()
            contentResolver.delete(uri, null, null)
            return
        }

        pendingUri = uri
        pendingName = name
        recorder = rec
        recordButton.text = "STOP"
        showStatus("Recording...", 2_000)

        recordStartMs = SystemClock.elapsedRealtime()
        timerText.text = "00:00:00"
        timerHandler.post(timerTick)

        camera.startRecording(preview.holder.surface, encoderSurface,fps) { message ->
            runOnUiThread { showStatus(message, 8_000) }
        }
    }

    private fun stopRecording() {
        val rec = recorder ?: return
        recordButton.isEnabled = false
        showStatus("Finishing file...", 60_000)

        // Freeze the timer on the final elapsed time.
        timerHandler.removeCallbacks(timerTick)
        timerText.text = formatHms(SystemClock.elapsedRealtime() - recordStartMs)

        camera.stopRecording(
            preview.holder.surface,
            onStopped = {
                // Finalizing the file waits on the encoder, so keep it off the UI thread.
                Thread {
                    rec.stop()
                    val name = pendingName ?: "recording"
                    pendingUri?.let { uri ->
                        val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                        contentResolver.update(uri, done, null, null)
                    }
                    pendingUri = null
                    pendingName = null
                    val error = rec.error.get()
                    runOnUiThread {
                        recorder = null
                        recordButton.text = "REC"
                        recordButton.isEnabled = true
                        val message = if (error == null) "Saved $name" else "Saved $name (error: $error)"
                        showStatus(message, 5_000)
                    }
                }.start()
            },
            onFail = { message -> runOnUiThread { showStatus(message, 8_000) } }
        )
    }

    // Shows a message in the status pill, then fades it out after durationMs. Call on the UI thread.
    private fun showStatus(message: String, durationMs: Long) {
        statusHandler.removeCallbacks(fadeOutStatus)
        statusText.animate().cancel()
        statusText.text = message
        statusText.alpha = 1f
        statusText.visibility = View.VISIBLE
        statusHandler.postDelayed(fadeOutStatus, durationMs)
    }

    // Works out how the file should be rotated so it plays the way the phone was held.
    private fun recordingOrientationHint(): Int {
        val manager = getSystemService(CAMERA_SERVICE) as CameraManager
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                CameraMetadata.LENS_FACING_BACK
        } ?: return 0
        val sensor = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val display = when (windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            else -> 270
        }
        return (sensor - display + 360) % 360
    }

    // Turns milliseconds into HH:MM:SS, e.g. 00:03:27.
    private fun formatHms(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    private fun roundedBackground(color: String): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(12).toFloat()
    }

    // Gives a view a dark rounded background and padding, so it reads over the video.
    private fun pill(view: TextView, padX: Int, padY: Int) {
        view.setPadding(padX, padY, padX, padY)
        view.background = roundedBackground("#99000000")
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // Re-reads the crop guide and composition settings every time the camera screen comes back.
    override fun onResume() {
        super.onResume()
        cropGuide.setGuide(AppSettings.cropGuide(this))
        gridOverlay.setStyle(AppSettings.composition(this))
    }
    
    // Volume up starts and stops recording. Holding the key does not repeat the action.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event?.repeatCount == 0 && recordButton.isEnabled) toggleRecord()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // Consume the matching key release too, so the system volume panel doesn't appear.
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) return true
        return super.onKeyUp(keyCode, event)
    }
    override fun onDestroy() {
        super.onDestroy()
        timerHandler.removeCallbacks(timerTick)
        statusHandler.removeCallbacks(fadeOutStatus)
        if (::camera.isInitialized) camera.release()
        recorder?.let { rec -> Thread { rec.stop() }.start() }
    }
}