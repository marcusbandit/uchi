package com.marcusrosado.uchi.data

import android.content.Context
import androidx.core.content.edit
import androidx.core.util.AtomicFile
import com.marcusrosado.uchi.BuildConfig
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/** Everything the screens show, apart from running installs. */
data class Home(
    val entries: List<Entry> = emptyList(),
    /** When GitHub last answered, 0 before the first time. */
    val at: Long = 0,
    val login: String? = null,
    val looking: Boolean = false,
    val trouble: Throwable? = null,
    /** False until the phone and the last catalog have been read. */
    val ready: Boolean = false,
) {
    /** Uchi's own comes first, since it may be what the others need. */
    val updates get() = entries.filter { it.standing == Standing.Update }.sortedByDescending { it.pkg == BuildConfig.APPLICATION_ID }
    val self get() = entries.firstOrNull { it.pkg == BuildConfig.APPLICATION_ID }
}

/** How the last look at Uchi's own releases went. */
enum class SelfLook { Never, Looking, Done, Failed }

/** Knows what GitHub has and what the phone has, and keeps the two next to each other. */
class Hub(context: Context, val phone: Phone, private val scope: CoroutineScope) {
    private val memory = context.getSharedPreferences("hub", Context.MODE_PRIVATE)
    private val file = AtomicFile(File(context.filesDir, "catalog.json"))
    private val vault = Vault(context)
    private val turn = Mutex()

    private val catalog = MutableStateFlow<Catalog?>(null)
    private val installed = MutableStateFlow<List<Installed>?>(null)
    private val channels = MutableStateFlow(
        memory.all.filterKeys { it.startsWith("early:") }.map { (k, v) -> k.removePrefix("early:") to (v == true) }.toMap(),
    )
    private val status = MutableStateFlow(false to null as Throwable?)
    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()
    private val _selfLook = MutableStateFlow(SelfLook.Never)
    val selfLook: StateFlow<SelfLook> = _selfLook.asStateFlow()

    @Volatile private var token: String? = null

    val home: StateFlow<Home> = combine(catalog, installed, channels, status) { c, i, ch, (looking, trouble) ->
        if (c == null || i == null) return@combine Home(looking = looking)
        Home(entries(c.shelves, i, ch, phone.device, BuildConfig.APPLICATION_ID), c.at, c.login, looking, trouble, ready = true)
    }.stateIn(scope, SharingStarted.Eagerly, Home())

    private val start: Job = scope.launch(Dispatchers.IO) {
        // An emulator has no way to paste, so a debug build also takes a token from a file.
        if (BuildConfig.DEBUG) File(context.filesDir, "token").takeIf { it.exists() }?.let { vault.write(it.readText().trim()); it.delete() }
        token = vault.read()
        _signedIn.value = token != null
        installed.value = phone.installed()
        catalog.value = read()
        // Not a child of this job, which others wait for.
        scope.launch { phone.changes.collect { installed.value = phone.installed() } }
    }

    private fun read(): Catalog = try {
        GitHub.json.decodeFromString(file.readFully().decodeToString())
    } catch (_: IOException) {
        Catalog()
    } catch (_: SerializationException) {
        Catalog()
    }

    private fun write(c: Catalog) {
        val out = file.startWrite()
        try {
            out.write(GitHub.json.encodeToString(c).toByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
        }
    }

    fun github() = GitHub(token, BuildConfig.OWNER)

    /** A look for whoever opens the app, unless the last one was only just now. */
    fun lookIfStale() = scope.launch {
        start.join()
        if (System.currentTimeMillis() - (catalog.value?.at ?: 0) > 10.minutes.inWholeMilliseconds) look()
    }

    fun refresh() = scope.launch { look() }

    fun refreshSelf() = scope.launch {
        start.join()
        turn.withLock { lookAtSelf() }
    }

    /**
     * Uchi's own update depends on nothing else: it is asked for first, and a token GitHub no longer
     * takes is left out. So a version that has trouble with the rest can still be replaced.
     */
    private suspend fun lookAtSelf() {
        _selfLook.value = SelfLook.Looking
        var worked = false
        try {
            val old = catalog.value ?: Catalog()
            val new = try {
                lookAt(github(), BuildConfig.REPO, old, phone.device)
            } catch (_: BadToken) {
                lookAt(GitHub(null, BuildConfig.OWNER), BuildConfig.REPO, old, phone.device)
            }
            installed.value = phone.installed()
            catalog.value = new
            write(new)
            worked = true
        } catch (_: IOException) {
        } catch (_: SerializationException) {
        } finally {
            _selfLook.value = if (worked) SelfLook.Done else SelfLook.Failed
        }
    }

    /** Asks GitHub. What went wrong is in [home], and what was known stays. */
    suspend fun look() {
        start.join()
        turn.withLock {
            status.value = true to null
            var trouble: Throwable? = null
            try {
                lookAtSelf()
                val old = catalog.value ?: Catalog()
                val look = try {
                    look(github(), old, token != null, phone.device)
                } catch (_: OtherAccount) {
                    // Up to 0.1.4 any account could sign in.
                    forget()
                    look(github(), old, false, phone.device)
                }
                installed.value = phone.installed()
                // Uchi's own repository stays, also when a token does not cover it.
                val self = catalog.value?.memos.orEmpty().filterKeys { it == BuildConfig.REPO }
                val now = look.catalog.copy(memos = self + look.catalog.memos)
                catalog.value = now
                trouble = look.trouble
                write(now)
            } catch (e: IOException) {
                trouble = e
            } catch (e: SerializationException) {
                trouble = e
            } finally {
                status.value = false to trouble
            }
        }
    }

    /** Tries [candidate] on GitHub and keeps it when it works. Throws when it does not. */
    suspend fun signIn(candidate: String) {
        GitHub(candidate, BuildConfig.OWNER).login()
        turn.withLock {
            vault.write(candidate)
            token = candidate
            _signedIn.value = true
        }
        look()
    }

    fun signOut() = scope.launch {
        turn.withLock { forget() }
        look()
    }

    private fun forget() {
        vault.write(null)
        token = null
        _signedIn.value = false
    }

    fun follow(pkg: String, early: Boolean) {
        memory.edit { putBoolean("early:$pkg", early) }
        channels.value += pkg to early
    }

    /** The updates as of this moment. [home] follows a little later. */
    fun updates(): List<Entry> =
        entries(catalog.value?.shelves.orEmpty(), installed.value.orEmpty(), channels.value, phone.device, BuildConfig.APPLICATION_ID).filter { it.standing == Standing.Update }

    suspend fun reread() {
        installed.value = phone.installed()
    }
}
