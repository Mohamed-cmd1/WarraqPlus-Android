package com.warraq.scanner.core

import kotlin.math.abs
import kotlin.math.hypot

/** Point in normalized image coordinates (0..1) unless stated otherwise. */
data class Pt(val x: Float, val y: Float)

/** Document corners, clockwise starting at top-left. */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    fun points(): List<Pt> = listOf(tl, tr, br, bl)

    fun with(index: Int, p: Pt): Quad = when (index) {
        0 -> copy(tl = p)
        1 -> copy(tr = p)
        2 -> copy(br = p)
        else -> copy(bl = p)
    }

    fun scaled(sx: Float, sy: Float): Quad = Quad(
        Pt(tl.x * sx, tl.y * sy), Pt(tr.x * sx, tr.y * sy),
        Pt(br.x * sx, br.y * sy), Pt(bl.x * sx, bl.y * sy),
    )

    /** True when the corners form a convex, clockwise (screen coordinates) polygon. */
    fun isConvex(): Boolean {
        val p = points()
        for (i in 0 until 4) {
            val a = p[i]
            val b = p[(i + 1) % 4]
            val c = p[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (cross <= 0f) return false
        }
        return true
    }

    fun area(): Float {
        val p = points()
        var sum = 0f
        for (i in 0 until 4) {
            val a = p[i]
            val b = p[(i + 1) % 4]
            sum += a.x * b.y - b.x * a.y
        }
        return abs(sum) / 2f
    }

    companion object {
        val FULL = Quad(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))
    }
}

fun distance(a: Pt, b: Pt): Float = hypot(a.x - b.x, a.y - b.y)

/**
 * Output size for a perspective-corrected crop. [quad] is in pixels.
 * The longer side is limited to [maxSide].
 */
fun outputSize(quad: Quad, maxSide: Int): Pair<Int, Int> {
    var w = maxOf(distance(quad.tl, quad.tr), distance(quad.bl, quad.br))
    var h = maxOf(distance(quad.tl, quad.bl), distance(quad.tr, quad.br))
    val longest = maxOf(w, h)
    if (longest > maxSide) {
        val k = maxSide / longest
        w *= k
        h *= k
    }
    return maxOf(1, w.toInt()) to maxOf(1, h.toInt())
}

/** Position of a signature on a page. Center and width are relative to the page; angle in degrees. */
data class Placement(val cx: Float, val cy: Float, val width: Float, val angle: Float)

/** Moves a placement so it stays on the same content after the page turns 90° clockwise. */
fun rotatePlacementClockwise(p: Placement, pageWidth: Float, pageHeight: Float): Placement =
    Placement(
        cx = 1f - p.cy,
        cy = p.cx,
        width = p.width * pageWidth / pageHeight,
        angle = (p.angle + 90f) % 360f,
    )
