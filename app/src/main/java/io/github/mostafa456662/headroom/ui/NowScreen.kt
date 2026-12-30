package io.github.mostafa456662.headroom.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.mostafa456662.headroom.Live
import io.github.mostafa456662.headroom.data.*
import kotlin.math.roundToInt

private const val MAX_TILES = 9

private class Tile(val key: String, val label: String, val value: String, val weight: Float, val pkg: String?, val target: String?)

@Composable
fun NowScreen(
    live: Live, access: Access, resolver: AppResolver, byCpu: Boolean, onMode: (Boolean) -> Unit,
    showSystem: Boolean, onShowSystem: (Boolean) -> Unit, listState: LazyListState,
    onOpen: (String) -> Unit, setup: @Composable () -> Unit,
) {
    val ready = access == Access.Ready && live.apps.isNotEmpty()
    val order = if (byCpu) compareByDescending<AppUsage> { it.cpu }.thenByDescending { it.ramKb } else compareByDescending { it.ramKb }
    val rows = remember(live.apps, byCpu, showSystem) { live.apps.filter { showSystem || !it.owner.system }.sortedWith(order) }

    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = Edge)) {
                Segmented(listOf("Memory", "Processor"), if (byCpu) 1 else 0, { onMode(it == 1) }, Modifier.fillMaxWidth().padding(top = 12.dp))
                Headline(live, byCpu, access)
                if (ready) UsageMap(live, byCpu, resolver, onOpen, onSystem = { onShowSystem(true) })
                else if (!byCpu && access != Access.Connecting) PlainMemory(live.memory)
            }
        }
        if (access != Access.Ready) item(key = "setup") { Box(Modifier.padding(horizontal = Edge).padding(top = 20.dp)) { setup() } }
        if (ready) {
            item(key = "columns") { Columns(byCpu, onMode) }
            items(rows, key = { it.key }) { a -> AppRow(a, resolver, byCpu, Modifier.animateItem()) { onOpen(a.key) } }
            item(key = "system") {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onShowSystem(!showSystem) }
                        .heightIn(min = 56.dp).padding(horizontal = Edge), verticalAlignment = Alignment.CenterVertically,
                ) { Text(if (showSystem) "Hide Android's own processes" else "Show Android's own processes", style = Type.strong, color = colors.accent) }
            }
        }
    }
}

@Composable
private fun Headline(live: Live, byCpu: Boolean, access: Access) = Column(Modifier.padding(top = 20.dp, bottom = 16.dp)) {
    if (byCpu) {
        Text(live.cpuLoad?.let { "${it.roundToInt()}%" } ?: "–", style = Type.hero, color = colors.ink)
        Text(
            if (live.cpuLoad != null) "of the processor is busy. This is where it goes."
            else if (access == Access.Ready || access == Access.Connecting) "Measuring" else "Processor use needs the setup below",
            Modifier.padding(top = 4.dp), style = Type.body, color = colors.muted,
        )
    } else {
        Text(Format.kb(live.memory.availableKb), style = Type.hero, color = colors.ink)
        Text("free of ${Format.kb(live.memory.totalKb)} memory", Modifier.padding(top = 4.dp), style = Type.body, color = colors.muted)
    }
}

@Composable
private fun PlainMemory(m: Memory) {
    if (m.totalKb > 0) Meter(m.usedKb.toFloat() / m.totalKb, height = 28.dp)
}

/** The phone as a container: apps settle at the bottom in proportion, free memory is the open space above them. */
@Composable
private fun UsageMap(live: Live, byCpu: Boolean, resolver: AppResolver, onOpen: (String) -> Unit, onSystem: () -> Unit) {
    val tiles = remember(live.apps, byCpu) { tiles(live, byCpu) }
    val fill = if (byCpu || live.memory.totalKb == 0L) 1f else live.memory.usedKb.toFloat() / live.memory.totalKb
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(330.dp).clip(RoundedCornerShape(20.dp)).background(colors.surface),
    ) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val rects = remember(tiles, fill, w, h) { Treemap.layout(tiles.map { it.weight }, 0f, h * (1 - fill), w, h * fill) }
        if (maxHeight * (1 - fill) >= 44.dp) Text(
            "Free", Modifier.padding(horizontal = 16.dp, vertical = 12.dp).clearAndSetSemantics {}, style = Type.smallStrong, color = colors.muted,
        )
        tiles.forEachIndexed { i, t -> key(t.key) { MapTile(t, rects[i], resolver) { t.target?.let(onOpen) ?: onSystem() } } }
    }
}

private fun tiles(live: Live, byCpu: Boolean): List<Tile> {
    fun size(a: AppUsage) = if (byCpu) a.cpu else a.ramKb.toFloat()
    fun text(v: Float) = if (byCpu) Format.percent(v) else Format.kb(v.toLong())
    val apps = live.apps.filter { !it.owner.system && size(it) > 0 }.sortedByDescending(::size)
    // Everything apps don't account for is Android: its processes, plus memory shared by all apps.
    val android = if (byCpu) live.apps.filter { it.owner.system }.sumOf { it.cpu.toDouble() }.toFloat()
    else (live.memory.usedKb - apps.sumOf { it.ramKb }).coerceAtLeast(0).toFloat()
    // Slivers can't be read or tapped, so small users are gathered into one tile.
    val whole = apps.sumOf { size(it).toDouble() }.toFloat() + android
    val top = apps.take(MAX_TILES).filter { size(it) >= whole * 0.02f }
    val others = apps.drop(top.size)
    val rest = others.sumOf { size(it).toDouble() }.toFloat()
    return buildList {
        top.forEach { add(Tile(it.key, it.label, text(size(it)), size(it), it.owner.pkg, it.key)) }
        if (android > 0) add(Tile("android", "Android", text(android), android, null, null))
        if (rest > 0) add(Tile("rest", if (others.size == 1) "1 other" else "${others.size} others", text(rest), rest, null, null))
    }.sortedByDescending { it.weight }
}

@Composable
private fun MapTile(t: Tile, r: TileRect, resolver: AppResolver, onClick: () -> Unit) {
    // Short and finite: a task manager shouldn't keep the phone busy drawing itself.
    val move = tween<Float>(280)
    val x = animateFloatAsState(r.x, move, label = "x")
    val y = animateFloatAsState(r.y, move, label = "y")
    val w = animateFloatAsState(r.w, move, label = "w")
    val h = animateFloatAsState(r.h, move, label = "h")
    val icon = resolver.cachedIcon(t.pkg)
    val dark = colors.dark
    val color = remember(icon, dark) { tileColor(icon?.hue, dark) }
    val density = LocalDensity.current
    val wide = with(density) { r.w.toDp() }
    val tall = with(density) { r.h.toDp() }
    val gap = with(density) { 1.dp.roundToPx() }
    Box(
        // Animated values are read during layout only, so moving tiles doesn't recompose them.
        Modifier.layout { m, _ ->
            val pw = (w.value.roundToInt() - gap * 2).coerceAtLeast(0)
            val ph = (h.value.roundToInt() - gap * 2).coerceAtLeast(0)
            val p = m.measure(Constraints.fixed(pw, ph))
            layout(pw, ph) { p.place(x.value.roundToInt() + gap, y.value.roundToInt() + gap) }
        }.clip(RoundedCornerShape(6.dp)).background(color)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${t.label}, ${t.value}" },
    ) {
        if (wide >= 70.dp * density.fontScale && tall >= 48.dp * density.fontScale) Column(Modifier.fillMaxSize().padding(8.dp).clearAndSetSemantics {}, Arrangement.SpaceBetween) {
            if (tall >= 92.dp * density.fontScale && t.pkg != null) AppIconView(icon, if (tall >= 130.dp && wide >= 120.dp) 40.dp else 28.dp, t.label) else Spacer(Modifier.size(0.dp))
            Column {
                Text(t.label, style = Type.smallStrong, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.value, style = Type.small, color = colors.ink, maxLines = 1, softWrap = false)
            }
        } else if (t.pkg != null && wide >= 30.dp && tall >= 30.dp) Box(Modifier.fillMaxSize(), Alignment.Center) {
            AppIconView(icon, if (wide >= 44.dp && tall >= 44.dp) 28.dp else 20.dp, t.label)
        }
    }
}

// Columns grow with the text size chosen in Android settings, so numbers are never cut off.
private val CpuWidth @Composable get() = 66.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
/** With large text only the selected column fits next to a readable app name. */
private val largeText @Composable get() = LocalDensity.current.fontScale > 1.3f
private val RamWidth @Composable get() = 78.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

@Composable
private fun Columns(byCpu: Boolean, onMode: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = Edge, end = Edge - 8.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text("Apps", Modifier.weight(1f), style = Type.heading, color = colors.ink)
    if (byCpu || !largeText) ColumnHead("CPU", CpuWidth, byCpu) { onMode(true) }
    if (!byCpu || !largeText) ColumnHead("RAM", RamWidth, !byCpu) { onMode(false) }
}

@Composable
private fun ColumnHead(label: String, width: androidx.compose.ui.unit.Dp, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.width(width).clip(RoundedCornerShape(8.dp))
        .clickable(role = Role.Button, onClickLabel = "Sort by $label", onClick = onClick).heightIn(min = 44.dp).padding(end = 8.dp),
    contentAlignment = Alignment.CenterEnd,
) { Text(if (on) "$label ↓" else label, style = Type.smallStrong, color = if (on) colors.ink else colors.muted) }

@Composable
fun stateColor(s: AppState) = when (s) {
    AppState.OnScreen, AppState.Active -> colors.accent
    AppState.Background -> colors.warn
    AppState.Idle, AppState.System -> colors.muted
}

@Composable
private fun AppRow(a: AppUsage, resolver: AppResolver, byCpu: Boolean, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = Edge, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    AppIconView(if (a.owner.system) null else resolver.cachedIcon(a.owner.pkg), 40.dp, a.label)
    Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
        Text(a.label, style = Type.strong, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dot(stateColor(a.state)); Text(a.state.label, style = Type.small, color = colors.muted, maxLines = 1)
        }
    }
    if (byCpu || !largeText) Text(Format.percent(a.cpu), Modifier.width(CpuWidth), style = Type.strong, color = if (byCpu) colors.ink else colors.muted, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
    if (!byCpu || !largeText) Text(if (a.ramKb > 0) Format.kb(a.ramKb) else "–", Modifier.width(RamWidth), style = Type.strong, color = if (byCpu) colors.muted else colors.ink, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
}
