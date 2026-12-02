package dev.danzel.paperdroid.ui.settings

import android.content.Intent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import dev.danzel.paperdroid.BuildConfig
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.AppLog
import dev.danzel.paperdroid.model.PaperlessJson
import dev.danzel.paperdroid.network.await
import dev.danzel.paperdroid.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

private const val LATEST_URL = "https://git.danzel.dev/api/v1/repos/danzel/paper-droid/releases/latest"

/** True when release tag [tag] (e.g. "v1.2.0") is a higher version than [current] (e.g. "1.1.9"). */
internal fun isNewer(tag: String, current: String): Boolean {
    fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(tag); val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}

/** Checks Forgejo for a newer release once per launch and offers to download and install its APK. */
@Composable
fun UpdateDialog() {
    if (BuildConfig.DEBUG) return // debug builds are signed differently and could not update in place
    val ctx = LocalContext.current
    val c = ctx.container
    var dismissed by rememberSaveable { mutableStateOf(false) } // survives rotation, MainActivity is recreated
    var downloading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val release by produceState<Release?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                c.baseHttp.newCall(Request.Builder().url(LATEST_URL).build()).await().use { r ->
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    PaperlessJson.decodeFromString(Release.serializer(), r.body.string())
                }
            }.onFailure { AppLog.w("Update", "update check failed", it) }.getOrNull()
        }
    }
    val r = release ?: return
    val apk = r.assets.firstOrNull { it.name.endsWith(".apk") } ?: return
    if (dismissed || !isNewer(r.tag, BuildConfig.VERSION_NAME)) return

    AlertDialog(
        onDismissRequest = { if (!downloading) dismissed = true },
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            if (downloading) LinearProgressIndicator()
            else Text(stringResource(R.string.update_text, r.tag.removePrefix("v"), BuildConfig.VERSION_NAME))
        },
        confirmButton = {
            TextButton(enabled = !downloading, onClick = {
                downloading = true
                scope.launch {
                    runCatching {
                        val file = File(ctx.cacheDir, "update/app.apk").apply { parentFile?.mkdirs() }
                        withContext(Dispatchers.IO) {
                            c.baseHttp.newCall(Request.Builder().url(apk.url).build()).await().use { resp ->
                                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                                file.outputStream().use { resp.body.byteStream().copyTo(it) }
                            }
                        }
                        // The system installer asks for "install unknown apps" permission on first use.
                        ctx.startActivity(Intent(Intent.ACTION_VIEW)
                            .setDataAndType(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file), "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                        dismissed = true
                    }.onFailure {
                        AppLog.w("Update", "update download failed", it)
                        c.messages.show(str(R.string.update_failed))
                    }
                    downloading = false
                }
            }) { Text(stringResource(R.string.update_install)) }
        },
        dismissButton = {
            TextButton(enabled = !downloading, onClick = { dismissed = true }) { Text(stringResource(R.string.update_later)) }
        },
    )
}
