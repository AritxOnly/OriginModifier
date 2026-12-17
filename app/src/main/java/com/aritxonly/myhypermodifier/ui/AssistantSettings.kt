package com.aritxonly.myhypermodifier

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private data class AssistantStatus(val google: Boolean, val text: String, val screenshot: String)

private fun readAssistant(context: Context): AssistantStatus {
    fun status(key: String) = when (runCatching {
        Settings.Secure.getString(context.contentResolver, key)
    }.getOrNull()) {
        "1" -> "已开启"
        "0" -> "已关闭"
        else -> "请在系统中确认"
    }
    return AssistantStatus(
        runCatching { GeminiAssistant.googleSelected(context) }.getOrDefault(false),
        status("assist_structure_enabled"), status("assist_screenshot_enabled")
    )
}

@Composable
internal fun AssistantSettings(prefs: SharedPreferences?) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf(readAssistant(context)) }
    var enabled by remember(prefs) {
        mutableStateOf(prefs?.getBoolean(GeminiAssistant.ENABLED, false) == true)
    }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) status = readAssistant(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun launch(intent: Intent) = runCatching { context.startActivity(intent) }.isSuccess

    SettingsSection(topLabel = "蓝心小 V") {
        SettingsSwitchItem("使用 Gemini 唤起", "解锁后，将电源键、导航手势和小 V 语音唤醒转交 Google。关闭此项会恢复小 V 入口，系统默认助理需单独修改。",
            enabled, {
                enabled = it
                prefs?.edit()?.putBoolean(GeminiAssistant.ENABLED, it)?.apply()
            }, enabled = prefs != null)
        val scoped = GeminiAssistant.HOST in OriginApp.scopeNames
        SettingItem(if (scoped) "蓝心小 V 已加入作用域" else "设置 LSPosed 作用域",
            if (scoped) "更新模块或首次勾选后，重启蓝心小 V 进程。保留原有的系统唤醒手势。"
            else "在 LSPosed 勾选蓝心小 V（${GeminiAssistant.HOST}），然后重启该进程。")
    }
    SettingsSection(topLabel = "系统助理与识屏") {
        NavigationSettingItem("默认数字助理",
            if (status.google) "当前为 Google" else "请选择 Google。完成前，原有唤起方式保持不变。",
            onClick = {
                if (!launch(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) &&
                    !launch(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)))
                    message("请在系统设置中搜索「默认数字助理」")
            })
        NavigationSettingItem("打开 Gemini", "在 Google 中选择 Gemini，完成首次设置。如需识屏，在「屏幕上下文」中允许使用屏幕文字和截图。",
            onClick = {
                val intent = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.bard")
                if (intent == null || !launch(intent)) message("请先安装或启用 Gemini")
            })
        SettingItem("系统识屏权限", "屏幕文字${status.text}，截图${status.screenshot}。仅在你允许时由系统提供给助理。")
        SettingItem("测试系统助理", "在本页请求浮层。测试通过后，到其他应用长按电源键验证唤起和识屏。",
            enabled = status.google && activity != null, onClick = {
                if (!runCatching { activity?.showAssist(null) == true }.getOrDefault(false))
                    message("系统未接受请求，请检查 Google 助理设置")
            })
    }
}
