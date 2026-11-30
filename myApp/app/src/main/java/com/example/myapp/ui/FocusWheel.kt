package com.example.myapp.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

// A vertical focus scale for the side of the screen.
// Value runs from 0 (nearest) to 1 (infinity). Infinity is at the top, nearest at the bottom.
// The scale is linear in diopters (1 / distance), the standard for focus wheels.
class FocusWheel(context: Context) : View(context) {

    var value: Float = 1f
        set(v) {
            field = v.coerceIn(0f, 1f)
            invalidate()
        }

    var onChange: ((Float) -> Unit)? = null

    // Drag distance that covers the whole focus range. Smaller means coarser control.
    private val fullRange = dp(300f)
    private val tickSpacing = dp(8f)

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#88FFFFFF")
        strokeWidth = dp(1f)
    }
    private val majorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = dp(2f)
    }
    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFD54F")
        strokeWidth = dp(2f)
    }

    private var downY = 0f
    private var downValue = 0f

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val center = h / 2f
        val midX = w / 2f
        val position = value * fullRange

        // Ticks are fixed on a long scale. The scale slides past the centre marker as focus changes.
        val count = (fullRange / tickSpacing).toInt()
        for (i in 0..count) {
            val p = i * tickSpacing
            val y = center + (position - p)
            if (y < 0f || y > h) continue
            val major = i % 5 == 0
            val len = if (major) w * 0.6f else w * 0.35f
            canvas.drawLine(midX - len / 2f, y, midX + len / 2f, y, if (major) majorPaint else tickPaint)
        }

        // Fixed centre marker shows the current focus position.
        canvas.drawLine(0f, center, w, center, indicatorPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                downValue = value
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                // Dragging up moves focus nearer, so the scale follows the finger.
                value = downValue + (event.y - downY) / fullRange
                onChange?.invoke(value)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }
}