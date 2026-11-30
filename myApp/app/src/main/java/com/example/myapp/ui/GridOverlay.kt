package com.example.myapp.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

// Draws a rule-of-thirds grid over the 16:9 area the preview occupies.
// The math matches AspectSurfaceView, so the lines sit on the picture, not the black bars.
class GridOverlay(context: Context) : View(context) {
    private val ratio = 16f / 9f
    private val paint = Paint().apply {
        color = Color.parseColor("#65FFFFFF")
        strokeWidth = resources.displayMetrics.density
        isAntiAlias = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        var w = width.toFloat()
        var h = w / ratio
        if (h > height) {
            h = height.toFloat()
            w = h * ratio
        }
        val left = (width - w) / 2f
        val top = (height - h) / 2f

        for (i in 1..2) {
            val x = left + w * i / 3f
            canvas.drawLine(x, top, x, top + h, paint)
            val y = top + h * i / 3f
            canvas.drawLine(left, y, left + w, y, paint)
        }
    }
}