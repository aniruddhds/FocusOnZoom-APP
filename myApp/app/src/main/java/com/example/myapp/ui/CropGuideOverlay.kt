package com.example.myapp.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.example.myapp.CropGuide

// Shades the area outside a chosen aspect ratio, inside the 16:9 preview area.
// The preview area is calculated the same way as GridOverlay, so the guides line up with the picture.
class CropGuideOverlay(context: Context) : View(context) {

    private val previewRatio = 16f / 9f
    private var targetRatio: Float? = null

    private val shadePaint = Paint().apply {
        color = Color.parseColor("#A6000000")
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B3FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }

    fun setGuide(guide: CropGuide) {
        targetRatio = guide.ratio
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val ratio = targetRatio ?: return

        // The 16:9 preview area, centred and letterboxed to fit the screen.
        var pw = width.toFloat()
        var ph = pw / previewRatio
        if (ph > height) {
            ph = height.toFloat()
            pw = ph * previewRatio
        }
        val pl = (width - pw) / 2f
        val pt = (height - ph) / 2f
        val pr = pl + pw
        val pb = pt + ph

        // The crop rectangle inside the preview area, centred.
        val cw: Float
        val ch: Float
        if (ratio >= previewRatio) {
            cw = pw
            ch = pw / ratio
        } else {
            ch = ph
            cw = ph * ratio
        }
        val cl = pl + (pw - cw) / 2f
        val ct = pt + (ph - ch) / 2f
        val cr = cl + cw
        val cb = ct + ch

        // Shade the four strips outside the crop rectangle.
        canvas.drawRect(pl, pt, pr, ct, shadePaint)
        canvas.drawRect(pl, cb, pr, pb, shadePaint)
        canvas.drawRect(pl, ct, cl, cb, shadePaint)
        canvas.drawRect(cr, ct, pr, cb, shadePaint)

        // Thin outline so the edge reads even when nothing is shaded (16:9).
        canvas.drawRect(cl, ct, cr, cb, outlinePaint)
    }
}