package dev.danzel.paperdroid.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.unit.dp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.AppContainer
import dev.danzel.paperdroid.ui.login.LoginScreen
import dev.danzel.paperdroid.ui.login.WelcomeScreen

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("no container") }

@Composable
fun Root(container: AppContainer) {
    val conns by container.connections.connections.collectAsStateWithLifecycle()
    val prefs by container.settings.prefs.collectAsStateWithLifecycle()
    val locked by container.appLock.locked.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val helpLabel = androidx.compose.ui.res.stringResource(dev.danzel.paperdroid.R.string.action_help)
    LaunchedEffect(Unit) {
        container.messages.flow.collect { m ->
            val r = snackbar.showSnackbar(m.text, actionLabel = m.helpUrl?.let { helpLabel }, withDismissAction = m.helpUrl != null)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed && m.helpUrl != null)
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(m.helpUrl))) }
        }
    }
    val pendingUploads by container.pendingUploads.collectAsStateWithLifecycle()
    // Shared files while no server is set up: they stay queued and the upload form opens after login.
    LaunchedEffect(conns?.isEmpty() == true && pendingUploads.isNotEmpty()) {
        if (conns?.isEmpty() == true && pendingUploads.isNotEmpty())
            container.messages.show(dev.danzel.paperdroid.str(dev.danzel.paperdroid.R.string.upload_pending_login))
    }

    CompositionLocalProvider(LocalContainer provides container) {
        Box(Modifier.fillMaxSize()) {
            val list = conns
            when {
                locked -> LockScreen()
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() && !prefs.welcomeSeen -> WelcomeScreen { container.settings.update { it.copy(welcomeSeen = true) } }
                list.isEmpty() -> LoginScreen(onDone = {})
                else -> {
                    MainNavigation()
                    dev.danzel.paperdroid.ui.settings.UpdateDialog()
                    // What's New after an update (spec 01 §8.7); fresh installs just record the version
                    val current = dev.danzel.paperdroid.BuildConfig.VERSION_NAME
                    if (prefs.lastSeenVersion == null) LaunchedEffect(Unit) { container.settings.update { it.copy(lastSeenVersion = current) } }
                    else if (prefs.lastSeenVersion != current) dev.danzel.paperdroid.ui.settings.ReleaseNotesDialog(all = false) {
                        container.settings.update { it.copy(lastSeenVersion = current) }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Shown instead of any content while the app lock is engaged. */
@Composable
private fun LockScreen() {
    val activity = androidx.activity.compose.LocalActivity.current as? androidx.fragment.app.FragmentActivity
    val container = LocalContainer.current
    androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.Column(
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Lock, null,
                Modifier.padding(16.dp).size(48.dp))
            androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(dev.danzel.paperdroid.R.string.lock_locked))
            androidx.compose.material3.Button(onClick = { activity?.let(container.appLock::prompt) }, Modifier.padding(top = 16.dp)) {
                androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(dev.danzel.paperdroid.R.string.lock_unlock))
            }
        }
    }
}
