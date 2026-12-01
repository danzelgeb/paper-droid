package dev.danzel.paperdroid.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { container.messages.flow.collect { snackbar.showSnackbar(it) } }

    CompositionLocalProvider(LocalContainer provides container) {
        Box(Modifier.fillMaxSize()) {
            val list = conns
            when {
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() && !prefs.welcomeSeen -> WelcomeScreen { container.settings.update { it.copy(welcomeSeen = true) } }
                list.isEmpty() -> LoginScreen(onDone = {})
                else -> MainNavigation()
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}
