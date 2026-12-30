package com.marcusrosado.uchi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.data.BadToken
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.Home
import com.marcusrosado.uchi.data.RateLimited
import com.marcusrosado.uchi.data.Standing
import com.marcusrosado.uchi.data.Step
import com.marcusrosado.uchi.data.Why
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a row or a page can do. */
class Acts(
    val install: (List<Entry>) -> Unit,
    val cancel: (Entry) -> Unit,
    val confirm: (Step.Confirm) -> Unit,
)

@Composable
fun HomeList(
    home: Home,
    steps: Map<String, Step>,
    acts: Acts,
    signedIn: Boolean,
    selected: String?,
    /** Nothing lies over the list. */
    front: Boolean,
    onPick: (Entry, Rect?) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onConnect: () -> Unit,
) {
    val sky = rememberSky()
    val page = MaterialTheme.colorScheme.page
    val pull = rememberPullToRefreshState()
    // Only a pull brings the brush out. Every other look goes through the table.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled, home.looking) {
        // The look starts a moment after the pull.
        if (pulled && !home.looking) {
            delay(600)
            pulled = false
        }
    }
    // The grid keeps its first item in place, so what lands above it would go unseen. At the top, the top stays.
    val scroll = rememberLazyGridState()
    remember(home.entries.map { it.pkg to it.standing }) {
        Snapshot.withoutReadObservation {
            if (scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset == 0) scroll.requestScrollToItem(0)
        }
    }
    // The whole kana table is only for a look. Back, the button or leaving Uchi closes it.
    var tall by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun close() {
        scope.launch {
            // From further down in the table, its top comes back first.
            scroll.layoutInfo.visibleItemsInfo.firstOrNull()?.let { if (it.key == "table") scroll.animateScrollToItem(it.index) }
            tall = false
        }
    }
    BackHandler(tall && front) { close() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { tall = false }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize().background(page).drawBehind { drawRect(skyBrush(sky, page, 620.dp.toPx() / size.height)) }) {
        PullToRefreshBox(
            isRefreshing = pulled,
            onRefresh = { pulled = true; onRefresh() },
            modifier = Modifier.fillMaxSize(),
            state = pull,
            indicator = { BrushIndicator(pull, pulled, Modifier.align(Alignment.TopCenter).padding(top = top)) },
        ) {
            LazyVerticalGrid(
                GridCells.Adaptive(88.dp),
                Modifier.fillMaxSize(),
                scroll,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top, bottom = 32.dp + LocalNavBar.current),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                fun wide(key: String, content: @Composable LazyGridItemScope.() -> Unit) = item(key, { GridItemSpan(maxLineSpan) }, "wide", content)
                val updates = home.updates
                val table = placed(home.entries)
                val others = home.entries.filter { table[it.kana] != it && it.standing != Standing.Update }
                val installed = others.filter { it.installed != null }
                val absent = others.filter { it.installed == null }

                wide("head") { Head(home, onRefresh, onSettings) }
                if (updates.size > 1) wide("all") {
                    val left = updates.filter { steps[it.pkg]?.busy != true }
                    val height = ButtonDefaults.MediumContainerHeight
                    Button(
                        { acts.install(left) }, ButtonDefaults.shapesFor(height), Modifier.animateItem().padding(bottom = 12.dp).heightIn(min = height),
                        enabled = left.isNotEmpty(),
                    ) { Text(stringResource(R.string.update_all, megabytes(updates.sumOf { it.offer!!.asset.size })), style = MaterialTheme.typography.titleMediumEmphasized) }
                }
                items(updates, { "update " + it.pkg }, { GridItemSpan(maxLineSpan) }, { "update" }) { entry ->
                    UpdateCard(entry, steps[entry.pkg], acts, onPick, Modifier.animateItem().padding(bottom = 10.dp))
                }
                if (home.ready) wide("table") { KanaTable(table, steps, home.looking, selected, tall, { tall = true }, onPick, Modifier.animateItem().padding(top = 6.dp)) }
                if (installed.isNotEmpty()) wide("others") { Heading(R.string.section_others, Modifier.animateItem()) }
                items(installed, { it.pkg }, contentType = { "tile" }) { OtherTile(it, steps[it.pkg], it.pkg == selected, onPick, Modifier.animateItem()) }
                if (absent.isNotEmpty()) wide("absent") { Heading(R.string.section_absent, Modifier.animateItem()) }
                items(absent, { it.pkg }, contentType = { "tile" }) { OtherTile(it, steps[it.pkg], it.pkg == selected, onPick, Modifier.animateItem()) }
                if (home.ready && !signedIn) wide("connect") {
                    Button(
                        onConnect, ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), Modifier.animateItem().padding(top = 28.dp).fillMaxWidth().heightIn(min = ButtonDefaults.MediumContainerHeight),
                        colors = ButtonDefaults.filledTonalButtonColors(),
                    ) {
                        Sym(R.drawable.sym_lock)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.connect_row), style = MaterialTheme.typography.titleMediumEmphasized)
                    }
                }
            }
        }
        val inTable by remember { derivedStateOf { scroll.layoutInfo.visibleItemsInfo.any { it.key == "table" } } }
        AnimatedVisibility(tall && inTable, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp + LocalNavBar.current), scaleIn() + fadeIn(), scaleOut() + fadeOut()) {
            FilledIconButton({ close() }, Modifier.size(56.dp)) { Sym(R.drawable.sym_keyboard_arrow_up, description = stringResource(R.string.table_less)) }
        }
        // What scrolls by must not run into the clock.
        val under by remember { derivedStateOf { scroll.canScrollBackward } }
        if (under) Box(Modifier.fillMaxWidth().height(top + 16.dp).background(Brush.verticalGradient(0f to sky[0], 0.65f to sky[0].copy(alpha = 0.9f), 1f to sky[0].copy(alpha = 0f))))
    }
}

/** ウ on a drop of sky. It is painted by the pull, and again and again while Uchi looks. */
@Composable
private fun BrushIndicator(pull: PullToRefreshState, looking: Boolean, modifier: Modifier) {
    val hand = remember { Animatable(0f) }
    LaunchedEffect(looking) {
        while (looking) {
            hand.paintKana()
            delay(350)
        }
    }
    Box(
        modifier.graphicsLayer {
            val f = if (looking) 1f else pull.distanceFraction.coerceIn(0f, 1.3f)
            translationY = (f * 40.dp.toPx()) - 72.dp.toPx() * (1f - f.coerceAtMost(1f))
            val s = 0.6f + 0.4f * f
            scaleX = s
            scaleY = s
            alpha = (f * 3f).coerceAtMost(1f)
        }.size(72.dp).background(Brush.linearGradient(listOf(Color(0xFF9BDBFF), SkyBlue)), MaterialShapes.Cookie9Sided.toShape()),
        Alignment.Center,
    ) { KanaBrush({ if (looking) hand.value else pull.distanceFraction * 3f }, Ink, Modifier.size(46.dp)) }
}

@Composable
private fun Head(home: Home, onRefresh: () -> Unit, onSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        IconButton(onSettings, IconButtonDefaults.shapes(), Modifier.align(Alignment.End).offset(x = 8.dp)) {
            Sym(R.drawable.sym_settings, description = stringResource(R.string.settings))
        }
        val n = home.updates.size
        Text(
            when {
                n > 0 -> pluralStringResource(R.plurals.updates, n, n)
                // After a look that fell short, nobody knows.
                home.trouble != null -> stringResource(R.string.app_name)
                home.at == 0L -> stringResource(R.string.title_looking)
                else -> stringResource(R.string.title_current)
            },
            Modifier.semantics { heading() },
            style = LoudType,
        )
        val trouble = home.trouble
        val c = MaterialTheme.colorScheme
        // The first look needs no button to start it.
        if (home.at > 0 || trouble != null) TextButton(
            onRefresh, ButtonDefaults.shapes(), Modifier.offset(x = (-12).dp), enabled = !home.looking,
            colors = ButtonDefaults.textButtonColors(contentColor = c.onSurface, disabledContentColor = c.onSurface.copy(alpha = 0.7f)),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Sym(R.drawable.sym_refresh, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                when (trouble) {
                    null -> if (home.at > 0) stringResource(R.string.checked, moment(home.at)) else stringResource(R.string.refresh)
                    is RateLimited -> stringResource(R.string.trouble_limit, moment(trouble.until.toEpochMilli()))
                    is BadToken -> stringResource(R.string.trouble_token)
                    else -> stringResource(R.string.trouble_offline)
                },
                style = MaterialTheme.typography.titleSmallEmphasized,
            )
        }
    }
}

@Composable
private fun Heading(text: Int, modifier: Modifier) =
    Text(stringResource(text), modifier.padding(top = 34.dp, bottom = 14.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)

/** An update in its app's own colours. The download is paint running over the card. */
@Composable
private fun UpdateCard(entry: Entry, step: Step?, acts: Acts, onPick: (Entry, Rect?) -> Unit, modifier: Modifier) {
    val spot = remember { Spot() }
    val part = when (step) {
        is Step.Loading -> step.part
        is Step.Queued -> 0f
        else -> null
    }
    // Untouched, a card has all its colour. Only one being filled starts out pale.
    val tint = tintOf(entry)
    Row(
        modifier.fillMaxWidth().onGloballyPositioned { spot.rect = it.boundsInWindow().also { r -> Landings.places[entry.pkg] = r } }
            .clip(RoundedCornerShape(32.dp)).flood(tint, part, full = part == null)
            .clickable { onPick(entry, spot.rect) }.heightIn(min = 104.dp).padding(16.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) {
            AppIcon(entry, 64.dp)
            Column(Modifier.weight(1f)) {
                Text(entry.name, style = MaterialTheme.typography.headlineSmallEmphasized)
                Text(note(entry, step), style = MaterialTheme.typography.titleSmall)
            }
            RowAction(entry, step, acts, bold = true)
        }
    }
}

/** Where a name like ImageWhere may break. */
private val Humps = Regex("(?<=[a-z])(?=[A-Z])")

/** One of the apps outside the table. */
@Composable
private fun OtherTile(entry: Entry, step: Step?, selected: Boolean, onPick: (Entry, Rect?) -> Unit, modifier: Modifier) {
    val spot = remember { Spot() }
    val c = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(if (selected) c.surface else Color.Transparent)
            .clickable { onPick(entry, spot.rect) }.padding(vertical = 10.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.onGloballyPositioned { spot.rect = it.boundsInWindow().also { r -> Landings.places[entry.pkg] = r } }, Alignment.Center) {
            AppIcon(entry, 64.dp)
            Mark(entry, step, 76.dp)
        }
        Text(entry.name.replace(Humps, "\u200B"), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** On an app's icon: how far its install is, or that something is in its way. */
@Composable
fun BoxScope.Mark(entry: Entry, step: Step?, ring: Dp) {
    val c = MaterialTheme.colorScheme
    val round = Modifier.align(Alignment.Center).size(ring)
    when (step) {
        is Step.Loading -> CircularWavyProgressIndicator({ step.part }, round, color = c.onSurface)
        is Step.Queued, is Step.Installing, is Step.Confirm -> CircularWavyProgressIndicator(round, color = c.onSurface)
        else -> if (step is Step.Failed || entry.standing == Standing.OtherKey) Sym(
            R.drawable.sym_error_fill, Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(24.dp).background(c.surface, CircleShape), note(entry, step), c.error,
        )
    }
}

@Composable
fun rowColors() = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surface)

/** The one line under an app's name. */
@Composable
fun note(entry: Entry, step: Step?): String {
    val have = entry.installed?.version.orEmpty().breakable()
    val offer = entry.offer?.facts?.version.orEmpty().breakable()
    if (step is Step.Failed) return stringResource(step.why.text())
    return when (entry.standing) {
        Standing.Update -> stringResource(R.string.from_to, have, offer)
        Standing.OtherKey -> stringResource(R.string.other_key_short, offer)
        Standing.Absent -> offer
        else -> have
    }
}

fun Why.text() = when (this) {
    Why.Offline -> R.string.why_offline
    Why.Space -> R.string.why_space
    Why.OtherKey -> R.string.why_key
    Why.Damaged -> R.string.why_damaged
    Why.Refused -> R.string.why_refused
    Why.Other -> R.string.why_other
}

@Composable
fun RowAction(entry: Entry, step: Step?, acts: Acts, bold: Boolean = false) {
    // On an app's own colours the buttons are ink, like the kana.
    val colors = if (bold) ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White) else ButtonDefaults.filledTonalButtonColors()
    when (step) {
        is Step.Queued, is Step.Loading -> IconButton({ acts.cancel(entry) }, IconButtonDefaults.shapes()) {
            Box(contentAlignment = Alignment.Center) {
                if (!bold) if (step is Step.Loading) CircularWavyProgressIndicator({ step.part }, Modifier.size(40.dp)) else CircularWavyProgressIndicator(Modifier.size(40.dp))
                Sym(R.drawable.sym_close, Modifier.size(if (bold) 26.dp else 18.dp), stringResource(R.string.cancel))
            }
        }
        is Step.Installing -> LoadingIndicator(Modifier.size(48.dp), if (bold) Ink else LoadingIndicatorDefaults.indicatorColor)
        is Step.Confirm -> Button({ acts.confirm(step) }, ButtonDefaults.shapes(), colors = if (bold) colors else ButtonDefaults.buttonColors()) { Text(stringResource(R.string.confirm)) }
        is Step.Failed, null -> Button({ acts.install(listOf(entry)) }, ButtonDefaults.shapes(), colors = colors) {
            Text(stringResource(if (step != null) R.string.retry else if (entry.installed == null) R.string.install else R.string.update))
        }
    }
}
