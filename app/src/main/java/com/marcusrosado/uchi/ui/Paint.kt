package com.marcusrosado.uchi.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/** One stroke: its shape, and the way the brush goes through it. */
private class Painted(shape: String, way: String) {
    val shape: Path = PathParser().parsePathString(shape).toPath()
    private val measure = PathMeasure().apply { setPath(PathParser().parsePathString(way).toPath(), false) }
    fun upTo(part: Float, into: Path): Path {
        into.reset()
        measure.getSegment(0f, measure.length * part, into, true)
        return into
    }
}

private val Kana by lazy { KanaStrokes.map { (shape, way) -> Painted(shape, way) } }

/** ウ, painted as far as [strokes] says: 0 is a clean sheet, 1 has the tick, 2 the drop too, 3 is all of it. */
@Composable
fun KanaBrush(strokes: () -> Float, ink: Color, modifier: Modifier = Modifier) {
    val scratch = remember { Path() }
    Canvas(modifier) {
        val done = strokes()
        scale(size.minDimension / 1024f, Offset.Zero) {
            Kana.forEachIndexed { i, stroke ->
                val part = (done - i).coerceIn(0f, 1f)
                if (part >= 1f) drawPath(stroke.shape, ink)
                // The wide line stands for the brush, and the shape for what it leaves behind.
                else if (part > 0f) clipPath(stroke.shape) { drawPath(stroke.upTo(part, scratch), ink, style = Stroke(260f, cap = StrokeCap.Butt)) }
            }
        }
    }
}

/** The hand: stroke by stroke, with a breath where the brush leaves the paper. */
suspend fun Animatable<Float, AnimationVector1D>.paintKana() {
    snapTo(0f)
    listOf(200, 260, 640).forEachIndexed { i, ms ->
        animateTo(i + 1f, tween(ms, easing = FastOutSlowInEasing))
        delay(90)
    }
}

/** Fills what it is on from the left with [tint] as far as [part], with a wet edge. Null is no paint yet. */
@Composable
fun Modifier.flood(tint: Tint, part: Float?, full: Boolean): Modifier {
    val level = animateFloatAsState(if (full) 1f else part ?: 0f, tween(if (full) 500 else 300, easing = LinearEasing), label = "flood")
    val moving = part != null && !full
    val phase: State<Float>? = if (moving) {
        rememberInfiniteTransition(label = "wet").animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    } else {
        null
    }
    return drawBehind {
        drawRect(tint.pale)
        val l = level.value
        if (l >= 1f) {
            drawRect(tint.brush)
        } else if (l > 0f) {
            val edge = Path()
            val swell = 7.dp.toPx()
            edge.moveTo(0f, 0f)
            var y = 0f
            while (y <= size.height + 4f) {
                edge.lineTo(size.width * l + swell * sin(y / 26.dp.toPx() * PI.toFloat() + (phase?.value ?: 0f)), y)
                y += 4f
            }
            edge.lineTo(0f, size.height)
            edge.close()
            drawPath(edge, tint.brush)
        }
    }
}

/** Paint flying from where an update just landed. */
class Splashes {
    internal class One(val id: Long, val from: Offset, val tint: Tint)
    internal val all = mutableStateListOf<One>()
    private var next = 0L
    fun at(place: Rect, tint: Tint) {
        all += One(next++, place.center, tint)
    }
}

private class Drop(random: Random) {
    val angle = random.nextFloat() * 2 * PI.toFloat()
    val reach = 0.25f + random.nextFloat() * 0.75f
    val size = 0.25f + random.nextFloat() * 0.75f
    val second = random.nextBoolean()
}

@Composable
fun SplashLayer(splashes: Splashes) {
    splashes.all.forEach { one ->
        key(one.id) {
            val t = remember { Animatable(0f) }
            val drops = remember { Random(one.id).let { r -> List(34) { Drop(r) } } }
            LaunchedEffect(one) {
                t.animateTo(1f, tween(900, easing = LinearEasing))
                splashes.all.remove(one)
            }
            Canvas(Modifier.fillMaxSize()) {
                val out = 1f - (1f - t.value) * (1f - t.value) * (1f - t.value)
                val fall = t.value * t.value * 160.dp.toPx()
                drops.forEach { d ->
                    val r = d.reach * out * 190.dp.toPx()
                    val radius = d.size * 13.dp.toPx() * (1f - t.value * t.value)
                    val centre = one.from + Offset(cos(d.angle) * r, sin(d.angle) * r * 0.8f + fall)
                    // Drops stretch the way they fly.
                    drawOval(if (d.second) one.tint.b else one.tint.a, centre - Offset(radius, radius), Size(radius * 2f, radius * (2f + 0.6f * (1f - t.value))))
                }
            }
        }
    }
}
