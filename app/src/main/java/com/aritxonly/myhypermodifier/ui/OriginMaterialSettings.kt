package com.aritxonly.myhypermodifier

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aritxonly.deadliner.ui.theme.createAdvancedMaterialSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object SettingsItemDefaults { val HorizontalPadding = 24.dp }
@Composable internal fun SettingsHeroSection(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    SettingsSection(modifier = modifier, content = content)

private const val RecipeKey = "ui_glass_recipe"
@Composable private fun materialPrefs(): SharedPreferences {
    val context = LocalContext.current
    return remember(context) { context.getSharedPreferences("origin_ui", Context.MODE_PRIVATE) }
}
@Composable internal fun rememberOriginMaterialSpec(): com.aritxonly.deadliner.ui.theme.AdvancedMaterialSpec {
    val prefs = materialPrefs()
    fun read() = NavigationGlassParameters.decode(prefs.getString(RecipeKey, "").orEmpty())
    var recipe by remember(prefs) { mutableStateOf(read()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == RecipeKey) recipe = read() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return remember(recipe) { createAdvancedMaterialSpec(true, recipe.blurRadius, recipe.fineTuning) }
}

@Composable internal fun OriginGlassSettings() {
    val prefs = materialPrefs()
    val context = LocalContext.current
    var preview by remember { mutableStateOf(NavigationGlassParameters.decode(prefs.getString(RecipeKey, "").orEmpty())) }
    fun commit(value: NavigationGlassParameters) {
        preview = value.normalized()
        prefs.edit().putString(RecipeKey, preview.encode()).apply()
    }
    SettingsSection(topLabel = "模糊度") {
        NavigationMaterialRadiusSlider(preview.blurRadius, true, { preview = preview.copy(blurRadius = it) }, { commit(preview) })
    }
    AdvancedMaterialPreviewCard(preview.blurRadius, preview.fineTuning, true)
    SettingsSection(topLabel = "模块界面材质") {
        AdvancedMaterialFineTuningPanel(preview.fineTuning, { preview = preview.copy(fineTuning = it) },
            { commit(preview) }, { commit(preview.copy(fineTuning = it)) }, {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("OriginModifier", preview.encode()))
            }, { commit(NavigationGlassParameters.Default) })
    }
}

@Composable internal fun OriginRestartDialog(show: Boolean, dismiss: () -> Unit) {
    if (!show) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    DeadlinerMiuixDialog(true, "重启系统界面", "状态栏和控制中心将短暂关闭，需要 Root 授权。", { if (!running) dismiss() }) {
        SettingItem("重启系统界面", if (running) "正在执行…" else "com.android.systemui", enabled = !running, onClick = {
            running = true
            scope.launch {
                val success = withContext(Dispatchers.IO) { runCatching {
                    ProcessBuilder("su", "-c", "killall com.android.systemui").start().waitFor() == 0
                }.getOrDefault(false) }
                Toast.makeText(context, if (success) "已请求重启系统界面" else "重启失败，请检查 Root 授权", Toast.LENGTH_SHORT).show()
                dismiss()
            }
        })
        SettingItem("取消", "", enabled = !running, onClick = dismiss)
    }
}
