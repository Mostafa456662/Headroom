package io.github.mostafa456662.headroom.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mostafa456662.headroom.Live
import io.github.mostafa456662.headroom.data.Access
import io.github.mostafa456662.headroom.data.Format
import kotlin.math.roundToInt

@Composable
fun PhoneScreen(live: Live, access: Access) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Edge).padding(top = 20.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.padding(bottom = 6.dp)) {
        Text(deviceName(), style = Type.title, color = colors.ink)
        Text("Android ${Build.VERSION.RELEASE}, on for ${Format.duration(SystemClock.elapsedRealtime())}", Modifier.padding(top = 4.dp), style = Type.body, color = colors.muted)
    }
    if (access == Access.Ready) Card { History(live.cpuHistory, 100f, { "${it.roundToInt()}%" }, "Processor") }
    Card { History(live.ramHistory, 100f, { "${it.roundToInt()}%" }, "Memory in use") }

    if (live.cores.isNotEmpty() || live.coreSpeeds.any { it != null }) Card {
        Text("Processor cores", Modifier.padding(bottom = 10.dp), style = Type.heading, color = colors.ink)
        val n = maxOf(live.cores.size, live.coreSpeeds.size)
        repeat(n) { i ->
            val load = live.cores.getOrNull(i)
            val mhz = live.coreSpeeds.getOrNull(i)
            Row(
                Modifier.padding(vertical = 5.dp).semantics(mergeDescendants = true) { contentDescription = "Core ${i + 1}, ${load?.roundToInt() ?: "unknown"} percent" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.width(24.dp), style = Type.small, color = colors.muted)
                if (load != null) Meter(load / 100f, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                if (load != null) Text("${load.roundToInt()}%", Modifier.width(52.dp), style = Type.small, color = colors.ink, textAlign = TextAlign.End)
                if (mhz != null) Text("%.1f GHz".format(mhz / 1000f), Modifier.width(72.dp), style = Type.small, color = colors.muted, textAlign = TextAlign.End)
            }
        }
    }

    Card {
        val b = live.battery
        Row(Modifier.padding(bottom = 10.dp)) {
            Text("Battery", Modifier.weight(1f), style = Type.heading, color = colors.ink)
            Text("${b.level}%", style = Type.strong, color = colors.ink)
        }
        Meter(b.level / 100f)
        Spacer(Modifier.height(8.dp))
        LineItem("Status", when { b.full -> "Full"; b.charging -> "Charging"; else -> "On battery" })
        b.milliamps?.let { LineItem(if (b.charging) "Charging at" else "Using", "$it mA") }
        LineItem("Temperature", "%.1f °C".format(b.tempC))
        LineItem("Condition", b.health)
    }

    Card {
        val m = live.memory
        Text("Memory", Modifier.padding(bottom = 10.dp), style = Type.heading, color = colors.ink)
        if (m.totalKb > 0) Meter(m.usedKb.toFloat() / m.totalKb)
        Spacer(Modifier.height(8.dp))
        LineItem("In use", Format.kb(m.usedKb))
        LineItem("Free for apps", Format.kb(m.availableKb))
        LineItem("Files kept ready", Format.kb(m.cachedKb))
        if (m.swapTotalKb > 0) LineItem("Compressed", "${Format.kb(m.swapTotalKb - m.swapFreeKb)} of ${Format.kb(m.swapTotalKb)}")
    }

    Card {
        val s = live.storage
        val used = (s.totalBytes - s.freeBytes).coerceAtLeast(0)
        Row(Modifier.padding(bottom = 10.dp)) {
            Text("Storage", Modifier.weight(1f), style = Type.heading, color = colors.ink)
            Text("${Format.bytes(s.freeBytes)} free", style = Type.strong, color = colors.ink)
        }
        if (s.totalBytes > 0) Meter(used.toFloat() / s.totalBytes)
        Text("${Format.bytes(used)} of ${Format.bytes(s.totalBytes)} used", Modifier.padding(top = 8.dp), style = Type.small, color = colors.muted)
    }

    Card { LineItem("Heat", live.thermal) }
}

private fun deviceName(): String {
    val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
    return if (Build.MODEL.startsWith(maker, ignoreCase = true)) Build.MODEL else "$maker ${Build.MODEL}"
}
