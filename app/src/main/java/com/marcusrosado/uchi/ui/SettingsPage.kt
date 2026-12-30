package com.marcusrosado.uchi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marcusrosado.uchi.BuildConfig
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.SelfLook
import com.marcusrosado.uchi.data.Standing
import com.marcusrosado.uchi.data.Step

@Composable
fun SettingsPage(
    self: Entry?, step: Step?, look: SelfLook, acts: Acts, onLook: () -> Unit,
    login: String?, signedIn: Boolean, daily: Boolean, onConnect: () -> Unit, onSignOut: () -> Unit, onDaily: (Boolean) -> Unit, onIntro: () -> Unit,
) {
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val page = MaterialTheme.colorScheme.page
    val sky = rememberSky()
    Scaffold(
        modifier = Modifier.background(page).drawBehind { drawRect(skyBrush(sky, page, 420.dp.toPx() / size.height)) }.nestedScroll(behavior.nestedScrollConnection),
        containerColor = Color.Transparent,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings), style = if (LocalTextStyle.current.fontSize > 24.sp) LoudType.copy(fontSize = 40.sp) else LocalTextStyle.current) },
                navigationIcon = { BackButton() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = sky[0]),
                scrollBehavior = behavior,
            )
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp + LocalNavBar.current),
            Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            @Composable
            fun row(i: Int, icon: Int, title: Int, onClick: () -> Unit, note: String? = null, end: (@Composable () -> Unit)? = null) = SegmentedListItem(
                onClick = onClick,
                shapes = ListItemDefaults.segmentedShapes(i, 4),
                colors = rowColors(),
                verticalAlignment = Alignment.CenterVertically,
                leadingContent = { Sym(icon) },
                trailingContent = end,
                supportingContent = note?.let { { Text(it) } },
            ) { Text(stringResource(title)) }

            row(
                0, R.drawable.sym_lock, R.string.github, { if (!signedIn) onConnect() },
                if (signedIn) login?.let { stringResource(R.string.signed_in, it) } else stringResource(R.string.public_only),
            ) {
                TextButton(if (signedIn) onSignOut else onConnect, ButtonDefaults.shapes()) { Text(stringResource(if (signedIn) R.string.sign_out else R.string.connect)) }
            }
            row(1, R.drawable.sym_notifications, R.string.daily, { onDaily(!daily) }) { Switch(daily, onDaily) }
            row(2, R.drawable.sym_waving_hand, R.string.intro_again, onIntro)
            // Uchi's own updater, which also works when the list does not.
            val new = self?.takeIf { it.standing == Standing.Update || step?.busy == true }
            val stuck = self?.takeIf { it.standing == Standing.OtherKey }
            row(
                3, R.drawable.sym_info, R.string.version, { if (new == null && look != SelfLook.Looking) onLook() },
                when {
                    new != null -> note(new, step)
                    stuck != null -> note(stuck, null)
                    look == SelfLook.Failed -> BuildConfig.VERSION_NAME + "\n" + stringResource(R.string.trouble_self)
                    else -> BuildConfig.VERSION_NAME
                },
            ) {
                when {
                    new != null -> RowAction(new, step, acts)
                    look == SelfLook.Looking -> LoadingIndicator(Modifier.size(40.dp))
                    look == SelfLook.Done && stuck == null -> Text(stringResource(R.string.up_to_date))
                    else -> TextButton(onLook, ButtonDefaults.shapes()) { Text(stringResource(R.string.refresh)) }
                }
            }
        }
    }
}
