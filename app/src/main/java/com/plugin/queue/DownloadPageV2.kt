package com.plugin.queue

import com.plugin.compatibility.PluginPreferences
import com.plugin.compatibility.sortMedia
import com.plugin.compatibility.AiMediaFilter
import com.plugin.compatibility.PluginMediaMetadataStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.plugin.compatibility.refreshCompletedFiles

import com.junkfood.seal.ui.page.downloadv2.*
import com.plugin.compatibility.PostMediaViewer
import android.content.Intent
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.junkfood.seal.R
import com.junkfood.seal.download.DownloaderV2
import com.plugin.runtime.pluginQueue
import com.plugin.compatibility.QueueMedia
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.TextButton
import com.plugin.queue.PluginTask as Task
import com.plugin.queue.PluginTask.DownloadState.Canceled
import com.plugin.queue.PluginTask.DownloadState.Completed
import com.plugin.queue.PluginTask.DownloadState.Error
import com.plugin.queue.PluginTask.DownloadState.FetchingInfo
import com.plugin.queue.PluginTask.DownloadState.Idle
import com.plugin.queue.PluginTask.DownloadState.ReadyWithInfo
import com.plugin.queue.PluginTask.DownloadState.Running
import com.junkfood.seal.ui.common.HapticFeedback.slightHapticFeedback
import com.junkfood.seal.ui.common.LocalDarkTheme
import com.junkfood.seal.ui.common.LocalFixedColorRoles
import com.junkfood.seal.ui.common.LocalWindowWidthState
import com.junkfood.seal.ui.component.SealModalBottomSheet
import com.junkfood.seal.ui.component.SelectionGroupDefaults
import com.junkfood.seal.ui.component.SelectionGroupItem
import com.junkfood.seal.ui.component.SelectionGroupRow
import com.junkfood.seal.ui.page.downloadv2.configure.DownloadDialogViewModel.Action
import com.junkfood.seal.ui.svg.DynamicColorImageVectors
import com.junkfood.seal.ui.svg.drawablevectors.download
import com.junkfood.seal.util.FileUtil
import com.plugin.compatibility.DownloadErrorReportDialog
import com.plugin.compatibility.downloadErrorReport
import com.junkfood.seal.util.makeToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private const val TAG = "DownloadPageV2"

/** 대기열 화면의 필터·정렬·유형별 집계 결과를 UI 스레드 밖에서 한 번에 전달합니다. */
private data class QueueProjection(
    val filteredMap: Map<Task, Task.State> = emptyMap(),
    val sortedTasks: List<Pair<Task, Task.State>> = emptyList(),
    val videoCount: Int = 0,
    val imageCount: Int = 0,
    val audioCount: Int = 0,
)

/** Filter의 대기열 표시와 사용자 동작을 처리합니다. */
enum class Filter {
    All, Downloading, Canceled, Finished, Deleted;

    /** label의 대기열 표시와 사용자 동작을 처리합니다. */
    @Composable
    fun label(): String = stringResource(when (this) {
        All -> R.string.all
        Downloading -> R.string.status_downloading
        Canceled -> R.string.status_canceled
        Finished -> R.string.status_completed
        Deleted -> R.string.loc_deleted
    })

    /** predict의 대기열 표시와 사용자 동작을 처리합니다. */
    fun predict(entry: Pair<Task, Task.State>): Boolean = when (this) {
        All -> true
        Downloading -> entry.second.downloadState.let { it is FetchingInfo || it == Idle || it == ReadyWithInfo || it is Running }
        Canceled -> entry.second.downloadState.let { it is Error || it is Task.DownloadState.Canceled }
        Finished -> (entry.second.downloadState as? Completed)?.missing == false
        Deleted -> (entry.second.downloadState as? Completed)?.missing == true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
/** EnhancedDownloadPageV2의 대기열 표시와 사용자 동작을 처리합니다. */
fun EnhancedDownloadPageV2(
    modifier: Modifier = Modifier,
    onMenuOpen: (() -> Unit) = {},
    dialogViewModel: com.plugin.runtime.PluginDownloadDialogViewModel,
    downloader: DownloaderV2 = koinInject(),
) {
    val queue = downloader.pluginQueue()
    val view = LocalView.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    var errorReport by remember { mutableStateOf<String?>(null) }
    errorReport?.let { report -> DownloadErrorReportDialog(report) { errorReport = null } }
    var openedPost by remember { mutableStateOf<Pair<List<String>, String?>?>(null) }
    openedPost?.let { (paths, initial) -> PostMediaViewer(paths, initial) { openedPost = null } }
    var wallpaperPages by remember { mutableStateOf<List<com.plugin.ui.WallpaperPageItem>?>(null) }
    wallpaperPages?.let { pages ->
        com.plugin.ui.WallpaperPreviewDialog(pages) { wallpaperPages = null }
    }
    /** 단일·선택·전체 삭제를 하나의 IO 작업과 단일 스냅샷 일괄 제거로 처리합니다. */
    fun deleteCards(cards: List<Task>, deleteFiles: Boolean) {
        if (cards.isEmpty()) return
        val snapshot = queue.getTaskStateMap().toMap()
        val postKeys = cards.mapTo(HashSet()) { QueueMedia.postKey(it) }
        val members = LinkedHashSet<Task>()
        cards.forEach { card -> members.addAll(QueueMedia.deletionTargets(card, snapshot)) }
        scope.launch(Dispatchers.IO) {
            val removable = ArrayList<Task>(members.size)
            val failedPosts = HashSet<String>()
            var fileDeleteFailed = false
            members.forEach { member ->
                val completed = snapshot[member]?.downloadState as? Completed
                runCatching { queue.cancel(member) }
                if (deleteFiles && completed != null && !completed.missing) {
                    val results = completed.filePaths.map { path ->
                        com.plugin.compatibility.CompatibilityFiles.deleteFile(path).onSuccess {
                            com.plugin.compatibility.PluginDatabaseUtil.deleteInfoByPath(path, removedFromStorage = true)
                        }
                    }
                    if (results.any { it.isFailure }) {
                        fileDeleteFailed = true
                        failedPosts.add(QueueMedia.postKey(member))
                        return@forEach
                    }
                }
                if (completed?.missing == true) completed.filePaths.forEach { path ->
                    runCatching { com.plugin.compatibility.PluginDatabaseUtil.deleteInfoByPath(path, removedFromStorage = true) }
                }
                removable.add(member)
            }
            if (fileDeleteFailed) context.makeToast(R.string.loc_file_delete_failed)
            val removablePostKeys = postKeys.filterNotTo(HashSet()) { it in failedPosts }
            queue.removeBatch(removable, removablePostKeys)
        }
    }
    /** 파일 삭제 결과와 무관하게 대기열 메모리·백업 데이터를 강제로 제거합니다. */
    fun forceDeleteCards(cards: List<Task>, canceledOnly: Boolean) {
        val postKeys = cards.mapTo(HashSet()) { QueueMedia.postKey(it) }
        scope.launch(Dispatchers.IO) {
            val removed = queue.forceRemove(
                tasks = cards,
                postKeys = postKeys,
                predicate = if (canceledOnly) ({ _, state ->
                    state.downloadState is Error || state.downloadState is Canceled
                }) else null,
            )
            com.junkfood.seal.util.ToastUtil.makeToastSuspend("강제 삭제 완료: ${removed}개 항목 제거")
        }
    }
    DownloadPageImplV2(
        modifier = modifier,
        taskDownloadStateMap = queue.getTaskStateMap(),
        downloadCallback = {
            view.slightHapticFeedback()
            dialogViewModel.postAction(Action.ShowSheet())
        },
        onMenuOpen = onMenuOpen,
        onRefreshPost = { task, members ->
            try { kotlinx.coroutines.withContext(Dispatchers.IO) { queue.refreshCompletedFiles(QueueMedia.postKey(task), members) } }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (failure: Exception) { android.util.Log.w("DownloadPageV2", "표시 중인 파일 확인 실패", failure) }
        },
        onDeleteBatch = { cards, removeFiles ->
            view.slightHapticFeedback()
            deleteCards(cards, removeFiles)
        },
        onForceDelete = { cards, canceledOnly ->
            view.slightHapticFeedback()
            forceDeleteCards(cards, canceledOnly)
        },
        onRestoreHistory = {
            view.slightHapticFeedback()
            scope.launch(Dispatchers.IO) {
                val restored = queue.restoreFromHistory()
                com.junkfood.seal.util.ToastUtil.makeToastSuspend(
                    if (restored > 0) "이력에서 ${restored}개 항목을 복구했습니다."
                    else "복구할 완료 이력이 없습니다."
                )
            }
        },
    ) { task, action ->
        view.slightHapticFeedback()
        when (action) {
            UiAction.Cancel -> QueueMedia.members(task, queue.getTaskStateMap().toMap()).forEach { queue.cancel(it) }
            UiAction.Delete -> deleteCards(listOf(task), deleteFiles = false)
            UiAction.DeleteFiles -> deleteCards(listOf(task), deleteFiles = true)
            UiAction.Resume -> QueueMedia.members(task, queue.getTaskStateMap().toMap()).filter {
                queue.getTaskStateMap()[it]?.downloadState is Task.DownloadState.Restartable
            }.forEach { queue.restart(it) }
            is UiAction.ShowErrorReport -> {
                errorReport = downloadErrorReport(action.throwable, task.url, action.detail)
            }
            UiAction.CopyVideoURL -> {
                clipboardManager.setText(AnnotatedString(task.url))
                context.makeToast(R.string.link_copied)
            }
            is UiAction.OpenFile -> {
                val paths = QueueMedia.completedPages(task, queue.getTaskStateMap().toMap())
                if (task.preferences.extractAudio) FileUtil.openFile(action.filePath ?: paths.firstOrNull().orEmpty()) { context.makeToast(R.string.file_unavailable) }
                else if (paths.isNotEmpty()) openedPost = paths to action.filePath
                else context.makeToast(R.string.file_unavailable)
            }
            is UiAction.OpenThumbnailURL -> {
                uriHandler.openUri(action.url)
            }
            is UiAction.OpenVideoURL -> {
                uriHandler.openUri(action.url)
            }
            is UiAction.ShareFile -> {
                val shareTitle = context.getString(R.string.share)
                FileUtil.createIntentForSharingFile(action.filePath)?.let {
                    context.startActivity(Intent.createChooser(it, shareTitle))
                }
            }
            is UiAction.OpenWallpaper -> {
                val completed = QueueMedia.completedPages(task, queue.getTaskStateMap().toMap())
                val vState = queue.getTaskStateMap()[task]?.viewState
                val targetList = if (completed.isNotEmpty()) {
                    completed.mapIndexed { idx, p -> com.plugin.ui.WallpaperPageItem(p, idx) }
                } else if (!action.filePath.isNullOrBlank()) {
                    listOf(com.plugin.ui.WallpaperPageItem(action.filePath, 0))
                } else if (!vState?.thumbnailUrl.isNullOrBlank()) {
                    listOf(com.plugin.ui.WallpaperPageItem(vState!!.thumbnailUrl, 0))
                } else emptyList()
                if (targetList.isNotEmpty()) {
                    wallpaperPages = targetList
                } else {
                    context.makeToast(R.string.loc_wallpaper_failed)
                }
            }
            is UiAction.OpenInstagram -> {
                com.plugin.compatibility.WallpaperHelper.openInstagramUrl(context, action.url)
            }
        }
    }

}

@Composable
/** PaddingValues의 대기열 표시와 사용자 동작을 처리합니다. */
private operator fun PaddingValues.plus(other: PaddingValues): PaddingValues {
    val layoutDirection = LocalLayoutDirection.current
    return PaddingValues(
        top = calculateTopPadding() + other.calculateTopPadding(),
        bottom = calculateBottomPadding() + other.calculateBottomPadding(),
        start =
            calculateStartPadding(layoutDirection) + other.calculateStartPadding(layoutDirection),
        end = calculateEndPadding(layoutDirection) + other.calculateEndPadding(layoutDirection),
    )
}

private const val HeaderSpacingDp = 28

/** DownloadPageImplV2의 대기열 표시와 사용자 동작을 처리합니다. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DownloadPageImplV2(
    modifier: Modifier = Modifier,
    taskDownloadStateMap: SnapshotStateMap<Task, Task.State>,
    downloadCallback: () -> Unit = {},
    onMenuOpen: (() -> Unit) = {},
    onRefreshPost: suspend (Task, List<Task>?) -> Unit = { _, _ -> },
    onDeleteBatch: ((List<Task>, Boolean) -> Unit)? = null,
    onForceDelete: ((List<Task>, Boolean) -> Unit)? = null,
    onRestoreHistory: (() -> Unit)? = null,
    onActionPost: (Task, UiAction) -> Unit,
) {
    var sortByName by rememberSaveable { mutableStateOf(PluginPreferences.queueSortByName) }
    var activeFilter by remember { mutableStateOf(Filter.All) }
    var aiOnly by rememberSaveable { mutableStateOf(false) }
    val pendingAi by AiMediaFilter.pending.collectAsStateWithLifecycle()
    val metadataRevision by PluginMediaMetadataStore.revision.collectAsStateWithLifecycle()
    val selectedIds = remember { mutableStateListOf<String>() }
    val selectedIdSet by remember(selectedIds) { derivedStateOf { selectedIds.toSet() } }
    var selecting by remember { mutableStateOf(false) }
    var deletionTargets by remember { mutableStateOf<List<Task>>(emptyList()) }
    var deleteFiles by remember { mutableStateOf(false) }
    var confirmForceClearCanceled by remember { mutableStateOf(false) }
    var incrementalLoading by rememberSaveable { mutableStateOf(PluginPreferences.queueIncrementalLoading) }
    var visibleCount by remember(activeFilter, sortByName, incrementalLoading, aiOnly) { mutableIntStateOf(5) }
    var groupedSnapshot by remember(taskDownloadStateMap) {
        mutableStateOf(QueueMedia.Snapshot())
    }
    // 진행률 변경 시 전체 묶음 계산은 UI 스레드 밖에서 하고 중간 프레임은 합쳐 이전 계산은 취소합니다.
    LaunchedEffect(taskDownloadStateMap) {
        snapshotFlow { taskDownloadStateMap.toMap() }.conflate().collectLatest { snapshot ->
            groupedSnapshot = kotlinx.coroutines.withContext(Dispatchers.Default) {
                val context = kotlinx.coroutines.currentCoroutineContext()
                QueueMedia.snapshot(snapshot) { context.ensureActive() }
            }
        }
    }
    // 필터·정렬·상단 미디어 개수 집계를 UI 스레드 밖에서 한 번에 계산해 수천 건 대기열 스크롤 끊김을 없앱니다.
    val queueProjection by produceState(
        QueueProjection(),
        groupedSnapshot.states,
        listOf(activeFilter, aiOnly, pendingAi, metadataRevision, sortByName),
    ) {
        value = kotlinx.coroutines.withContext(Dispatchers.Default) {
            val filtered = LinkedHashMap<Task, Task.State>()
            var videos = 0
            var images = 0
            var audios = 0
            for ((task, state) in groupedSnapshot.states) {
                if (!activeFilter.predict(task to state)) continue
                if (aiOnly && !AiMediaFilter.matches((state.downloadState as? Completed)?.filePaths.orEmpty(), pendingAi)) continue
                filtered[task] = state
                if (task.preferences.extractAudio) audios += state.viewState.mediaCount
                else videos += state.viewState.videoCount
                images += state.viewState.imageCount
            }
            val sorted = filtered.entries
                .map { it.key to it.value }
                .sortMedia(sortByName, { it.first.timeCreated }, { it.second.viewState.title.ifBlank { it.first.url } })
            QueueProjection(filtered, sorted, videos, images, audios)
        }
    }
    val filteredMap = queueProjection.filteredMap
    val sortedTasks = queueProjection.sortedTasks
    val visibleTasks = remember(sortedTasks, incrementalLoading, visibleCount) {
        if (!incrementalLoading || sortedTasks.size <= visibleCount) sortedTasks
        else sortedTasks.subList(0, visibleCount)
    }
    // 화면이 열린 동안 이미 파일 존재를 확인한 완료 카드는 재스크롤마다 반복 검사하지 않습니다.
    val verifiedCompleted = remember(taskDownloadStateMap) { HashSet<Pair<String, Completed>>() }
    val collectMetadata = com.plugin.PluginState.isEnabled(com.plugin.PluginId.POST_INFO) ||
        com.plugin.PluginState.isEnabled(com.plugin.PluginId.ACCOUNTS)
    val collectedMetadataIds = remember { HashSet<String>() }
    LaunchedEffect(visibleTasks, collectMetadata) {
        if (collectMetadata) kotlinx.coroutines.withContext(Dispatchers.IO) {
            for ((task, state) in visibleTasks) {
                val info = state.videoInfo ?: continue
                if (collectedMetadataIds.add(task.id)) {
                    com.plugin.compatibility.SocialPostMetadataStore.collectVideoInfo(info, task.url)
                }
            }
        }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var selectedTask by remember { mutableStateOf<Task?>(null) }
    val view = LocalView.current

    /** showActionSheet의 대기열 표시와 사용자 동작을 처리합니다. */
    fun showActionSheet(task: Task) {
        view.slightHapticFeedback()
        scope.launch {
            selectedTask = task
            delay(50)
            sheetState.show()
        }
    }

    /** openItem의 대기열 표시와 사용자 동작을 처리합니다. */
    fun openItem(task: Task) {
        if (selecting) {
            if (task.id in selectedIds) selectedIds.remove(task.id) else selectedIds.add(task.id)
        } else {
            val pages = QueueMedia.completedPages(task, taskDownloadStateMap.toMap())
            if (pages.isNotEmpty()) onActionPost(task, UiAction.OpenFile(pages.first()))
            else showActionSheet(task)
        }
    }


    LaunchedEffect(selectedTask, taskDownloadStateMap.size) {
        if (!taskDownloadStateMap.contains(selectedTask)) {
            selectedTask = null
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize().statusBarsPadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        floatingActionButton = { FABs(modifier = Modifier, downloadCallback = downloadCallback) },
    ) { windowInsetsPadding ->
        val lazyListState = rememberLazyGridState()
        LaunchedEffect(lazyListState, incrementalLoading, visibleTasks.size, sortedTasks.size) {
            if (incrementalLoading && visibleTasks.size < sortedTasks.size) {
                snapshotFlow {
                    lazyListState.isScrollInProgress &&
                        (lazyListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= visibleTasks.size
                }.collectLatest { reachedEnd ->
                    if (reachedEnd) visibleCount = (visibleCount + 5).coerceAtMost(sortedTasks.size)
                }
            }
        }
        val windowWidthSizeClass = LocalWindowWidthState.current
        val spacerHeight =
            with(LocalDensity.current) {
                if (windowWidthSizeClass != WindowWidthSizeClass.Compact) 0f
                else HeaderSpacingDp.dp.toPx()
            }
        var headerOffset by remember { mutableFloatStateOf(spacerHeight) }
        var isGridView by rememberSaveable { mutableStateOf(true) }

        Column(
            modifier =
                Modifier.fillMaxSize()
                    .then(
                        if (windowWidthSizeClass != WindowWidthSizeClass.Compact) Modifier
                        else
                            Modifier.nestedScroll(
                                connection =
                                    TopBarNestedScrollConnection(
                                        maxOffset = spacerHeight,
                                        flingAnimationSpec = rememberSplineBasedDecay(),
                                        offset = { headerOffset },
                                        onOffsetUpdate = { headerOffset = it },
                                    )
                            )
                    )
        ) {
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(with(LocalDensity.current) { headerOffset.toDp() }))
                    Header(onMenuOpen = onMenuOpen, modifier = Modifier.padding(horizontal = 16.dp))
                    SelectionGroupRow(
                        modifier =
                            Modifier.horizontalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp)
                    ) {
                        Filter.entries.forEach { filter ->
                            SelectionGroupItem(
                                colors =
                                    SelectionGroupDefaults.colors(
                                        activeContainerColor =
                                            LocalFixedColorRoles.current.tertiaryFixed,
                                        activeContentColor =
                                            LocalFixedColorRoles.current.onTertiaryFixed,
                                    ),
                                selected = activeFilter == filter,
                                onClick = {
                                    if (activeFilter == filter) {
                                        scope.launch { lazyListState.animateScrollToItem(0) }
                                        scope.launch {
                                            val initialValue = headerOffset
                                            AnimationState(initialValue = initialValue).animateTo(
                                                spacerHeight
                                            ) {
                                                headerOffset = value
                                            }
                                        }
                                    } else {
                                        activeFilter = filter
                                        // 필터 변경 때만 처음으로 이동해 재진입 시의 스크롤 복원은 유지합니다.
                                        lazyListState.requestScrollToItem(0)
                                    }
                                },
                            ) {
                                Text(filter.label())
                            }
                        }
                    }
                    // 데이터가 바뀌는 다음 배치에서 이전 항목 키의 스크롤 앵커를 해제합니다.
                    // 정렬·불러오기 선택도 상태 필터와 같은 그룹 칩 모양으로 맞추고, 좁은 화면에서는 가로 스크롤합니다.
                    SelectionGroupRow(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp)) {
                        SelectionGroupItem(selected = aiOnly, onClick = { aiOnly = !aiOnly; selectedIds.clear(); lazyListState.requestScrollToItem(0) }) { Text("복제·교체") }
                        SelectionGroupItem(selected = !sortByName, onClick = { sortByName = false; PluginPreferences.queueSortByName = false; lazyListState.requestScrollToItem(0) }) { Text("시간순") }
                        SelectionGroupItem(selected = sortByName, onClick = { sortByName = true; PluginPreferences.queueSortByName = true; lazyListState.requestScrollToItem(0) }) { Text("이름순") }
                        SelectionGroupItem(selected = incrementalLoading, onClick = {
                            incrementalLoading = !incrementalLoading
                            PluginPreferences.queueIncrementalLoading = incrementalLoading
                            lazyListState.requestScrollToItem(0)
                        }) { Text("5개씩 불러오기") }
                    }
                    Text("표시 ${visibleTasks.size} / ${sortedTasks.size}",
                        modifier = Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { selecting = !selecting; selectedIds.clear() }) {
                            Text(stringResource(if (selecting) R.string.cancel else R.string.loc_queue_select))
                        }
                        if (selecting) {
                            TextButton(onClick = { selectedIds.clear(); selectedIds.addAll(filteredMap.keys.map { it.id }) }) {
                                Text(stringResource(R.string.select_all))
                            }
                            TextButton(enabled = selectedIds.isNotEmpty(), onClick = {
                                deletionTargets = filteredMap.keys.filter { it.id in selectedIdSet }
                            }) { Text(stringResource(R.string.loc_queue_delete_selected)) }
                        } else {
                            // 전체 삭제는 다른 탭의 완료 항목을 건드리지 않고 현재 선택된 탭에 표시된 항목만 대상으로 합니다.
                            TextButton(enabled = filteredMap.isNotEmpty(), onClick = {
                                deletionTargets = filteredMap.keys.toList()
                            }) { Text(stringResource(R.string.loc_queue_delete_all)) }
                            if (onRestoreHistory != null && activeFilter in setOf(Filter.All, Filter.Finished)) {
                                TextButton(onClick = onRestoreHistory) {
                                    Text("이력에서 복구")
                                }
                            }
                        }
                    }
                    if (activeFilter == Filter.Canceled && filteredMap.isNotEmpty() && onForceDelete != null) {
                        TextButton(onClick = { confirmForceClearCanceled = true }) {
                            Text("취소·오류 강제 삭제", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (activeFilter == Filter.Deleted && filteredMap.isNotEmpty()) {
                        TextButton(onClick = {
                            val targets = filteredMap.keys.toList()
                            onDeleteBatch?.invoke(targets, false) ?: targets.forEach { onActionPost(it, UiAction.Delete) }
                        }) {
                            Text(stringResource(R.string.loc_clean_deleted))
                        }
                    }
                    if (headerOffset <= 0.1f && spacerHeight > 0f) {
                        HorizontalDivider(thickness = Dp.Hairline)
                    }
                }

                LazyVerticalGrid(
                    modifier = Modifier,
                    state = lazyListState,
                    columns = GridCells.Adaptive(240.dp),
                    contentPadding =
                        windowInsetsPadding +
                            PaddingValues(start = 20.dp, end = 20.dp, bottom = 80.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (filteredMap.isEmpty()) {
                        // 빈 화면 안내는 필터·정렬 머리글 아래의 목록 영역에 배치해 작은 화면에서도 겹치지 않게 합니다.
                        item(key = "queue_empty", span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 80.dp), contentAlignment = Alignment.Center) {
                                // 내용의 실제 높이와 하단 여백으로 안내 문구가 FAB에 가리지 않게 합니다.
                                DownloadQueuePlaceholder(modifier = Modifier.widthIn(max = 360.dp))
                            }
                        }
                    }
                    if (filteredMap.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            SubHeader(
                                modifier = Modifier,
                                videoCount = queueProjection.videoCount,
                                imageCount = queueProjection.imageCount,
                                audioCount = queueProjection.audioCount,
                                isGridView = isGridView,
                                onToggleView = { isGridView = !isGridView },
                                onShowMenu = { selecting = !selecting; selectedIds.clear() },
                            )
                        }
                    }

                    if (isGridView) {
                        items(
                            items =
                                visibleTasks,
                            key = { (task, _) -> task.id },
                        ) { (task, state) ->
                            // 실제 구성된 미확인 완료 카드만 색인된 구성원으로 검사해 전체 대기열 복사를 없앱니다.
                            val completedState = state.downloadState as? Completed
                            LaunchedEffect(task.id, completedState) {
                                if (completedState != null && verifiedCompleted.add(task.id to completedState)) {
                                    if (verifiedCompleted.size > 2000) verifiedCompleted.clear()
                                    onRefreshPost(task, groupedSnapshot.membersByPost[QueueMedia.postKey(task)])
                                }
                            }
                            val missingPages = groupedSnapshot.missingPages[task] ?: 0
                            val isSelected = selecting && task.id in selectedIdSet
                            val localThumbnail = remember(state.viewState.isImage, completedState?.filePath) {
                                if (state.viewState.isImage && completedState != null) {
                                    FileUtil.createIntentForOpeningFile(completedState.filePath)?.data?.toString()
                                } else null
                            }
                            with(state.viewState) {
                                VideoCardV2(
                                    selected = isSelected,
                                    modifier = Modifier.padding(bottom = 20.dp).combinedClickable(onClick = { openItem(task) }, onLongClick = { selecting = true; if (task.id !in selectedIdSet) selectedIds.add(task.id) }),
                                    viewState = if (localThumbnail != null) copy(thumbnailUrl = localThumbnail) else this,
                                    actionButton = {
                                        if (selecting) Checkbox(task.id in selectedIdSet, onCheckedChange = { openItem(task) })
                                        else ActionButton(
                                            modifier = Modifier,
                                            downloadState = state.downloadState,
                                            isImage = state.viewState.isImage,
                                        ) {
                                            onActionPost(task, it)
                                        }
                                    },
                                    stateIndicator = {
                                        Column {
                                            PostMediaDetails(state.viewState, overlay = true,
                                                missingPages = missingPages)
                                            CardStateIndicator(modifier = Modifier, downloadState = state.downloadState)
                                            if (task in groupedSnapshot.retryable)
                                                TextButton(onClick = { onActionPost(task, UiAction.Resume) }) { Text(stringResource(R.string.loc_retry_failed_pages)) }
                                        }
                                    },
                                    postUrl = task.url,
                                    onWallpaperClick = {
                                        onActionPost(task, UiAction.OpenWallpaper(url = task.url))
                                    },
                                    onInstagramClick = if (com.plugin.compatibility.WallpaperHelper.isInstagramUrl(task.url)) ({ onActionPost(task, UiAction.OpenInstagram(task.url)) }) else null,
                                    onButtonClick = { if (selecting) openItem(task) else showActionSheet(task) },
                                )
                            }
                        }
                    } else {
                        items(
                            items =
                                visibleTasks,
                            key = { (task, _) -> task.id },
                            span = { GridItemSpan(maxLineSpan) },
                        ) { (task, state) ->
                            val completedState = state.downloadState as? Completed
                            LaunchedEffect(task.id, completedState) {
                                if (completedState != null && verifiedCompleted.add(task.id to completedState)) {
                                    if (verifiedCompleted.size > 2000) verifiedCompleted.clear()
                                    onRefreshPost(task, groupedSnapshot.membersByPost[QueueMedia.postKey(task)])
                                }
                            }
                            val missingPages = groupedSnapshot.missingPages[task] ?: 0
                            val isSelected = selecting && task.id in selectedIdSet
                            VideoListItem(
                                selected = isSelected,
                                modifier = Modifier.padding(bottom = 16.dp).combinedClickable(onClick = { openItem(task) }, onLongClick = { selecting = true; if (task.id !in selectedIdSet) selectedIds.add(task.id) }),
                                viewState = state.viewState,
                                postUrl = task.url,
                                onWallpaperClick = { onActionPost(task, UiAction.OpenWallpaper(url = task.url)) },
                                onInstagramClick = if (com.plugin.compatibility.WallpaperHelper.isInstagramUrl(task.url)) ({ onActionPost(task, UiAction.OpenInstagram(task.url)) }) else null,
                                stateIndicator = {
                                    Column {
                                        if (selecting) Checkbox(task.id in selectedIdSet, onCheckedChange = { openItem(task) })
                                        PostMediaDetails(state.viewState,
                                            missingPages = missingPages)
                                        ListItemStateText(modifier = Modifier.padding(top = 3.dp), downloadState = state.downloadState)
                                        if (task in groupedSnapshot.retryable)
                                            TextButton(onClick = { onActionPost(task, UiAction.Resume) }) { Text(stringResource(R.string.loc_retry_failed_pages)) }
                                    }
                                },
                                onButtonClick = { if (selecting) openItem(task) else showActionSheet(task) },
                            )
                        }
                    }
                    if (incrementalLoading && visibleTasks.size < sortedTasks.size) {
                        item(key = "queue_load_more", span = { GridItemSpan(maxLineSpan) }) {
                            // 첫 다섯 항목이 화면에 모두 들어가는 넓은 화면에서도 다음 묶음을 열 수 있습니다.
                            TextButton(onClick = { visibleCount = (visibleCount + 5).coerceAtMost(sortedTasks.size) },
                                modifier = Modifier.fillMaxWidth()) {
                                Text("5개 더 불러오기 (${visibleTasks.size}/${sortedTasks.size})")
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmForceClearCanceled) AlertDialog(
        onDismissRequest = { confirmForceClearCanceled = false },
        title = { Text("대기열 데이터 강제 삭제") },
        text = { Text("취소·오류 상태의 대기열 데이터를 메모리와 백업에서 강제로 삭제합니다. 기기에 저장된 파일은 삭제되지 않습니다.") },
        confirmButton = { Button(onClick = {
            onForceDelete?.invoke(emptyList(), true)
            confirmForceClearCanceled = false; selectedIds.clear(); selecting = false
        }) { Text("강제 삭제") } },
        dismissButton = { TextButton(onClick = { confirmForceClearCanceled = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (deletionTargets.isNotEmpty()) AlertDialog(
        onDismissRequest = { deletionTargets = emptyList() },
        title = { Text("${stringResource(R.string.loc_queue_delete_selected)} (${deletionTargets.size}개)") },
        text = { Column {
            Text("현재 '${activeFilter.label()}' 탭의 ${deletionTargets.size}개 항목이 대상입니다.")
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.loc_queue_delete_hint))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(deleteFiles, onCheckedChange = { deleteFiles = it })
                Text(stringResource(R.string.loc_delete_files_and_history))
            }
        } },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onForceDelete != null) {
                    TextButton(onClick = {
                        val targets = deletionTargets
                        onForceDelete.invoke(targets, false)
                        deletionTargets = emptyList(); selectedIds.clear(); selecting = false
                    }) { Text("강제 삭제", color = MaterialTheme.colorScheme.error) }
                }
                Button(onClick = {
                    val targets = deletionTargets
                    val removeFiles = deleteFiles
                    onDeleteBatch?.invoke(targets, removeFiles)
                        ?: targets.forEach { onActionPost(it, if (removeFiles) UiAction.DeleteFiles else UiAction.Delete) }
                    deletionTargets = emptyList(); selectedIds.clear(); selecting = false
                }) { Text(stringResource(R.string.loc_queue_delete_selected)) }
            }
        },
        dismissButton = { TextButton(onClick = { deletionTargets = emptyList() }) { Text(stringResource(R.string.cancel)) } },
    )
    val task = selectedTask
    if (task != null) {
        filteredMap[task]?.let { (downloadState, _, viewState) ->
            SealModalBottomSheet(
                sheetState = sheetState,
                contentPadding = PaddingValues(),
                onDismissRequest = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion { selectedTask = null }
                },
            ) {
                SheetContent(
                    task = task,
                    downloadState = downloadState,
                    viewState = viewState,
                    onDismissRequest = {
                        scope.launch { sheetState.hide() }.invokeOnCompletion { selectedTask = null }
                    },
                    onActionPost = { target, action ->
                        // 단일 게시글 삭제도 다중 선택과 같은 파일 삭제 확인창을 사용합니다.
                        if (action == UiAction.Delete) {
                            deleteFiles = false; deletionTargets = listOf(target)
                        } else onActionPost(target, action)
                    },
                )
            }
        }
    }
}

@Composable
/** Header의 대기열 표시와 사용자 동작을 처리합니다. */
fun Header(modifier: Modifier = Modifier, onMenuOpen: () -> Unit = {}) {
    val windowWidthSizeClass = LocalWindowWidthState.current
    when (windowWidthSizeClass) {
        WindowWidthSizeClass.Expanded -> {
            HeaderExpanded(modifier = modifier)
        }
        else -> {
            HeaderCompact(modifier = modifier, onMenuOpen = onMenuOpen)
        }
    }
}

@Composable
/** HeaderCompact의 대기열 표시와 사용자 동작을 처리합니다. */
private fun HeaderCompact(modifier: Modifier = Modifier, onMenuOpen: () -> Unit) {

    Row(modifier = modifier.height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMenuOpen, modifier = Modifier) {
            Icon(
                imageVector = Icons.Outlined.Menu,
                contentDescription = stringResource(R.string.show_navigation_drawer),
                modifier = Modifier,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            stringResource(R.string.download_queue),
            style =
                MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                ),
        )
    }
}

@Composable
/** HeaderExpanded의 대기열 표시와 사용자 동작을 처리합니다. */
private fun HeaderExpanded(modifier: Modifier = Modifier) {
    Row(modifier = modifier.height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            stringResource(R.string.download_queue),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium),
        )
    }
    Spacer(Modifier.height(4.dp))
}

/** FABs의 대기열 표시와 사용자 동작을 처리합니다. */
@Composable
fun FABs(modifier: Modifier = Modifier, downloadCallback: () -> Unit = {}) {
    val expanded = LocalWindowWidthState.current != WindowWidthSizeClass.Compact
    Column(modifier = modifier.padding(6.dp), horizontalAlignment = Alignment.End) {
        FloatingActionButton(
            onClick = downloadCallback,
            content = {
                if (expanded) {
                    Row(
                        modifier = Modifier.widthIn(min = 80.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.download))
                    }
                } else {
                    Icon(
                        Icons.Outlined.FileDownload,
                        contentDescription = stringResource(R.string.download),
                    )
                }
            },
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
}

@Composable
/** DownloadQueuePlaceholder의 대기열 표시와 사용자 동작을 처리합니다. */
private fun DownloadQueuePlaceholder(modifier: Modifier = Modifier) {
    // 그림·문구의 실제 높이를 목록에 반영해 작은 화면과 큰 글꼴에서도 FAB 아래로 넘치지 않게 합니다.
    Column(modifier = modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painter = rememberVectorPainter(image = DynamicColorImageVectors.download()),
            contentDescription = null,
            modifier = Modifier.height(120.dp).widthIn(max = 240.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.you_ll_find_your_downloads_here),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.download_hint),
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
/** SubHeader의 대기열 표시와 사용자 동작을 처리합니다. */
fun SubHeader(
    modifier: Modifier = Modifier,
    containerColor: Color =
        MaterialTheme.colorScheme.run {
            if (LocalDarkTheme.current.isDarkTheme()) surfaceContainer else surfaceContainerLowest
        },
    videoCount: Int = 0,
    audioCount: Int = 0,
    imageCount: Int = 0,
    isGridView: Boolean = true,
    onToggleView: () -> Unit,
    onShowMenu: () -> Unit,
) {
    val text = buildString {
        if (videoCount > 0) {
            append(pluralStringResource(R.plurals.video_count, videoCount).format(videoCount))
            if (audioCount > 0) {
                append(", ")
            }
        }
        if (audioCount > 0) {
            append(pluralStringResource(R.plurals.audio_count, audioCount).format(audioCount))
        }
        if (imageCount > 0) {
            if (isNotEmpty()) append(", ")
            append(stringResource(R.string.loc_image_count, imageCount))
        }
    }

    Row(
        modifier = modifier.padding(top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = text, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(4.dp))
        }

        Spacer(modifier = Modifier.weight(1f))

        FilledIconButton(
            onClick = onToggleView,
            modifier = Modifier.size(40.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = containerColor),
        ) {
            Icon(
                imageVector =
                    if (isGridView) Icons.AutoMirrored.Outlined.List else Icons.Outlined.GridView,
                contentDescription = if (isGridView) "목록으로 보기" else "격자로 보기",
                modifier = Modifier.size(16.dp),
            )
        }

        Spacer(Modifier.width(4.dp))

        FilledIconButton(
            onClick = onShowMenu,
            modifier = Modifier.size(40.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = containerColor),
        ) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = "선택 모드",
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
