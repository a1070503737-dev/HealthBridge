package com.personal.healthbridge

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal const val APK_TYPE = "application/vnd.android.package-archive"

internal data class UpdateState(
    val automatic: Boolean, val busy: Boolean = false,
    val message: String = "", val progress: Float? = null,
    val release: UpdateRelease? = null, val verified: String? = null
)

private fun PackageInfo.apkInfo() = ApkInfo(packageName, versionName.orEmpty(), longVersionCode,
    signingInfo?.apkContentsSigners.orEmpty().map {
        MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hexDigest()
    }.toSet())

internal class UpdateModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("updates", 0)
    private val mutable = MutableStateFlow(UpdateState(prefs.getBoolean("automatic", false)))
    val state = mutable.asStateFlow()
    private val client = ReleaseClient()
    private val folder = File(app.cacheDir, "verified-updates")
    private var pending: File? = null
    private var job: Job? = null

    init {
        if (prefs.getInt("code", 0) != BuildConfig.VERSION_CODE) {
            folder.listFiles()?.forEach { it.delete() }
            prefs.edit { putInt("code", BuildConfig.VERSION_CODE) }
        }
    }

    fun automatic(value: Boolean) {
        prefs.edit { putBoolean("automatic", value) }
        mutable.update { it.copy(automatic = value) }
        if (value) onForeground()
    }

    fun onForeground() {
        val elapsed = System.currentTimeMillis() - prefs.getLong("checked", 0)
        val s = state.value
        if (s.automatic && !s.busy && s.verified == null && (elapsed < 0 || elapsed >= 86_400_000)) check()
    }

    private fun launchTask(message: String, task: suspend () -> Unit) {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, message = message, progress = null, verified = null) }
        pending = null
        job = viewModelScope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                notice("已取消")
                throw e
            } catch (e: Exception) {
                notice(when (e) {
                    is UpdateError -> e.hint
                    is IOException -> "读取失败，请检查网络、文件和可用空间后重试。"
                    else -> "无法解析或校验更新，请从发行页检查安装包。"
                })
            } finally {
                mutable.update { it.copy(busy = false, progress = null) }
            }
        }
    }

    fun notice(text: String) { mutable.update { it.copy(message = text) } }
    fun cancel() { job?.cancel() }

    fun check() = launchTask("正在检查 GitHub 正式版…") {
        prefs.edit { putLong("checked", System.currentTimeMillis()) }
        mutable.update { it.copy(release = null) }
        val release = withContext(Dispatchers.IO) { client.check(BuildConfig.VERSION_NAME) }
        mutable.update { it.copy(release = release, message = if (release == null)
            "已是最新正式版" else "发现新版本 v${release.version}") }
    }

    private fun progress(bytes: Long, length: Long) {
        mutable.update { it.copy(progress = if (length > 0) bytes.toFloat() / length else null,
            message = if (bytes == length) "正在校验安装包…" else "已读取 ${bytes / 1024} KiB") }
    }

    fun prepare(uri: Uri? = null) = launchTask(if (uri == null) "正在下载…" else "正在读取本地文件…") {
        val release = if (uri == null) state.value.release else null
        val (file, version) = withContext(Dispatchers.IO) {
            val temp = File.createTempFile("healthlink-", ".apk", app.cacheDir)
            try {
                val hash = temp.outputStream().use { output ->
                    if (uri != null) {
                        if (uri.scheme != "content") throw UpdateError("请使用系统文件选择器。")
                        app.contentResolver.openInputStream(uri)?.use {
                            streamApk(it, output, null, -1, ::progress)
                        } ?: throw UpdateError("无法打开所选文件。")
                    } else client.download(checkNotNull(release), output, ::progress)
                }
                ensureActive()
                val pm = app.packageManager
                val flags = PackageManager.GET_SIGNING_CERTIFICATES
                val candidate = pm.getPackageArchiveInfo(temp.absolutePath, flags)?.apkInfo()
                    ?: throw UpdateError("文件不是有效的已签名 APK。")
                validateApk(pm.getPackageInfo(app.packageName, flags).apkInfo(), candidate, release?.version)
                ensureActive()
                folder.mkdirs()
                folder.listFiles()?.forEach { it.delete() }
                val target = File(folder, "$hash.apk")
                if (!temp.renameTo(target)) throw UpdateError("无法保存安装包，请检查可用空间。")
                target to candidate.version
            } finally { temp.delete() }
        }
        pending = file
        mutable.update { it.copy(verified = version, release = release, message =
            if (uri == null) "SHA-256、签名、包名和版本校验通过" else "本地 APK 签名、包名和版本校验通过") }
    }

    fun installationIntent(): Intent? {
        val file = pending?.takeIf { it.isFile } ?: run {
            mutable.update { it.copy(message = "安装包已失效，请重新获取。", verified = null) }
            return null
        }
        if (!app.packageManager.canRequestPackageInstalls()) {
            notice("请允许 HealthLink 安装应用，返回后再次点安装。")
            return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
        }
        notice("请在系统安装窗口确认更新。")
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
