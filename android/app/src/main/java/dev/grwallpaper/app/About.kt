@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.grwallpaper.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch

@Composable
fun AboutSection(updates: UpdateState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val automatic by updates.automatic.collectAsState(true)
    var changelogOpen by remember { mutableStateOf(false) }

    SectionTitle("About")
    Text("GRWallpaper ${updates.version}", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge)
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(onClick = { scope.launch { updates.check() } }, enabled = !updates.checking) {
            Text(if (updates.checking) "Checking" else "Check for updates")
        }
        FilledTonalButton(onClick = { changelogOpen = true }) { Text("Changelog") }
        FilledTonalButton(onClick = { openPage(context, UpdateState.REPOSITORY) }) { Text("GitHub") }
        FilledTonalButton(onClick = { openPage(context, problemReport(updates.version)) }) { Text("Report a problem") }
    }
    updates.status?.let { Hint(it) }
    SwitchRow(
        "Check automatically", "Ask GitHub for a new version when you open the app, at most once a day",
        automatic,
    ) { scope.launch { updates.setAutomatic(it) } }

    if (changelogOpen) ChangelogDialog(updates) { changelogOpen = false }
}

@Composable
fun UpdateDialog(updates: UpdateState) {
    val release = updates.offered ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progress = updates.progress
    var allowed by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        allowed = context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    val later: () -> Unit = { if (updates.progress == null) scope.launch { updates.dismiss() } }

    AlertDialog(
        onDismissRequest = later,
        title = { Text("GRWallpaper ${release.version} is available") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    Modifier.weight(1f, fill = false).heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    Arrangement.spacedBy(8.dp),
                ) { Notes(release.notes) }
                if (!allowed) Text("Android needs your permission first. Allow GRWallpaper to install apps, then come back and tap Update.")
                updates.status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (progress != null) {
                    Text("Downloading")
                    LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (allowed) {
                TextButton(onClick = { scope.launch { updates.install(release) } }, enabled = progress == null) {
                    Text("Update (${Formatter.formatShortFileSize(context, release.apk?.size ?: 0L)})")
                }
            } else {
                TextButton(onClick = { openInstallPermission(context) }) { Text("Allow") }
            }
        },
        dismissButton = { TextButton(onClick = later, enabled = progress == null) { Text("Later") } },
    )
}

@Composable
private fun ChangelogDialog(updates: UpdateState, onClose: () -> Unit) {
    LaunchedEffect(Unit) { updates.loadReleases() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Changelog") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                val releases = updates.releases
                when {
                    releases != null -> releases.forEach { release ->
                        Text(
                            text = "${release.version} · ${release.date}",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                        )
                        Notes(release.notes)
                    }
                    updates.checking -> LoadingIndicator()
                    else -> Text(updates.status ?: "No releases yet.")
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun Notes(notes: String) = noteLines(notes).forEach { line ->
    when (line) {
        is NoteLine.Heading -> Text(line.text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        is NoteLine.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("•")
            Text(line.text)
        }
        is NoteLine.Plain -> Text(line.text)
    }
}

private fun problemReport(version: String): String {
    val body = """
        **What happened**


        **What you expected**


        **How to make it happen again**


        **Details**
        - GRWallpaper $version
        - ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}
    """.trimIndent()
    return Uri.parse(UpdateState.REPOSITORY).buildUpon().appendEncodedPath("issues/new")
        .appendQueryParameter("body", body).build().toString()
}

private fun openInstallPermission(context: Context) = open(
    context,
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
    "Open Settings and allow GRWallpaper to install unknown apps",
)

private fun openPage(context: Context, address: String) =
    open(context, Intent(Intent.ACTION_VIEW, Uri.parse(address)), "This device has no browser")

private fun open(context: Context, intent: Intent, failure: String) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
    }
}
