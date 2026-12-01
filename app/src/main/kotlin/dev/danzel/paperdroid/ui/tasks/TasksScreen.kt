package dev.danzel.paperdroid.ui.tasks

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.TaskStatus
import dev.danzel.paperdroid.ui.common.display
import kotlinx.coroutines.launch

@Composable
fun TasksIndicator(session: ServerSession, onClick: () -> Unit) {
    val c = LocalContext.current.container
    val tracker = remember(session) { TaskTracker.of(session, c.scope, c.messages) }
    val tasks by tracker.tasks.collectAsStateWithLifecycle()
    LaunchedEffect(session) { tracker.poll() }
    val active = tasks.count { it.status.isActive }
    val failed = tasks.count { it.status == TaskStatus.FAILURE }
    if (tasks.isEmpty()) return
    IconButton(onClick = onClick) {
        BadgedBox(badge = { if (active > 0) Badge { Text("$active") } else if (failed > 0) Badge(containerColor = MaterialTheme.colorScheme.error) { Text("$failed") } }) {
            if (active > 0) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Sync, stringResource(R.string.tasks_title))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(session: ServerSession, onBack: () -> Unit, onOpenDocument: (Int) -> Unit) {
    val c = LocalContext.current.container
    val tracker = remember(session) { TaskTracker.of(session, c.scope, c.messages) }
    val tasks by tracker.tasks.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    fun ack(ids: List<Int>) = scope.launch { runCatching { tracker.acknowledge(ids) }.onFailure { c.messages.error(it, str(R.string.tasks_acknowledge)) } }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.tasks_processing)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            actions = {
                val done = tasks.filterNot { it.status.isActive }.map { it.id }
                if (done.isNotEmpty()) IconButton(onClick = { ack(done) }) { Icon(Icons.Default.DoneAll, stringResource(R.string.tasks_acknowledge_all)) }
            },
        )
    }) { pad ->
        PullToRefreshBox(refreshing, { scope.launch { refreshing = true; tracker.refresh(); refreshing = false } }, Modifier.padding(pad).fillMaxSize()) {
            if (tasks.isEmpty()) Box(Modifier.fillMaxSize()) { Text(stringResource(R.string.tasks_none), Modifier.align(Alignment.Center)) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(tasks, key = { it.id }) { t ->
                    val target = t.relatedDocument ?: t.duplicateOf
                    ListItem(
                        leadingContent = {
                            when (t.status) {
                                TaskStatus.SUCCESS -> Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                                TaskStatus.FAILURE, TaskStatus.REVOKED -> Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error)
                                TaskStatus.STARTED -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                else -> Icon(Icons.Default.HourglassTop, null)
                            }
                        },
                        headlineContent = { Text(t.fileName ?: t.taskId) },
                        supportingContent = {
                            Text(listOfNotNull(
                                t.status.name, t.created?.display(), t.result,
                                t.duplicateOf?.let { stringResource(R.string.tasks_duplicate_of, it) },
                            ).joinToString(" · "))
                        },
                        trailingContent = { if (!t.status.isActive) IconButton(onClick = { ack(listOf(t.id)) }) { Icon(Icons.Default.Close, stringResource(R.string.tasks_acknowledge)) } },
                        modifier = Modifier.clickable(enabled = target != null) { target?.let(onOpenDocument) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}
