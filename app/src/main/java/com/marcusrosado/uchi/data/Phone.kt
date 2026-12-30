package com.marcusrosado.uchi.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build as Os
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

/** What is on the phone, as Android tells it. */
class Phone(private val context: Context) {
    private val pm = context.packageManager

    val device = Device(
        sdk = Os.VERSION.SDK_INT,
        abis = Os.SUPPORTED_ABIS.toList(),
        features = pm.systemAvailableFeatures.mapNotNull { it.name }.toSet(),
    )

    suspend fun installed(): List<Installed> = withContext(Dispatchers.IO) {
        pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            .filter { (it.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM == 0 }
            .map { p ->
                Installed(
                    pkg = p.packageName,
                    name = p.applicationInfo?.loadLabel(pm)?.toString() ?: p.packageName,
                    code = p.longVersionCode,
                    version = p.versionName.orEmpty(),
                    signers = p.signingInfo?.apkContentsSigners.orEmpty().map { it.toByteArray().sha256() }.toSet(),
                    updated = p.lastUpdateTime,
                    opens = p.packageName != context.packageName && pm.getLaunchIntentForPackage(p.packageName) != null,
                )
            }
    }

    /** Ticks when an app is added, replaced or removed. */
    val changes: Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }

    private val icons = LruCache<String, Bitmap>(80)

    fun cachedIcon(app: Installed): Bitmap? = icons[app.pkg + app.updated]

    suspend fun icon(app: Installed): Bitmap? = cachedIcon(app) ?: withContext(Dispatchers.IO) {
        runCatching { pm.getApplicationIcon(app.pkg).toBitmap(288, 288) }.getOrNull()?.also { icons.put(app.pkg + app.updated, it) }
    }

    private val tiles = LruCache<String, Bitmap>(12)

    fun cachedTile(app: Installed): Bitmap? = tiles[app.pkg + app.updated]

    /** The icon without a launcher's mask. The outer sixth on each side is spare, so it is left out. */
    suspend fun tile(app: Installed): Bitmap? = cachedTile(app) ?: withContext(Dispatchers.IO) {
        runCatching {
            when (val icon = pm.getApplicationIcon(app.pkg)) {
                is AdaptiveIconDrawable -> createBitmap(TILE, TILE).applyCanvas {
                    val spare = (TILE * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
                    listOfNotNull(icon.background, icon.foreground).forEach {
                        it.setBounds(-spare, -spare, TILE + spare, TILE + spare)
                        it.draw(this)
                    }
                }
                else -> icon.toBitmap(TILE, TILE)
            }
        }.getOrNull()?.also { tiles.put(app.pkg + app.updated, it) }
    }

    fun launch(pkg: String) = pm.getLaunchIntentForPackage(pkg)

    private companion object {
        const val TILE = 324
    }
}
