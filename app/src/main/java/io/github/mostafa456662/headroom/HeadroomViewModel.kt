package io.github.mostafa456662.headroom

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mostafa456662.headroom.data.*
import io.github.mostafa456662.headroom.monitor.ProcParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Live(
    val memory: Memory = Memory(),
    val apps: List<AppUsage> = emptyList(),
    val cpuLoad: Float? = null,
    val cores: List<Float> = emptyList(),
    val coreSpeeds: List<Int?> = emptyList(),
    val battery: Battery = Battery(),
    val storage: Storage = Storage(),
    val thermal: String = "",
    val cpuHistory: List<Float> = emptyList(),
    val ramHistory: List<Float> = emptyList(),
    /** Per app key: processor share and memory in KB, oldest first. */
    val appHistory: Map<String, List<Pair<Float, Long>>> = emptyMap(),
)

/** Free memory is measured before and after, so the result is what the phone really gained. */
data class Report(val closed: Int, val beforeKb: Long, val afterKb: Long, val clearedBytes: Long?) {
    val gainedKb get() = if (closed > 0) (afterKb - beforeKb).coerceAtLeast(0) else 0L
}

data class Tuning(
    val cacheBytes: Long? = null,
    val restricted: Set<String> = emptySet(),
    val animationScale: Float = 1f,
    val working: String? = null,
    val report: Report? = null,
)

class HeadroomViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("headroom", Context.MODE_PRIVATE)
    private val shizuku = ShizukuAccess(app)
    val resolver = AppResolver(app)
    val phone = PhoneInfo(app)
    val access: StateFlow<Access> = shizuku.state

    private val _live = MutableStateFlow(Live())
    val live: StateFlow<Live> = _live
    private val _tuning = MutableStateFlow(Tuning())
    val tuning: StateFlow<Tuning> = _tuning
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private var previous: Snapshot? = null
    private var samples = 0
    private var smooth = emptyMap<String, Float>()
    private val myUser = android.os.Process.myUid() / 100_000

    init { shizuku.start() }

    override fun onCleared() = shizuku.stop()

    /** Runs only while the app is on screen, so Headroom costs nothing in the background. */
    suspend fun sampleWhileVisible() = withContext(Dispatchers.Default) {
        previous = null
        samples = 0
        resolver.refresh()
        shizuku.refresh()
        refreshTuning()
        var connectingFor = 0
        while (isActive) {
            if (access.value == Access.Connecting && ++connectingFor % 4 == 0) shizuku.retry()
            if (access.value != Access.Ready && access.value != Access.Connecting) shizuku.refresh()
            val first = previous == null
            runCatching { sample() }.onFailure { previous = null; shizuku.refresh() }
            // The first processor reading needs two samples, so take the second one quickly.
            delay(if (first && access.value == Access.Ready) 700 else INTERVAL_MS)
        }
    }

    private fun sample() {
        val slow = samples++ % 5 == 0
        val memory = phone.memory()
        val snap = shizuku.monitor?.snapshot()?.let(::decode)
        val prev = previous
        previous = snap
        val load = UsageMath.load(prev?.cpu, snap?.cpu)
        var apps = snap?.let { UsageMath.group(prev, it, resolver::owner) }.orEmpty()
        if (snap != null) {
            val total = if (prev?.cpu != null && snap.cpu != null) snap.cpu.total - prev.cpu.total else 0
            val kernel = UsageMath.share(snap.kernelTicks - (prev?.kernelTicks ?: snap.kernelTicks), total)
            apps = apps + AppUsage(KERNEL, kernel, 0, 0, 0, AppState.System, emptyList())
            if (prev != null) {
                val old = smooth
                apps = apps.map { a -> a.copy(cpu = old[a.key]?.let { it * 0.4f + a.cpu * 0.6f } ?: a.cpu) }
                smooth = apps.associate { it.key to it.cpu }
            }
            apps.forEach { a -> a.owner.pkg?.let { if (!a.owner.system) resolver.icon(it) } }
        }
        val cores = snap?.cores?.toSortedMap()?.mapNotNull { (i, c) -> UsageMath.load(prev?.cores?.get(i), c) }.orEmpty()
        _live.update { l ->
            l.copy(
                memory = memory, apps = apps,
                cpuLoad = when { snap == null -> null; load == null -> l.cpuLoad; l.cpuLoad == null -> load; else -> l.cpuLoad * 0.4f + load * 0.6f },
                cores = cores.ifEmpty { if (snap != null) l.cores else emptyList() },
                coreSpeeds = phone.coreSpeeds(),
                // These change slowly, so every fifth sample is plenty.
                battery = if (slow) phone.battery() else l.battery,
                storage = if (slow) phone.storage() else l.storage,
                thermal = if (slow) phone.thermal() else l.thermal,
                cpuHistory = if (load != null) (l.cpuHistory + load).takeLast(HISTORY) else l.cpuHistory,
                ramHistory = if (memory.totalKb > 0) (l.ramHistory + memory.usedKb * 100f / memory.totalKb).takeLast(HISTORY) else l.ramHistory,
                appHistory = if (prev == null) l.appHistory else apps.associate {
                    it.key to (l.appHistory[it.key].orEmpty() + (it.cpu to it.ramKb)).takeLast(HISTORY)
                },
            )
        }
    }

    private fun decode(b: Bundle): Snapshot {
        val pid = b.getIntArray("pid")!!; val uid = b.getIntArray("uid")!!
        val ticks = b.getLongArray("ticks")!!; val start = b.getLongArray("start")!!
        val ram = b.getLongArray("ram")!!; val free = b.getLongArray("free")!!; val swap = b.getLongArray("swap")!!
        val name = b.getStringArray("name")!!
        val importance = b.getIntArray("runPid")!!.zip(b.getIntArray("runImportance")!!.asIterable()).toMap()
        val pkg = b.getIntArray("runPid")!!.zip(b.getStringArray("runPkg")!!).toMap()
        val cpu = b.getStringArray("cpu")!!
        return Snapshot(
            procs = pid.indices.map {
                ProcSample(pid[it], uid[it], ticks[it], start[it], ram[it], free[it], swap[it], name[it], importance[pid[it]] ?: 0, pkg[pid[it]])
            },
            kernelTicks = b.getLong("kernelTicks"),
            cpu = cpu.firstOrNull { it.startsWith("cpu ") }?.let(ProcParser::parseCpu),
            cores = cpu.filter { it.length > 3 && it[3].isDigit() }.mapNotNull { l ->
                ProcParser.parseCpu(l)?.let { l.substring(3).substringBefore(' ').toInt() to it }
            }.toMap(),
        )
    }

    // ---- Setup ----

    fun requestPermission() = shizuku.requestPermission()
    fun recheckAccess() = shizuku.refresh()
    fun clearMessage() { _message.value = null }

    // ---- Optimizing ----

    /** Apps Android has put to sleep but keeps in memory. Closing them loses nothing that is running. */
    fun idleApps(apps: List<AppUsage>) =
        apps.filter { it.state == AppState.Idle && it.owner.locked == null && it.freeableKb >= 5 * 1024 }
            .sortedByDescending { it.freeableKb }

    fun refreshTuning() = viewModelScope.launch(Dispatchers.IO) { loadTuning() }

    private fun loadTuning() {
        val m = shizuku.monitor
        if (m != null && !phone.hasUsageAccess()) runCatching { m.grantUsageAccess(getApplication<Application>().packageName, myUser) }
        val restricted = runCatching { m?.restrictedPackages(myUser) }.getOrNull()
            ?.lines()?.map { it.trim() }?.filter { it.contains('.') && !it.contains(' ') }?.toSet()
        val scale = Settings.Global.getFloat(getApplication<Application>().contentResolver, Settings.Global.WINDOW_ANIMATION_SCALE, 1f)
        _tuning.update { it.copy(cacheBytes = phone.cacheBytes(), restricted = restricted ?: it.restricted, animationScale = scale) }
    }

    fun optimize(close: List<AppUsage>, clearCache: Boolean) = act { m ->
        var closed = 0
        val before = phone.memory().availableKb
        var after = before
        if (close.isNotEmpty()) {
            _tuning.update { it.copy(working = "Closing idle apps") }
            close.forEach { a -> a.owner.pkg?.let { m.killBackground(it, a.owner.userId) } }
            delay(900)
            // Count only what is really gone, not what was asked for.
            val left = decode(m.snapshot()).procs.map { it.pid }.toSet()
            close.forEach { a ->
                if (a.procs.any { it.pid !in left }) closed++
            }
            after = phone.memory().availableKb
        }
        var cleared: Long? = null
        if (clearCache) {
            _tuning.update { it.copy(working = "Clearing temporary files") }
            val cacheBefore = phone.cacheBytes()
            m.trimCaches()
            delay(500)
            val cacheAfter = phone.cacheBytes()
            cleared = if (cacheBefore != null && cacheAfter != null) (cacheBefore - cacheAfter).coerceAtLeast(0) else null
        }
        _tuning.update { it.copy(report = Report(closed, before, after, cleared)) }
    }

    fun dismissReport() = _tuning.update { it.copy(report = null) }

    fun forceStop(app: AppUsage) = act { m ->
        val pkg = app.owner.pkg ?: return@act
        if (app.owner.locked != null) return@act
        val result = m.forceStop(pkg, app.owner.userId)
        _message.value = if (result.startsWith("Error")) "Android didn't allow stopping ${app.label}." else "${app.label} stopped"
    }

    fun setRestricted(pkg: String, label: String, on: Boolean) = act { m ->
        val result = m.setRestricted(pkg, myUser, on)
        _message.value = when {
            result.startsWith("Error") -> "Android didn't allow changing $label."
            on -> "$label can no longer run in the background"
            else -> "$label can run in the background again"
        }
    }

    fun setFastAnimations(on: Boolean) = act { m ->
        if (on) prefs.edit().putFloat("animation", tuning.value.animationScale.takeIf { it > 0.5f } ?: 1f).apply()
        val result = m.setAnimationScale(if (on) "0.5" else prefs.getFloat("animation", 1f).toString())
        if (result.contains("Error") || result.contains("Exception")) _message.value = "Your phone didn't allow changing animation speed."
    }

    private fun act(block: suspend CoroutineScope.(IMonitor) -> Unit) {
        if (_tuning.value.working != null) return
        val m = shizuku.monitor ?: run { _message.value = "Shizuku isn't connected."; shizuku.refresh(); return }
        _tuning.update { it.copy(working = "Working") }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { block(m) }.onFailure { _message.value = "That didn't work. Check that Shizuku is still running." }
            runCatching { loadTuning() }
            _tuning.update { it.copy(working = null) }
        }
    }

    companion object {
        const val INTERVAL_MS = 2000L
        const val HISTORY = 60
        val KERNEL = Owner("kernel", "Android kernel", null, 0, true, "Part of Android. Stopping it could make the phone unstable.")
    }
}
