package com.plugin.runtime

import com.junkfood.seal.download.DownloaderV2
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import org.koin.androidx.viewmodel.dsl.viewModel

/**
 * 플러그인 런타임 초기화 헬퍼입니다.
 */
object PluginAppHelper {
    private var initialized = false

    /** 플러그인 다운로더를 Koin 모듈에 주입합니다. */
    @Synchronized
    fun initDownloader(context: android.content.Context) {
        // 액티비티 재생성 시 실행 중인 대기열을 가진 기존 엔진을 유지합니다.
        if (initialized) return
        // Compose 탐색 화면이 서로 다른 스냅샷에서 처음 생성된 상태를 읽지 않도록 준비합니다.
        com.plugin.PluginState.initialize()
        com.plugin.compatibility.ShareMenuSettings.synchronize(context.applicationContext)
        val appContext = context.applicationContext
        // 수천 장의 고해상도 이미지·영상 썸네일 스크롤 시 GC 지연과 재디코딩을 줄이도록 공용 Coil 캐시를 구성합니다.
        coil.Coil.setImageLoader {
            coil.ImageLoader.Builder(appContext)
                .memoryCache {
                    coil.memory.MemoryCache.Builder(appContext)
                        .maxSizePercent(0.25)
                        .build()
                }
                .diskCache {
                    coil.disk.DiskCache.Builder()
                        .directory(appContext.cacheDir.resolve("plugin_image_cache"))
                        .maxSizeBytes(128L * 1024 * 1024)
                        .build()
                }
                .allowRgb565(true)
                .respectCacheHeaders(false)
                .crossfade(150)
                .build()
        }
        val downloader = PluginDownloaderV2(appContext)
        loadKoinModules(
            module {
                single<DownloaderV2> { downloader }
                viewModel { PluginDownloadDialogViewModel(get()) }
            }
        )
        initialized = true
    }
}

