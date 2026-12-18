package com.personal.healthbridge

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun UpdatePanel(model: UpdateModel) {
    val s by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.prepare(uri)
    }
    Panel("应用更新") {
        Field("当前版本", "v${BuildConfig.VERSION_NAME} · 正式版")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("打开应用时检查更新", Modifier.weight(1f))
            Switch(s.automatic, model::automatic)
        }
        Text("自动检查每天最多一次。只查询 GitHub 正式版，不发送健康数据或密钥。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (s.message.isNotBlank()) Text(s.message, style = MaterialTheme.typography.titleSmall)
        s.release?.notes?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        when {
            s.busy -> {
                val progress = s.progress
                if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Action("取消", true, model::cancel)
            }
            else -> {
                if (s.verified != null) {
                    Primary("安装 v${s.verified}", true) {
                        try {
                            model.installationIntent()?.let { context.startActivity(it) }
                        } catch (_: RuntimeException) {
                            model.notice("系统未允许安装。请在设置中查看安装权限，或通过发行页下载。")
                        }
                    }
                } else if (s.release != null) {
                    Primary("下载 v${s.release?.version}", true) { model.prepare() }
                }
                Action(if (s.release == null) "检查更新" else "重新检查", true, model::check)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = {
                        try { picker.launch(arrayOf(APK_TYPE, "application/octet-stream")) }
                        catch (_: RuntimeException) { model.notice("系统文件选择器不可用。") }
                    }) { Text("选择本地 APK") }
                    TextButton(onClick = {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$RELEASE_PAGE/latest"))) }
                        catch (_: RuntimeException) { model.notice("无法打开浏览器。") }
                    }) { Text("查看发行页") }
                }
            }
        }
    }
}
