package com.marcusrosado.uchi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.data.BadToken
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.Home
import com.marcusrosado.uchi.data.RateLimited
import com.marcusrosado.uchi.data.Standing
import com.marcusrosado.uchi.data.Step
import com.marcusrosado.uchi.data.Why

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
    onPick: (Entry, Rect?) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onConnect: () -> Unit,
) {
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val page = MaterialTheme.colorScheme.page
    Scaffold(
        modifier = Modifier.nestedScroll(behavior.nestedScrollConnection),
        containerColor = page,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    val n = home.updates.size
                    Text(
                        when {
                            n > 0 -> pluralStringResource(R.plurals.updates, n, n)
                            home.at == 0L -> stringResource(if (home.trouble == null) R.string.title_looking else R.string.app_name)
                            else -> stringResource(R.string.title_current)
                        },
                    )
                },
                subtitle = { Subtitle(home) },
                actions = {
                    IconButton(onRefresh, IconButtonDefaults.shapes(), enabled = !home.looking) {
                        if (home.looking) LoadingIndicator(Modifier.size(28.dp)) else Sym(R.drawable.sym_refresh, description = stringResource(R.string.refresh))
                    }
                    IconButton(onSettings, IconButtonDefaults.shapes()) { Sym(R.drawable.sym_settings, description = stringResource(R.string.settings)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
                scrollBehavior = behavior,
            )
        },
    ) { inner ->
        val pull = rememberPullToRefreshState()
        // Only a pull shows the indicator. Every other look has the one in the bar.
        var pulled by remember { mutableStateOf(false) }
        if (!home.looking) pulled = false
        PullToRefreshBox(
            isRefreshing = pulled,
            onRefresh = { pulled = true; onRefresh() },
            modifier = Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()),
            state = pull,
            indicator = { PullToRefreshDefaults.LoadingIndicator(pull, pulled, Modifier.align(Alignment.TopCenter)) },
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + LocalNavBar.current),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                fun of(vararg s: Standing) = home.entries.filter { it.standing in s }
                val updates = of(Standing.Update)
                if (updates.size > 1) item("all") {
                    val left = updates.filter { steps[it.pkg]?.busy != true }
                    val height = ButtonDefaults.MediumContainerHeight
                    Button(
                        { acts.install(left) }, ButtonDefaults.shapesFor(height), Modifier.animateItem().fillMaxWidth().padding(vertical = 8.dp).heightIn(min = height),
                        enabled = left.isNotEmpty(),
                    ) { Text(stringResource(R.string.update_all, megabytes(updates.sumOf { it.offer!!.asset.size }))) }
                }
                val row: @Composable (Entry, Int, Int, Modifier) -> Unit = { entry, i, n, m -> Row(entry, i, n, steps[entry.pkg], entry.pkg == selected, acts, onPick, m) }
                rows(null, updates, row)
                rows(R.string.section_installed, of(Standing.Current, Standing.Ahead, Standing.OtherKey), row)
                rows(R.string.section_unreleased, of(Standing.Unreleased), row)
                rows(R.string.section_absent, of(Standing.Absent), row)
                if (home.ready && !signedIn) item("connect") {
                    SegmentedListItem(
                        onClick = onConnect,
                        shapes = ListItemDefaults.segmentedShapes(0, 1),
                        modifier = Modifier.animateItem().padding(top = 24.dp),
                        colors = rowColors(),
                        leadingContent = { Box(Modifier.size(48.dp), Alignment.Center) { Sym(R.drawable.sym_lock) } },
                        supportingContent = { Text(stringResource(R.string.connect_row_note)) },
                    ) { Text(stringResource(R.string.connect_row)) }
                }
            }
        }
    }
}

@Composable
private fun Subtitle(home: Home) {
    val trouble = home.trouble
    val checked = if (home.at > 0) stringResource(R.string.checked, moment(home.at)) else null
    if (trouble == null) {
        if (checked != null) Text(checked)
        return
    }
    val what = when (trouble) {
        is RateLimited -> stringResource(R.string.trouble_limit, moment(trouble.until.toEpochMilli()))
        is BadToken -> stringResource(R.string.trouble_token)
        else -> stringResource(R.string.trouble_offline)
    }
    Text(what, color = MaterialTheme.colorScheme.error)
}

@Composable
fun rowColors() = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surface)

private fun LazyListScope.rows(title: Int?, entries: List<Entry>, row: @Composable (Entry, Int, Int, Modifier) -> Unit) {
    if (entries.isEmpty()) return
    if (title != null) item("title$title") {
        Text(
            stringResource(title), Modifier.animateItem().padding(start = 16.dp, top = 24.dp, bottom = 6.dp),
            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
        )
    }
    itemsIndexed(entries, key = { _, e -> e.pkg }) { i, entry -> row(entry, i, entries.size, Modifier.animateItem()) }
}

@Composable
private fun Row(
    entry: Entry, index: Int, count: Int, step: Step?, selected: Boolean, acts: Acts, onPick: (Entry, Rect?) -> Unit, modifier: Modifier,
) {
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val note = note(entry, step)
    SegmentedListItem(
        selected = selected,
        onClick = { onPick(entry, place[0]?.takeIf { it.isAttached }?.boundsInWindow()) },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        modifier = modifier.onGloballyPositioned { place[0] = it },
        colors = rowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { AppIcon(entry, 48.dp) },
        trailingContent = if (step?.busy == true || entry.standing == Standing.Update || entry.standing == Standing.Absent) {
            { RowAction(entry, step, acts) }
        } else {
            null
        },
        supportingContent = { Text(note, color = if (step is Step.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
    ) { Text(entry.name) }
}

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
private fun RowAction(entry: Entry, step: Step?, acts: Acts) {
    when (step) {
        is Step.Queued, is Step.Loading -> IconButton({ acts.cancel(entry) }, IconButtonDefaults.shapes()) {
            Box(contentAlignment = Alignment.Center) {
                if (step is Step.Loading) CircularWavyProgressIndicator({ step.part }, Modifier.size(40.dp)) else CircularWavyProgressIndicator(Modifier.size(40.dp))
                Sym(R.drawable.sym_close, Modifier.size(18.dp), stringResource(R.string.cancel))
            }
        }
        is Step.Installing -> LoadingIndicator(Modifier.size(48.dp))
        is Step.Confirm -> Button({ acts.confirm(step) }, ButtonDefaults.shapes()) { Text(stringResource(R.string.confirm)) }
        is Step.Failed, null -> FilledTonalButton({ acts.install(listOf(entry)) }, ButtonDefaults.shapes()) {
            Text(stringResource(if (step != null) R.string.retry else if (entry.installed == null) R.string.install else R.string.update))
        }
    }
}
