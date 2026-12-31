package com.marcusrosado.uchi.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.Phone
import java.util.Date

/** A Material Symbol: `Sym(R.drawable.sym_settings)`. scripts/symbols.sh fetches the ones the code names. */
@Composable
fun Sym(@DrawableRes id: Int, modifier: Modifier = Modifier, description: String? = null, tint: Color = LocalContentColor.current) =
    Icon(painterResource(id), description, modifier, tint)

/** How much of the phone's navigation bar lies over the pane this is in. */
val LocalNavBar = compositionLocalOf { 0.dp }

/** The same for the status bar. */
val LocalStatusBar = compositionLocalOf { 0.dp }

/** How to leave the page being shown, or null while it stands beside the list. */
val LocalBack = staticCompositionLocalOf<(() -> Unit)?> { null }

val LocalPhone = staticCompositionLocalOf<Phone> { error("No phone") }

@Composable
fun BackButton() {
    val back = LocalBack.current ?: return
    IconButton(back, IconButtonDefaults.shapes()) { Sym(R.drawable.sym_arrow_back, description = stringResource(R.string.back)) }
}

private val Shapes = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Cookie6Sided, MaterialShapes.Pill, MaterialShapes.Clover8Leaf, MaterialShapes.Cookie4Sided, MaterialShapes.Gem,
)

/** The app's own icon, with a lock on it when its repository is private. */
@Composable
fun AppIcon(entry: Entry, size: Dp, modifier: Modifier = Modifier) = Box(modifier) {
    BareIcon(entry, size)
    if (entry.private) Lock(size * 0.36f)
}

/** Says that an app is private, on the lower corner of its icon. A place that already says so in words of its own leaves out the [description]. */
@Composable
fun BoxScope.Lock(size: Dp, description: String? = stringResource(R.string.private_app)) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.align(Alignment.BottomEnd).offset(size / 6, size / 6).size(size).background(c.surface, CircleShape), Alignment.Center) {
        Sym(R.drawable.sym_lock_fill, Modifier.size(size * 0.68f), description, c.onSurface)
    }
}

/** The icon Android has, or the first letter in a shape of its own while the app is not on the phone. */
@Composable
private fun BareIcon(entry: Entry, size: Dp) {
    val app = entry.installed
    val phone = LocalPhone.current
    val icon by produceState(app?.let(phone::cachedIcon), app) { if (app != null) value = phone.icon(app) }
    val bitmap = icon.takeIf { app != null }
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), null, Modifier.size(size))
        return
    }
    if (app != null) Box(Modifier.size(size)) else {
        val shape = remember(entry.pkg) { Shapes[(entry.pkg.hashCode() and 0xffff) % Shapes.size] }.toShape()
        Box(Modifier.size(size).background(tintOf(entry).brush, shape), Alignment.Center) {
            val letter = with(LocalDensity.current) { (size * 0.42f).toSp() }
            Text(
                entry.name.take(1).uppercase(), color = Ink,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = letter, lineHeight = letter, fontWeight = FontWeight.Black),
            )
        }
    }
}

/** Lets a long version break at its dots and dashes instead of in the middle of a number. */
fun String.breakable() = replace(Regex("(?<=[.-])(?=\\w)"), "\u200B")

/** The time today, the date before that. */
@Composable
fun moment(millis: Long): String {
    val context = LocalContext.current
    val date = Date(millis)
    return if (DateUtils.isToday(millis)) DateFormat.getTimeFormat(context).format(date) else DateFormat.getMediumDateFormat(context).format(date)
}

/** "3 MB". */
fun megabytes(bytes: Long): String = if (bytes < 950_000) "${(bytes + 500) / 1000} kB" else "${(bytes + 500_000) / 1_000_000} MB"

/** Lies over a list while something in it is open, and closes it from wherever one is. While [backs], back does too and swells it on the way. */
@Composable
fun BoxScope.CloseButton(shown: Boolean, backs: Boolean, description: String, onClick: () -> Unit) {
    var pull by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(backs) { events ->
        try {
            events.collect { pull = it.progress }
            onClick()
        } finally {
            pull = 0f
        }
    }
    AnimatedVisibility(shown, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp + LocalNavBar.current), scaleIn() + fadeIn(), scaleOut() + fadeOut()) {
        FilledIconButton(onClick, Modifier.graphicsLayer { scaleX = 1f + 0.4f * pull; scaleY = scaleX }.size(56.dp)) { Sym(R.drawable.sym_keyboard_arrow_up, description = description) }
    }
}
