package io.github.mostafa456662.headroom.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** An app's icon and the hue it is recognised by. [hue] is null for grey icons. */
class AppIcon(val bitmap: ImageBitmap, val hue: Float?)

/** Turns raw processes into apps people recognise. */
class AppResolver(private val context: Context) {
    private val pm = context.packageManager
    private val owners = ConcurrentHashMap<String, Owner>()
    private val icons = ConcurrentHashMap<String, AppIcon>()
    private var home: String? = null
    private var keyboard: String? = null

    /** Home screen and keyboard can change while the app is open, and apps come and go. */
    fun refresh() {
        home = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        keyboard = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        owners.clear()
    }

    fun owner(p: ProcSample): Owner = owners.getOrPut("${p.uid}|${p.name}|${p.pkg}") { resolve(p) }

    private fun resolve(p: ProcSample): Owner {
        val userId = p.uid / 100_000
        val base = p.name.substringBefore(':').removeSuffix("_zygote")
        val info = info(base) ?: p.pkg?.takeIf { it.isNotEmpty() }?.let(::info)
            ?: if (p.uid % 100_000 >= 10_000) runCatching { pm.getPackagesForUid(p.uid) }.getOrNull()?.firstNotNullOfOrNull(::info) else null
        if (info == null) {
            val name = p.name.substringAfterLast('/').substringBefore(' ')
            val hardware = name.takeIf { it.startsWith(HARDWARE) }?.removePrefix(HARDWARE)?.substringBefore('@')?.substringBefore('-')?.substringBefore(".service")
            return Owner("proc:$name", FRIENDLY[name] ?: hardware?.let { "Hardware: ${it.replace('.', ' ').replace('_', ' ')}" } ?: name, null, userId, true, SYSTEM_REASON)
        }
        val pkg = info.packageName
        val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0 && pm.getLaunchIntentForPackage(pkg) == null
        val label = pm.getApplicationLabel(info).toString() + if (userId != myUser) " (other profile)" else ""
        return Owner("$userId:$pkg", label, pkg, userId, system && pkg != home && pkg != keyboard, lockReason(pkg, system))
    }

    private fun lockReason(pkg: String, system: Boolean): String? = when {
        pkg == context.packageName -> "This is Headroom itself."
        pkg == ShizukuAccess.SHIZUKU -> "Headroom needs Shizuku running to read usage."
        pkg == home -> "This is your home screen, so it stays running."
        pkg == keyboard -> "This is your keyboard, so it stays running."
        system -> SYSTEM_REASON
        else -> null
    }

    fun label(pkg: String): String = info(pkg)?.let { pm.getApplicationLabel(it).toString() } ?: pkg

    fun isUserFacing(pkg: String): Boolean = info(pkg)?.let {
        it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || pm.getLaunchIntentForPackage(pkg) != null
    } ?: false

    private fun info(pkg: String): ApplicationInfo? =
        if (!pkg.contains('.') && pkg != "android") null
        else runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()

    /** Loads on first use. Call off the main thread. */
    fun icon(pkg: String): AppIcon? = icons[pkg] ?: runCatching {
        val drawable = pm.getApplicationIcon(pkg)
        val bmp = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, ICON_PX, ICON_PX)
        drawable.draw(Canvas(bmp))
        AppIcon(bmp.asImageBitmap(), dominantHue(bmp)).also { icons[pkg] = it }
    }.getOrNull()

    fun cachedIcon(pkg: String?): AppIcon? = pkg?.let { icons[it] }

    /** Colourful pixels vote for a hue; greys, whites and blacks abstain. */
    private fun dominantHue(bmp: Bitmap): Float? {
        val small = Bitmap.createScaledBitmap(bmp, 32, 32, true)
        val px = IntArray(32 * 32).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
        val bins = FloatArray(24)
        val hsv = FloatArray(3)
        for (c in px) {
            if (c ushr 24 < 128) continue
            android.graphics.Color.colorToHSV(c, hsv)
            bins[(hsv[0] / 15f).toInt().coerceIn(0, 23)] += hsv[1] * hsv[1] * hsv[2]
        }
        val best = bins.indices.maxBy { bins[it] + 0.5f * (bins[(it + 1) % 24] + bins[(it + 23) % 24]) }
        if (bins[best] < 12f) return null
        // Average with the neighbours on the colour circle.
        var x = 0.0; var y = 0.0
        for (d in -1..1) {
            val a = Math.toRadians((best + d) * 15.0 + 7.5)
            val w = bins[(best + d + 24) % 24]
            x += cos(a) * w; y += sin(a) * w
        }
        return if (hypot(x, y) == 0.0) null else ((Math.toDegrees(atan2(y, x)) + 360) % 360).toFloat()
    }

    private val myUser = android.os.Process.myUid() / 100_000

    private companion object {
        const val ICON_PX = 128
        const val HARDWARE = "android.hardware."
        const val SYSTEM_REASON = "Part of Android. Stopping it could make the phone unstable."
        val FRIENDLY = mapOf(
            "system_server" to "Android core services", "surfaceflinger" to "Screen drawing",
            "zygote" to "App launcher service (32-bit)", "zygote64" to "App launcher service",
            "audioserver" to "Audio", "cameraserver" to "Camera", "mediaserver" to "Media playback",
            "logd" to "System log", "installd" to "App installer", "netd" to "Networking",
            "lmkd" to "Low-memory manager", "init" to "Startup manager", "adbd" to "Debugging connection",
            "statsd" to "System statistics", "vold" to "Storage manager", "shizuku_server" to "Shizuku service",
        )
    }
}
