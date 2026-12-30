package io.github.mostafa456662.headroom.data

import io.github.mostafa456662.headroom.monitor.ProcParser

enum class AppState(val label: String) {
    OnScreen("On screen"), Active("Active"), Background("In background"), Idle("Not in use"), System("System")
}

data class ProcSample(
    val pid: Int, val uid: Int, val ticks: Long, val startTime: Long,
    val ramKb: Long, val freeableKb: Long, val swapKb: Long,
    val name: String, val importance: Int, val pkg: String?,
)

data class Snapshot(
    val procs: List<ProcSample>, val kernelTicks: Long,
    val cpu: ProcParser.CpuTotals?, val cores: Map<Int, ProcParser.CpuTotals>,
)

/** Who a process belongs to. Decided by [AppResolver]. */
data class Owner(val key: String, val label: String, val pkg: String?, val userId: Int, val system: Boolean, val locked: String?)

data class ProcUsage(val pid: Int, val name: String, val cpu: Float, val ramKb: Long)

data class AppUsage(
    val owner: Owner, val cpu: Float, val ramKb: Long, val freeableKb: Long, val swapKb: Long,
    val state: AppState, val procs: List<ProcUsage>,
) {
    val key get() = owner.key
    val label get() = owner.label
}

object UsageMath {
    /** Share of the whole phone's processor time, 0..100, between two samples. */
    fun share(deltaTicks: Long, deltaTotal: Long): Float =
        if (deltaTotal <= 0) 0f else (deltaTicks.coerceAtLeast(0) * 100f / deltaTotal).coerceIn(0f, 100f)

    fun load(prev: ProcParser.CpuTotals?, now: ProcParser.CpuTotals?): Float? {
        if (prev == null || now == null || now.total <= prev.total) return null
        return share(now.busy - prev.busy, now.total - prev.total)
    }

    /** Importance values from ActivityManager.RunningAppProcessInfo; lower is more important. */
    fun state(importance: Int): AppState = when {
        importance <= 0 -> AppState.Background
        importance <= 100 -> AppState.OnScreen
        importance <= 125 -> AppState.Active
        importance <= 200 -> AppState.OnScreen
        importance <= 230 -> AppState.Active
        importance < 400 -> AppState.Background
        else -> AppState.Idle
    }

    fun group(prev: Snapshot?, now: Snapshot, ownerOf: (ProcSample) -> Owner): List<AppUsage> {
        val before = prev?.procs?.associateBy { it.pid }.orEmpty()
        val total = if (prev?.cpu != null && now.cpu != null) now.cpu.total - prev.cpu.total else 0L
        return now.procs.groupBy(ownerOf).map { (owner, procs) ->
            val usages = procs.map { p ->
                val old = before[p.pid]
                val delta = when {
                    prev == null -> 0L
                    // A reused pid is a different process, so its old counter means nothing.
                    old != null && old.startTime == p.startTime -> p.ticks - old.ticks
                    else -> p.ticks
                }
                ProcUsage(p.pid, p.name, share(delta, total), p.ramKb)
            }
            val importance = procs.map { it.importance }.filter { it > 0 }.minOrNull() ?: 0
            AppUsage(
                owner = owner,
                cpu = usages.sumOf { it.cpu.toDouble() }.toFloat().coerceAtMost(100f),
                ramKb = usages.sumOf { it.ramKb },
                freeableKb = procs.sumOf { it.freeableKb },
                swapKb = procs.sumOf { it.swapKb },
                state = if (owner.system) AppState.System else state(importance),
                procs = usages.sortedByDescending { it.ramKb },
            )
        }
    }
}
