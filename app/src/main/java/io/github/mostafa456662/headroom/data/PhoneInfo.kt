package io.github.mostafa456662.headroom.data

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.os.UserHandle
import android.os.storage.StorageManager
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

data class Memory(val totalKb: Long = 0, val availableKb: Long = 0, val cachedKb: Long = 0, val swapTotalKb: Long = 0, val swapFreeKb: Long = 0) {
    val usedKb get() = (totalKb - availableKb).coerceAtLeast(0)
}

data class Battery(val level: Int = 0, val charging: Boolean = false, val full: Boolean = false, val tempC: Float = 0f, val milliamps: Int? = null, val health: String = "")
data class Storage(val totalBytes: Long = 0, val freeBytes: Long = 0)

data class AppExtras(val appBytes: Long, val dataBytes: Long, val cacheBytes: Long, val networkToday: Long, val screenToday: Long)

/** Readings any app may take, plus per-app details that need Android's "usage access". */
class PhoneInfo(private val context: Context) {
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val stats = context.getSystemService(StorageStatsManager::class.java)
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val network = context.getSystemService(NetworkStatsManager::class.java)

    fun memory(): Memory {
        val v = HashMap<String, Long>()
        runCatching {
            File("/proc/meminfo").forEachLine { l ->
                val i = l.indexOf(':')
                if (i > 0) l.substring(i + 1).trim().substringBefore(' ').toLongOrNull()?.let { v[l.substring(0, i)] = it }
            }
        }
        return Memory(v["MemTotal"] ?: 0, v["MemAvailable"] ?: 0, (v["Cached"] ?: 0) + (v["Buffers"] ?: 0), v["SwapTotal"] ?: 0, v["SwapFree"] ?: 0)
    }

    fun battery(): Battery {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Battery()
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        val raw = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        return Battery(
            level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1),
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING,
            full = status == BatteryManager.BATTERY_STATUS_FULL,
            tempC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f,
            // The documented unit is microamps, but several makers report milliamps.
            milliamps = raw.takeIf { it != Int.MIN_VALUE && it != 0 }?.let { val a = abs(it); if (a < 10_000) a else a / 1000 },
            health = when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
                BatteryManager.BATTERY_HEALTH_COLD -> "Too cold"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Worn out"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Voltage too high"
                else -> "Not reported"
            },
        )
    }

    fun storage(): Storage = StatFs(Environment.getDataDirectory().path).let { fs ->
        val total = runCatching { stats.getTotalBytes(StorageManager.UUID_DEFAULT) }.getOrDefault(fs.totalBytes)
        Storage(total, fs.availableBytes)
    }

    fun thermal(): String = when (power.currentThermalStatus) {
        PowerManager.THERMAL_STATUS_NONE -> "Normal"
        PowerManager.THERMAL_STATUS_LIGHT -> "Slightly warm"
        PowerManager.THERMAL_STATUS_MODERATE -> "Warm, slowing down a little"
        else -> "Hot, slowing down"
    }

    /** Current speed per core in MHz, where the phone allows reading it. */
    fun coreSpeeds(): List<Int?> = List(Runtime.getRuntime().availableProcessors()) { i ->
        runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq").readText().trim().toInt() / 1000 }.getOrNull()?.takeIf { it > 0 }
    }

    @Suppress("DEPRECATION")
    fun hasUsageAccess(): Boolean = context.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

    /** Temporary files across all apps of this user. */
    fun cacheBytes(): Long? = if (!hasUsageAccess()) null else runCatching {
        stats.queryStatsForUser(StorageManager.UUID_DEFAULT, Process.myUserHandle()).cacheBytes
    }.getOrNull()

    fun extras(pkg: String, uid: Int): AppExtras? = if (!hasUsageAccess()) null else runCatching {
        val s = stats.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, UserHandle.getUserHandleForUid(uid))
        val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        // dataBytes includes cache, so take it out to keep the parts separate.
        AppExtras(s.appBytes, (s.dataBytes - s.cacheBytes).coerceAtLeast(0), s.cacheBytes, network(uid, midnight, now), screen(pkg, midnight, now))
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun network(uid: Int, from: Long, to: Long): Long =
        listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE).sumOf { type ->
            runCatching {
                network.queryDetailsForUid(type, null, from, to, uid).use { s ->
                    val b = NetworkStats.Bucket()
                    var sum = 0L
                    while (s.hasNextBucket()) { s.getNextBucket(b); sum += b.rxBytes + b.txBytes }
                    sum
                }
            }.getOrDefault(0L)
        }

    private fun screen(pkg: String, from: Long, to: Long): Long {
        val events = usage.queryEvents(from, to) ?: return 0
        val e = UsageEvents.Event()
        val open = HashSet<String>()
        var since = 0L
        var total = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.packageName != pkg) continue
            val id = e.className ?: continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> { if (open.isEmpty()) since = e.timeStamp; open += id }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED ->
                    if (open.remove(id) && open.isEmpty()) total += e.timeStamp - since
            }
        }
        if (open.isNotEmpty()) total += to - since
        return total
    }

    private inline fun <R> NetworkStats.use(f: (NetworkStats) -> R): R = try { f(this) } finally { close() }
}
