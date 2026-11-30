package com.example.myapp.ui

import android.content.Context
import android.view.SurfaceView
import android.view.View

// Fits a 16:9 surface into whatever space its parent gives it, without stretching.
class AspectSurfaceView(context: Context) : SurfaceView(context) {
    private val ratio = 16f / 9f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = View.MeasureSpec.getSize(widthMeasureSpec)
        val maxH = View.MeasureSpec.getSize(heightMeasureSpec)
        var w = maxW
        var h = (w / ratio).toInt()
        if (h > maxH) {
            h = maxH
            w = (h * ratio).toInt()
        }
        setMeasuredDimension(w, h)
    }
}