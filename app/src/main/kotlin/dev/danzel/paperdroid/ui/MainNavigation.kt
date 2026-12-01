package dev.danzel.paperdroid.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    NavHost(nav, startDestination = Routes.Documents) {
        composable<Routes.Documents> { Text("Dokumente") }
        composable<Routes.AddServer> { LoginScreen(onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() }) }
        composable<Routes.Reauth> { e ->
            val r = e.toRoute<Routes.Reauth>()
            LoginScreen(reauthId = r.serverId, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
        }
    }
}
