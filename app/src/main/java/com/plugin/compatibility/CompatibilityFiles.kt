package com.plugin.compatibility

import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.annotation.CheckResult
import androidx.documentfile.provider.DocumentFile
import com.junkfood.seal.App.Companion.context
import com.junkfood.seal.R
import java.io.File
import com.plugin.runtime.pluginQueue

/** 기존 파일 API의 삭제 검증·SAF 보존 동작을 항상 제공합니다. */
object CompatibilityFiles {
    /** 전체 쿠키와 프로필 쿠키의 경로를 분리해 병렬 요청 충돌을 막습니다. */
    fun cookiesFile(owner: android.content.Context, profileId: Int): File =
        File(owner.cacheDir, if (profileId < 0) "cookies.txt" else "cookies-$profileId.txt")

    /** 삭제 성공 후에만 같은 파일의 완료 대기열 항목을 파일 없음으로 표시합니다. */
    fun deleteFile(path: String): Result<Unit> = runCatching {
        // 런타임 연결 실패를 파일 삭제 전에 확인해 파일만 사라진 실패 결과를 만들지 않습니다.
        val queue = org.koin.core.context.GlobalContext.get().get<com.junkfood.seal.download.DownloaderV2>().pluginQueue()
        val uri = Uri.parse(path)
        val deleted = if (uri.scheme == "content") {
            val document = DocumentFile.fromSingleUri(context, uri)
            document != null && (!document.exists() || document.delete())
        } else {
            val file = if (uri.scheme == "file") File(java.net.URI(path)) else File(path)
            !file.exists() || file.delete()
        }
        check(deleted) { context.getString(R.string.loc_file_delete_failed) }
        queue.removeCompletedFile(path)
    }

    @CheckResult
    /** 폴더 구조를 유지하며 SAF로 복사하고 모든 파일 검증이 성공한 경우에만 임시 원본을 정리합니다. */
    fun moveFilesToSdcard(tempPath: File, sdcardUri: String): Result<List<String>> {
        val uriList = mutableListOf<String>()
        val transferred = mutableListOf<File>()
        val res =
            tempPath.runCatching {
                walkTopDown().onFail { _, error -> throw error }.forEach {
                    if (it.isDirectory || it.name.endsWith(".part")) return@forEach
                    val expectedLength = it.length()
                    val modified = it.lastModified()
                    check(it.isFile && expectedLength > 0) { "옮길 파일이 비어 있거나 읽을 수 없습니다." }
                    var parent =
                        androidx.documentfile.provider.DocumentFile.fromTreeUri(
                            context,
                            Uri.parse(sdcardUri),
                        ) ?: error(com.junkfood.seal.App.context.getString(R.string.loc_storage_unavailable))
                    val relativeParent = it.parentFile!!.relativeTo(tempPath).path
                    if (relativeParent.isNotEmpty())
                        relativeParent.split(File.separatorChar).forEach { name ->
                            parent =
                                parent.findFile(name)?.also { folder -> check(folder.isDirectory) }
                                    ?: parent.createDirectory(name)
                                    ?: error(com.junkfood.seal.App.context.getString(R.string.loc_subfolder_create_failed))
                        }
                    check(parent.findFile(it.name) == null) { com.junkfood.seal.App.context.getString(R.string.loc_storage_name_conflict, it.name) }
                    val mimeType =
                        MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.extension) ?: "*/*"

                    val destUri =
                        DocumentsContract.createDocument(
                            context.contentResolver,
                            parent.uri,
                            mimeType,
                            ".seal-${it.name}.part",
                        ) ?: error(com.junkfood.seal.App.context.getString(R.string.loc_storage_file_create_failed))

                    val resolver = context.contentResolver
                    val finalUri = try {
                        it.inputStream().use { input ->
                            val output = resolver.openOutputStream(destUri)
                                ?: error(context.getString(R.string.loc_storage_file_open_failed))
                            output.use { stream ->
                                check(input.copyTo(stream) == expectedLength) { context.getString(R.string.loc_storage_size_verify_failed) }
                            }
                        }
                        check(DocumentFile.fromSingleUri(context, destUri)?.length() == expectedLength &&
                            it.length() == expectedLength && it.lastModified() == modified) {
                            context.getString(R.string.loc_storage_size_mismatch)
                        }
                        // 단일 문서는 renameTo를 지원하지 않으며 공급자가 이름 변경 후 새 URI를 줄 수 있습니다.
                        check(parent.findFile(it.name) == null) { context.getString(R.string.loc_storage_name_conflict, it.name) }
                        DocumentsContract.renameDocument(resolver, destUri, it.name)
                            ?: error(context.getString(R.string.loc_storage_rename_failed))
                    } catch (failure: Exception) {
                        // 이번 복사에서 만든 임시 문서만 정리하고 로컬 원본과 최초 오류를 유지합니다.
                        runCatching { DocumentsContract.deleteDocument(resolver, destUri) }
                            .onFailure(failure::addSuppressed)
                        throw failure
                    }
                    uriList.add(finalUri.toString())
                    transferred.add(it)
                }
                check(uriList.isNotEmpty()) { "SD 카드로 옮길 완료 파일이 없습니다." }
                uriList
            }
        if (res.isSuccess) {
            // 진행 중인 .part와 탐색 후 추가된 파일은 남기고 비어 있는 폴더만 제거합니다.
            transferred.forEach { it.delete() }
            tempPath.walkBottomUp().filter { it.isDirectory }.forEach { it.delete() }
        }
        return res
    }

}
