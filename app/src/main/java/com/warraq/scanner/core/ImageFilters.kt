package com.warraq.scanner.core

enum class PageFilter { ORIGINAL, NATURAL, VIVID, GRAY, BW }

/** Document enhancement on opaque ARGB pixel arrays. */
object ImageFilters {

    private const val GRID = 96

    fun apply(src: IntArray, w: Int, h: Int, filter: PageFilter): IntArray = when (filter) {
        PageFilter.ORIGINAL -> src.copyOf()
        PageFilter.NATURAL -> flatten(src, w, h)
        PageFilter.VIVID -> vivid(flatten(src, w, h))
        PageFilter.GRAY -> gray(flatten(src, w, h))
        PageFilter.BW -> blackWhite(flatten(src, w, h), w, h)
    }

    fun luminance(c: Int): Int =
        (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 150 + (c and 255) * 29) shr 8

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    /**
     * Removes shadows and uneven light: estimates the paper brightness on a coarse grid,
     * then raises each pixel by the same gain on all channels so hues are preserved.
     */
    fun flatten(src: IntArray, w: Int, h: Int): IntArray {
        val bg = background(src, w, h)
        val out = IntArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val gain = 240f / bg.at(x, y).coerceAtLeast(70f)
                val c = src[i]
                out[i] = argb(
                    minOf(255, (((c shr 16) and 255) * gain).toInt()),
                    minOf(255, (((c shr 8) and 255) * gain).toInt()),
                    minOf(255, ((c and 255) * gain).toInt()),
                )
            }
        }
        return out
    }

    class Background(
        private val values: FloatArray, private val gw: Int, private val gh: Int,
        private val w: Int, private val h: Int,
    ) {
        fun at(x: Int, y: Int): Float {
            val fx = ((x + 0.5f) * gw / w - 0.5f).coerceIn(0f, (gw - 1).toFloat())
            val fy = ((y + 0.5f) * gh / h - 0.5f).coerceIn(0f, (gh - 1).toFloat())
            val x0 = fx.toInt()
            val y0 = fy.toInt()
            val x1 = minOf(x0 + 1, gw - 1)
            val y1 = minOf(y0 + 1, gh - 1)
            val ax = fx - x0
            val ay = fy - y0
            val top = values[y0 * gw + x0] * (1 - ax) + values[y0 * gw + x1] * ax
            val bottom = values[y1 * gw + x0] * (1 - ax) + values[y1 * gw + x1] * ax
            return top * (1 - ay) + bottom * ay
        }
    }

    fun background(src: IntArray, w: Int, h: Int): Background {
        val cell = maxOf(1, maxOf(w, h) / GRID)
        val gw = (w + cell - 1) / cell
        val gh = (h + cell - 1) / cell
        val peak = FloatArray(gw * gh)
        val hist = IntArray(256)
        for (gy in 0 until gh) {
            for (gx in 0 until gw) {
                hist.fill(0)
                var count = 0
                for (y in gy * cell until minOf(h, (gy + 1) * cell)) {
                    for (x in gx * cell until minOf(w, (gx + 1) * cell)) {
                        hist[luminance(src[y * w + x])]++
                        count++
                    }
                }
                // 90th percentile: the paper, ignoring ink and specular noise.
                var remaining = count / 10
                var level = 255
                while (level > 0) {
                    remaining -= hist[level]
                    if (remaining < 0) break
                    level--
                }
                peak[gy * gw + gx] = level.toFloat()
            }
        }
        // Max filter bridges thick text, the following box blur smooths the estimate.
        val dilated = window(peak, gw, gh, 2) { values, n -> var m = 0f; for (i in 0 until n) m = maxOf(m, values[i]); m }
        val eroded = window(dilated, gw, gh, 2) { values, n -> var m = 255f; for (i in 0 until n) m = minOf(m, values[i]); m }
        val smooth = window(eroded, gw, gh, 1) { values, n -> var s = 0f; for (i in 0 until n) s += values[i]; s / n }
        return Background(smooth, gw, gh, w, h)
    }

    private inline fun window(
        src: FloatArray, w: Int, h: Int, r: Int, reduce: (FloatArray, Int) -> Float,
    ): FloatArray {
        val out = FloatArray(src.size)
        val buf = FloatArray((2 * r + 1) * (2 * r + 1))
        for (y in 0 until h) {
            for (x in 0 until w) {
                var n = 0
                for (j in maxOf(0, y - r)..minOf(h - 1, y + r)) {
                    for (i in maxOf(0, x - r)..minOf(w - 1, x + r)) buf[n++] = src[j * w + i]
                }
                out[y * w + x] = reduce(buf, n)
            }
        }
        return out
    }

    private fun contrast(v: Int, black: Int, white: Int): Int =
        ((v - black) * 255 / (white - black)).coerceIn(0, 255)

    private fun vivid(src: IntArray): IntArray = IntArray(src.size) { i ->
        val c = src[i]
        val r = contrast((c shr 16) and 255, 40, 232)
        val g = contrast((c shr 8) and 255, 40, 232)
        val b = contrast(c and 255, 40, 232)
        val l = (r * 77 + g * 150 + b * 29) shr 8
        fun saturate(v: Int) = (l + (v - l) * 5 / 4).coerceIn(0, 255)
        argb(saturate(r), saturate(g), saturate(b))
    }

    private fun gray(src: IntArray): IntArray = IntArray(src.size) { i ->
        val v = contrast(luminance(src[i]), 30, 235)
        argb(v, v, v)
    }

    /** Adaptive threshold against the local mean, with a short soft ramp for smooth text. */
    private fun blackWhite(src: IntArray, w: Int, h: Int): IntArray {
        val lum = IntArray(src.size) { luminance(src[it]) }
        val stride = w + 1
        val integral = LongArray(stride * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) {
                row += lum[y * w + x]
                integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + row
            }
        }
        val r = maxOf(7, maxOf(w, h) / 80)
        return IntArray(src.size) { i ->
            val x = i % w
            val y = i / w
            val x0 = maxOf(0, x - r)
            val x1 = minOf(w, x + r + 1)
            val y0 = maxOf(0, y - r)
            val y1 = minOf(h, y + r + 1)
            val sum = integral[y1 * stride + x1] - integral[y0 * stride + x1] -
                integral[y1 * stride + x0] + integral[y0 * stride + x0]
            val mean = sum.toFloat() / ((x1 - x0) * (y1 - y0))
            val limit = minOf(mean * 0.88f, 200f)
            // Large solid dark areas stay black even though their local mean is dark too.
            val v = if (lum[i] < 90) 0 else (128 + (lum[i] - limit) * 8).toInt().coerceIn(0, 255)
            argb(v, v, v)
        }
    }

    /** Turns a photographed signature into ink on a transparent background. */
    fun extractInk(src: IntArray, w: Int, h: Int): IntArray {
        val transparent = src.count { (it ushr 24) < 128 }
        if (transparent > src.size / 20) return src.copyOf() // already has transparency
        val flat = flatten(src, w, h)
        return IntArray(src.size) { i ->
            val alpha = ((205 - luminance(flat[i])) * 255 / 75).coerceIn(0, 255)
            if (alpha == 0) 0 else (flat[i] and 0x00FFFFFF) or (alpha shl 24)
        }
    }

    /** Bounding box [left, top, right, bottom) of visible pixels, or null if empty. */
    fun inkBounds(src: IntArray, w: Int, h: Int): IntArray? {
        var l = w
        var t = h
        var r = 0
        var b = 0
        for (y in 0 until h) for (x in 0 until w) {
            if ((src[y * w + x] ushr 24) > 24) {
                l = minOf(l, x); t = minOf(t, y); r = maxOf(r, x + 1); b = maxOf(b, y + 1)
            }
        }
        return if (r > l && b > t) intArrayOf(l, t, r, b) else null
    }
}
