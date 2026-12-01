package com.plugin.queue

import androidx.compose.runtime.snapshots.SnapshotStateMap

/** 플러그인 엔진과 미리보기가 사용하는 전용 작업 API입니다. */
interface PluginTaskDownloader {
    /** 전용 작업과 상태를 보관하는 대기열을 반환합니다. */
    fun getTaskStateMap(): SnapshotStateMap<PluginTask, PluginTask.State>

    /** 작업을 취소합니다. */
    fun cancel(task: PluginTask): Boolean

    /** 알림에서 전달된 작업 ID를 취소합니다. */
    fun cancel(taskId: String): Boolean =
        getTaskStateMap().keys.find { it.id == taskId }?.let { cancel(it) } ?: false

    /** 취소 또는 실패한 작업을 다시 시작합니다. */
    fun restart(task: PluginTask)

    /** 정보 조회가 필요한 작업을 등록합니다. */
    fun enqueue(task: PluginTask)

    /** 조회된 정보와 함께 작업을 등록합니다. */
    fun enqueue(task: PluginTask, state: PluginTask.State)

    /** 호출자가 중단한 작업을 대기열에서 제거합니다. */
    fun remove(task: PluginTask): Boolean

    /** 다수 작업과 게시물 키를 한 번에 제거합니다. */
    fun removeBatch(tasks: Collection<PluginTask>, postKeys: Set<String> = emptySet()): Int =
        tasks.count { remove(it) }

    /** 파일 삭제 실패·키 불일치를 무시하고 메모리와 백업에서 대기열 데이터를 강제로 제거합니다. */
    fun forceRemove(
        tasks: Collection<PluginTask> = emptyList(),
        postKeys: Set<String> = emptySet(),
        predicate: ((PluginTask, PluginTask.State) -> Boolean)? = null,
    ): Int = removeBatch(tasks, postKeys)

    /** 다운로드 이력 DB에 남아 있는 완료 항목 중 대기열에 없는 항목을 일괄 복구합니다. */
    suspend fun restoreFromHistory(): Int = 0
}
