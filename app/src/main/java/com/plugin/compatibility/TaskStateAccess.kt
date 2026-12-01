package com.plugin.compatibility

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.plugin.queue.PluginTask

import kotlinx.coroutines.CancellationException

/** Compose 스냅샷 맵은 백그라운드 변경도 즉시 관찰되도록 쓰기 스냅샷 안에서 갱신합니다. */
private inline fun <T> MutableMap<PluginTask, PluginTask.State>.mutateStateMap(crossinline block: () -> T): T =
    if (this is SnapshotStateMap<*, *>) Snapshot.withMutableSnapshot { block() } else block()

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

/** 콜백의 상태 갱신과 같은 잠금으로 작업을 제거하고 동등성 불일치 시 작업 ID로 보완 제거합니다. */
internal fun MutableMap<PluginTask, PluginTask.State>.removeTaskState(task: PluginTask): PluginTask.State? =
    synchronized(this) {
        mutateStateMap {
            remove(task) ?: keys.filter { it.id == task.id }.mapNotNull { remove(it) }.firstOrNull()
        }
    }
