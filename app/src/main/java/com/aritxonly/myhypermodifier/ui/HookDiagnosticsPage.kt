package com.aritxonly.myhypermodifier

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.util.UUID

private val hosts = linkedMapOf(
    "com.bbk.launcher2" to "系统桌面",
    GeminiAssistant.HOST to "蓝心小 V",
    "com.android.systemui" to "系统界面",
    "com.vivo.systemuiplugin" to "控制中心插件",
    "com.vivo.moodcube" to "变形器",
    "system_server" to "Android 系统框架",
)

@Composable
internal fun HookDiagnosticsPage() {
    val context = LocalContext.current
    val remote = OriginApp.diagnostics
    val scope = OriginApp.scopeNames
    val replies = remember(remote) { mutableStateMapOf<String, Map<String, String>>() }
    var request by remember(remote) { mutableStateOf(UUID.randomUUID().toString()) }
    var expired by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request) { delay(3000); expired = true }
    DisposableEffect(request, remote) {
        replies.clear()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (request != intent.getStringExtra(HookReport.REQUEST)) return
                val host = intent.getStringExtra("host") ?: return
                if (host !in hosts) return
                val points = intent.getBundleExtra("points") ?: return
                replies[host] = points.keySet().sorted().associateWith { points.getString(it).orEmpty() }
            }
        }
        if (remote != null) {
            context.registerReceiver(receiver, IntentFilter(HookReport.ACTION), Context.RECEIVER_EXPORTED)
            remote.edit().putString(HookReport.REQUEST, request).apply()
        }
        onDispose { if (remote != null) context.unregisterReceiver(receiver) }
    }
    fun points(host: String): Map<String, String> {
        val response = replies[host] ?: return emptyMap()
        val expected = when (host) {
            GeminiAssistant.HOST -> listOf(GeminiAssistant.POINT)
            "com.bbk.launcher2" -> listOf("桌面图标合成", "小文件夹底板", LauncherSurfaceCorners.COVER_CLIP,
                FolderPreviewIcons.POINT,
                ExpandedFolderIcons.POINT, "Dock 图标圆角测量", "Dock 图标绘制",
                DrawerModules.POINT, DrawerModules.LIST_POINT)
            "com.android.systemui" -> listOf("移动信号图标", "音乐卡圆角", "控制中心插件加载")
            "system_server" -> listOf("应用缩放配置回调", "写入应用缩放 DPI")
            else -> emptyList()
        }
        return expected.associateWith { "暂无记录" } + response
    }
    fun state(host: String) = when {
        remote == null -> "框架未连接"
        host in replies -> "进程已回应"
        host !in scope && !(host == "system_server" && ("system" in scope || "android" in scope)) -> "未加入作用域"
        !expired -> "正在查询"
        else -> "本次未收到回应，检查进程是否已加载此版模块"
    }
    val build = "${Build.MODEL} · ${Build.DISPLAY} · OriginModifier ${BuildConfig.VERSION_NAME}"
    SettingsSection {
        SettingItem("运行环境", build)
        SettingItem("刷新诊断", "操作一次对应功能后刷新。插件也可能运行在系统界面进程中。", enabled = remote != null,
            onClick = { request = UUID.randomUUID().toString() })
        SettingItem("复制诊断报告", "包含当前系统版本、进程回应及 Hook 记录", onClick = {
            val report = buildString {
                appendLine(build)
                hosts.forEach { (host, _) ->
                    appendLine("$host · ${state(host)}")
                    points(host).forEach { (point, result) -> appendLine("  $point · $result") }
                }
            }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Hook 诊断", report))
        })
    }
    hosts.forEach { (host, title) ->
        SettingsSection(topLabel = title) {
            SettingItem(state(host), host)
            points(host).forEach { (point, result) -> SettingItem(point, result) }
        }
    }
}
