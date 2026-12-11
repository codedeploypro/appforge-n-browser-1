package com.example.core.browser.performance

import android.os.Debug
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PerformanceSnapshot(
    val coldStartMs: Long = 0L,
    val lastPageLoadMs: Long = 0L,
    val avgPageLoadMs: Long = 0L,
    val pagesLoadedCount: Int = 0,
    val javaHeapUsedMb: Float = 0f,
    val javaHeapMaxMb: Float = 0f,
    val nativeHeapMb: Float = 0f,
    val processCpuTimeMs: Long = 0L,
    val activeDownloadSpeedBps: Long = 0L,
    val rendererCrashCount: Int = 0
)

class PerformanceMonitor {
    private var appStartElapsedMs: Long = System.currentTimeMillis()
    private var totalPageLoadMs: Long = 0L

    private val _snapshot = MutableStateFlow(PerformanceSnapshot())
    val snapshot: StateFlow<PerformanceSnapshot> = _snapshot.asStateFlow()

    fun markAppInitStart() {
        appStartElapsedMs = System.currentTimeMillis()
    }

    fun markFirstUiReady() {
        val elapsed = (System.currentTimeMillis() - appStartElapsedMs).coerceAtLeast(1L)
        _snapshot.update { current ->
            if (current.coldStartMs == 0L) current.copy(coldStartMs = elapsed) else current
        }
        refreshSystemMetrics()
    }

    fun recordPageLoad(durationMs: Long) {
        totalPageLoadMs += durationMs
        _snapshot.update { current ->
            val count = current.pagesLoadedCount + 1
            current.copy(
                lastPageLoadMs = durationMs,
                pagesLoadedCount = count,
                avgPageLoadMs = totalPageLoadMs / count
            )
        }
        refreshSystemMetrics()
    }

    fun recordDownloadThroughput(bytesPerSecond: Long) {
        _snapshot.update { it.copy(activeDownloadSpeedBps = bytesPerSecond) }
    }

    fun recordRendererCrash() {
        _snapshot.update { it.copy(rendererCrashCount = it.rendererCrashCount + 1) }
    }

    fun refreshSystemMetrics() {
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024f * 1024f)
        val maxMb = runtime.maxMemory() / (1024f * 1024f)
        val nativeMb = Debug.getNativeHeapAllocatedSize() / (1024f * 1024f)
        val cpuMs = Process.getElapsedCpuTime()
        _snapshot.update {
            it.copy(
                javaHeapUsedMb = usedMb,
                javaHeapMaxMb = maxMb,
                nativeHeapMb = nativeMb,
                processCpuTimeMs = cpuMs
            )
        }
    }
}
