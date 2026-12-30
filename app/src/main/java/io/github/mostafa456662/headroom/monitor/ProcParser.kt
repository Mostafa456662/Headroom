package io.github.mostafa456662.headroom.monitor

/** Parsers for the Linux /proc text formats. Pure functions, covered by unit tests. */
object ProcParser {
    data class Stat(val comm: String, val ppid: Int, val ticks: Long, val startTime: Long)
    data class Status(val uid: Int, val privateKb: Long, val fileKb: Long, val swapKb: Long)
    data class CpuTotals(val busy: Long, val total: Long)

    /** The command name may itself contain spaces and brackets, so split after the last ')'. */
    fun parseStat(text: String): Stat? {
        val open = text.indexOf('(')
        val close = text.lastIndexOf(')')
        if (open < 0 || close < open) return null
        val f = text.substring(close + 1).trim().split(' ')
        if (f.size < 20) return null
        return Stat(
            comm = text.substring(open + 1, close),
            ppid = f[1].toIntOrNull() ?: return null,
            ticks = (f[11].toLongOrNull() ?: return null) + (f[12].toLongOrNull() ?: return null),
            startTime = f[19].toLongOrNull() ?: return null,
        )
    }

    fun parseStatus(text: String): Status? {
        var uid = -1
        var anon = 0L
        var file = 0L
        var shmem = 0L
        var swap = 0L
        for (line in text.lineSequence()) {
            when {
                line.startsWith("Uid:") -> uid = number(line).toInt()
                line.startsWith("RssAnon:") -> anon = number(line)
                line.startsWith("RssFile:") -> file = number(line)
                line.startsWith("RssShmem:") -> shmem = number(line)
                line.startsWith("VmSwap:") -> swap = number(line)
            }
        }
        return if (uid < 0) null else Status(uid, anon + shmem, file, swap)
    }

    private fun number(line: String): Long {
        var v = 0L
        var seen = false
        for (c in line) {
            if (c.isDigit()) { v = v * 10 + (c - '0'); seen = true } else if (seen) break
        }
        return v
    }

    /** user nice system idle iowait irq softirq steal. Guest time is already counted in user. */
    fun parseCpu(line: String): CpuTotals? {
        val f = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }.take(8)
        if (f.size < 5) return null
        val total = f.sum()
        return CpuTotals(busy = total - f[3] - f[4], total = total)
    }
}
