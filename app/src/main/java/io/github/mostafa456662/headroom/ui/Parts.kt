package io.github.mostafa456662.headroom.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import io.github.mostafa456662.headroom.data.AppIcon

val Edge = 20.dp

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface).padding(18.dp), content = content)

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(colors.line).padding(3.dp).selectableGroup()) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (on) colors.surface else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(i) }.heightIn(min = 44.dp).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = Type.strong, color = if (on) colors.ink else colors.muted, maxLines = 1) }
        }
    }
}

enum class Tone { Primary, Quiet, Danger }

@Composable
fun Action(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tone.Primary, enabled: Boolean = true) {
    val (bg, fg) = when (tone) {
        Tone.Primary -> colors.accent to colors.onAccent
        Tone.Quiet -> colors.line to colors.ink
        Tone.Danger -> colors.danger to colors.onDanger
    }
    Box(
        modifier.alpha(if (enabled) 1f else 0.45f).clip(RoundedCornerShape(16.dp)).background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = Type.heading, color = fg) }
}

@Composable
fun SwitchRow(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = Type.heading, color = colors.ink)
            Text(detail, style = Type.small, color = colors.muted)
        }
        Switch(
            checked, null, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.accent, checkedThumbColor = colors.onAccent, uncheckedTrackColor = colors.line,
                uncheckedThumbColor = colors.muted, uncheckedBorderColor = colors.line,
            ),
        )
    }
}

@Composable
fun AppIconView(icon: AppIcon?, size: Dp, label: String) {
    if (icon != null) Image(icon.bitmap, null, Modifier.size(size).clip(RoundedCornerShape(size * 0.24f)))
    else Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(colors.line), Alignment.Center) {
        Text(label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·", style = Type.strong, color = colors.muted)
    }
}

@Composable
fun Fact(label: String, value: String, modifier: Modifier = Modifier) = Column(modifier) {
    Text(value, style = Type.figure, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(label, style = Type.small, color = colors.muted)
}

@Composable
fun LineItem(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
    Text(label, Modifier.weight(1f).padding(end = 12.dp), style = Type.body, color = colors.muted)
    Text(value, style = Type.strong, color = colors.ink)
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))

/** Share of a whole. The unfilled part is free space, so it takes the "air" colour. */
@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier, height: Dp = 12.dp, fill: Color = colors.ink) {
    val air = colors.air
    Canvas(modifier.fillMaxWidth().height(height)) {
        val gap = 2.dp.toPx(); val r = CornerRadius(4.dp.toPx())
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0) drawRoundRect(fill, size = Size(w.coerceAtLeast(2.dp.toPx()), size.height), cornerRadius = r)
        if (size.width - w - gap > 0) drawRoundRect(air, Offset(w + gap, 0f), Size(size.width - w - gap, size.height), r)
    }
}

/** The last two minutes of one measure. Touch and drag to read a point. */
@Composable
fun History(values: List<Float>, max: Float, describe: (Float) -> String, name: String, modifier: Modifier = Modifier) {
    val line = colors.accent; val grid = colors.line; val ink = colors.ink; val surface = colors.surface
    var touch by remember { mutableStateOf<Float?>(null) }
    val slots = 60
    val at = touch?.let { t -> (t * (slots - 1) + 0.5f).toInt() - (slots - values.size) }?.takeIf { it in values.indices }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(name, Modifier.weight(1f), style = Type.heading, color = colors.ink)
            Text(
                when {
                    values.isEmpty() -> "Measuring"
                    at != null -> "${describe(values[at])}, ${(values.size - 1 - at) * 2} s ago"
                    else -> describe(values.last())
                }, style = Type.strong, color = colors.ink,
            )
        }
        Canvas(
            Modifier.fillMaxWidth().height(84.dp)
                .semantics { contentDescription = "$name over the last two minutes. Now ${values.lastOrNull()?.let(describe) ?: "measuring"}" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val d = awaitFirstDown(requireUnconsumed = false)
                        touch = (d.position.x / size.width).coerceIn(0f, 1f)
                        do {
                            val e = awaitPointerEvent()
                            touch = (e.changes.first().position.x / size.width).coerceIn(0f, 1f)
                        } while (e.changes.any { it.pressed })
                        touch = null
                    }
                },
        ) {
            val pad = 6.dp.toPx()
            val h = size.height - pad
            val plot = size.width - 6.dp.toPx() // room for the end marker
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            drawLine(grid, Offset(0f, pad + h / 2), Offset(size.width, pad + h / 2), 1.dp.toPx())
            if (values.isEmpty()) return@Canvas
            fun pt(i: Int) = Offset(plot * (slots - values.size + i) / (slots - 1), pad + h * (1 - (values[i] / max).coerceIn(0f, 1f)))
            val path = Path().apply { values.indices.forEach { i -> pt(i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
            val area = Path().apply { addPath(path); lineTo(pt(values.lastIndex).x, size.height); lineTo(pt(0).x, size.height); close() }
            drawPath(area, line.copy(alpha = 0.12f))
            drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val mark = at ?: values.lastIndex
            if (at != null) drawLine(ink.copy(alpha = 0.4f), Offset(pt(at).x, 0f), Offset(pt(at).x, size.height), 1.dp.toPx())
            val c = pt(mark)
            drawCircle(surface, 6.dp.toPx(), c); drawCircle(line, 4.dp.toPx(), c)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("2 min ago", Modifier.weight(1f), style = Type.small, color = colors.muted)
            Text("Now", style = Type.small, color = colors.muted)
        }
    }
}

@Composable
fun CheckMark(checked: Boolean) {
    val bg = if (checked) colors.accent else Color.Transparent
    val tick = colors.onAccent; val ring = colors.muted
    Canvas(Modifier.size(24.dp)) {
        val r = CornerRadius(7.dp.toPx())
        if (checked) {
            drawRoundRect(bg, cornerRadius = r)
            val p = Path().apply { moveTo(size.width * .27f, size.height * .52f); lineTo(size.width * .44f, size.height * .68f); lineTo(size.width * .74f, size.height * .34f) }
            drawPath(p, tick, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            val s = 2.dp.toPx()
            drawRoundRect(ring, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), r, Stroke(s))
        }
    }
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))
