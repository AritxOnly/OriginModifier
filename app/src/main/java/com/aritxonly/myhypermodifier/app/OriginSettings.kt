package com.aritxonly.myhypermodifier

import android.app.Application
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.theme.MiuixTheme

class OriginApp : Application(), XposedServiceHelper.OnServiceListener {
    companion object {
        var diagnostics by mutableStateOf<SharedPreferences?>(null)
            private set
        var scopeNames by mutableStateOf(emptySet<String>())
            private set
        var scoped by mutableStateOf(false)
            private set
        var preferences by mutableStateOf<SharedPreferences?>(null)
            private set
    }
    private val main = Handler(Looper.getMainLooper())
    override fun onCreate() {
        super.onCreate()
        XposedServiceHelper.registerListener(this)
    }
    override fun onServiceBind(service: XposedService) {
        val remote = service.getRemotePreferences("origin")
        val reports = service.getRemotePreferences(HookReport.PREFS)
        val names = service.scope.toSet()
        val enabled = "com.android.systemui" in names
        main.post { diagnostics = reports; scopeNames = names; scoped = enabled; preferences = remote }
    }
    override fun onServiceDied(service: XposedService) {
        main.post { diagnostics = null; scopeNames = emptySet(); scoped = false; preferences = null }
    }
}

@Composable
internal fun DesktopCornerControls(prefs: SharedPreferences?) {
    var modules by remember(prefs) { mutableStateOf(prefs?.getBoolean(DrawerModules.ENABLED, false) ?: false) }
    SettingsSection(topLabel = "桌面抽屉") {
        SettingsSwitchItem("LSPosed 模块页", "在桌面上滑后的「原子组件」右侧添加独立标签，可点击或左右滑动切换。",
            modules, {
                modules = it
                prefs?.edit()?.putBoolean(DrawerModules.ENABLED, it)?.apply()
            }, enabled = prefs != null)
    }
    var unified by remember(prefs) {
        mutableStateOf(prefs?.getBoolean(DesktopRadiusSettings.ENABLED, false) ?: false)
    }
    var systemIcons by remember(prefs) { mutableStateOf(prefs?.getBoolean(PackageIconShape.ENABLED, false) ?: false) }
    var dockIcons by remember(prefs) { mutableStateOf(prefs?.getBoolean(DesktopRadiusSettings.DOCK_ICONS, false) ?: false) }
    var radiusDp by remember(prefs) { mutableFloatStateOf(DesktopRadiusSettings.readDp(prefs)) }
    SettingsSection(topLabel = "桌面圆角") {
        SettingsSwitchItem("统一桌面圆角", "在所选变形器档位，同步图标、文件夹封面、组件、快捷卡片和搜索框；最近任务和通知卡片也使用桌面图标",
            unified, {
                unified = it
                prefs?.edit()?.putBoolean(DesktopRadiusSettings.ENABLED, it)?.apply()
            }, enabled = prefs != null)
        SettingsSwitchItem("跟随 Dock 圆角", "从系统 Dock 外框和内边距计算图标圆角，应用于 Dock 图标、1×1 和 2×1 文件夹封面及文件夹内的应用图标。",
            dockIcons, {
                dockIcons = it
                prefs?.edit()?.putBoolean(DesktopRadiusSettings.DOCK_ICONS, it)?.apply()
            }, enabled = prefs != null)
        SettingsSwitchItem("系统应用图标裁切", "按桌面图标圆角裁切系统接口返回的应用图标。将取图的应用加入 LSPosed 作用域，重启该应用后生效。",
            systemIcons, {
                systemIcons = it
                prefs?.edit()?.putBoolean(PackageIconShape.ENABLED, it)?.apply()
            }, enabled = prefs != null)
        if (unified) SettingsSliderItemWithLabel(
            label = "统一半径", value = radiusDp, valueRange = 0f..DesktopRadiusSettings.MAX_DP,
            onValueChange = {
                if (unified && radiusDp != it) {
                    radiusDp = it
                    prefs?.edit()?.putFloat(DesktopRadiusSettings.RADIUS_DP, it)?.apply()
                }
            },
            valueText = { java.lang.String.format(java.util.Locale.getDefault(), "%.1f dp", it) },
            enabled = prefs != null,
        )
    }
    if (!unified) {
        OriginControl(prefs, "desktop_icon", "应用图标圆角", 50, 24,
            label = "半径占图标宽度", percent = true, summary = "所选档位下，桌面、最近任务和通知卡片共用 1×1 应用图标")
        OriginControl(prefs, "desktop_folder", "文件夹封面与展开背景", 48, 24)
        OriginControl(prefs, "desktop_widget", "桌面组件与快捷卡片", 48, 24)
        OriginControl(prefs, "desktop_search", "搜索框", 48, 24)
    }
    OriginControl(prefs, "desktop_menu", "弹出菜单", 48, 24)
}

@Composable
internal fun OriginControl(
    prefs: SharedPreferences?, key: String, title: String, max: Int, initial: Int,
    min: Int = 0, label: String = "圆角半径", percent: Boolean = false,
    storedDefault: Int = -1,
    summary: String = if (key.startsWith("qs_")) "关闭后跟随控制中心默认圆角" else "关闭后恢复系统值",
) {
    var value by remember(prefs, key, storedDefault) { mutableIntStateOf(prefs?.getInt(key, storedDefault) ?: storedDefault) }
    fun save(next: Int) {
        if (next == value) return
        prefs?.edit()?.putInt(key, next)?.apply()
        value = next
    }
    SettingsSection(topLabel = title) {
        SettingsSwitchItem("自定义", summary, value >= 0, { save(if (it) initial else -1) }, enabled = prefs != null)
        if (value >= 0) SettingsSliderItemWithLabel(
            label = label, value = value.coerceIn(min, max).toFloat(), valueRange = min.toFloat()..max.toFloat(),
            onValueChange = { if (value >= 0) save(it.roundToInt()) }, enabled = prefs != null,
            valueText = { if (percent) "${it.roundToInt()}%" else "${it.roundToInt()} dp" },
        )
    }
}
