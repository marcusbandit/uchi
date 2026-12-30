package com.marcusrosado.uchi

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.marcusrosado.uchi.data.Alerts
import com.marcusrosado.uchi.data.Hub
import com.marcusrosado.uchi.data.Installs
import com.marcusrosado.uchi.data.Phone
import com.marcusrosado.uchi.ui.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class UchiApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val hub by lazy { Hub(this, Phone(this), scope) }
    val installs by lazy { Installs(this, hub, scope) }
    val alerts by lazy { Alerts(this) }

    private val memory by lazy { getSharedPreferences("intro", Context.MODE_PRIVATE) }
    var introduced: Boolean
        get() = memory.getBoolean("seen", false)
        set(value) = memory.edit { putBoolean("seen", value) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as UchiApp
        setContent { App(app) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.alerts.seen()
                app.hub.lookIfStale()
            }
        }
        // Android only lets the app on screen ask, so a question from the background waits here.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { app.installs.questions.collect { if (open(it)) app.installs.shown() } }
        }
    }

    override fun onResume() {
        // Before super, which starts asking the next question.
        (application as UchiApp).installs.returned()
        super.onResume()
    }
}

/** Opens [intent] and says whether anything took it. */
fun Context.open(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

fun Context.browse(url: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

fun Context.appInfo(pkg: String) = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))

fun Context.allowInstalls() = open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null)))
