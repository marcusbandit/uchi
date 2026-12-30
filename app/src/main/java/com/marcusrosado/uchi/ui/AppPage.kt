package com.marcusrosado.uchi.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
    val surface = MaterialTheme.colorScheme.surface
    Scaffold(
        modifier = Modifier.nestedScroll(behavior.nestedScrollConnection),
        containerColor = surface,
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
                colors = TopAppBarDefaults.topAppBarColors(containerColor = surface, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
                scrollBehavior = behavior,
            )
        },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp + LocalNavBar.current),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item("head") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    AppIcon(entry, 88.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.name, style = MaterialTheme.typography.headlineMediumEmphasized)
                        Text(
                            note(entry, step.takeIf { it !is Step.Failed }),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                        )
                        if (entry.standing == Standing.Ahead) Text(
                            stringResource(R.string.ahead, entry.offer!!.facts.version.breakable()),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            item("action") { Action(entry, step, acts) }
            entry.early?.let { early -> item("channel") { Channel(early, onChannel) } }
            items(entry.news, key = { it.tag }) { NoteCard(it) }
        }
    }
}

@Composable
private fun Action(entry: Entry, step: Step?, acts: Acts) {
    val context = LocalContext.current
    val phone = LocalPhone.current
    val height = ButtonDefaults.MediumContainerHeight
    val wide = Modifier.widthIn(max = 480.dp)
    AnimatedContent(
        step?.let { it::class }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "action",
    ) { kind ->
        // While it fades out, the old part keeps its own kind.
        val now = step?.takeIf { it::class == kind }
        when (kind) {
            Step.Queued::class, Step.Loading::class -> Row(wide.heightIn(min = height), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                val part = (now as? Step.Loading)?.part
                if (part != null) {
                    LinearWavyProgressIndicator({ part }, Modifier.weight(1f))
                    Text("${(part * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                } else {
                    LinearWavyProgressIndicator(Modifier.weight(1f))
                }
                IconButton({ acts.cancel(entry) }, IconButtonDefaults.shapes()) { Sym(R.drawable.sym_close, description = stringResource(R.string.cancel)) }
            }
            Step.Installing::class -> Row(wide.heightIn(min = height), verticalAlignment = Alignment.CenterVertically) { LinearWavyProgressIndicator(Modifier.weight(1f)) }
            Step.Confirm::class -> Row(wide, Arrangement.spacedBy(8.dp)) {
                Button({ (now as? Step.Confirm)?.let(acts.confirm) }, ButtonDefaults.shapesFor(height), Modifier.weight(1f).heightIn(min = height)) {
                    Text(stringResource(R.string.confirm))
                }
                IconButton({ acts.cancel(entry) }, IconButtonDefaults.shapes()) { Sym(R.drawable.sym_close, description = stringResource(R.string.cancel)) }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                (step as? Step.Failed)?.let {
                    Text(
                        listOfNotNull(stringResource(it.why.text()), it.detail).joinToString("\n"),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge,
                    )
                }
                if (entry.standing == Standing.OtherKey) Text(
                    stringResource(R.string.other_key, entry.offer!!.facts.version.breakable()), style = MaterialTheme.typography.bodyLarge,
                )
                Row(wide, Arrangement.spacedBy(8.dp)) {
                    val size = Modifier.weight(1f).heightIn(min = height)
                    val offer = entry.offer
                    when {
                        offer != null && (entry.standing == Standing.Update || entry.standing == Standing.Absent) ->
                            Button({ acts.install(listOf(entry)) }, ButtonDefaults.shapesFor(height), size) {
                                val what = stringResource(if (step is Step.Failed) R.string.retry else if (entry.installed == null) R.string.install else R.string.update)
                                Text(stringResource(R.string.with_size, what, megabytes(offer.asset.size)))
                            }
                        entry.standing == Standing.OtherKey -> Button(
                            { context.open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", entry.pkg, null))) }, ButtonDefaults.shapesFor(height), size,
                        ) { Text(stringResource(R.string.uninstall)) }
                    }
                    if (entry.installed?.opens == true) FilledTonalButton(
                        { phone.launch(entry.pkg)?.let { context.open(it) } }, ButtonDefaults.shapesFor(height), size,
                    ) { Text(stringResource(R.string.open)) }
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

@Composable
private fun NoteCard(note: Note) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Text(note.tag.breakable(), style = MaterialTheme.typography.titleLargeEmphasized)
        Text(moment(note.at * 1000), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (note.html.isNotBlank()) Text(
            remember(note.html, link) { AnnotatedString.fromHtml(note.html, link) }, Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
