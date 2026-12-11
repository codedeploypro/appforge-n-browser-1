package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import com.example.core.browser.engine.PendingDownloadEvent
import com.example.core.browser.performance.PerformanceMonitor
import com.example.core.database.DownloadDao
import com.example.core.database.DownloadItem
import com.example.core.database.DownloadStatus
import com.example.core.network.NetworkClientProvider
import com.example.core.security.DownloadValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadEngineManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val performanceMonitor: PerformanceMonitor,
    private val httpClient: OkHttpClient = NetworkClientProvider.secureHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val downloadsDir: File by lazy {
        File(context.applicationContext.filesDir, "downloads").apply { mkdirs() }
    }

    val downloads: Flow<List<DownloadItem>> = downloadDao.observeDownloads()

    fun enqueueFromWebEvent(event: PendingDownloadEvent): DownloadItem {
        val guessedName = URLUtil.guessFileName(event.url, event.contentDisposition, event.mimeType)
        val safeName = DownloadValidator.sanitizeFilename(guessedName, event.url)
        val mime = DownloadValidator.inferMimeType(safeName, event.mimeType)
        return enqueueUrl(
            url = event.url,
            filename = safeName,
            mimeType = mime,
            totalBytes = event.contentLength
        )
    }

    fun enqueueUrl(
        url: String,
        filename: String? = null,
        mimeType: String? = null,
        totalBytes: Long = -1L
    ): DownloadItem {
        val id = "dl_${UUID.randomUUID().toString().take(10)}"
        val safeName = DownloadValidator.sanitizeFilename(filename.orEmpty(), url)
        val resolvedMime = DownloadValidator.inferMimeType(safeName, mimeType)
        val targetFile = resolveUniqueFile(safeName)
        val item = DownloadItem(
            id = id,
            filename = targetFile.name,
            url = url,
            mimeType = resolvedMime,
            localPath = targetFile.absolutePath,
            status = DownloadStatus.QUEUED.name,
            totalBytes = totalBytes
        )
        scope.launch {
            downloadDao.upsertDownload(item)
            startDownloadJob(item, resumeFromExisting = false)
        }
        return item
    }

    fun pauseDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        scope.launch {
            val current = downloadDao.getById(id) ?: return@launch
            if (current.status == DownloadStatus.RUNNING.name || current.status == DownloadStatus.QUEUED.name) {
                downloadDao.updateDownload(
                    current.copy(
                        status = DownloadStatus.PAUSED.name,
                        speedBytesPerSec = 0L,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun resumeDownload(id: String) {
        scope.launch {
            val current = downloadDao.getById(id) ?: return@launch
            startDownloadJob(current, resumeFromExisting = true)
        }
    }

    fun retryDownload(id: String) {
        scope.launch {
            val current = downloadDao.getById(id) ?: return@launch
            File(current.localPath).delete()
            val reset = current.copy(
                downloadedBytes = 0L,
                speedBytesPerSec = 0L,
                errorMessage = null,
                status = DownloadStatus.QUEUED.name,
                updatedAtMillis = System.currentTimeMillis()
            )
            downloadDao.updateDownload(reset)
            startDownloadJob(reset, resumeFromExisting = false)
        }
    }

    fun cancelDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        scope.launch {
            val current = downloadDao.getById(id) ?: return@launch
            File(current.localPath).delete()
            downloadDao.updateDownload(
                current.copy(
                    status = DownloadStatus.CANCELLED.name,
                    speedBytesPerSec = 0L,
                    downloadedBytes = 0L,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    fun deleteDownloadRecord(id: String, deleteFile: Boolean = true) {
        activeJobs.remove(id)?.cancel()
        scope.launch {
            val current = downloadDao.getById(id)
            if (deleteFile && current != null) {
                runCatching { File(current.localPath).delete() }
            }
            downloadDao.deleteById(id)
        }
    }

    fun buildOpenIntent(item: DownloadItem): Intent? {
        val file = File(item.localPath)
        if (!file.exists()) return null
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(item: DownloadItem): Intent? {
        val file = File(item.localPath)
        if (!file.exists()) return null
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun startDownloadJob(item: DownloadItem, resumeFromExisting: Boolean) {
        activeJobs.remove(item.id)?.cancel()
        val job = scope.launch {
            val file = File(item.localPath)
            file.parentFile?.mkdirs()
            val existingLength = if (resumeFromExisting && file.exists()) file.length() else 0L
            try {
                if (!item.url.startsWith("https://") && !item.url.startsWith("http://")) {
                    throw IllegalArgumentException("Only HTTP/HTTPS downloads are supported.")
                }
                val requestBuilder = Request.Builder().url(item.url)
                if (existingLength > 0L) {
                    requestBuilder.header("Range", "bytes=$existingLength-")
                }
                downloadDao.updateDownload(
                    item.copy(
                        status = DownloadStatus.RUNNING.name,
                        downloadedBytes = existingLength,
                        errorMessage = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        throw IllegalStateException("Server returned HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty response body")
                    val appendMode = response.code == 206 && existingLength > 0L
                    val startOffset = if (appendMode) existingLength else 0L
                    val contentLen = body.contentLength()
                    val resolvedTotal = when {
                        contentLen > 0L -> startOffset + contentLen
                        item.totalBytes > 0L -> item.totalBytes
                        else -> -1L
                    }

                    var downloaded = startOffset
                    var lastReportTime = System.currentTimeMillis()
                    var bytesSinceReport = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(file, appendMode).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                bytesSinceReport += read

                                val now = System.currentTimeMillis()
                                val deltaMs = now - lastReportTime
                                if (deltaMs >= 450L) {
                                    val bps = (bytesSinceReport * 1000L) / deltaMs.coerceAtLeast(1L)
                                    performanceMonitor.recordDownloadThroughput(bps)
                                    downloadDao.updateDownload(
                                        item.copy(
                                            status = DownloadStatus.RUNNING.name,
                                            downloadedBytes = downloaded,
                                            totalBytes = resolvedTotal,
                                            speedBytesPerSec = bps,
                                            updatedAtMillis = now
                                        )
                                    )
                                    lastReportTime = now
                                    bytesSinceReport = 0L
                                }
                            }
                            output.flush()
                        }
                    }

                    performanceMonitor.recordDownloadThroughput(0L)
                    downloadDao.updateDownload(
                        item.copy(
                            status = DownloadStatus.COMPLETED.name,
                            downloadedBytes = downloaded,
                            totalBytes = if (resolvedTotal > 0L) resolvedTotal else downloaded,
                            speedBytesPerSec = 0L,
                            errorMessage = null,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            } catch (e: CancellationException) {
                performanceMonitor.recordDownloadThroughput(0L)
                throw e
            } catch (e: Exception) {
                performanceMonitor.recordDownloadThroughput(0L)
                downloadDao.updateDownload(
                    item.copy(
                        status = DownloadStatus.FAILED.name,
                        speedBytesPerSec = 0L,
                        errorMessage = e.localizedMessage ?: "Download failed",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            } finally {
                activeJobs.remove(item.id)
            }
        }
        activeJobs[item.id] = job
    }

    private fun resolveUniqueFile(name: String): File {
        var candidate = File(downloadsDir, name)
        if (!candidate.exists()) return candidate
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(downloadsDir, "${base}_($counter)$ext")
            counter++
        }
        return candidate
    }
}
