package io.github.mostafa456662.headroom

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.mostafa456662.headroom.data.AppUsage
import io.github.mostafa456662.headroom.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: HeadroomViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { model.sampleWhileVisible() } }
        setContent { HeadroomTheme { Root(model) } }
    }
}

private enum class Tab(val label: String) { Now("Apps"), Optimize("Optimize"), Phone("Phone") }

@Composable
private fun Root(model: HeadroomViewModel) {
    val live by model.live.collectAsStateWithLifecycle()
    val access by model.access.collectAsStateWithLifecycle()
    val tuning by model.tuning.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(Tab.Now) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var byCpu by rememberSaveable { mutableStateOf(false) }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Remembered so the page survives the app being stopped while you look at it.
    var lastSeen by remember { mutableStateOf<AppUsage?>(null) }

    LaunchedEffect(access) { model.refreshTuning() }
    LaunchedEffect(message) { if (message != null) { delay(3500); model.clearMessage() } }
    BackHandler(open != null || tab != Tab.Now) { if (open != null) open = null else tab = Tab.Now }

    val setup: @Composable () -> Unit = { SetupCard(access, model::requestPermission) }

    Box(Modifier.fillMaxSize().background(colors.ground)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            AnimatedContent(
                open ?: tab.name, Modifier.weight(1f), label = "page",
                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(90)) },
            ) { page ->
                val current = live.apps.firstOrNull { it.key == page }
                if (current != null) SideEffect { lastSeen = current }
                when (page) {
                    Tab.Now.name -> NowScreen(live, access, model.resolver, byCpu, { byCpu = it }, showSystem, { showSystem = it }, listState, { open = it }, setup)
                    Tab.Optimize.name -> {
                        val idle = remember(live.apps) { model.idleApps(live.apps) }
                        OptimizeScreen(live, access, tuning, idle, model.resolver, model.resolver::label, model::optimize, model::dismissReport, model::setRestricted, model::setFastAnimations, { open = it }, setup)
                    }
                    Tab.Phone.name -> PhoneScreen(live, access)
                    else -> (current ?: lastSeen?.takeIf { it.key == page })?.let { a ->
                        DetailScreen(
                            a, current != null, live, tuning, model.resolver, model.phone, { open = null },
                            { model.forceStop(a) }, { on -> model.setRestricted(a.owner.pkg!!, a.label, on) },
                        )
                    } ?: LaunchedEffect(page) { delay(3000); open = null }
                }
            }
            NavBar(tab) { tab = it; open = null }
        }
        AnimatedVisibility(message != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp, start = Edge, end = Edge), enter = fadeIn(), exit = fadeOut()) {
            var shown by remember { mutableStateOf("") }
            message?.let { shown = it }
            Text(
                shown, Modifier.clip(RoundedCornerShape(14.dp)).background(colors.ink).padding(horizontal = 18.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = Type.strong, color = colors.ground,
            )
        }
    }
}

@Composable
private fun NavBar(selected: Tab, onSelect: (Tab) -> Unit) = Row(
    Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding().selectableGroup(),
) {
    Tab.entries.forEach { t ->
        val on = t == selected
        val tint = if (on) colors.accent else colors.muted
        Column(
            Modifier.weight(1f).selectable(on, role = Role.Tab) { onSelect(t) }.heightIn(min = 64.dp).padding(vertical = 9.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Canvas(Modifier.size(24.dp)) { glyph(t, tint) }
            Spacer(Modifier.height(4.dp))
            Text(t.label, style = Type.smallStrong, color = tint, maxLines = 1)
        }
    }
}

/** Icons drawn from the same blocks as the usage map. */
private fun DrawScope.glyph(t: Tab, c: Color) {
    val u = size.width / 24
    fun block(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(1.8f * u))
    val line = Stroke(2 * u, cap = StrokeCap.Round)
    when (t) {
        Tab.Now -> { block(3f, 3f, 10.5f, 18f); block(15f, 3f, 6f, 8.2f); block(15f, 12.8f, 6f, 8.2f) }
        Tab.Optimize -> {
            block(3f, 16f, 18f, 5f)
            drawLine(c, Offset(12 * u, 12.5f * u), Offset(12 * u, 4 * u), line.width, StrokeCap.Round)
            drawLine(c, Offset(8 * u, 7.5f * u), Offset(12 * u, 3.6f * u), line.width, StrokeCap.Round)
            drawLine(c, Offset(16 * u, 7.5f * u), Offset(12 * u, 3.6f * u), line.width, StrokeCap.Round)
        }
        Tab.Phone -> {
            drawRoundRect(c, Offset(6 * u, 3 * u), Size(12 * u, 18 * u), CornerRadius(3 * u), line)
            block(8.8f, 12f, 6.4f, 6.2f)
        }
    }
}
