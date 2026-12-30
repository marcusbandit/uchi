package com.marcusrosado.uchi.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.appInfo
import com.marcusrosado.uchi.browse
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.Note
import com.marcusrosado.uchi.data.Standing
import com.marcusrosado.uchi.data.Step
import com.marcusrosado.uchi.open

/** One app: what can be done with it and what is new in it. */
@Composable
fun AppPage(entry: Entry, step: Step?, acts: Acts, onChannel: (Boolean) -> Unit) {
    val context = LocalContext.current
    val behavior = TopAppBarDefaults.pinnedScrollBehavior()
    val surface = MaterialTheme.colorScheme.page
    // The app's colours spill from its poster onto the page.
    val spill = lerp(surface, tintOf(entry).a, if (isSystemInDarkTheme()) 0.38f else 0.5f)
    Scaffold(
        modifier = Modifier.background(surface).drawBehind { drawRect(skyBrush(listOf(spill), surface, 480.dp.toPx() / size.height)) }.nestedScroll(behavior.nestedScrollConnection),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { BackButton() },
                actions = {
                    entry.shelf?.let { shelf ->
                        IconButton({ context.browse("https://github.com/${shelf.repo}/releases") }, IconButtonDefaults.shapes()) {
                            Sym(R.drawable.sym_open_in_new, description = stringResource(R.string.on_github))
                        }
                    }
                    if (entry.installed != null) IconButton({ context.appInfo(entry.pkg) }, IconButtonDefaults.shapes()) {
                        Sym(R.drawable.sym_info, description = stringResource(R.string.app_info))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = spill),
                scrollBehavior = behavior,
            )
        },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp + LocalNavBar.current),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item("head") { Poster(entry, step, acts) }
            entry.early?.let { early -> item("channel") { Channel(early, onChannel) } }
            items(entry.news, key = { it.tag }) { NoteCard(it) }
        }
    }
}

/** The app in its own colours, and the one thing to do with it. A download paints the whole of it. */
@Composable
private fun Poster(entry: Entry, step: Step?, acts: Acts) {
    val part = when (step) {
        is Step.Loading -> step.part
        is Step.Queued -> 0f
        else -> null
    }
    CompositionLocalProvider(LocalContentColor provides Ink) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().onGloballyPositioned { Landings.places[entry.pkg] = it.boundsInWindow() }.clip(RoundedCornerShape(36.dp)).flood(tintOf(entry), part, full = part == null).padding(24.dp),
            Arrangement.spacedBy(20.dp),
        ) {
            AppIcon(entry, 112.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.name, style = LoudType.copy(fontSize = 40.sp, lineHeight = 42.sp))
                Text(note(entry, step.takeIf { it !is Step.Failed }), style = MaterialTheme.typography.titleLarge)
                if (entry.standing == Standing.Ahead) Text(stringResource(R.string.ahead, entry.offer!!.facts.version.breakable()), style = MaterialTheme.typography.titleSmall)
            }
            Action(entry, step, acts)
        }
    }
}

@Composable
private fun Action(entry: Entry, step: Step?, acts: Acts) {
    val context = LocalContext.current
    val phone = LocalPhone.current
    val height = ButtonDefaults.MediumContainerHeight
    val ink = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White)
    val glass = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.5f), contentColor = Ink)
    val word = MaterialTheme.typography.titleMediumEmphasized
    val opens = entry.installed?.opens == true
    val offers = entry.offer != null && (entry.standing == Standing.Update || entry.standing == Standing.Absent)
    // Uchi, up to date, has nothing to press.
    if (step == null && !opens && !offers && entry.standing != Standing.OtherKey) return
    AnimatedContent(
        step?.let { it::class }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "action",
    ) { kind ->
        // While it fades out, the old part keeps its own kind.
        val now = step?.takeIf { it::class == kind }
        when (kind) {
            Step.Queued::class, Step.Loading::class -> Row(Modifier.fillMaxWidth().heightIn(min = height), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(((now as? Step.Loading)?.part ?: 0f).let { "${(it * 100).toInt()}%" }, style = LoudType.copy(fontSize = 34.sp))
                IconButton({ acts.cancel(entry) }, IconButtonDefaults.shapes()) { Sym(R.drawable.sym_close, description = stringResource(R.string.cancel)) }
            }
            Step.Installing::class -> Row(Modifier.heightIn(min = height), verticalAlignment = Alignment.CenterVertically) { LoadingIndicator(Modifier.size(56.dp), Ink) }
            Step.Confirm::class -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({ (now as? Step.Confirm)?.let(acts.confirm) }, ButtonDefaults.shapesFor(height), Modifier.weight(1f).heightIn(min = height), colors = ink) {
                    Text(stringResource(R.string.confirm), style = word)
                }
                IconButton({ acts.cancel(entry) }, IconButtonDefaults.shapes()) { Sym(R.drawable.sym_close, description = stringResource(R.string.cancel)) }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                (step as? Step.Failed)?.let {
                    Text(listOfNotNull(stringResource(it.why.text()), it.detail).joinToString("\n"), style = MaterialTheme.typography.titleMediumEmphasized)
                }
                if (entry.standing == Standing.OtherKey) Text(
                    stringResource(R.string.other_key, entry.offer!!.facts.version.breakable()), style = MaterialTheme.typography.bodyLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val size = Modifier.weight(1f).heightIn(min = height)
                    when {
                        offers -> Button({ acts.install(listOf(entry)) }, ButtonDefaults.shapesFor(height), size, colors = ink) {
                            val what = stringResource(if (step is Step.Failed) R.string.retry else if (entry.installed == null) R.string.install else R.string.update)
                            Text(stringResource(R.string.with_size, what, megabytes(entry.offer!!.asset.size)), style = word)
                        }
                        entry.standing == Standing.OtherKey -> Button(
                            { context.open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", entry.pkg, null))) }, ButtonDefaults.shapesFor(height), size, colors = ink,
                        ) { Text(stringResource(R.string.uninstall), style = word) }
                    }
                    if (opens) Button(
                        { phone.launch(entry.pkg)?.let { context.open(it) } }, ButtonDefaults.shapesFor(height), size, colors = if (offers) glass else ink,
                    ) { Text(stringResource(R.string.open), style = word) }
                }
            }
        }
    }
}

@Composable
private fun Channel(early: Boolean, onChannel: (Boolean) -> Unit) {
    Row(Modifier.widthIn(max = 480.dp).fillMaxWidth(), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        listOf(false to R.string.stable, true to R.string.early).forEach { (value, name) ->
            ToggleButton(
                checked = early == value,
                onCheckedChange = { onChannel(value) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = if (value) ButtonGroupDefaults.connectedTrailingButtonShapes() else ButtonGroupDefaults.connectedLeadingButtonShapes(),
            ) { Text(stringResource(name)) }
        }
    }
}

/** Headings after the first, which Android sets right against the text above. */
private val Later = Regex("(?<=\\S)\\s*(<h[1-6]>)")

@Composable
private fun NoteCard(note: Note) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Text(note.tag.breakable(), style = MaterialTheme.typography.titleLargeEmphasized)
        Text(moment(note.at * 1000), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (note.html.isNotBlank()) Text(
            remember(note.html, link) { AnnotatedString.fromHtml(note.html.replace(Later, "<br>$1"), link) }, Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
