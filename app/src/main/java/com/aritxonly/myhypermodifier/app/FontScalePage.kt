package com.aritxonly.myhypermodifier

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun FontScalePage(remote: SharedPreferences?, scoped: Boolean) {
    val currentPercent = (LocalConfiguration.current.fontScale * 100).roundToInt()
    var applied by remember(remote) { mutableIntStateOf(remote?.getInt(GlobalFontScale.KEY, -1) ?: -1) }
    var draft by rememberSaveable { mutableIntStateOf(if (applied > 0) applied else currentPercent) }
    fun format(value: Int) = String.format(Locale.ROOT, "%.2f×", value / 100.0)
    fun save(value: Int) {
        remote?.edit()?.putInt(GlobalFontScale.KEY, value)?.apply()
        applied = value
    }
    SettingsSection {
        SettingsSwitchItem("接管全局字体倍率", "开启后保持指定倍率，关闭后恢复开启前的系统值。", applied > 0, {
            if (it) {
                draft = currentPercent
                save(draft)
            } else save(-1)
        }, enabled = remote != null && scoped)
    }
    if (applied > 0) {
        SettingsSection(topLabel = "系统当前倍率  " + format(currentPercent)) {
            val low = minOf(80, applied)
            val high = maxOf(130, applied)
            SettingsSliderItemWithLabel("目标倍率", draft.toFloat(), low.toFloat()..high.toFloat(),
                onValueChange = { draft = it.roundToInt() }, steps = high - low - 1,
                valueText = { format(it.roundToInt()) })
            NavigationSettingItem("应用 " + format(draft), "使用系统字号的应用会随之更新",
                enabled = remote != null && scoped && draft != applied, onClick = { save(draft) })
        }
    }
}
