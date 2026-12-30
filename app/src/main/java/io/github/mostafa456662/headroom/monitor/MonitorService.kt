package io.github.mostafa456662.headroom.monitor

import android.app.ActivityManager
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import androidx.annotation.Keep
import io.github.mostafa456662.headroom.IMonitor
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs in its own process with shell (adb) identity, started by Shizuku.
 *
 * A normal app can only see its own processes. The shell user can read /proc for all of them, which
 * is where every number in Headroom comes from. The interface is deliberately narrow: named actions
 * on validated package names, never arbitrary commands.
 */
@Keep
class MonitorService @Keep constructor(context: Context?) : IMonitor.Stub() {

    @Keep constructor() : this(null)

    private val activityManager = context?.getSystemService(ActivityManager::class.java)
    private val buffer = ByteArray(16 * 1024)
    private val names = HashMap<Int, Pair<Long, String>>()

    override fun destroy() {
        exitProcess(0)
    }

    @Synchronized
    override fun snapshot(): Bundle {
        val pids = IntList()
        val uids = IntList()
        val ticks = LongList()
        val starts = LongList()
        val ram = LongList()
        val free = LongList()
        val swap = LongList()
        val procNames = ArrayList<String>(512)
        var kernelTicks = 0L

        // Totals are read right before the walk so shares line up with per-process numbers.
        val cpuLines = read("/proc/stat")?.lineSequence()?.takeWhile { it.startsWith("cpu") }?.toList().orEmpty()

        for (entry in File("/proc").list().orEmpty()) {
            val pid = entry.toIntOrNull() ?: continue
            val stat = read("/proc/$pid/stat")?.let(ProcParser::parseStat) ?: continue
            if (stat.ppid == 2 || pid == 2) {
                kernelTicks += stat.ticks
                continue
            }
            val status = read("/proc/$pid/status")?.let(ProcParser::parseStatus) ?: continue
            pids += pid
            uids += status.uid
            ticks += stat.ticks
            starts += stat.startTime
            ram += status.privateKb
            swap += status.swapKb
            procNames += nameOf(pid, stat)
        }
        val alive = HashSet<Int>().also { set -> pids.forEach { set += it } }
        names.keys.retainAll(alive)

        val running = runCatching { activityManager?.runningAppProcesses }.getOrNull().orEmpty()
        val raw = ram.toArray()
        account(running.map { it.pid }, pids.toArray(), starts.toArray(), raw)
        return Bundle().apply {
            putIntArray("pid", pids.toArray())
            putIntArray("uid", uids.toArray())
            putLongArray("ticks", ticks.toArray())
            putLongArray("start", starts.toArray())
            putLongArray("ram", LongArray(raw.size) { accounts[pids.at(it)]?.total(raw[it]) ?: unshared(raw[it]) })
            putLongArray("free", LongArray(raw.size) { accounts[pids.at(it)]?.freeable(raw[it]) ?: unshared(raw[it]) })
            putLongArray("swap", swap.toArray())
            putStringArray("name", procNames.toTypedArray())
            putLong("kernelTicks", kernelTicks)
            putStringArray("cpu", cpuLines.toTypedArray())
            putIntArray("runPid", IntArray(running.size) { running[it].pid })
            putIntArray("runImportance", IntArray(running.size) { running[it].importance })
            putStringArray("runPkg", Array(running.size) { running[it].pkgList?.firstOrNull().orEmpty() })
        }
    }

    /**
     * Android's own accounting for a process, taken when its resident memory was [at] KB.
     *
     * Every app starts as a copy of one parent process and shares tens of MB with it, so resident
     * memory counts those pages once per app. Android's figures split them fairly but are slow and
     * rate limited, so one reading is taken now and then and the live change is added on top.
     */
    private class Account(val start: Long, val at: Long, val pss: Long, val privateDirty: Long, val time: Long) {
        fun total(now: Long) = (pss + now - at).coerceAtLeast(0)
        fun freeable(now: Long) = (privateDirty + now - at).coerceAtLeast(0)
    }

    private val accounts = HashMap<Int, Account>()
    private var sharedKb = 0L

    private fun unshared(kb: Long) = if (kb > sharedKb) kb - sharedKb else kb

    private fun account(apps: List<Int>, pids: IntArray, starts: LongArray, raw: LongArray) {
        val index = HashMap<Int, Int>(pids.size * 2)
        pids.forEachIndexed { i, pid -> index[pid] = i }
        accounts.entries.retainAll { (pid, a) -> index[pid]?.let { starts[it] == a.start } == true }
        sharedKb = names.entries.firstOrNull { it.value.second == ZYGOTE }?.let { index[it.key] }?.let { raw[it] }
            ?: pids.indices.firstOrNull { read("/proc/${pids[it]}/cmdline")?.substringBefore('\u0000') == ZYGOTE }?.let { i ->
                names[pids[i]] = starts[i] to ZYGOTE
                raw[i]
            } ?: 0L

        val now = SystemClock.elapsedRealtime()
        val due = apps.filter { pid -> pid in index && accounts[pid].let { it == null || now - it.time > ACCOUNT_AGE_MS } }
            .sortedWith(compareBy({ it in accounts }, { -raw[index.getValue(it)] }))
        for (batch in due.chunked(4)) {
            // Spread the work out: a sample never spends more than this on accounting.
            if (SystemClock.elapsedRealtime() - now > ACCOUNT_BUDGET_MS) break
            val info = runCatching { activityManager?.getProcessMemoryInfo(batch.toIntArray()) }.getOrNull() ?: break
            batch.forEachIndexed { k, pid ->
                val i = index.getValue(pid)
                if (info[k].totalPss > 0) {
                    accounts[pid] = Account(starts[i], raw[i], info[k].totalPss.toLong(), info[k].totalPrivateDirty.toLong(), now)
                }
            }
        }
    }

    private fun nameOf(pid: Int, stat: ProcParser.Stat): String {
        val cached = names[pid]
        if (cached != null && cached.first == stat.startTime) return cached.second
        val cmd = read("/proc/$pid/cmdline")?.substringBefore('\u0000')?.trim().orEmpty()
        val name = cmd.ifEmpty { stat.comm }
        // Processes forked from zygote carry a placeholder until they are given an app.
        if (!name.startsWith("zygote") && !name.startsWith("<") && !name.startsWith("usap")) {
            names[pid] = stat.startTime to name
        }
        return name
    }

    private fun read(path: String): String? = try {
        val fd = Os.open(path, OsConstants.O_RDONLY, 0)
        try {
            var total = 0
            while (total < buffer.size) {
                val n = Os.read(fd, buffer, total, buffer.size - total)
                if (n <= 0) break
                total += n
            }
            String(buffer, 0, total, Charsets.ISO_8859_1)
        } finally {
            Os.close(fd)
        }
    } catch (_: Exception) {
        null // The process ended between listing and reading.
    }

    override fun killBackground(pkg: String, userId: Int) =
        run("am", "kill", "--user", userId.toString(), checked(pkg))

    override fun forceStop(pkg: String, userId: Int) =
        run("am", "force-stop", "--user", userId.toString(), checked(pkg))

    override fun trimCaches() = run("pm", "trim-caches", "999G")

    override fun setRestricted(pkg: String, userId: Int, restricted: Boolean): String = run(
        "cmd", "appops", "set", "--user", userId.toString(), checked(pkg),
        "RUN_ANY_IN_BACKGROUND", if (restricted) "ignore" else "allow",
    )

    override fun restrictedPackages(userId: Int): String =
        run("cmd", "appops", "query-op", "--user", userId.toString(), "RUN_ANY_IN_BACKGROUND", "ignore")

    override fun setAnimationScale(scale: String): String {
        val value = scale.toFloat().also { require(it in 0f..2f) }.toString()
        return listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
            .joinToString("") { run("settings", "put", "global", it, value) }
    }

    override fun grantUsageAccess(pkg: String, userId: Int) =
        run("cmd", "appops", "set", "--user", userId.toString(), checked(pkg), "GET_USAGE_STATS", "allow")

    private fun checked(pkg: String): String {
        require(PACKAGE.matches(pkg)) { "Not a package name" }
        return pkg
    }

    /** Runs without a shell, so arguments are never interpreted. Returns output, or "Error…" on failure. */
    private fun run(vararg command: String): String = try {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        process.outputStream.close()
        val out = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            "Error: timed out"
        } else if (process.exitValue() != 0) "Error: ${out.trim()}" else out.trim()
    } catch (e: Exception) {
        "Error: ${e.message}"
    }

    private class IntList {
        private var a = IntArray(512)
        private var n = 0
        operator fun plusAssign(v: Int) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v }
        fun toArray(): IntArray = a.copyOf(n)
        inline fun forEach(f: (Int) -> Unit) { for (i in 0 until size()) f(at(i)) }
        fun size() = n
        fun at(i: Int) = a[i]
    }

    private class LongList {
        private var a = LongArray(512)
        private var n = 0
        operator fun plusAssign(v: Long) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v }
        fun toArray(): LongArray = a.copyOf(n)
    }

    private companion object {
        const val ZYGOTE = "zygote64"
        const val ACCOUNT_AGE_MS = 330_000L // Android refreshes these at most every five minutes.
        const val ACCOUNT_BUDGET_MS = 250L
        val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*")
    }
}
