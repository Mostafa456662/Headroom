package io.github.mostafa456662.headroom.data

import java.util.Locale

object Format {
    /** Memory and storage in units of 1024, the way RAM is sold. */
    fun kb(kb: Long): String = bytes(kb * 1024)

    fun bytes(b: Long): String {
        val v = b.coerceAtLeast(0).toDouble()
        val mb = v / (1 shl 20)
        return when {
            mb >= 1023.5 -> num(mb / 1024, if (mb / 1024 >= 99.95) 0 else 1) + " GB"
            mb >= 1 -> num(mb, 0) + " MB"
            else -> num(v / 1024, 0) + " KB"
        }
    }

    fun percent(p: Float): String = when {
        p <= 0f -> "0%"
        p < 0.1f -> "<0.1%"
        p < 9.95f -> num(p.toDouble(), 1) + "%"
        else -> num(p.toDouble(), 0) + "%"
    }

    fun duration(ms: Long): String {
        val min = ms / 60_000
        return when {
            min < 1 -> if (ms > 0) "<1 min" else "0 min"
            min < 60 -> "$min min"
            min < 1440 -> "${min / 60} h ${min % 60} min"
            else -> "${min / 1440} d ${min % 1440 / 60} h"
        }
    }

    private fun num(v: Double, digits: Int) = String.format(Locale.getDefault(), "%.${digits}f", v)
}
