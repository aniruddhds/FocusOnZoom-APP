package com.example.myapp.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.example.myapp.CompositionGrid
import kotlin.math.atan2
import kotlin.math.sqrt

// Draws a composition grid over the 16:9 area the preview occupies.
// The math matches AspectSurfaceView, so the lines sit on the picture, not the black bars.
class GridOverlay(context: Context) : View(context) {

    private val previewRatio = 16f / 9f
    private val phi = 1.618034
    private var currentStyle = CompositionGrid.RULE_OF_THIRDS

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#80FFFFFF")
        strokeWidth = resources.displayMetrics.density
        style = Paint.Style.STROKE
    }

    fun setStyle(grid: CompositionGrid) {
        currentStyle = grid
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        var pw = width.toFloat()
        var ph = pw / previewRatio
        if (ph > height) {
            ph = height.toFloat()
            pw = ph * previewRatio
        }
        val pl = (width - pw) / 2f
        val pt = (height - ph) / 2f

        when (currentStyle) {
            CompositionGrid.RULE_OF_THIRDS -> drawThirds(canvas, pl, pt, pw, ph)
            CompositionGrid.GOLDEN_SPIRAL -> drawSpiral(canvas, goldenRect(pl, pt, pw, ph))
            CompositionGrid.GOLDEN_SPIRAL_FLIPPED -> {
                // Mirror the spiral across the vertical centre line of the preview.
                canvas.save()
                canvas.scale(-1f, 1f, pl + pw / 2f, pt + ph / 2f)
                drawSpiral(canvas, goldenRect(pl, pt, pw, ph))
                canvas.restore()
            }
            CompositionGrid.GOLDEN_TRIANGLE -> drawTriangle(canvas, goldenRect(pl, pt, pw, ph))
        }
    }

    private class GoldRect(val left: Float, val top: Float, val width: Float, val height: Float)

    // A golden rectangle (phi to 1), centred in the preview area with a margin.
    private fun goldenRect(pl: Float, pt: Float, pw: Float, ph: Float): GoldRect {
        var gh = ph * 0.9f
        var gw = gh * phi.toFloat()
        if (gw > pw * 0.9f) {
            gw = pw * 0.9f
            gh = gw / phi.toFloat()
        }
        return GoldRect(
            left = pl + (pw - gw) / 2f,
            top = pt + (ph - gh) / 2f,
            width = gw,
            height = gh
        )
    }

    private fun drawThirds(canvas: Canvas, l: Float, t: Float, w: Float, h: Float) {
        for (i in 1..2) {
            val x = l + w * i / 3f
            canvas.drawLine(x, t, x, t + h, paint)
            val y = t + h * i / 3f
            canvas.drawLine(l, y, l + w, y, paint)
        }
    }

    // The classic golden spiral. The golden rectangle is split into squares that shrink by phi each step.
    // Each square has a quarter circle centred on one of its corners, running from the previous arc's end.
    // Because each new centre sits on the line through the previous end point, the arcs join smoothly.
    private fun drawSpiral(canvas: Canvas, g: GoldRect) {
        val side1 = g.height.toDouble()

        // Square 1 sits on the left of the golden rectangle. Its arc runs from bottom-left to top-right.
        var px = g.left.toDouble()
        var py = (g.top + g.height).toDouble()
        var cx = g.left + side1
        var cy = (g.top + g.height).toDouble()
        var side = side1

        repeat(12) {
            // The next end point: rotate the start point 90 degrees around the centre.
            val dx = px - cx
            val dy = py - cy
            val nx = cx - dy
            val ny = cy + dx

            // The square's outline: centre, start, end, and the fourth corner.
            val fx = px + nx - cx
            val fy = py + ny - cy
            canvas.drawLine(cx.toFloat(), cy.toFloat(), px.toFloat(), py.toFloat(), paint)
            canvas.drawLine(px.toFloat(), py.toFloat(), fx.toFloat(), fy.toFloat(), paint)
            canvas.drawLine(fx.toFloat(), fy.toFloat(), nx.toFloat(), ny.toFloat(), paint)
            canvas.drawLine(nx.toFloat(), ny.toFloat(), cx.toFloat(), cy.toFloat(), paint)

            // The quarter arc, centred on the square's corner.
            val r = side.toFloat()
            val oval = RectF(cx.toFloat() - r, cy.toFloat() - r, cx.toFloat() + r, cy.toFloat() + r)
            val startDeg = Math.toDegrees(atan2(dy, dx)).toFloat()
            canvas.drawArc(oval, startDeg, 90f, false, paint)

            // The next square is smaller by phi. Its centre lies on the line from the end point through the old centre.
            val nextSide = side / phi
            val ux = cx - nx
            val uy = cy - ny
            val len = sqrt(ux * ux + uy * uy)
            val ncx = nx + ux / len * nextSide
            val ncy = ny + uy / len * nextSide

            px = nx
            py = ny
            cx = ncx
            cy = ncy
            side = nextSide
        }
    }

    // The golden triangle grid: the diagonal, plus perpendiculars dropped from the two other corners.
    private fun drawTriangle(canvas: Canvas, g: GoldRect) {
        val ax = g.left
        val ay = g.top + g.height
        val bx = g.left + g.width
        val by = g.top
        canvas.drawLine(ax, ay, bx, by, paint)

        val len = sqrt(g.width * g.width + g.height * g.height)
        val ux = (bx - ax) / len
        val uy = (by - ay) / len

        dropPerpendicular(canvas, g.left, g.top, ax, ay, ux, uy)
        dropPerpendicular(canvas, g.left + g.width, g.top + g.height, ax, ay, ux, uy)
    }

    // Draws a line from point (px, py) to its foot on the diagonal through (ax, ay) with unit direction (ux, uy).
    private fun dropPerpendicular(
        canvas: Canvas, px: Float, py: Float, ax: Float, ay: Float, ux: Float, uy: Float
    ) {
        val t = (px - ax) * ux + (py - ay) * uy
        val fx = ax + t * ux
        val fy = ay + t * uy
        canvas.drawLine(px, py, fx, fy, paint)
    }
}