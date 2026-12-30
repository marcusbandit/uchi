package com.marcusrosado.uchi.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import com.marcusrosado.uchi.data.Entry
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What the kana are written with. Every app's colours are light enough to read it on. */
val Ink = Color(0xFF0D0E11)
val SkyBlue = Color(0xFF4DB8FF)

/** The two colours an app brings along. */
@Immutable
data class Tint(val a: Color, val b: Color) {
    val brush get() = Brush.linearGradient(listOf(a, b))

    /** The same before the paint is on. */
    val pale get() = Brush.linearGradient(listOf(lerp(a, Color.White, 0.55f), lerp(b, Color.White, 0.55f)))

    companion object {
        private const val Bins = 24

        /** The two strongest hues of an icon, or one and its neighbour. */
        fun of(icon: Bitmap): Tint? {
            val small = Bitmap.createScaledBitmap(icon, 40, 40, true)
            val pixels = IntArray(40 * 40).also { small.getPixels(it, 0, 40, 0, 0, 40, 40) }
            val weight = FloatArray(Bins)
            for (p in pixels) {
                if (p ushr 24 < 200) continue
                val lab = Color(p).convert(ColorSpaces.Oklab)
                val chroma = hypot(lab.green, lab.blue)
                if (chroma < 0.05f) continue
                val hue = (Math.toDegrees(atan2(lab.blue, lab.green).toDouble()).toFloat() + 360f) % 360f
                weight[(hue / 360f * Bins).toInt() % Bins] += chroma
            }
            val first = weight.indices.maxBy { weight[it] }
            if (weight[first] < 1.5f) return null
            fun apart(i: Int) = abs(i - first).let { minOf(it, Bins - it) }
            val second = weight.indices.filter { apart(it) in 2..7 }.maxBy { weight[it] }
            val hue = (first + 0.5f) * 360f / Bins
            return if (weight[second] > weight[first] * 0.12f) Tint(bright(hue), bright((second + 0.5f) * 360f / Bins)) else Tint(bright(hue), bright(hue + 40f))
        }

        /** For an app without an icon here: always the same one for the same name. */
        fun named(pkg: String): Tint {
            val hue = (pkg.hashCode().toUInt() * 2654435769u shr 20).toFloat() / 4096f * 360f
            return Tint(bright(hue), bright(hue + 45f))
        }

        /** Every hue as light as the ink needs, with yellow the lightest, as it is in paint. */
        private fun bright(hue: Float): Color {
            val h = Math.toRadians(hue.toDouble())
            val light = 0.79f + 0.07f * cos(h - Math.toRadians(100.0)).toFloat()
            return Color(light, 0.15f * cos(h).toFloat(), 0.15f * sin(h).toFloat(), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
        }
    }
}

private val tints = ConcurrentHashMap<String, Tint>()

@Composable
fun tintOf(entry: Entry): Tint {
    val app = entry.installed ?: return remember(entry.pkg) { Tint.named(entry.pkg) }
    val phone = LocalPhone.current
    val key = app.pkg + app.updated
    val found by produceState(tints[key], key) {
        value = tints[key] ?: (phone.icon(app)?.let { withContext(Dispatchers.Default) { Tint.of(it) } } ?: Tint.named(app.pkg)).also { tints[key] = it }
    }
    // White paper until the icon has been looked at, not somebody else's colours.
    val fade = tween<Color>(350)
    val a by animateColorAsState(found?.a ?: Color.White, fade, label = "a")
    val b by animateColorAsState(found?.b ?: Color.White, fade, label = "b")
    return Tint(a, b)
}

/** The sky at some hour: three colours from the top down, over the page. */
private class Sky(val hour: Float, val light: List<Color>, val dark: List<Color>)

private fun sky(hour: Float, light: List<Long>, dark: List<Long>) = Sky(hour, light.map(::Color), dark.map(::Color))

private val Day = sky(9f, listOf(0xFF3FB0FF, 0xFF86D2FF, 0xFFCBEDFF), listOf(0xFF0B3B7E, 0xFF155FA8, 0xFF2D83C4))
private val Dusk = sky(18.5f, listOf(0xFF8E9BFF, 0xFFFF9FC0, 0xFFFFC98A), listOf(0xFF1C1F5E, 0xFF632C78, 0xFFB04E5C))
private val Night = sky(22f, listOf(0xFF8089F5, 0xFFAEB0FF, 0xFFDCCBFF), listOf(0xFF070B26, 0xFF141B52, 0xFF2F3A8C))
private val Dawn = sky(6.5f, listOf(0xFF8FC1FF, 0xFFFFB8C6, 0xFFFFD79A), listOf(0xFF1B2C6B, 0xFF6E3F73, 0xFFAF5F45))

private val Hours = listOf(
    Sky(0f, Night.light, Night.dark), Sky(5f, Night.light, Night.dark), Dawn, Day, Sky(16f, Day.light, Day.dark), Dusk, Night, Sky(24f, Night.light, Night.dark),
)

fun skyAt(hour: Float, dark: Boolean): List<Color> {
    val next = Hours.indexOfFirst { it.hour > hour }.takeIf { it > 0 } ?: Hours.lastIndex
    val (from, to) = Hours[next - 1] to Hours[next]
    val t = ((hour - from.hour) / (to.hour - from.hour)).coerceIn(0f, 1f)
    val (a, b) = if (dark) from.dark to to.dark else from.light to to.light
    return a.zip(b) { x, y -> lerp(x, y, t) }
}

/** The sky from the top of a page down to [part] of it, and [page] below. */
fun skyBrush(sky: List<Color>, page: Color, part: Float): Brush {
    val stops = sky.mapIndexed { i, c -> part * i / sky.size to c } + (part to page) + (1f.coerceAtLeast(part) to page)
    return Brush.verticalGradient(*stops.toTypedArray())
}

/** The sky outside right now. */
@Composable
fun rememberSky(): List<Color> {
    val dark = isSystemInDarkTheme()
    val hour by produceState(hourNow()) {
        while (true) {
            delay(60_000)
            value = hourNow()
        }
    }
    return remember(hour, dark) { skyAt(hour, dark) }
}

private fun hourNow() = Calendar.getInstance().let { it[Calendar.HOUR_OF_DAY] + it[Calendar.MINUTE] / 60f }
