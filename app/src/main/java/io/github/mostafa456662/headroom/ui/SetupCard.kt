package io.github.mostafa456662.headroom.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mostafa456662.headroom.data.Access
import io.github.mostafa456662.headroom.data.ShizukuAccess

/** One card that always shows only the next step. */
@Composable
fun SetupCard(access: Access, onAllow: () -> Unit) {
    val context = LocalContext.current
    Card {
        when (access) {
            Access.NotInstalled -> Step(
                "Step 1 of 3", "See what each app uses",
                "Android hides other apps' usage. Shizuku is a free, open-source app that lets Headroom read it without rooting your phone.",
            ) { Action("Get Shizuku", { context.open("https://shizuku.rikka.app/download/") }, Modifier.fillMaxWidth()) }

            Access.NotRunning -> Step(
                "Step 2 of 3", "Start Shizuku",
                "In Shizuku, choose “Start via Wireless debugging” and follow its pairing steps. You need Wi‑Fi for this. After a phone restart, you may have to start it again.",
            ) {
                Action("Open Shizuku", { context.openApp(ShizukuAccess.SHIZUKU) }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Action("Open Developer options", { context.developerOptions() }, Modifier.fillMaxWidth(), Tone.Quiet)
                Text(
                    "No Developer options yet? In Settings, open About phone and tap Build number seven times.",
                    Modifier.padding(top = 12.dp), style = Type.small, color = colors.muted,
                )
                if (Build.VERSION.SDK_INT >= 37) Text(
                    "On Android 17, Shizuku can close by itself when you tap Start a second time. Uninstalling and reinstalling Shizuku fixes it.",
                    Modifier.padding(top = 8.dp), style = Type.small, color = colors.muted,
                )
            }

            Access.NeedsPermission -> Step(
                "Step 3 of 3", "Let Headroom in",
                "This lets Headroom read usage and stop apps you choose. It also turns on usage access, which shows storage, data and screen time. Nothing leaves your phone.",
            ) { Action("Allow access", onAllow, Modifier.fillMaxWidth()) }

            Access.Denied -> Step(
                "Step 3 of 3", "Headroom is blocked in Shizuku",
                "Open Shizuku, tap “Authorized applications” and turn on Headroom.",
            ) { Action("Open Shizuku", { context.openApp(ShizukuAccess.SHIZUKU) }, Modifier.fillMaxWidth()) }

            Access.Connecting, Access.Ready -> Step(null, "Connecting to Shizuku", "This takes a few seconds.") {}
        }
    }
}

@Composable
private fun Step(step: String?, title: String, text: String, actions: @Composable ColumnScope.() -> Unit) = Column {
    if (step != null) Text(step, Modifier.padding(bottom = 6.dp), style = Type.smallStrong, color = colors.accent)
    Text(title, style = Type.figure, color = colors.ink)
    Text(text, Modifier.padding(top = 6.dp, bottom = 16.dp), style = Type.body, color = colors.muted)
    actions()
}

fun Context.open(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
fun Context.openApp(pkg: String) { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } }
fun Context.developerOptions() {
    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        .onFailure { runCatching { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) } }
}
