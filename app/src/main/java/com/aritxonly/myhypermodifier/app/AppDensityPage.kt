package com.aritxonly.myhypermodifier

import android.content.SharedPreferences
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class DensityApp(val pkg: String, val label: String)

@Composable
internal fun AppDensityPage(remote: SharedPreferences?, modifier: Modifier) {
    val pm = LocalContext.current.packageManager
    var rules by remember(remote) { mutableStateOf(remote?.let(AppDensity::read).orEmpty()) }
    var preset by remember(remote) { mutableStateOf(remote?.getBoolean(AppDensity.PRESET, false) == true) }
    val installed by produceState<List<DensityApp>?>(null, pm) {
        value = withContext(Dispatchers.IO) {
            pm.getInstalledApplications(0).filter(AppDensity::eligible).map {
                DensityApp(it.packageName, it.loadLabel(pm).toString())
            }.sortedWith(compareBy({ it.label.lowercase() }, { it.pkg }))
        }
    }
    val apps = remember(installed, rules) {
        val visible = installed.orEmpty()
        val missing = rules.keys - visible.map { it.pkg }.toSet()
        (visible + missing.sorted().map { DensityApp(it, it) }).sortedByDescending { it.pkg in rules }
    }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    fun save(pkg: String, percent: Int) {
        if (remote != null) rules = AppDensity.save(remote, pkg, percent)
        editing = null
    }
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 64.dp)) {
        item {
            SettingsSection {
                SettingsSwitchItem("第三方应用默认 96%", "QQ、微信和包名含 vivo 的第三方应用默认跟随系统，可单独调节。系统应用沿用系统倍率。关闭预设后恢复原有的逐应用设置。", preset, { next ->
                    remote?.let {
                        it.edit().putBoolean(AppDensity.PRESET, next).apply()
                        preset = next
                        rules = AppDensity.read(it)
                        editing = null
                    }
                }, enabled = remote != null)
                SettingItem("按应用设置显示倍率", "需在 LSPosed 勾选 Android 系统框架。保存后，重新启动对应应用进程即可生效。")
            }
        }
        if (installed == null) item { SettingItem("正在读取应用列表", "") }
        else items(apps, key = { it.pkg }) { app ->
            val percent = rules[app.pkg]
            val defaultPercent = AppDensity.defaultPercent(preset, app.pkg)
            val fallback = when {
                !preset -> "跟随系统"
                defaultPercent == 100 -> "预设排除 · 系统倍率"
                else -> "预设 ${defaultPercent}%"
            }
            SettingsSection {
                NavigationSettingItem(app.label, app.pkg + " · " + (percent?.let { "自定义 $it%" } ?: fallback),
                    enabled = remote != null, onClick = { editing = if (editing == app.pkg) null else app.pkg })
                if (editing == app.pkg) {
                    var draft by rememberSaveable(app.pkg, percent) { mutableIntStateOf(percent ?: defaultPercent) }
                    SettingsSliderItemWithLabel("显示倍率", draft.toFloat(),
                        AppDensity.MIN.toFloat()..AppDensity.MAX.toFloat(),
                        steps = AppDensity.MAX - AppDensity.MIN - 1, onValueChange = { draft = it.roundToInt() },
                        valueText = { "${it.roundToInt()}%" })
                    SettingItem("应用 $draft%", "", enabled = draft != percent, onClick = { save(app.pkg, draft) })
                    if (percent != null) SettingItem(if (preset) "跟随预设（${defaultPercent}%）" else "恢复系统倍率", "", onClick = { save(app.pkg, 0) })
                }
            }
        }
    }
}
