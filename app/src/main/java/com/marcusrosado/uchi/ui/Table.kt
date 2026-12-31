package com.marcusrosado.uchi.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.Standing
import com.marcusrosado.uchi.data.Step
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The kana in the order they are learned, five to a row. Empty places have no sound. */
private val Table: List<List<Pair<String, String>?>> = listOf(
    "アa イi ウu エe オo", "カka キki クku ケke コko", "サsa シshi スsu セse ソso", "タta チchi ツtsu テte トto", "ナna ニni ヌnu ネne ノno",
    "ハha ヒhi フfu ヘhe ホho", "マma ミmi ムmu メme モmo", "ヤya - ユyu - ヨyo", "ラra リri ルru レre ロro", "ワwa - - - ヲwo", "ンn - - - -",
).map { row -> row.split(' ').map { if (it == "-") null else it.take(1) to it.drop(1) } }

private val Places = Table.flatten().mapNotNull { it?.second }.toSet()

/** The one app each kana has room for. One on the phone goes before one that is not. */
fun placed(entries: List<Entry>): Map<String, Entry> =
    entries.filter { it.kana != null && it.kana in Places }.groupBy { it.kana!! }.mapValues { (_, same) -> same.firstOrNull { it.installed != null } ?: same.first() }

/** The apps named after the kana, each in its place. Closed, it ends after the last row that has one, with the next running out below. */
@Composable
fun KanaTable(
    here: Map<String, Entry>,
    steps: Map<String, Step>,
    looking: Boolean,
    selected: String?,
    tall: Boolean,
    onTall: () -> Unit,
    onPick: (Entry, Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hint = Table.indexOfLast { row -> row.any { it != null && it.second in here } }.coerceAtLeast(0) + 1
    val motion = MaterialTheme.motionScheme
    // A list hands out its whole width. The box lets the table be narrower.
    Box(modifier) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(top = 12.dp)) {
            val part = animateFloatAsState(if (tall) 1f else 0f, motion.defaultSpatialSpec(), label = "hint")
            Table.forEachIndexed { y, row ->
                if (y == hint) return@forEachIndexed Box {
                    Cells(row, y, here, steps, looking, selected, onPick, Modifier.runsOut(part).then(if (tall) Modifier else Modifier.clearAndSetSemantics { }))
                    if (!tall) Box(Modifier.matchParentSize().clip(RoundedCornerShape(22.dp)).clickable(onClick = onTall).clearAndSetSemantics { })
                    if (!tall) IconButton(onTall, Modifier.align(Alignment.BottomCenter)) { Sym(R.drawable.sym_keyboard_arrow_down, description = stringResource(R.string.table_more)) }
                }
                AnimatedVisibility(
                    tall || y < hint,
                    enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
                    exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                ) { Cells(row, y, here, steps, looking, selected, onPick) }
            }
        }
    }
}

/** Only the top of a row, fading away, until [part] is 1. */
private fun Modifier.runsOut(part: State<Float>) = graphicsLayer {
    clip = part.value < 1f
    compositingStrategy = if (part.value < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}.drawWithContent {
    drawContent()
    val p = part.value.coerceIn(0f, 1f)
    if (p < 1f) drawRect(
        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f + 0.2f * p), Color.Black.copy(alpha = p)), 0f, 48.dp.toPx() + (size.height - 48.dp.toPx()) * p),
        blendMode = BlendMode.DstIn,
    )
}.layout { measurable, constraints ->
    val row = measurable.measure(constraints)
    val short = 76.dp.roundToPx().coerceAtMost(row.height)
    layout(row.width, short + ((row.height - short) * part.value.coerceAtLeast(0f)).toInt()) { row.place(0, 0) }
}

@Composable
private fun Cells(
    row: List<Pair<String, String>?>,
    y: Int,
    here: Map<String, Entry>,
    steps: Map<String, Step>,
    looking: Boolean,
    selected: String?,
    onPick: (Entry, Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
        row.forEachIndexed { x, kana ->
            Box(Modifier.weight(1f)) {
                if (kana != null) Cell(kana, here[kana.second], here[kana.second]?.let { steps[it.pkg] }, looking, x + y * 5, here[kana.second]?.pkg?.let { it == selected } == true, onPick)
            }
        }
    }
}

@Composable
private fun Cell(kana: Pair<String, String>, entry: Entry?, step: Step?, looking: Boolean, place: Int, selected: Boolean, onPick: (Entry, Rect?) -> Unit) {
    val c = MaterialTheme.colorScheme
    val hop = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    // While Uchi looks around, a wave goes through the table in the order it is read.
    LaunchedEffect(looking) {
        if (!looking) return@LaunchedEffect
        delay(place * 70L)
        while (true) {
            hop.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
            hop.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
            delay(1400)
        }
    }
    LaunchedEffect(looking) { if (!looking) hop.animateTo(0f) }
    val spot = remember { Spot() }
    val spoken = when {
        entry == null -> stringResource(R.string.table_free, kana.second)
        entry.private -> entry.name + ", " + stringResource(R.string.private_app)
        else -> entry.name
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            Modifier
                .onGloballyPositioned {
                    val rect = it.boundsInWindow()
                    spot.rect = rect
                    // An update has a card of its own.
                    if (entry != null && entry.standing != Standing.Update) Landings.places[entry.pkg] = rect
                }
                // The marks on the icon move with it.
                .graphicsLayer {
                    translationY = -hop.value * 7.dp.toPx()
                    rotationZ = hop.value * if (place % 2 == 0) -4f else 4f
                },
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .clickable(remember { MutableInteractionSource() }, androidx.compose.material3.ripple(), onClickLabel = null) {
                        if (entry != null) {
                            onPick(entry, spot.rect)
                        } else {
                            touch.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            scope.launch {
                                hop.animateTo(1f, spring(stiffness = Spring.StiffnessMedium))
                                hop.animateTo(0f, spring(Spring.DampingRatioHighBouncy, Spring.StiffnessMediumLow))
                            }
                        }
                    }.semantics { contentDescription = spoken },
                Alignment.Center,
            ) {
                when {
                    entry?.installed != null -> Tile(entry)
                    else -> {
                        if (entry != null) Box(Modifier.fillMaxSize().background(tintOf(entry).brush))
                        // An empty place is drawn in outline. An app fills it with ink.
                        Glyph(kana.first, if (entry != null) Ink else c.onSurface.copy(alpha = 0.6f), entry != null, Modifier.fillMaxSize())
                    }
                }
                if (selected) Box(Modifier.fillMaxSize().border(3.dp, c.onSurface, RoundedCornerShape(22.dp)))
                if (entry != null && step?.busy == true) Box(Modifier.fillMaxSize().background(c.surface.copy(alpha = 0.7f)))
            }
            if (entry?.private == true) Lock(24.dp, null)
            if (entry != null) Mark(entry, step, 52.dp)
        }
        Text(
            entry?.name ?: kana.second, Modifier.fillMaxWidth().clearAndSetSemantics { },
            color = if (entry != null) c.onSurface else c.onSurface.copy(alpha = 0.55f),
            style = if (entry != null) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Clip,
        )
    }
}

private val Glyphs = ConcurrentHashMap<String, Path>()

/** The letter as one shape. The font builds it from parts, whose edges would cross in an outline. */
private fun glyph(kana: String) = Glyphs.getOrPut(kana) {
    val parts = android.graphics.Path()
    Paint().apply {
        typeface = Typeface.create(Typeface.DEFAULT, 900, false)
        textSize = 100f
    }.getTextPath(kana, 0, kana.length, 0f, 0f, parts)
    android.graphics.Path().apply { op(parts, parts, android.graphics.Path.Op.UNION) }.asComposePath()
}

@Composable
private fun Glyph(kana: String, color: Color, full: Boolean, modifier: Modifier) {
    val path = remember(kana) { glyph(kana) }
    Canvas(modifier) {
        val s = size.minDimension * 0.74f / 100f
        val middle = path.getBounds().center
        withTransform({
            translate(size.width / 2 - middle.x * s, size.height / 2 - middle.y * s)
            scale(s, s, Offset.Zero)
        }) { drawPath(path, color, style = if (full) Fill else Stroke(1.5.dp.toPx() / s, join = StrokeJoin.Round)) }
    }
}

/** The whole icon, out to the edges launchers cut off, so it fills its cell. */
@Composable
private fun Tile(entry: Entry) {
    val phone = LocalPhone.current
    val app = entry.installed ?: return
    val tile by produceState<Bitmap?>(phone.cachedTile(app), app) { value = phone.tile(app) }
    tile?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
}

/** Where something is, kept without drawing anything again when it moves. */
class Spot {
    var rect: Rect? = null
}

/** Where the apps being updated were last seen on screen. */
object Landings {
    val places = mutableMapOf<String, Rect>()

    /** The pages that are open. They lie over the list. */
    val posters = mutableMapOf<String, Rect>()

    operator fun get(pkg: String) = posters[pkg] ?: places[pkg]
}
