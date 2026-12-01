package com.plugin.compatibility

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotApplyConflictException
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.plugin.queue.PluginTask

import kotlinx.coroutines.CancellationException

/** Compose 스냅샷 맵은 백그라운드 변경도 즉시 관찰되도록 쓰기 스냅샷 안에서 갱신하고 충돌 시 재시도합니다. */
private inline fun <T> MutableMap<PluginTask, PluginTask.State>.mutateStateMap(crossinline block: () -> T): T {
    if (this !is SnapshotStateMap<*, *>) return block()
    repeat(3) {
        try {
            return Snapshot.withMutableSnapshot { block() }
        } catch (_: SnapshotApplyConflictException) {
            // 다른 스레드의 스냅샷 커밋과 겹치면 같은 잠금 안에서 안전하게 재시도합니다.
        }
    }
    return block().also { Snapshot.sendApplyNotifications() }
}

/** 삭제된 작업의 늦은 콜백은 오류 알림 대신 정상 취소로 종료합니다. */
internal fun Map<PluginTask, PluginTask.State>.requireTaskState(task: PluginTask): PluginTask.State =
    this[task] ?: throw CancellationException("대기열에서 삭제된 작업입니다.")

/** 삭제와 상태 갱신을 함께 잠가 늦은 콜백이 삭제한 작업을 다시 등록하지 않게 합니다. */
internal fun MutableMap<PluginTask, PluginTask.State>.updateTaskState(
    task: PluginTask, update: (PluginTask.State) -> PluginTask.State,
): Boolean = synchronized(this) {
    // ponytail: 대기열별 짧은 상태 갱신만 잠급니다. 높은 동시성이 필요해지면 작업별 잠금으로 변경합니다.
    val previous = this[task] ?: return@synchronized false
    val updated = update(previous)
    // 상태가 변하지 않으면 SnapshotStateMap 쓰기를 생략해 불필요한 백업·재구성을 막습니다.
    if (updated === previous || updated == previous) return@synchronized false
    mutateStateMap { this[task] = updated }
    true
}

/** 콜백의 상태 갱신과 같은 잠금으로 작업을 제거하고, 동등성·해시가 깨진 항목도 맵 재구성으로 확실히 제거합니다. */
internal fun MutableMap<PluginTask, PluginTask.State>.removeTaskState(task: PluginTask): PluginTask.State? =
    synchronized(this) {
        mutateStateMap {
            val removed = remove(task)
            val byId = keys.filter { it.id == task.id }.mapNotNull { remove(it) }.firstOrNull()
            // NaN 등 비대칭 equals/hashCode로 일반 remove가 실패한 키가 남아 있으면 맵을 재구성해 제거합니다.
            val stuck = entries.filter { it.key === task || it.key == task || it.key.id == task.id }
            if (stuck.isNotEmpty()) {
                val fallback = stuck.first().value
                val remaining = entries
                    .filterNot { it.key === task || it.key == task || it.key.id == task.id }
                    .map { it.key to it.value }
                clear()
                remaining.forEach { (key, value) -> put(key, value) }
                removed ?: byId ?: fallback
            } else {
                removed ?: byId
            }
        }
    }

/** 다수 작업과 게시물 키를 한 번의 잠금·스냅샷에서 일괄 제거합니다. */
internal fun MutableMap<PluginTask, PluginTask.State>.removeTaskStates(
    tasks: Collection<PluginTask>,
    postKeys: Set<String> = emptySet(),
): Int {
    if (tasks.isEmpty() && postKeys.isEmpty()) return 0
    val targetIds = tasks.mapTo(HashSet(tasks.size * 2)) { it.id }
    val targetRefs = java.util.IdentityHashMap<PluginTask, Boolean>(tasks.size * 2).apply {
        tasks.forEach { put(it, true) }
    }
    /** 참조·동등성·작업 ID·게시물 키 중 하나라도 일치하면 삭제 대상으로 판별합니다. */
    fun matches(candidate: PluginTask): Boolean =
        targetRefs.containsKey(candidate) ||
            candidate.id in targetIds ||
            (postKeys.isNotEmpty() && QueueMedia.postKey(candidate) in postKeys)

    return synchronized(this) {
        mutateStateMap {
            val before = size
            val matchedKeys = keys.filter(::matches)
            matchedKeys.forEach { remove(it) }
            // 일반 remove로 지워지지 않은 키(비대칭 equals/hashCode 등)가 남아 있으면 맵을 재구성해 완전히 제거합니다.
            if (keys.any(::matches)) {
                val remaining = entries.filterNot { matches(it.key) }.map { it.key to it.value }
                clear()
                remaining.forEach { (key, value) -> put(key, value) }
            }
            (before - size).coerceAtLeast(0)
        }
    }
}

/** 조건에 일치하는 대기열 항목을 일반 remove에 의존하지 않고 맵 재구성으로 강제 제거합니다. */
internal fun MutableMap<PluginTask, PluginTask.State>.forceRemoveTaskStates(
    predicate: (PluginTask, PluginTask.State) -> Boolean,
): Int = synchronized(this) {
    mutateStateMap {
        val before = size
        val remaining = entries.filterNot { (key, value) -> predicate(key, value) }.map { it.key to it.value }
        if (remaining.size == before) return@mutateStateMap 0
        clear()
        remaining.forEach { (key, value) -> put(key, value) }
        (before - size).coerceAtLeast(0)
    }
}
