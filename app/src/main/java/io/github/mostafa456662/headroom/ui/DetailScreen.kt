package io.github.mostafa456662.headroom.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mostafa456662.headroom.Live
import io.github.mostafa456662.headroom.Tuning
import io.github.mostafa456662.headroom.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DetailScreen(
    app: AppUsage, running: Boolean, live: Live, tuning: Tuning, resolver: AppResolver, phone: PhoneInfo,
    onBack: () -> Unit, onStop: () -> Unit, onRestrict: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val pkg = app.owner.pkg
    var confirm by remember { mutableStateOf(false) }
    val extras by produceState<AppExtras?>(null, pkg, tuning.cacheBytes) {
        value = if (pkg == null) null else withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull()?.let { phone.extras(pkg, it) }
        }
    }
    val history = live.appHistory[app.key].orEmpty()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Edge).padding(bottom = 28.dp)) {
        BackRow(onBack)
        Row(Modifier.padding(top = 4.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIconView(if (app.owner.system) null else resolver.cachedIcon(pkg), 60.dp, app.label)
            Column(Modifier.padding(start = 16.dp)) {
                Text(app.label, style = Type.title, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dot(if (running) stateColor(app.state) else colors.muted)
                    Text(if (running) app.state.label else "Not running", style = Type.body, color = colors.muted)
                }
            }
        }

        if (running) {
            // Both charts scale to the app's own recent peak, so small apps still show movement.
            Card { History(history.map { it.first }, niceMax(history.maxOfOrNull { it.first } ?: 0f), { Format.percent(it) }, "Processor") }
            Spacer(Modifier.height(12.dp))
            if (app.ramKb > 0) {
                Card {
                    val peak = (history.maxOfOrNull { it.second } ?: app.ramKb).toFloat()
                    History(history.map { it.second.toFloat() }, peak * 1.25f, { Format.kb(it.toLong()) }, "Memory")
                    if (app.swapKb > 1024) Text(
                        "Another ${Format.kb(app.swapKb)} is compressed to save space.",
                        Modifier.padding(top = 8.dp), style = Type.small, color = colors.muted,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        extras?.let { e ->
            Card {
                Text("Today", Modifier.padding(bottom = 8.dp), style = Type.heading, color = colors.ink)
                Row {
                    Fact("On screen", Format.duration(e.screenToday), Modifier.weight(1f))
                    Fact("Data used", Format.bytes(e.networkToday), Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            Card {
                Text("Storage", Modifier.padding(bottom = 4.dp), style = Type.heading, color = colors.ink)
                // Android reports almost nothing for apps that ship inside the system image.
                LineItem("App", if (e.appBytes < 200 * 1024) "Built in" else Format.bytes(e.appBytes))
                LineItem("Your data in it", Format.bytes(e.dataBytes))
                LineItem("Temporary files", Format.bytes(e.cacheBytes))
                Divider()
                LineItem("Total", Format.bytes(e.appBytes + e.dataBytes + e.cacheBytes))
            }
            Spacer(Modifier.height(12.dp))
        }

        if (running && app.procs.size > 1) {
            Card {
                Text("${app.procs.size} processes", Modifier.padding(bottom = 4.dp), style = Type.heading, color = colors.ink)
                app.procs.take(12).forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        Text(shortName(p.name, pkg), Modifier.weight(1f).padding(end = 12.dp), style = Type.body, color = colors.muted, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text(Format.kb(p.ramKb), style = Type.strong, color = colors.ink)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (pkg != null && app.owner.locked == null) {
            Card {
                SwitchRow(
                    "Block background use", "Works only while you have it open. Its notifications may arrive late.",
                    pkg in tuning.restricted, enabled = tuning.working == null, onChange = onRestrict,
                )
            }
            Spacer(Modifier.height(20.dp))
            if (running) Action("Force stop", { confirm = true }, Modifier.fillMaxWidth(), Tone.Danger, enabled = tuning.working == null)
        } else app.owner.locked?.let { Text(it, Modifier.padding(vertical = 8.dp), style = Type.body, color = colors.muted) }

        if (pkg != null) {
            Spacer(Modifier.height(10.dp))
            Action("Open in Android settings", {
                runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
            }, Modifier.fillMaxWidth(), Tone.Quiet)
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Force stop ${app.label}?", style = Type.figure) },
        text = { Text("It closes right away and unsaved changes are lost. You won't get its notifications or alarms until you open it again.", style = Type.body) },
        confirmButton = { TextButton({ confirm = false; onStop() }) { Text("Force stop", style = Type.heading, color = colors.danger) } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel", style = Type.heading, color = colors.ink) } },
        containerColor = colors.surface, titleContentColor = colors.ink, textContentColor = colors.muted,
    )
}

@Composable
private fun BackRow(onBack: () -> Unit) = Box(
    Modifier.offset(x = (-12).dp).clickable(role = Role.Button, onClick = onBack).heightIn(min = 52.dp).padding(horizontal = 12.dp),
    Alignment.CenterStart,
) { Text("← Apps", style = Type.strong, color = colors.accent) }

private fun niceMax(peak: Float) = listOf(1f, 2f, 5f, 10f, 25f, 50f, 100f).first { it >= peak.coerceAtMost(100f) }

private fun shortName(name: String, pkg: String?) = when {
    name == pkg -> "Main"
    pkg != null && name.startsWith("$pkg:") -> name.substringAfter(':').substringBefore(":org.")
    else -> name.substringAfterLast('/')
}
