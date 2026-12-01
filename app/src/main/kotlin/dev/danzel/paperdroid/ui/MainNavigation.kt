package dev.danzel.paperdroid.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.ui.documents.DocumentsNav
import dev.danzel.paperdroid.ui.documents.DocumentsScreen
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.danzel.paperdroid.ui.login.LoginScreen
import kotlinx.serialization.Serializable

object Routes {
    @Serializable data object Documents
    @Serializable data class DocumentDetail(val id: Int)
    @Serializable data object AddServer
    @Serializable data class Reauth(val serverId: String)
}

@Composable
fun MainNavigation() {
    val nav = rememberNavController()
    val container = LocalContainer.current
    NavHost(nav, startDestination = Routes.Documents) {
        composable<Routes.Documents> {
            val session by container.activeSession.collectAsStateWithLifecycle()
            session?.let { s ->
                key(s) {
                    DocumentsScreen(s, DocumentsNav(
                        openDocument = { nav.navigate(Routes.DocumentDetail(it)) },
                        openSettings = { },
                        addServer = { nav.navigate(Routes.AddServer) },
                        reauth = { nav.navigate(Routes.Reauth(it)) },
                    ))
                }
            }
        }
        composable<Routes.DocumentDetail> { e -> Text("Dokument ${e.toRoute<Routes.DocumentDetail>().id}") }
        composable<Routes.AddServer> { LoginScreen(onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() }) }
        composable<Routes.Reauth> { e ->
            val r = e.toRoute<Routes.Reauth>()
            LoginScreen(reauthId = r.serverId, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
        }
    }
}
