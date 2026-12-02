package dev.danzel.paperdroid.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.danzel.paperdroid.BuildConfig
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.AppLog
import dev.danzel.paperdroid.model.PaperlessJson
import dev.danzel.paperdroid.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Request

@Serializable
data class Release(
    @SerialName("tag_name") val tag: String = "", val name: String? = null, val body: String? = null, val draft: Boolean = false,
    val assets: List<ReleaseAsset> = emptyList(),
)

@Serializable
data class ReleaseAsset(val name: String = "", @SerialName("browser_download_url") val url: String = "")

private const val RELEASES_URL = "https://api.github.com/repos/danzelgeb/paper-droid/releases?per_page=10"

/** Release notes from GitHub (spec 01 §8.7 What's New); [all] = history, else only the installed version. */
@Composable
fun ReleaseNotesDialog(all: Boolean, onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val releases by produceState<List<Release>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                c.baseHttp.newCall(Request.Builder().url(RELEASES_URL).header("Accept", "application/vnd.github+json").build()).await().use { r ->
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    PaperlessJson.decodeFromString(ListSerializer(Release.serializer()), r.body.string()).filter { !it.draft }
                }
            }.onFailure { AppLog.w("ReleaseNotes", "loading release notes failed", it) }.getOrDefault(emptyList())
        }
    }
    val shown = releases?.let { list -> if (all) list else list.filter { it.tag.removePrefix("v") == BuildConfig.VERSION_NAME } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_whats_new)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                when {
                    shown == null -> CircularProgressIndicator()
                    shown.isEmpty() -> Text(stringResource(R.string.release_notes_unavailable))
                    else -> shown.forEach { r ->
                        Text(r.name?.takeIf { it.isNotBlank() } ?: r.tag, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text(markdown(r.body.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}

/** Minimal Markdown: headings and **bold** become bold, list markers become bullets. */
private fun markdown(src: String) = buildAnnotatedString {
    src.lines().forEachIndexed { i, raw ->
        if (i > 0) append('\n')
        val line = raw.trimEnd()
        val heading = line.startsWith("#")
        val text = line.trimStart('#', ' ').replace(Regex("^[-*] "), "• ")
        if (heading) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text) }
        else {
            var rest = text
            while (true) {
                val a = rest.indexOf("**"); val b = if (a >= 0) rest.indexOf("**", a + 2) else -1
                if (a < 0 || b < 0) { append(rest); break }
                append(rest.substring(0, a))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(rest.substring(a + 2, b)) }
                rest = rest.substring(b + 2)
            }
        }
    }
}
