package io.github.world303.budgetmeow.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * 应用内更新：下载 APK 后交给系统安装器。
 *
 * 为什么不用 PackageInstaller：提交 session 之后系统多数情况下只发一条通知，
 * 真正需要用户确认时靠 `STATUS_PENDING_USER_ACTION` 广播拉起安装界面，
 * 而 Android 10+ 的后台启动限制经常把这一步挡掉——表现就是「下载完成后什么都没发生」。
 * 改成 FileProvider + ACTION_VIEW 直接唤起系统安装界面，稳定得多。
 */
class UpdateInstaller(private val context: Context) {

    companion object {
        private const val MIN_APK_BYTES = 100_000L
    }

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** 没授权「安装未知应用」时，把用户送到本应用的授权页 */
    fun openInstallPermission() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** 清掉上次残留的安装包，避免 cache 里堆一堆 */
    fun clearStaleDownloads() {
        runCatching {
            context.cacheDir.listFiles { file -> file.name.startsWith("meow-update-") }
                ?.forEach { it.delete() }
        }
    }

    /**
     * 下载 APK。支持取消：协程被取消时抛 CancellationException，
     * 调用方负责把进度状态复位——否则界面会永远停在「下载中」。
     */
    suspend fun download(
        info: UpdateInfo,
        onProgress: (Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val url = info.apkUrl ?: error("发布页里没有 APK")
            clearStaleDownloads()
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("accept", "application/octet-stream")
                setRequestProperty("user-agent", "budget-meow-android")
            }
            try {
                if (connection.responseCode !in 200..299) error("下载失败（HTTP ${connection.responseCode}）")
                val total = connection.contentLengthLong.takeIf { it > 0 } ?: info.apkSize
                val target = File(context.cacheDir, "meow-update-${info.latestVersion}.apk")
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var written = 0L
                        var lastPercent = -1
                        while (true) {
                            // 协程被取消（用户退出/点了取消）时立刻中断，别留下半个文件
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            if (total > 0) {
                                val percent = (written * 100 / total).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
                if (target.length() < MIN_APK_BYTES) {
                    target.delete()
                    error("下载的文件不完整")
                }
                onProgress(100)
                target
            } finally {
                connection.disconnect()
            }
        }
    }

    /** 用系统安装器打开这个 APK（用户确认后覆盖安装；签名一致才能装） */
    fun install(apk: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
