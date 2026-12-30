package com.marcusrosado.uchi.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.marcusrosado.uchi.data.Step
import com.marcusrosado.uchi.data.Standing
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.marcusrosado.uchi.UchiApp
import com.marcusrosado.uchi.allowInstalls
import com.marcusrosado.uchi.appInfo
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.open

/** What the detail pane shows when it is not an app. */
private const val Settings = "settings"

@Composable
fun App(app: UchiApp) = UchiTheme {
    CompositionLocalProvider(LocalPhone provides app.hub.phone) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.page) { Rooms(app) }
    }
}

@Composable
private fun Rooms(app: UchiApp) {
    val context = LocalContext.current
    val plan = rememberPlan()
    val home by app.hub.home.collectAsStateWithLifecycle()
    val steps by app.installs.steps.collectAsStateWithLifecycle()
    val signedIn by app.hub.signedIn.collectAsStateWithLifecycle()

    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var open by rememberSaveable { mutableStateOf(false) }
    var origin by remember { mutableStateOf<Rect?>(null) }
    val first = rememberSaveable { !app.introduced }
    // The page the introduction was opened at, while it is.
    var introduced by rememberSaveable { mutableStateOf(if (first) 0 else null) }

    var daily by remember { mutableStateOf(app.alerts.on) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        if (yes) app.alerts.turn(true) else context.appInfo(context.packageName)
        daily = app.alerts.on
    }

    // Updates that wait for the yes Android wants first, given in its settings.
    var held by remember { mutableStateOf<List<Entry>>(emptyList()) }
    LifecycleResumeEffect(app) {
        daily = app.alerts.on
        if (held.isNotEmpty()) {
            if (app.installs.allowed) app.installs.start(held)
            held = emptyList()
        }
        onPauseOrDispose { }
    }
    val acts = remember(app) {
        Acts(
            install = { if (app.installs.allowed) app.installs.start(it) else { held = it; context.allowInstalls() } },
            cancel = { app.installs.cancel(it.pkg) },
            confirm = { if (context.open(it.ask)) app.installs.shown() },
        )
    }

    // Beside the list there is always an app, the first one until another is picked.
    val shown = home.entries.firstOrNull { it.pkg == picked } ?: home.updates.firstOrNull() ?: home.entries.firstOrNull { it.installed != null } ?: home.entries.firstOrNull()
    val key = if (picked == Settings) Settings else shown?.pkg
    val pages = rememberSaveableStateHolder()
    // Beside the list, settings still are a page that was opened, so back closes them.
    BackHandler(plan.two && picked == Settings) { picked = null; open = false }
    val motion = MaterialTheme.motionScheme

    Shell(
        plan = plan,
        open = open,
        origin = origin,
        onClose = { open = false },
        list = {
            HomeList(
                home, steps, acts, signedIn,
                selected = if (plan.two) key else null,
                front = plan.two || !open,
                onPick = { entry, from -> picked = entry.pkg; origin = from; open = true },
                onRefresh = { app.hub.refresh() },
                onSettings = { picked = Settings; origin = null; open = true },
                onConnect = { introduced = GitHubPage },
            )
        },
        detail = {
            CompositionLocalProvider(LocalBack provides if (plan.two) null else ({ open = false })) {
                AnimatedContent(
                    targetState = key,
                    transitionSpec = {
                        if (!plan.two && !open) fadeIn(snap()) togetherWith fadeOut(snap())
                        else (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f)) togetherWith fadeOut(motion.fastEffectsSpec())
                    },
                    label = "detail",
                ) { now ->
                    if (now != null) pages.SaveableStateProvider(now) {
                        if (now == Settings) {
                            val look by app.hub.selfLook.collectAsStateWithLifecycle()
                            SettingsPage(
                                home.self, home.self?.let { steps[it.pkg] }, look, acts, onLook = { app.hub.refreshSelf() },
                                login = home.login, signedIn = signedIn, daily = daily,
                                onConnect = { introduced = GitHubPage },
                                onSignOut = { app.hub.signOut() },
                                onDaily = {
                                    if (!it || app.alerts.permitted) {
                                        app.alerts.turn(it)
                                        daily = app.alerts.on
                                    } else {
                                        ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onIntro = { introduced = 0 },
                            )
                        } else {
                            // An app that just left the list still draws itself on its way out.
                            val last = remember { mutableStateOf<Entry?>(null) }
                            home.entries.firstOrNull { it.pkg == now }?.let { last.value = it }
                            last.value?.let { entry -> AppPage(entry, steps[now], acts) { app.hub.follow(entry.pkg, it) } }
                        }
                    }
                }
            }
        },
    )

    // An update that landed splashes in its app's colours, from wherever it was on screen.
    val splashes = remember { Splashes() }
    val touch = LocalHapticFeedback.current
    val before = remember { mutableStateOf<Map<String, Step>>(emptyMap()) }
    val landed = before.value.filter { (pkg, step) -> steps[pkg] == null && step.lands }.keys
        .mapNotNull { pkg -> home.entries.firstOrNull { it.pkg == pkg && it.standing == Standing.Current } }
    val colours = home.entries.filter { it.pkg in steps }.associate { it.pkg to tintOf(it) }
    val kept = remember { mutableMapOf<String, Tint>() }.apply { putAll(colours) }
    LaunchedEffect(steps, home.entries) {
        landed.forEach { entry ->
            Landings.places[entry.pkg]?.let { splashes.at(it, kept[entry.pkg] ?: Tint.named(entry.pkg)) }
            touch.performHapticFeedback(HapticFeedbackType.Confirm)
        }
        // Until the list has caught up with an install, it still counts as on its way.
        before.value = steps + before.value.filter { (pkg, step) ->
            step.lands && steps[pkg] == null && home.entries.any { it.pkg == pkg && (it.standing == Standing.Update || it.standing == Standing.Absent) }
        }
    }
    SplashLayer(splashes)

    introduced?.let { start ->
        val opening = remember { first && !app.introduced }
        Overlay(origin = null, onClosed = { introduced = null }, first = opening, color = MaterialTheme.colorScheme.page) {
            Intro(app, home, plan.seam, start, opening)
        }
    }
}

/** The last steps before an app is in. Another installer than Android's goes there right from the question. */
private val Step.lands get() = this is Step.Installing || this is Step.Confirm
