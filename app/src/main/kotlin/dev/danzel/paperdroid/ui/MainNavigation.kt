package dev.danzel.paperdroid.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.ui.detail.DocumentDetailScreen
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
                        detailPane = { id, close ->
                            key(id) { DocumentDetailScreen(s, id, onBack = close, onOpenDocument = { nav.navigate(Routes.DocumentDetail(it)) }, isPane = true) }
                        },
                    ))
                }
            }
        }
        composable<Routes.DocumentDetail> { e ->
            val r = e.toRoute<Routes.DocumentDetail>()
            val session by container.activeSession.collectAsStateWithLifecycle()
            session?.let { s -> DocumentDetailScreen(s, r.id, onBack = { nav.popBackStack() }, onOpenDocument = { nav.navigate(Routes.DocumentDetail(it)) }) }
        }
        composable<Routes.AddServer> { LoginScreen(onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() }) }
        composable<Routes.Reauth> { e ->
            val r = e.toRoute<Routes.Reauth>()
            LoginScreen(reauthId = r.serverId, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
        }
    }
}
