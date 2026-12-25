package com.trackr.ui.screens.more

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.util.Log
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 应用内更新下载：系统 DownloadManager 下载 APK，页面轮询进度，完成后校验 SHA-256 并拉起安装器。
 *
 * 不用 [android.content.Intent.ACTION_VIEW] 打开下载页，避免用户离开应用。
 */
class InAppUpdateController(
    private val context: Context,
    private val scope: CoroutineScope
) {

    enum class Phase { Idle, Downloading, Verifying, ReadyToInstall, NeedsPermission, Failed }

    data class State(
        val phase: Phase = Phase.Idle,
        val progress: Float = 0f,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = -1L,
        val message: String? = null
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var downloadId: Long = -1L
    private var targetFile: File? = null
    private var currentSha256: String? = null
    private var pollJob: Job? = null

    fun start(url: String, versionName: String, sha256: String?) {
        cancel()
        currentSha256 = sha256
        val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        if (downloadManager == null) {
            fail("系统下载服务不可用，请用浏览器下载")
            return
        }
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (baseDir == null) {
            fail("外部存储不可用，请用浏览器下载")
            return
        }
        val relativePath = "updates/NextStop-$versionName.apk"
        targetFile = File(baseDir, relativePath).also {
            it.parentFile?.mkdirs()
            it.takeIf(File::exists)?.delete()
        }

        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle("NextStop 更新")
            .setDescription("正在下载 v$versionName")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, relativePath)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setMimeType(APK_MIME)

        downloadId = try {
            downloadManager.enqueue(request)
        } catch (e: Exception) {
            Log.w(TAG, "无法开始下载更新", e)
            fail("无法开始下载，请稍后重试")
            return
        }

        _state.value = State(phase = Phase.Downloading)
        pollJob = scope.launch(Dispatchers.IO) {
            poll(downloadManager)
        }
    }

    fun cancel() {
        pollJob?.cancel()
        pollJob = null
        if (downloadId >= 0) {
            runCatching {
                (context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager)?.remove(downloadId)
            }
            downloadId = -1L
        }
        _state.value = State()
    }

    /** 下载完成后再点击安装；未允许「安装未知应用」时先引导去设置 */
    fun install(): Boolean {
        val file = targetFile
        if (file == null || !file.exists()) {
            fail("安装包不存在，请重新下载")
            return false
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = _state.value.copy(
                phase = Phase.NeedsPermission,
                message = "请允许「安装未知应用」后回来点击安装"
            )
            return false
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "无法打开安装程序", e)
            fail("无法打开安装程序，请重试")
            false
        }
    }

    fun openUnknownSourcesSettings() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            fail("无法打开系统设置：${it.message ?: "未知错误"}")
        }
    }

    /** 新版本弹窗换了版本时清掉上一次的下载状态 */
    fun reset() {
        cancel()
    }

    private suspend fun poll(downloadManager: DownloadManager) {
        while (scope.isActive) {
            val cursor = downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
            if (cursor == null) {
                fail("下载任务丢失，请重试")
                return
            }
            cursor.use {
                if (!it.moveToFirst()) {
                    fail("下载任务丢失，请重试")
                    return
                }
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val downloaded = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                when (status) {
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_RUNNING -> {
                        _state.value = State(
                            phase = Phase.Downloading,
                            progress = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f,
                            downloadedBytes = downloaded,
                            totalBytes = total
                        )
                    }

                    DownloadManager.STATUS_SUCCESSFUL -> {
                        verify()
                        return
                    }

                    DownloadManager.STATUS_FAILED -> {
                        val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                        fail("下载失败（错误码 $reason），请重试")
                        return
                    }
                }
            }
            delay(300L)
        }
    }

    private suspend fun verify() {
        _state.value = State(phase = Phase.Verifying)
        val file = targetFile
        if (file == null || !file.exists() || file.length() <= 0L) {
            fail("安装包下载不完整，请重试")
            return
        }
        val expected = currentSha256?.trim()?.lowercase()?.replace(":", "")
        if (!expected.isNullOrBlank()) {
            val actual = withContext(Dispatchers.IO) { sha256(file) }
            if (!actual.equals(expected, ignoreCase = true)) {
                file.delete()
                fail("安装包校验失败，请重新下载")
                return
            }
        }
        _state.value = State(
            phase = Phase.ReadyToInstall,
            progress = 1f,
            downloadedBytes = file.length(),
            totalBytes = file.length()
        )
    }

    private fun fail(message: String) {
        _state.value = State(phase = Phase.Failed, message = message)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "InAppUpdate"
        private const val APK_MIME = "application/vnd.android.package-archive"
    }
}

@Composable
fun rememberInAppUpdateController(): InAppUpdateController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(context, scope) {
        InAppUpdateController(context.applicationContext, scope)
    }
    DisposableEffect(controller) {
        onDispose { controller.cancel() }
    }
    return controller
}
