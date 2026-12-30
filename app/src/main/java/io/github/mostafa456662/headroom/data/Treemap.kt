package io.github.mostafa456662.headroom.data

data class TileRect(val x: Float, val y: Float, val w: Float, val h: Float)

/** Squarified treemap (Bruls, Huizing, van Wijk). Weights must be sorted from large to small. */
object Treemap {
    fun layout(weights: List<Float>, x: Float, y: Float, w: Float, h: Float): List<TileRect> {
        val sum = weights.sum()
        if (sum <= 0f || w <= 0f || h <= 0f) return weights.map { TileRect(x, y, 0f, 0f) }
        val areas = weights.map { it / sum * w * h }
        val out = ArrayList<TileRect>(areas.size)
        var cx = x; var cy = y; var cw = w; var ch = h
        var i = 0
        while (i < areas.size) {
            val side = minOf(cw, ch).coerceAtLeast(0.01f)
            var end = i + 1
            var rowSum = areas[i]
            var worst = ratio(areas, i, end, rowSum, side)
            while (end < areas.size) {
                val next = ratio(areas, i, end + 1, rowSum + areas[end], side)
                if (next > worst) break
                rowSum += areas[end]; end++; worst = next
            }
            val thick = rowSum / side
            var along = 0f
            for (k in i until end) {
                val len = if (thick > 0f) areas[k] / thick else 0f
                out += if (cw >= ch) TileRect(cx, cy + along, thick, len) else TileRect(cx + along, cy, len, thick)
                along += len
            }
            if (cw >= ch) { cx += thick; cw = (cw - thick).coerceAtLeast(0f) } else { cy += thick; ch = (ch - thick).coerceAtLeast(0f) }
            i = end
        }
        return out
    }

    private fun ratio(a: List<Float>, from: Int, to: Int, sum: Float, side: Float): Float {
        var worst = 0f
        for (k in from until to) {
            if (a[k] <= 0f) continue
            val len = a[k] * side / sum
            val thick = sum / side
            worst = maxOf(worst, len / thick, thick / len)
        }
        return worst
    }
}
