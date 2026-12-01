package com.plugin.compatibility

import android.database.sqlite.SQLiteDatabase
import com.junkfood.seal.App
import com.junkfood.seal.database.objects.DownloadedVideoInfo
import com.junkfood.seal.util.DatabaseUtil
import com.junkfood.seal.util.ToastUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.plugin.runtime.pluginQueue

/**
 * 플러그인 전용 데이터베이스 보조 유틸리티입니다.
 * 원본 DatabaseUtil 및 VideoInfoDao의 수정을 방지하고 필요한 작업을 처리합니다.
 */
object PluginDatabaseUtil {
    private const val DATABASE_NAME = "app_database"

    /** 원본 SQLite 데이터베이스를 열어 직접 쿼리를 실행할 때 사용합니다. */
    private fun getWritableDatabase(): SQLiteDatabase {
        return SQLiteDatabase.openDatabase(
            TemporarySession.databasePath(),
            null,
            SQLiteDatabase.OPEN_READWRITE
        )
    }

    /** 원본 DAO 초기화를 보장하고 현재 활성 저장소의 VideoInfoDao를 반환합니다. */
    private fun activeDaoOrNull(): com.junkfood.seal.database.VideoInfoDao? {
        if (TemporarySession.normalDao == null) DatabaseUtil.getDownloadHistoryFlow()
        return runCatching { TemporarySession.dao() }.getOrNull()
    }

    /** 이력을 즉시 저장하고 메타데이터를 MMKV에 보관합니다. */
    suspend fun insertInfoImmediately(info: DownloadedVideoInfo) = withContext(Dispatchers.IO) {
        val dao = activeDaoOrNull()
        if (dao != null) {
            // Room DAO의 suspend 삽입을 직접 호출해 건당 전체 이력(5,000+행) 재조회를 없앱니다.
            dao.insertInfoDistinctByPath(info)
            return@withContext
        }
        DatabaseUtil.insertInfo(info)
        // 원본 삽입은 별도 코루틴이므로 이력이 실제 표시될 때까지 기다립니다.
        kotlinx.coroutines.withTimeout(10_000) {
            DatabaseUtil.getDownloadHistoryFlow().first { items -> items.any { it.videoPath == info.videoPath } }
        }
        Unit
    }

    /** 대량 외부 파일 이력을 청크 단위 단일 트랜잭션으로 일괄 삽입합니다. */
    suspend fun insertAllImmediately(infoList: List<DownloadedVideoInfo>) = withContext(Dispatchers.IO) {
        if (infoList.isEmpty()) return@withContext
        val dao = activeDaoOrNull()
        if (dao != null) {
            infoList.chunked(500).forEach { dao.insertAll(it) }
            return@withContext
        }
        infoList.forEach { insertInfoImmediately(it) }
    }

    /** 파일 이동 시 이력 경로를 변경하고 메타데이터 키를 갱신합니다. */
    suspend fun updateMediaPath(oldPath: String, newPath: String) = withContext(Dispatchers.IO) {
        if (oldPath.isBlank() || newPath.isBlank() || oldPath == newPath) return@withContext
        getWritableDatabase().use { db ->
                db.execSQL(
                    "UPDATE DownloadedVideoInfo SET videoPath = ?, thumbnailUrl = CASE WHEN thumbnailUrl = ? THEN ? ELSE thumbnailUrl END, videoUrl = CASE WHEN videoUrl = ? THEN ? ELSE videoUrl END WHERE videoPath = ?",
                    arrayOf(newPath, oldPath, newPath, oldPath, newPath, oldPath)
                )
        }
        PluginMediaMetadataStore.updatePath(oldPath, newPath)
        // 파일 경로 비교(canonicalFile)는 IO 스레드에서 먼저 걸러 메인 스레드의 대량 순회와 지연을 없앱니다.
        val queue = (org.koin.core.context.GlobalContext.getOrNull()?.getOrNull<com.junkfood.seal.download.DownloaderV2>()
            as? com.plugin.runtime.PluginDownloaderV2)?.queue ?: return@withContext
        val snapshot = queue.getTaskStateMap().toMap()
        val matched = snapshot.entries.mapNotNull { (task, state) ->
            val relocated = QueueMedia.relocate(state, oldPath, newPath)
            if (relocated !== state) task else null
        }
        if (matched.isEmpty()) return@withContext
        withContext(Dispatchers.Main.immediate) {
            matched.forEach { task ->
                queue.getTaskStateMap().updateTaskState(task) { QueueMedia.relocate(it, oldPath, newPath) }
            }
        }
    }

    /** 백업 이력을 이동된 파일에 연결하며 같은 파일의 임시 외부 이력만 원자적으로 합칩니다. */
    suspend fun reconnectMediaPath(oldPath: String, newPath: String) = reconnectMediaPaths(listOf(oldPath to newPath))

    /** 여러 파일의 이력 경로 재연결을 단일 SQLite 트랜잭션과 메타데이터 배치로 처리합니다. */
    suspend fun reconnectMediaPaths(pairs: List<Pair<String, String>>) = withContext(Dispatchers.IO) {
        val valid = pairs.filter { (oldPath, newPath) -> oldPath.isNotBlank() && newPath.isNotBlank() && oldPath != newPath }
        if (valid.isEmpty()) return@withContext
        getWritableDatabase().use { db ->
            db.beginTransaction()
            try {
                for ((oldPath, newPath) in valid) {
                    db.execSQL("DELETE FROM DownloadedVideoInfo WHERE videoPath = ? AND extractor = 'External'",
                        arrayOf(newPath))
                    db.execSQL("UPDATE DownloadedVideoInfo SET videoPath = ?, thumbnailUrl = CASE WHEN thumbnailUrl = ? THEN ? ELSE thumbnailUrl END WHERE videoPath = ?",
                        arrayOf(newPath, oldPath, newPath, oldPath))
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        PluginMediaMetadataStore.inBatch {
            valid.forEach { (oldPath, newPath) -> PluginMediaMetadataStore.updatePath(oldPath, newPath) }
        }
    }

    /** 경로로 이력 레코드와 메타데이터를 삭제합니다. */
    suspend fun deleteInfoByPath(path: String, removedFromStorage: Boolean = false) = withContext(Dispatchers.IO) {
        if (path.isBlank()) return@withContext
        runCatching {
            getWritableDatabase().use { db ->
                db.execSQL("DELETE FROM DownloadedVideoInfo WHERE videoPath = ?", arrayOf(path))
            }
        }
        PluginMediaMetadataStore.delete(path)
        if (removedFromStorage) removeCompletedPaths(listOf(path))
    }

    /** 파일 삭제만 대기열에 반영하고 대량 삭제 시 대기열을 한 번만 순회합니다. */
    private fun removeCompletedPaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        // 삭제 직후 완료 대기열의 경로도 제거해 앱 재시작 전 빈 페이지가 남지 않게 합니다.
        runCatching {
            val pathSet = paths.toSet()
            val queue = org.koin.core.context.GlobalContext.get().get<com.junkfood.seal.download.DownloaderV2>().pluginQueue()
            queue.getTaskStateMap().toMap().forEach { (task, currentState) ->
                val completed = currentState.downloadState as? com.plugin.queue.PluginTask.DownloadState.Completed ?: return@forEach
                val matched = completed.filePaths.any { candidate ->
                    candidate in pathSet || pathSet.any { MediaRules.sameFilePath(candidate, it) }
                }
                if (!matched) return@forEach
                queue.getTaskStateMap().updateTaskState(task) { state ->
                    val latest = state.downloadState as? com.plugin.queue.PluginTask.DownloadState.Completed
                    if (latest == null) state else {
                        val remaining = latest.filePaths.filterNot { candidate ->
                            candidate in pathSet || pathSet.any { MediaRules.sameFilePath(candidate, it) }
                        }
                        if (remaining.size == latest.filePaths.size) state
                        else state.copy(downloadState = com.plugin.queue.PluginTask.DownloadState.Completed(
                            remaining.firstOrNull(), remaining, remaining.isEmpty()))
                    }
                }
            }
        }
    }

    /** 전체 다운로드 이력 목록을 조회합니다. */
    suspend fun getDownloadHistory(): List<DownloadedVideoInfo> = withContext(Dispatchers.IO) {
        activeDaoOrNull()?.getDownloadHistory() ?: DatabaseUtil.getDownloadHistoryFlow().first()
    }

    /** 보이는 게시물의 경로만 조회하여 카드마다 전체 이력 객체를 만들지 않습니다. */
    suspend fun getDownloadHistory(paths: Collection<String>): List<DownloadedVideoInfo> = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext emptyList()
        val dao = activeDaoOrNull() ?: run {
            DatabaseUtil.getDownloadHistoryFlow()
            TemporarySession.dao()
        }
        paths.distinct().mapNotNull { dao.getInfoByPath(it) }
    }

    /** 소셜 게시글 전체 이동 시 전체 이력 대신 해당 추출기의 경로·URL만 가볍게 조회합니다. */
    suspend fun getSocialPostPaths(extractor: String, postIdentity: String): List<String> = withContext(Dispatchers.IO) {
        if (extractor.isBlank() || postIdentity.isBlank()) return@withContext emptyList()
        runCatching {
            val matched = mutableListOf<String>()
            SQLiteDatabase.openDatabase(TemporarySession.databasePath(), null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT videoPath, videoUrl FROM DownloadedVideoInfo WHERE LOWER(extractor) = LOWER(?)", arrayOf(extractor)).use { cursor ->
                    while (cursor.moveToNext()) {
                        val videoPath = cursor.getString(0).orEmpty()
                        val videoUrl = cursor.getString(1).orEmpty()
                        if (videoUrl.isNotBlank() && MediaRules.identity(videoUrl.substringBefore('#')) == postIdentity) {
                            matched.add(videoPath)
                        }
                    }
                }
            }
            matched.distinct().sortedBy { PluginMediaMetadataStore.get(it)?.postPageIndex ?: 0 }
        }.getOrElse { emptyList() }
    }

    /** 파일 삭제 실패 시 DB 이력을 보존하며 안전하게 이력을 삭제합니다. */
    suspend fun deleteInfoListSafe(infoList: List<DownloadedVideoInfo>, deleteFile: Boolean = false) = withContext(Dispatchers.IO) {
        val removable = if (!deleteFile) infoList else infoList.filter { info ->
            CompatibilityFiles.deleteFile(info.videoPath).onFailure {
                ToastUtil.makeToastSuspend(App.context.getString(com.junkfood.seal.R.string.loc_file_delete_failed))
            }.isSuccess
        }
        if (removable.isEmpty()) return@withContext
        DatabaseUtil.deleteInfoList(removable)
        PluginMediaMetadataStore.inBatch {
            removable.forEach { PluginMediaMetadataStore.delete(it.videoPath) }
        }
        if (deleteFile) removeCompletedPaths(removable.map { it.videoPath })
    }
}

