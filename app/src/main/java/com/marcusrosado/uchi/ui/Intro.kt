package com.marcusrosado.uchi.ui

import android.Manifest
import android.content.ClipboardManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateBounds
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.marcusrosado.uchi.BuildConfig
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.UchiApp
import com.marcusrosado.uchi.allowInstalls
import com.marcusrosado.uchi.appInfo
import com.marcusrosado.uchi.browse
import com.marcusrosado.uchi.data.BadToken
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.Home
import com.marcusrosado.uchi.data.OtherAccount
import com.marcusrosado.uchi.data.Standing
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val Welcome = 0
const val GitHubPage = 1
private const val InstallPage = 2
private const val NotifyPage = 3

/** Everything the token form can be filled in with from a link. Which repositories it covers is not among it. */
private const val TokenForm = "https://github.com/settings/personal-access-tokens/new?name=Uchi&description=Reads+releases+for+Uchi&contents=read&expires_in=none"

/**
 * The apps first, then what Uchi needs a yes for. Each can be left for later. Connecting GitHub only
 * brings the owner's private apps, so nobody else is asked: it has a page of its own, from the settings.
 */
@Composable
fun Intro(app: UchiApp, home: Home, seam: Seam?, start: Int, first: Boolean) {
    val leave = LocalBack.current ?: {}
    val done = { app.introduced = true; leave() }
    val order = remember(start) { if (start == GitHubPage) listOf(GitHubPage) else listOf(Welcome, InstallPage, NotifyPage) }
    val pages = rememberPagerState { order.size }
    val scope = rememberCoroutineScope()
    val go: (Int) -> Unit = { scope.launch { pages.animateScrollToPage(it) } }
    val at by remember { derivedStateOf { pages.targetPage } }
    val page = order[at]

    // A step back while there is one. On the page it was opened at, back is the overlay's or Android's.
    PredictiveBackHandler(at > 0) { events ->
        val from = at
        try {
            events.collect { pages.scrollToPage(from, -0.2f * it.progress) }
            go(from - 1)
        } catch (e: CancellationException) {
            go(from)
            throw e
        }
    }

    val context = LocalContext.current
    val activity = LocalActivity.current
    val signedIn by app.hub.signedIn.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(app.installs.allowed) }
    var notified by remember { mutableStateOf(app.alerts.on) }
    LifecycleResumeEffect(app) {
        allowed = app.installs.allowed
        notified = app.alerts.on
        onPauseOrDispose { }
    }
    var checking by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<Int?>(null) }
    val paste: () -> Unit = {
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.trim()?.toString()
        // A token is one word. Anything else on the clipboard is not sent anywhere.
        if (clip.isNullOrEmpty() || !clip.matches(Regex("gh[a-z]_\\w+|github_pat_\\w+"))) {
            wrong = R.string.intro_github_empty
        } else {
            scope.launch {
                checking = true
                wrong = null
                try {
                    app.hub.signIn(clip)
                } catch (_: OtherAccount) {
                    wrong = R.string.intro_github_other
                } catch (_: BadToken) {
                    wrong = R.string.intro_github_bad
                } catch (_: IOException) {
                    wrong = R.string.trouble_offline
                } finally {
                    checking = false
                }
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        if (yes) app.alerts.turn(true)
        // Refused for good: only the settings help now.
        else if (activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false) context.appInfo(context.packageName)
        notified = app.alerts.on
    }

    val sky = rememberSky()
    val page0 = MaterialTheme.colorScheme.page
    Box(Modifier.fillMaxSize().drawBehind { drawRect(skyBrush(sky, page0, 0.85f)) })
    IntroLayout(
        seam = seam,
        show = {
            HorizontalPager(pages, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { i ->
                val p = order[i]
                Box(Modifier.fillMaxSize().windowInsetsPadding(PictureInsets).padding(24.dp).clipToBounds(), Alignment.Center) {
                    when {
                        // Nothing found: still looking, or no way to look.
                        home.entries.isEmpty() -> if (home.trouble == null && home.at == 0L) LoadingIndicator(Modifier.size(96.dp)) else Roof()
                        p == Welcome -> Welcome(home.entries.filter { it.installed != null }.ifEmpty { home.entries })
                        p == GitHubPage -> Family(home.entries, dim = { !signedIn && it.shelf == null && it.pkg != context.packageName })
                        p == InstallPage -> Offer(home)
                        else -> Ping(home)
                    }
                }
            }
        },
        say = {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
                AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "words") { p ->
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                        Text(
                            stringResource(
                                when (p) {
                                    Welcome -> R.string.intro_welcome
                                    GitHubPage -> R.string.intro_github
                                    InstallPage -> R.string.intro_install
                                    else -> R.string.intro_notify
                                },
                                BuildConfig.OWNER,
                            ),
                            style = LoudType.copy(fontSize = 38.sp, lineHeight = 42.sp),
                        )
                        when (p) {
                            GitHubPage -> TokenWords(home, signedIn, checking, wrong) { context.browse(TokenForm) }
                            InstallPage -> if (!allowed) Words(R.string.intro_install_note)
                            NotifyPage -> if (!notified) Words(R.string.intro_notify_note)
                        }
                    }
                }
            }
        },
        actions = {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val height = ButtonDefaults.MediumContainerHeight
                val asking = when (page) {
                    GitHubPage -> !signedIn
                    InstallPage -> !allowed
                    NotifyPage -> !notified
                    else -> false
                }
                val last = at == order.lastIndex
                val on = { if (last) done() else go(at + 1) }
                AnimatedVisibility(asking, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                    OutlinedButton(on, ButtonDefaults.shapesFor(height), Modifier.padding(end = 8.dp).heightIn(min = height)) { Text(stringResource(R.string.not_now)) }
                }
                Button(
                    onClick = {
                        when {
                            !asking -> on()
                            page == GitHubPage -> paste()
                            page == InstallPage -> context.allowInstalls()
                            app.alerts.permitted -> { app.alerts.turn(true); notified = app.alerts.on }
                            else -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    shapes = ButtonDefaults.shapesFor(height),
                    enabled = !checking,
                    modifier = Modifier.weight(1f).heightIn(min = height),
                ) {
                    Text(
                        stringResource(
                            when {
                                !asking -> if (last) R.string.done else R.string.next
                                page == GitHubPage -> R.string.intro_github_paste
                                page == InstallPage -> R.string.open_settings
                                else -> R.string.allow
                            },
                        ),
                    )
                }
            }
        },
        out = {
            if (!first) FilledTonalIconButton(done, IconButtonDefaults.shapes(), Modifier.padding(12.dp)) { Sym(R.drawable.sym_close, description = stringResource(R.string.close)) }
            else if (at < order.lastIndex) Surface(Modifier.padding(12.dp), RoundedCornerShape(50), MaterialTheme.colorScheme.surfaceContainerHighest) {
                TextButton(done, ButtonDefaults.shapes()) { Text(stringResource(R.string.skip)) }
            }
        },
    )
}

@Composable
private fun Words(text: Int) = Text(stringResource(text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)

@Composable
private fun TokenWords(home: Home, signedIn: Boolean, checking: Boolean, wrong: Int?, onOpen: () -> Unit) {
    if (signedIn) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (home.looking) LoadingIndicator(Modifier.size(32.dp))
            home.login?.let { Text(stringResource(R.string.intro_github_done, it), style = MaterialTheme.typography.bodyLarge) }
        }
        return
    }
    FilledTonalButton(onOpen, ButtonDefaults.shapes()) { Text(stringResource(R.string.intro_github_open)) }
    listOf(R.string.intro_github_1, R.string.intro_github_2, R.string.intro_github_3).forEachIndexed { i, step ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) {
                Text("${i + 1}", color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.labelLarge)
            }
            Text(stringResource(step), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        }
    }
    when {
        checking -> LoadingIndicator(Modifier.size(32.dp))
        wrong != null -> Text(stringResource(wrong, BuildConfig.OWNER), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
        else -> Words(R.string.intro_github_cost)
    }
}

/** The kana being written, once. */
@Composable
private fun Roof(modifier: Modifier = Modifier) {
    val hand = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(350)
        hand.paintKana()
    }
    KanaBrush({ hand.value }, LocalContentColor.current, modifier.size(240.dp))
}

@Composable
private fun Welcome(entries: List<Entry>) = Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
    Roof(Modifier.weight(1f, fill = false).aspectRatio(1f))
    Family(entries.take(10))
}

/** The icons of his apps, as many as there are. */
@Composable
private fun Family(entries: List<Entry>, dim: (Entry) -> Boolean = { false }) {
    FlowRow(
        Modifier.widthIn(max = 420.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(16.dp),
    ) { entries.take(20).forEach { AppIcon(it, 60.dp, Modifier.alpha(if (dim(it)) 0.35f else 1f)) } }
}

/** A row from the list, with a real app in it. */
@Composable
private fun Offer(home: Home) {
    val entry = home.updates.firstOrNull() ?: home.entries.firstOrNull { it.standing == Standing.Absent } ?: home.entries.firstOrNull() ?: return
    // Painted over and over, as an update is.
    val paint by rememberInfiniteTransition(label = "paint").animateFloat(0f, 1.25f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "paint")
    CompositionLocalProvider(LocalContentColor provides Ink) {
        Row(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).flood(tintOf(entry), paint.coerceAtMost(1f), full = paint >= 1f).padding(18.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            AppIcon(entry, 64.dp)
            Column(Modifier.weight(1f)) {
                Text(entry.name, style = MaterialTheme.typography.headlineSmallEmphasized)
                Text(note(entry, null), style = MaterialTheme.typography.titleSmall)
            }
            Surface(shape = CircleShape, color = Ink, contentColor = Color.White) {
                Text(
                    stringResource(if (entry.installed == null) R.string.install else R.string.update), Modifier.padding(16.dp, 10.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/** The notification, as it will look. */
@Composable
private fun Ping(home: Home) {
    val some = home.updates.ifEmpty { home.entries.filter { it.installed != null }.take(2) }
    Surface(Modifier.widthIn(max = 440.dp).fillMaxWidth(), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(SkyBlue), Alignment.Center) {
                KanaBrush({ 3f }, Ink, Modifier.size(26.dp))
            }
            Column {
                Text(pluralStringResource(R.plurals.updates, some.size, some.size), style = MaterialTheme.typography.titleMedium)
                Text(some.joinToString { it.name }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private val PictureInsets @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Right)

/**
 * The same four parts at every size and bend. Upright the picture stands over the words. On a wide
 * window it gets the right half, and on a phone bent like a laptop everything above the crease.
 */
@Composable
private fun IntroLayout(
    seam: Seam?, show: @Composable () -> Unit, say: @Composable () -> Unit, actions: @Composable () -> Unit, out: @Composable () -> Unit,
) {
    val insets = WindowInsets.safeDrawing
    LookaheadScope {
        Layout(
            contents = listOf(show, say, actions, out).map { part ->
                { Box(if (part === out) Modifier else Modifier.animateBounds(this@LookaheadScope)) { part() } }
            },
            modifier = Modifier.fillMaxSize(),
        ) { (showPart, sayPart, actionsPart, outPart), constraints ->
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val left = insets.getLeft(this, layoutDirection)
            val right = w - insets.getRight(this, layoutDirection)
            val top = insets.getTop(this)
            val bottom = h - insets.getBottom(this)
            val lying = seam?.takeIf { !it.vertical }?.bounds
            val beside = lying == null && (seam != null || w >= 600.dp.roundToPx())
            val end = if (beside) seam?.bounds?.left ?: (w / 2) else right
            val from = lying?.bottom ?: top
            fun words(room: Int) = Constraints(minWidth = end - left, maxWidth = end - left, maxHeight = room.coerceAtLeast(0))
            val a = actionsPart.first().measure(words(bottom - from))
            // Upright, the picture always keeps a good third.
            val room = if (beside || lying != null) bottom - from - a.height else (bottom - top) * 2 / 3 - a.height
            val s = sayPart.first().measure(words(room))
            val x = if (beside) seam?.bounds?.right ?: (w / 2) else 0
            val under = if (beside) h else lying?.top ?: (bottom - a.height - s.height)
            val p = showPart.first().measure(Constraints.fixed((w - x).coerceAtLeast(0), under.coerceAtLeast(0)))
            val o = outPart.first().measure(Constraints())
            layout(w, h) {
                p.place(x, 0)
                s.place(left, if (beside) (bottom - a.height - s.height + from) / 2 else if (lying != null) from else bottom - a.height - s.height)
                a.place(left, bottom - a.height)
                o.place(right - o.width, top)
            }
        }
    }
}
