@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package io.github.mostafa456662.headroom.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.mostafa456662.headroom.R
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** [air] fills the unused part of every meter. On the usage map, free memory is open [surface]. */
data class Palette(
    val dark: Boolean, val ground: Color, val surface: Color, val ink: Color, val muted: Color, val line: Color,
    val air: Color, val accent: Color, val onAccent: Color, val warn: Color, val danger: Color, val onDanger: Color,
)

private val Light = Palette(
    false, Color(0xFFEEF1F4), Color.White, Color(0xFF12171E), Color(0xFF56616E), Color(0xFFDCE2E8),
    Color(0xFFDCE6F5), Color(0xFF1D5CFF), Color.White, Color(0xFF9A4B00), Color(0xFFBF2B2B), Color.White,
)
private val Dark = Palette(
    true, Color(0xFF0D1014), Color(0xFF181D24), Color(0xFFEDF1F5), Color(0xFF9AA6B3), Color(0xFF2A323C),
    Color(0xFF2A3A55), Color(0xFF82A9FF), Color(0xFF07152F), Color(0xFFF2AB58), Color(0xFFFF8F86), Color(0xFF3A0705),
)

private val LocalPalette = staticCompositionLocalOf { Light }
val colors: Palette @Composable get() = LocalPalette.current

private fun archivo(weight: Int, width: Float) = Font(
    R.font.archivo, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

private val Text = FontFamily(archivo(400, 100f), archivo(500, 100f), archivo(600, 100f))
private val Wide = FontFamily(archivo(600, 118f), archivo(700, 118f))

object Type {
    private const val TNUM = "tnum"
    val hero = TextStyle(fontFamily = Wide, fontWeight = FontWeight(600), fontSize = 52.sp, lineHeight = 54.sp, letterSpacing = (-1.5).sp, fontFeatureSettings = TNUM)
    val title = TextStyle(fontFamily = Wide, fontWeight = FontWeight(600), fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp)
    val figure = TextStyle(fontFamily = Wide, fontWeight = FontWeight(600), fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp, fontFeatureSettings = TNUM)
    val heading = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 17.sp, lineHeight = 23.sp)
    val body = TextStyle(fontFamily = Text, fontWeight = FontWeight(400), fontSize = 15.sp, lineHeight = 21.sp)
    val strong = TextStyle(fontFamily = Text, fontWeight = FontWeight(500), fontSize = 15.sp, lineHeight = 21.sp, fontFeatureSettings = TNUM)
    val small = TextStyle(fontFamily = Text, fontWeight = FontWeight(400), fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = TNUM)
    val smallStrong = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 13.sp, lineHeight = 17.sp, fontFeatureSettings = TNUM)
}

@Composable
fun HeadroomTheme(content: @Composable () -> Unit) {
    val p = if (isSystemInDarkTheme()) Dark else Light
    val base = if (p.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(primary = p.accent, onPrimary = p.onAccent, surface = p.surface, onSurface = p.ink, background = p.ground, onBackground = p.ink),
    ) { CompositionLocalProvider(LocalPalette provides p, content = content) }
}

/** A tile takes only its hue from the app icon. Lightness is fixed, so labels stay readable on every app. */
fun tileColor(hsvHue: Float?, dark: Boolean): Color {
    val l = if (dark) 0.46f else 0.83f
    if (hsvHue == null) return oklch(if (dark) 0.36f else 0.90f, 0.010f, 250f)
    val hue = okHue(hsvHue)
    // Dark yellow reads as mud, so in the dark theme yellows lean towards amber.
    return if (dark) oklch(l, 0.08f, if (hue in 62f..118f) 62f else hue) else oklch(if (hue in 75f..118f) 0.89f else l, 0.09f, hue)
}

private fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
private fun gam(c: Float) = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f

private fun okHue(hsv: Float): Float {
    val c = Color.hsv(hsv, 1f, 1f)
    val r = lin(c.red); val g = lin(c.green); val b = lin(c.blue)
    val l = cbrt(0.41222147f * r + 0.53633254f * g + 0.06144600f * b)
    val m = cbrt(0.21190350f * r + 0.68069955f * g + 0.10739696f * b)
    val s = cbrt(0.08830246f * r + 0.28171884f * g + 0.62997870f * b)
    val a = 1.97799850f * l - 2.42859221f * m + 0.45059371f * s
    val bb = 0.02590404f * l + 0.78277177f * m - 0.80867577f * s
    return Math.toDegrees(kotlin.math.atan2(bb, a).toDouble()).toFloat()
}

private fun oklch(l: Float, c: Float, h: Float): Color {
    val a = c * cos(Math.toRadians(h.toDouble())).toFloat()
    val b = c * sin(Math.toRadians(h.toDouble())).toFloat()
    val l3 = (l + 0.39633778f * a + 0.21580376f * b).pow(3)
    val m3 = (l - 0.10556135f * a - 0.06385417f * b).pow(3)
    val s3 = (l - 0.08948418f * a - 1.29148555f * b).pow(3)
    return Color(
        gam((4.07674166f * l3 - 3.30771159f * m3 + 0.23096993f * s3).coerceIn(0f, 1f)).coerceIn(0f, 1f),
        gam((-1.26843800f * l3 + 2.60975740f * m3 - 0.34131940f * s3).coerceIn(0f, 1f)).coerceIn(0f, 1f),
        gam((-0.00419609f * l3 - 0.70341861f * m3 + 1.70761470f * s3).coerceIn(0f, 1f)).coerceIn(0f, 1f),
    )
}
