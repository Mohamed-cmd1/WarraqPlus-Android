package com.warraq.scanner.core

import kotlin.math.abs

/** Perspective (homography) correction on ARGB pixel arrays. */
object Perspective {

    /** Coefficients mapping destination pixel (u,v) to source pixel (x,y). */
    fun solve(dstW: Int, dstH: Int, src: Quad): DoubleArray {
        val dst = listOf(
            Pt(0f, 0f), Pt(dstW.toFloat(), 0f),
            Pt(dstW.toFloat(), dstH.toFloat()), Pt(0f, dstH.toFloat()),
        )
        val s = src.points()
        val m = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val u = dst[i].x.toDouble()
            val v = dst[i].y.toDouble()
            val x = s[i].x.toDouble()
            val y = s[i].y.toDouble()
            m[i * 2] = doubleArrayOf(u, v, 1.0, 0.0, 0.0, 0.0, -u * x, -v * x, x)
            m[i * 2 + 1] = doubleArrayOf(0.0, 0.0, 0.0, u, v, 1.0, -u * y, -v * y, y)
        }
        // Gaussian elimination with partial pivoting.
        for (col in 0 until 8) {
            var pivot = col
            for (row in col + 1 until 8) if (abs(m[row][col]) > abs(m[pivot][col])) pivot = row
            val tmp = m[col]; m[col] = m[pivot]; m[pivot] = tmp
            require(abs(m[col][col]) > 1e-10) { "Degenerate quad" }
            for (row in 0 until 8) {
                if (row == col) continue
                val f = m[row][col] / m[col][col]
                for (k in col until 9) m[row][k] -= f * m[col][k]
            }
        }
        return DoubleArray(8) { m[it][8] / m[it][it] }
    }

    /** [quad] is in source pixel coordinates. Uses bilinear sampling. */
    fun warp(src: IntArray, srcW: Int, srcH: Int, quad: Quad, dstW: Int, dstH: Int): IntArray {
        val h = solve(dstW, dstH, quad)
        val out = IntArray(dstW * dstH)
        for (v in 0 until dstH) {
            val pv = v + 0.5
            for (u in 0 until dstW) {
                val pu = u + 0.5
                val w = h[6] * pu + h[7] * pv + 1.0
                val x = ((h[0] * pu + h[1] * pv + h[2]) / w - 0.5).toFloat()
                val y = ((h[3] * pu + h[4] * pv + h[5]) / w - 0.5).toFloat()
                out[v * dstW + u] = sample(src, srcW, srcH, x, y)
            }
        }
        return out
    }

    private fun sample(src: IntArray, w: Int, h: Int, fx: Float, fy: Float): Int {
        val x = fx.coerceIn(0f, (w - 1).toFloat())
        val y = fy.coerceIn(0f, (h - 1).toFloat())
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = minOf(x0 + 1, w - 1)
        val y1 = minOf(y0 + 1, h - 1)
        val ax = x - x0
        val ay = y - y0
        val a = src[y0 * w + x0]
        val b = src[y0 * w + x1]
        val c = src[y1 * w + x0]
        val d = src[y1 * w + x1]
        fun mix(shift: Int): Int {
            val top = ((a shr shift) and 255) * (1 - ax) + ((b shr shift) and 255) * ax
            val bottom = ((c shr shift) and 255) * (1 - ax) + ((d shr shift) and 255) * ax
            return (top * (1 - ay) + bottom * ay + 0.5f).toInt()
        }
        return (255 shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
}
