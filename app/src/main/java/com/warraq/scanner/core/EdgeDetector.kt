package com.warraq.scanner.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds the four edges of a sheet of paper in a small grayscale image.
 * Pipeline: blur -> Sobel -> non-maximum suppression -> Hough lines -> best quadrilateral.
 */
object EdgeDetector {

    private const val THETAS = 180
    private const val LINES_PER_GROUP = 10

    private class Line(val theta: Int, val rho: Float, val votes: Int)

    /** [gray] holds values 0..255. Returns normalized corners, or null if no sheet is found. */
    fun detect(gray: IntArray, width: Int, height: Int): Quad? {
        if (width < 32 || height < 32) return null
        val blurred = blur(blur(gray, width, height), width, height)
        val n = width * height
        val gx = IntArray(n)
        val gy = IntArray(n)
        val mag = FloatArray(n)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val a = blurred[i - width - 1]; val b = blurred[i - width]; val c = blurred[i - width + 1]
                val d = blurred[i - 1]; val f = blurred[i + 1]
                val g = blurred[i + width - 1]; val h = blurred[i + width]; val k = blurred[i + width + 1]
                gx[i] = (c + 2 * f + k) - (a + 2 * d + g)
                gy[i] = (g + 2 * h + k) - (a + 2 * b + c)
                mag[i] = hypot(gx[i].toFloat(), gy[i].toFloat())
            }
        }

        val threshold = edgeThreshold(mag)
        val edge = BooleanArray(n)
        for (y in 2 until height - 2) {
            for (x in 2 until width - 2) {
                val i = y * width + x
                val m = mag[i]
                if (m < threshold) continue
                val ax = abs(gx[i])
                val ay = abs(gy[i])
                val step = when {
                    ay * 1000 <= ax * 414 -> 1
                    ax * 1000 <= ay * 414 -> width
                    (gx[i] > 0) == (gy[i] > 0) -> width + 1
                    else -> width - 1
                }
                edge[i] = m >= mag[i - step] && m > mag[i + step]
            }
        }

        val cosT = FloatArray(THETAS) { cos(it * PI / THETAS).toFloat() }
        val sinT = FloatArray(THETAS) { sin(it * PI / THETAS).toFloat() }
        val diag = hypot(width.toFloat(), height.toFloat()).toInt() + 1
        val rhoBins = 2 * diag + 1
        val acc = IntArray(THETAS * rhoBins)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                if (!edge[i]) continue
                var normal = (atan2(gy[i].toDouble(), gx[i].toDouble()) * 180 / PI).roundToInt()
                normal = ((normal % 180) + 180) % 180
                for (delta in -8..8) {
                    val t = (normal + delta + 180) % 180
                    val r = (x * cosT[t] + y * sinT[t]).roundToInt() + diag
                    acc[t * rhoBins + r]++
                }
            }
        }

        val minVotes = minOf(width, height) / 6
        val candidates = ArrayList<Line>()
        for (t in 0 until THETAS) {
            for (r in 0 until rhoBins) {
                val v = acc[t * rhoBins + r]
                if (v >= minVotes) candidates.add(Line(t, (r - diag).toFloat(), v))
            }
        }
        candidates.sortByDescending { it.votes }

        val horizontal = ArrayList<Line>()
        val vertical = ArrayList<Line>()
        for (line in candidates) {
            val group = if (line.theta in 45 until 135) horizontal else vertical
            if (group.size >= LINES_PER_GROUP) continue
            if (group.none { similar(it, line, minOf(width, height) * 0.05f) }) group.add(line)
            if (horizontal.size >= LINES_PER_GROUP && vertical.size >= LINES_PER_GROUP) break
        }

        var best: Quad? = null
        var bestScore = 0f
        for (i in horizontal.indices) for (j in i + 1 until horizontal.size) {
            for (k in vertical.indices) for (l in k + 1 until vertical.size) {
                var top = horizontal[i]
                var bottom = horizontal[j]
                var left = vertical[k]
                var right = vertical[l]
                if (yAt(top, width / 2f) > yAt(bottom, width / 2f)) { val s = top; top = bottom; bottom = s }
                if (xAt(left, height / 2f) > xAt(right, height / 2f)) { val s = left; left = right; right = s }
                val tl = intersect(top, left) ?: continue
                val tr = intersect(top, right) ?: continue
                val br = intersect(bottom, right) ?: continue
                val bl = intersect(bottom, left) ?: continue
                val q = Quad(tl, tr, br, bl)
                if (!plausible(q, width, height)) continue
                val s1 = support(tl, tr, edge, gx, gy, width, height)
                val s2 = support(tr, br, edge, gx, gy, width, height)
                val s3 = support(br, bl, edge, gx, gy, width, height)
                val s4 = support(bl, tl, edge, gx, gy, width, height)
                if (minOf(s1, s2, s3, s4) < 0.4f) continue
                val mean = (s1 + s2 + s3 + s4) / 4f
                val score = mean * mean * sqrt(q.area() / (width * height))
                if (score > bestScore) {
                    bestScore = score
                    best = q
                }
            }
        }
        return best?.let { q ->
            fun norm(p: Pt) = Pt((p.x / width).coerceIn(0f, 1f), (p.y / height).coerceIn(0f, 1f))
            Quad(norm(q.tl), norm(q.tr), norm(q.br), norm(q.bl))
        }
    }

    private fun blur(src: IntArray, w: Int, h: Int): IntArray {
        val tmp = IntArray(src.size)
        val out = IntArray(src.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val l = if (x > 0) src[i - 1] else src[i]
            val r = if (x < w - 1) src[i + 1] else src[i]
            tmp[i] = (l + 2 * src[i] + r + 2) / 4
        }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val u = if (y > 0) tmp[i - w] else tmp[i]
            val d = if (y < h - 1) tmp[i + w] else tmp[i]
            out[i] = (u + 2 * tmp[i] + d + 2) / 4
        }
        return out
    }

    private fun edgeThreshold(mag: FloatArray): Float {
        val hist = IntArray(1500)
        for (m in mag) hist[minOf(m.toInt(), 1499)]++
        var remaining = (mag.size * 0.08f).toInt()
        var level = 1499
        while (level > 0 && remaining > 0) {
            remaining -= hist[level]
            level--
        }
        return level.toFloat().coerceIn(24f, 160f)
    }

    private fun similar(a: Line, b: Line, minGap: Float): Boolean {
        var dt = abs(a.theta - b.theta)
        var rho = b.rho
        if (dt > 90) { dt = 180 - dt; rho = -rho }
        return dt < 12 && abs(a.rho - rho) < minGap
    }

    private fun yAt(l: Line, x: Float): Float {
        val t = l.theta * PI / THETAS
        return ((l.rho - x * cos(t)) / sin(t)).toFloat()
    }

    private fun xAt(l: Line, y: Float): Float {
        val t = l.theta * PI / THETAS
        return ((l.rho - y * sin(t)) / cos(t)).toFloat()
    }

    private fun intersect(a: Line, b: Line): Pt? {
        val ta = a.theta * PI / THETAS
        val tb = b.theta * PI / THETAS
        val det = sin(tb - ta)
        if (abs(det) < 0.3) return null
        val x = (a.rho * sin(tb) - b.rho * sin(ta)) / det
        val y = (b.rho * cos(ta) - a.rho * cos(tb)) / det
        return Pt(x.toFloat(), y.toFloat())
    }

    private fun plausible(q: Quad, w: Int, h: Int): Boolean {
        val mx = w * 0.04f
        val my = h * 0.04f
        if (q.points().any { it.x < -mx || it.x > w + mx || it.y < -my || it.y > h + my }) return false
        if (!q.isConvex() || q.area() < w * h * 0.15f) return false
        val p = q.points()
        for (i in 0 until 4) {
            val a = p[(i + 3) % 4]
            val b = p[i]
            val c = p[(i + 1) % 4]
            val cosAngle = ((a.x - b.x) * (c.x - b.x) + (a.y - b.y) * (c.y - b.y)) /
                (distance(a, b) * distance(c, b))
            val angle = acos(cosAngle.coerceIn(-1f, 1f)) * 180 / PI
            if (angle < 50 || angle > 130) return false
        }
        return true
    }

    /** Fraction of a side that lies on edge pixels whose gradient is perpendicular to it. */
    private fun support(
        a: Pt, b: Pt, edge: BooleanArray, gx: IntArray, gy: IntArray, w: Int, h: Int,
    ): Float {
        val len = distance(a, b)
        if (len < 1f) return 0f
        val nx = -(b.y - a.y) / len
        val ny = (b.x - a.x) / len
        val samples = 60
        var hits = 0
        for (s in 0 until samples) {
            val t = (s + 0.5f) / samples
            val px = a.x + (b.x - a.x) * t
            val py = a.y + (b.y - a.y) * t
            for (off in -3..3) {
                val x = (px + nx * off).roundToInt()
                val y = (py + ny * off).roundToInt()
                if (x < 0 || y < 0 || x >= w || y >= h) continue
                val i = y * w + x
                if (!edge[i]) continue
                val g = hypot(gx[i].toFloat(), gy[i].toFloat())
                if (abs(gx[i] * nx + gy[i] * ny) > 0.85f * g) {
                    hits++
                    break
                }
            }
        }
        return hits.toFloat() / samples
    }
}
