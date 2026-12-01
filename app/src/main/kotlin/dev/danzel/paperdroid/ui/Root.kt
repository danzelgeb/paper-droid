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
    LaunchedEffect(Unit) { container.messages.flow.collect { snackbar.showSnackbar(it) } }
    val pendingUploads by container.pendingUploads.collectAsStateWithLifecycle()
    // Shared files while no server is set up: they stay queued and the upload form opens after login.
    LaunchedEffect(conns?.isEmpty() == true && pendingUploads.isNotEmpty()) {
        if (conns?.isEmpty() == true && pendingUploads.isNotEmpty())
            container.messages.show("Nicht angemeldet – nach der Anmeldung geht es mit dem Hochladen weiter")
    }

    CompositionLocalProvider(LocalContainer provides container) {
        Box(Modifier.fillMaxSize()) {
            val list = conns
            when {
                locked -> LockScreen()
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() && !prefs.welcomeSeen -> WelcomeScreen { container.settings.update { it.copy(welcomeSeen = true) } }
                list.isEmpty() -> LoginScreen(onDone = {})
                else -> MainNavigation()
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Shown instead of any content while the app lock is engaged. */
@Composable
private fun LockScreen() {
    val activity = androidx.compose.ui.platform.LocalContext.current as? androidx.fragment.app.FragmentActivity
    val container = LocalContainer.current
    androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.Column(
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Lock, null,
                Modifier.padding(16.dp).size(48.dp))
            androidx.compose.material3.Text("Paper Droid ist gesperrt")
            androidx.compose.material3.Button(onClick = { activity?.let(container.appLock::prompt) }, Modifier.padding(top = 16.dp)) {
                androidx.compose.material3.Text("Entsperren")
            }
        }
    }
}
