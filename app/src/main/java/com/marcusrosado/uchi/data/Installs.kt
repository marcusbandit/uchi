package com.marcusrosado.uchi.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.marcusrosado.uchi.UchiApp
import java.io.IOException
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class Why { Offline, Space, OtherKey, Damaged, Refused, Other }

/** How far an install is. */
sealed interface Step {
    val name: String

    data class Queued(override val name: String) : Step
    data class Loading(override val name: String, val part: Float) : Step

    /** Android wants a yes, which [ask] brings up again when it was missed. */
    data class Confirm(override val name: String, val ask: Intent) : Step
    data class Installing(override val name: String) : Step
    data class Failed(override val name: String, val why: Why, val detail: String? = null) : Step

    val busy get() = this !is Failed
}

/**
 * Downloads APKs straight into Android's installer. Three download at a time and one installs.
 * Android asks before the first update of an app by Uchi and lets later ones through by itself.
 */
class Installs(private val context: Context, private val hub: Hub, private val scope: CoroutineScope) {
    private val installer = context.packageManager.packageInstaller
    private val jobs = mutableMapOf<String, Job>()
    private val answers = mutableMapOf<Int, CompletableDeferred<Intent>>()
    private val asks = Channel<Intent>(Channel.UNLIMITED)
    private val downloads = Semaphore(3)
    private val installs = Mutex()

    private val _steps = MutableStateFlow<Map<String, Step>>(emptyMap())
    val steps: StateFlow<Map<String, Step>> = _steps.asStateFlow()

    /** Questions Android has, for the activity to bring up while it is on screen. */
    val questions: Flow<Intent> = asks.receiveAsFlow()

    init {
        // Whatever an earlier run left half done.
        scope.launch(Dispatchers.IO) { installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } } }
        installer.registerSessionCallback(
            object : PackageInstaller.SessionCallback() {
                override fun onCreated(id: Int) = Unit
                override fun onBadgingChanged(id: Int) = Unit
                override fun onActiveChanged(id: Int, active: Boolean) = Unit
                override fun onFinished(id: Int, success: Boolean) = Unit

                // Beyond 0.8 is Android's own work, which starts after the yes.
                override fun onProgressChanged(id: Int, progress: Float) {
                    val pkg = installer.getSessionInfo(id)?.appPackageName ?: return
                    if (progress > 0.81f) _steps.update { all -> (all[pkg] as? Step.Confirm)?.let { all + (pkg to Step.Installing(it.name)) } ?: all }
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }

    val allowed get() = context.packageManager.canRequestPackageInstalls()

    fun start(entries: List<Entry>) = scope.launch(Dispatchers.Main) {
        val new = entries.filter { it.offer != null && _steps.value[it.pkg]?.busy != true }
        if (new.isEmpty()) return@launch
        new.forEach { set(it.pkg, Step.Queued(it.name)) }
        new.forEach(::run)
        ContextCompat.startForegroundService(context, Intent(context, InstallService::class.java))
    }

    /** An update of Uchi ends Uchi, so it lets everything else finish, also what was asked for later. */
    private suspend fun afterTheOthers() {
        while (true) {
            val others = withContext(Dispatchers.Main) { jobs.filterKeys { it != context.packageName }.values.filter { it.isActive } }
            if (others.isEmpty()) return
            others.joinAll()
        }
    }

    private fun run(entry: Entry) {
        val job = scope.launch(Dispatchers.IO, CoroutineStart.LAZY) {
            try {
                install(entry)
                set(entry.pkg, null)
            } catch (e: CancellationException) {
                set(entry.pkg, null)
                throw e
            } catch (e: Stopped) {
                set(entry.pkg, e.why?.let { Step.Failed(entry.name, it, e.detail) })
            } catch (e: IOException) {
                val full = generateSequence(e as Throwable) { it.cause }.any { "ENOSPC" in it.message.orEmpty() || "Not enough space" in it.message.orEmpty() }
                set(entry.pkg, Step.Failed(entry.name, if (full) Why.Space else Why.Offline))
            } catch (e: RuntimeException) {
                set(entry.pkg, Step.Failed(entry.name, Why.Other, e.message))
            }
        }
        jobs[entry.pkg] = job
        job.start()
    }

    fun cancel(pkg: String) {
        jobs.remove(pkg)?.cancel()
    }

    fun dismiss(pkg: String) = _steps.update { all -> if (all[pkg] is Step.Failed) all - pkg else all }

    private fun set(pkg: String, step: Step?) = _steps.update { if (step == null) it - pkg else it + (pkg to step) }

    /** Ends an install without it being the network. A null [why] is a no from the user. */
    private class Stopped(val why: Why?, val detail: String? = null) : Exception()

    private suspend fun install(entry: Entry) {
        val build = entry.offer!!
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(entry.pkg)
            setAppLabel(entry.name)
            setSize(build.asset.size)
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
            setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                downloads.withPermit { download(entry, build, session) }
                if (entry.pkg == context.packageName) afterTheOthers()
                installs.withLock {
                    set(entry.pkg, Step.Installing(entry.name))
                    val answer = CompletableDeferred<Intent>()
                    synchronized(answers) { answers[id] = answer }
                    val back = Intent(context, InstallReceiver::class.java).putExtra(PKG, entry.pkg).putExtra(NAME, entry.name)
                    // Uchi does not live to see its own install succeed. Updated picks up from here.
                    if (entry.pkg == context.packageName) Updated.expect(context, true)
                    // Mutable, since Android writes the outcome into it.
                    session.commit(PendingIntent.getBroadcast(context, id, back, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
                    finish(answer.await())
                    hub.reread()
                }
            }
        } catch (e: Throwable) {
            if (entry.pkg == context.packageName) Updated.expect(context, false)
            runCatching { installer.abandonSession(id) }
            throw e
        } finally {
            synchronized(answers) { answers.remove(id) }
        }
    }

    private suspend fun download(entry: Entry, build: Build, session: PackageInstaller.Session) {
        val size = build.asset.size
        val sum = MessageDigest.getInstance("SHA-256")
        val github = hub.github()
        set(entry.pkg, Step.Loading(entry.name, 0f))
        session.openWrite("base.apk", 0, size).use { out ->
            var done = 0L
            var shown = 0
            var tries = 0
            val buffer = ByteArray(128 * 1024)
            while (done < size) {
                try {
                    github.open(build.asset, entry.shelf!!.private, if (done > 0) done..<size else null).use { response ->
                        if (done > 0 && response.code != 206) throw Stopped(Why.Damaged)
                        val from = response.body.byteStream()
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = from.read(buffer)
                            if (n < 0) break
                            if (done + n > size) throw Stopped(Why.Damaged)
                            try {
                                out.write(buffer, 0, n)
                            } catch (e: IOException) {
                                throw Stopped(Why.Space, e.message)
                            }
                            sum.update(buffer, 0, n)
                            done += n
                            tries = 0
                            val percent = (done * 100 / size).toInt()
                            if (percent != shown) {
                                shown = percent
                                set(entry.pkg, Step.Loading(entry.name, done.toFloat() / size))
                            }
                        }
                        if (done < size) throw IOException("Cut off")
                    }
                } catch (e: IOException) {
                    // Goes on where it stopped.
                    if (++tries > 3) throw e
                    delay((tries * 2).seconds)
                }
            }
            session.fsync(out)
        }
        val said = build.asset.digest?.removePrefix("sha256:")
        @OptIn(ExperimentalStdlibApi::class)
        if (said != null && said != sum.digest().toHexString()) throw Stopped(Why.Damaged)
    }

    private fun finish(result: Intent) {
        val message = result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> throw Stopped(null)
            PackageInstaller.STATUS_FAILURE_STORAGE -> throw Stopped(Why.Space)
            PackageInstaller.STATUS_FAILURE_CONFLICT -> throw Stopped(Why.OtherKey)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> throw Stopped(Why.Refused, message)
            else -> throw Stopped(if ("UPDATE_INCOMPATIBLE" in message.orEmpty()) Why.OtherKey else Why.Other, message)
        }
    }

    /** What Android answers to a commit. The question for the user comes first, when there is one. */
    fun onAnswer(intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val waiting = synchronized(answers) { answers[id] } ?: return
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 0) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val ask = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: return
            set(intent.getStringExtra(PKG) ?: return, Step.Confirm(intent.getStringExtra(NAME).orEmpty(), ask))
            asks.trySend(ask)
        } else {
            waiting.complete(intent)
        }
    }

    private companion object {
        const val PKG = "pkg"
        const val NAME = "name"
    }
}

/** Runs in the new version, and brings back whoever just updated Uchi from Uchi. */
class Updated : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || !memory(context).getBoolean(EXPECTED, false)) return
        expect(context, false)
        (context.applicationContext as UchiApp).alerts.updated()
    }

    companion object {
        private const val EXPECTED = "expected"
        private fun memory(context: Context) = context.getSharedPreferences("self", Context.MODE_PRIVATE)

        // Written at once, since the process may end right after.
        fun expect(context: Context, yes: Boolean) = memory(context).edit(commit = true) { putBoolean(EXPECTED, yes) }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = (context.applicationContext as UchiApp).installs.onAnswer(intent)
}
