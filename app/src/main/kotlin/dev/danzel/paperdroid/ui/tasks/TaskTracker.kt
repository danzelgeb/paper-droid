package dev.danzel.paperdroid.ui.tasks

import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import dev.danzel.paperdroid.Messages
import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.PaperlessTask
import dev.danzel.paperdroid.model.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Polls unacknowledged consume tasks while any is active (spec 01 §6). One per session. */
class TaskTracker(private val session: ServerSession, private val scope: CoroutineScope, private val messages: Messages) {
    private val _tasks = MutableStateFlow<List<PaperlessTask>>(emptyList())
    val tasks: StateFlow<List<PaperlessTask>> = _tasks.asStateFlow()
    private var job: Job? = null
    private val reported = mutableSetOf<Int>()
    private var known = false

    val activeCount get() = _tasks.value.count { it.status.isActive }

    suspend fun refresh() {
        val list = runCatching { session.api.tasks() }.getOrNull() ?: return
        val firstLoad = !known
        known = true
        for (t in list) {
            if (t.status == TaskStatus.FAILURE && reported.add(t.id) && !firstLoad) {
                messages.show(
                    if (t.duplicateOf != null) str(R.string.tasks_failed_duplicate, t.fileName ?: "Upload", t.duplicateOf!!)
                    else str(R.string.tasks_failed, t.fileName ?: "Upload", t.result ?: "")
                )
            }
            if (firstLoad) reported += t.id
        }
        _tasks.value = list.sortedByDescending { it.created }
    }

    /** Start polling (every 3 s while active, stops when none active). */
    fun poll() {
        if (job?.isActive == true) return
        job = scope.launch {
            do {
                refresh()
                delay(3000)
            } while (_tasks.value.any { it.status.isActive })
        }
    }

    /** After an upload: keep polling until the task with this UUID shows up and finishes. */
    fun track(uuid: String) {
        scope.launch {
            repeat(120) {
                refresh()
                val t = _tasks.value.firstOrNull { it.taskId == uuid }
                if (t != null && !t.status.isActive) return@launch
                delay(2000)
            }
        }
    }

    suspend fun acknowledge(ids: List<Int>) {
        session.api.acknowledgeTasks(ids)
        _tasks.value = _tasks.value.filterNot { it.id in ids }
    }

    companion object {
        private val trackers = mutableMapOf<ServerSession, TaskTracker>()
        @Synchronized fun of(session: ServerSession, scope: CoroutineScope, messages: Messages) =
            trackers.getOrPut(session) { TaskTracker(session, scope, messages) }
    }
}
