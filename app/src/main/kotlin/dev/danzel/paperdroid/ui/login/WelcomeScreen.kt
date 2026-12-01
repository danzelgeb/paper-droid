package dev.danzel.paperdroid.ui.login

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private data class Page(val icon: ImageVector, val title: Int, val text: Int)

private val pages = listOf(
    Page(Icons.Default.Description, R.string.welcome_1_title, R.string.welcome_1_text),
    Page(Icons.Default.Dns, R.string.welcome_2_title, R.string.welcome_2_text),
    Page(Icons.Default.CloudSync, R.string.welcome_3_title, R.string.welcome_3_text),
)

@Composable
fun WelcomeScreen(onContinue: () -> Unit) {
    val state = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
        HorizontalPager(state, Modifier.weight(1f)) { i ->
            val p = pages[i]
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(p.icon, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(p.title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 24.dp))
                Text(stringResource(p.text), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
            repeat(pages.size) { i ->
                Box(
                    Modifier.padding(4.dp).size(8.dp).clip(CircleShape)
                        .background(if (state.currentPage == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }
        if (state.currentPage < pages.lastIndex) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onContinue) { Text(stringResource(R.string.action_skip)) }
                Button(onClick = { scope.launch { state.animateScrollToPage(state.currentPage + 1) } }) { Text(stringResource(R.string.action_next)) }
            }
        } else Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_connect)) }
    }
}
