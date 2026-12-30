package io.github.mostafa456662.headroom.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mostafa456662.headroom.Live
import io.github.mostafa456662.headroom.Report
import io.github.mostafa456662.headroom.Tuning
import io.github.mostafa456662.headroom.data.*

@Composable
fun OptimizeScreen(
    live: Live, access: Access, tuning: Tuning, idle: List<AppUsage>, resolver: AppResolver, labelOf: (String) -> String,
    onOptimize: (List<AppUsage>, Boolean) -> Unit, onDismiss: () -> Unit, onRestrict: (String, String, Boolean) -> Unit,
    onFast: (Boolean) -> Unit, onOpen: (String) -> Unit, setup: @Composable () -> Unit,
) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Edge).padding(top = 20.dp, bottom = 28.dp)) {
    if (access != Access.Ready) {
        Text("Optimize", style = Type.title, color = colors.ink)
        Text("Closing apps and clearing temporary files needs Shizuku.", Modifier.padding(top = 4.dp, bottom = 20.dp), style = Type.body, color = colors.muted)
        setup()
        return@Column
    }
    var closeIdle by rememberSaveable { mutableStateOf(true) }
    var clearCache by rememberSaveable { mutableStateOf(true) }
    var skipped by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val chosen = idle.filter { it.key !in skipped }
    val idleKb = chosen.sumOf { it.freeableKb }
    val cache = tuning.cacheBytes
    val hasCache = cache == null || cache > MIN_CACHE

    val report = tuning.report
    if (report != null) Result(report, live.memory, onDismiss)
    else {
        val memory = if (closeIdle) idleKb * 1024 else 0L
        val files = if (clearCache) cache?.takeIf { it > MIN_CACHE } ?: 0L else 0L
        Text(if (memory + files > 0) "Up to ${Format.bytes(memory + files)}" else "Nothing to clear", style = Type.hero.copy(fontSize = Type.title.fontSize * 1.35f), color = colors.ink)
        Text(if (memory + files > 0) "can be freed right now" else "Your phone is already in good shape.", Modifier.padding(top = 4.dp), style = Type.body, color = colors.muted)
        Spacer(Modifier.height(18.dp))
        Card {
            CheckRow(
                "Close idle apps",
                if (idle.isEmpty()) "No idle apps are holding memory" else "${count(chosen.size, "app")} holding ${Format.kb(idleKb)} of memory",
                closeIdle && chosen.isNotEmpty(), idle.isNotEmpty(),
            ) { closeIdle = it; if (it && chosen.isEmpty()) skipped = emptyList() }
            if (idle.isNotEmpty()) {
                Text(
                    if (expanded) "Hide apps" else "Choose apps",
                    Modifier.clickable(role = Role.Button) { expanded = !expanded }.padding(start = 38.dp, top = 12.dp, bottom = 12.dp, end = 12.dp),
                    style = Type.strong, color = colors.accent,
                )
                AnimatedVisibility(expanded) {
                    Column {
                        idle.forEach { a ->
                            val on = a.key !in skipped
                            Row(
                                Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { skipped = if (on) skipped + a.key else skipped - a.key }
                                    .heightIn(min = 52.dp).padding(start = 38.dp), verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIconView(resolver.cachedIcon(a.owner.pkg), 30.dp, a.label)
                                Text(a.label, Modifier.weight(1f).padding(horizontal = 12.dp), style = Type.body, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Format.kb(a.freeableKb), Modifier.padding(end = 12.dp), style = Type.small, color = colors.muted)
                                CheckMark(on)
                            }
                        }
                    }
                }
            } else Spacer(Modifier.height(14.dp))
            Divider()
            Spacer(Modifier.height(14.dp))
            CheckRow(
                "Clear temporary files",
                when { cache == null -> "Size unknown until usage access is on"; hasCache -> "${Format.bytes(cache)} left behind by apps"; else -> "Almost nothing to clear" },
                clearCache && hasCache, hasCache,
            ) { clearCache = it }
            Spacer(Modifier.height(18.dp))
            val canRun = (closeIdle && chosen.isNotEmpty()) || (clearCache && hasCache)
            Action(tuning.working ?: "Optimize now", { onOptimize(if (closeIdle) chosen else emptyList(), clearCache && hasCache) }, Modifier.fillMaxWidth(), enabled = canRun && tuning.working == null)
        }
        Text(
            "Your photos, messages and logins stay. Android opens apps again when they're needed, so memory fills up over time. That's normal.",
            Modifier.padding(top = 12.dp), style = Type.small, color = colors.muted,
        )
    }

    val busy = live.apps.filter {
        it.owner.locked == null && it.state in listOf(AppState.Background, AppState.Idle) && it.cpu >= 1.5f && it.owner.pkg !in tuning.restricted
    }.sortedByDescending { it.cpu }.take(4)
    Section("Working in the background")
    Card {
        if (busy.isEmpty()) Text("No app is using much processor in the background right now.", style = Type.body, color = colors.muted)
        busy.forEachIndexed { i, a ->
            if (i > 0) Divider()
            AppLine(a.owner.pkg, a.label, "${Format.percent(a.cpu)} of the processor", resolver, "Block", tuning.working == null, { onOpen(a.key) }) { onRestrict(a.owner.pkg!!, a.label, true) }
        }
    }

    // Only apps blocked by the user are of interest; Android restricts some of its own parts too.
    val blocked = tuning.restricted.filter { p -> resolver.isUserFacing(p) }.sortedBy(labelOf)
    if (blocked.isNotEmpty()) {
        Section("Blocked in the background")
        Card {
            blocked.forEachIndexed { i, p ->
                if (i > 0) Divider()
                AppLine(p, labelOf(p), "Works only while open", resolver, "Allow", tuning.working == null, null) { onRestrict(p, labelOf(p), false) }
            }
        }
    }

    Section("Speed")
    Card {
        SwitchRow("Faster animations", "Screens open and close in half the time, everywhere on the phone.", tuning.animationScale in 0.01f..0.5f, tuning.working == null, onFast)
    }
}

private const val MIN_CACHE = 5L * 1024 * 1024
private fun count(n: Int, noun: String) = "$n $noun" + if (n == 1) "" else "s"

@Composable
private fun Section(title: String) = Text(title, Modifier.padding(top = 26.dp, bottom = 10.dp), style = Type.heading, color = colors.ink)

@Composable
private fun CheckRow(title: String, detail: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically,
) {
    CheckMark(checked)
    Column(Modifier.padding(start = 14.dp)) {
        Text(title, style = Type.heading, color = colors.ink)
        Text(detail, style = Type.small, color = colors.muted)
    }
}

@Composable
private fun AppLine(pkg: String?, label: String, detail: String, resolver: AppResolver, action: String, enabled: Boolean, onOpen: (() -> Unit)?, onAction: () -> Unit) = Row(
    Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically,
) {
    AppIconView(resolver.cachedIcon(pkg), 36.dp, label)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(label, style = Type.strong, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, style = Type.small, color = colors.muted)
    }
    Text(action, Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onAction).padding(12.dp), style = Type.strong, color = colors.accent)
}

@Composable
private fun Result(r: Report, m: Memory, onDismiss: () -> Unit) {
    val files = r.clearedBytes ?: 0
    val total = r.gainedKb * 1024 + files
    Text(if (total > 0) "${Format.bytes(total)} freed" else "Already tidy", style = Type.hero.copy(fontSize = Type.title.fontSize * 1.35f), color = colors.ink)
    Spacer(Modifier.height(18.dp))
    Card {
        LineItem("Apps closed", if (r.closed > 0) "${r.closed}" else "None")
        if (r.gainedKb > 0) LineItem("Memory gained", Format.kb(r.gainedKb))
        if (r.clearedBytes != null) LineItem("Temporary files cleared", Format.bytes(files))
        Spacer(Modifier.height(10.dp))
        Meter(if (m.totalKb > 0) m.usedKb.toFloat() / m.totalKb else 0f)
        Text("${Format.kb(m.availableKb)} of ${Format.kb(m.totalKb)} memory is free now", Modifier.padding(top = 8.dp, bottom = 16.dp), style = Type.small, color = colors.muted)
        Action("Done", onDismiss, Modifier.fillMaxWidth())
    }
}
