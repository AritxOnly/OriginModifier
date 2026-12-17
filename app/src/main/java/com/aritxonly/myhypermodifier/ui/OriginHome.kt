package com.aritxonly.myhypermodifier

import kotlinx.coroutines.launch
import android.content.Context
import android.content.SharedPreferences
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Build
import android.os.Looper
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aritxonly.deadliner.ui.material.glass.DeadlinerGlassRecipes
import com.aritxonly.deadliner.ui.material.glass.LocalImmersiveTopBarEnabled
import com.aritxonly.deadliner.ui.material.glass.LocalTopBarButtonMaterialProgress
import com.aritxonly.deadliner.ui.material.glass.SoftGlassIconButton
import com.aritxonly.deadliner.ui.material.glass.SoftGlassSurface
import com.aritxonly.deadliner.ui.base.TabRow
import com.aritxonly.deadliner.ui.base.rememberTopBarMaterialScrollObserver
import com.aritxonly.myhypermodifier.adaptive.MiuixFloatingTabBar
import com.aritxonly.myhypermodifier.adaptive.isWideSettingsLayout
import com.aritxonly.myhypermodifier.adaptive.LocalDockScrollFraction
import com.aritxonly.myhypermodifier.adaptive.MiuixFloatingTabBarDefaults
import com.aritxonly.myhypermodifier.adaptive.MiuixFloatingTabItem
import com.aritxonly.deadliner.ui.navigation.floatingNavigationShadow
import com.aritxonly.deadliner.ui.theme.LocalAdvancedMaterialBackdrop
import com.aritxonly.deadliner.ui.theme.LocalAdvancedMaterialSpec
import com.kyant.shapes.Capsule
import java.util.concurrent.TimeUnit
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import com.aritxonly.myhypermodifier.adaptive.AdaptiveSmallTopAppBar as SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import com.aritxonly.myhypermodifier.adaptive.AdaptiveMiuixTopAppBar as TopAppBar
import com.aritxonly.myhypermodifier.adaptive.AdaptiveMiuixScrollBehavior as MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable private fun floatingItems(): List<MiuixFloatingTabItem> {
    val home = rememberVectorPainter(MiuixIcons.Settings); val about = rememberVectorPainter(MiuixIcons.Contacts)
    return listOf(MiuixFloatingTabItem("home", "主页", home, home), MiuixFloatingTabItem("about", "关于", about, about))
}

@Composable
internal fun NavigationSettingItem(
    title: String,
    summary: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    leadingContent: @Composable (() -> Unit)? = null,
) = SettingItem(
    headlineText = title,
    supportingText = summary,
    enabled = enabled,
    onClick = onClick,
    leadingContent = leadingContent,
    trailingContent = {
        Icon(
            painter = rememberVectorPainter(MiuixIcons.ChevronForward),
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(16.dp),
        )
    },
)

@Composable
private fun RestartScopeTopBarButton(onClick: () -> Unit) = AdvancedTopBarIconButton(onClick = onClick) {
    Icon(
        painter = rememberVectorPainter(MiuixIcons.Refresh),
        contentDescription = "重新启动以应用修改",
        tint = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.size(22.dp),
    )
}

@Composable
private fun BackIconButton(onClick: () -> Unit) = AdvancedTopBarIconButton(onClick = onClick) {
    Icon(
        painter = rememberVectorPainter(MiuixIcons.ChevronBackward),
        contentDescription = "返回主页",
        tint = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.size(22.dp),
    )
}

/** Local copy of Deadliner's immersive top-bar action, backed by the shared glass material host. */
@Composable
private fun AdvancedTopBarIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (LocalImmersiveTopBarEnabled.current) {
        SoftGlassIconButton(
            onClick = onClick,
            materialAlpha = LocalTopBarButtonMaterialProgress.current,
            content = content,
        )
    } else {
        IconButton(onClick = onClick, content = content)
    }
}

/** Keeps scope restart as the standalone soft-glass action beside the floating bottom tab bar. */
@Composable
private fun RestartScopeGlassButton(onClick: () -> Unit) {
    val advancedMaterial = LocalAdvancedMaterialSpec.current
    SoftGlassSurface(
        modifier = Modifier
            .size(MiuixFloatingTabBarDefaults.Height)
            .floatingNavigationShadow(
                shape = Capsule(),
                isDark = MiuixTheme.colorScheme.onSurface.luminance() > 0.5f,
            ),
        shape = Capsule(),
        recipe = DeadlinerGlassRecipes.floatingNavigation(advancedMaterial.fineTuning),
        backdrop = LocalAdvancedMaterialBackdrop.current,
    ) {
        Box(
            modifier = Modifier.fillMaxSize().clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = rememberVectorPainter(MiuixIcons.Refresh),
                contentDescription = "重新启动以应用修改",
                tint = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.size(androidx.compose.ui.unit.lerp(24.dp, 20.dp, LocalDockScrollFraction.current)),
            )
        }
    }
}
@Composable
private fun ModuleStatusHero(
    health: ModuleHealth,
    onClick: () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    // Success and warning are app-owned semantic pairs; Miuix provides the error pair.
    val accent = when (health.indicator) {
        ModuleHealthIndicator.Ready -> if (dark) Color(0xFF38D169) else Color(0xFF20C764)
        ModuleHealthIndicator.Warning -> if (dark) Color(0xFFFFC461) else Color(0xFF996000)
        ModuleHealthIndicator.Unavailable -> MiuixTheme.colorScheme.error
        ModuleHealthIndicator.Pending -> MiuixTheme.colorScheme.onSurfaceVariantActions
    }
    val container = when (health.indicator) {
        ModuleHealthIndicator.Ready -> if (dark) Color(0xFF153D28) else Color(0xFFDDF8E6)
        ModuleHealthIndicator.Warning -> if (dark) Color(0xFF463419) else Color(0xFFFFF0D4)
        ModuleHealthIndicator.Unavailable -> MiuixTheme.colorScheme.errorContainer
        ModuleHealthIndicator.Pending -> MiuixTheme.colorScheme.surfaceVariant
    }
    val foreground = if (health.indicator == ModuleHealthIndicator.Unavailable)
        MiuixTheme.colorScheme.onErrorContainer else MiuixTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .heightIn(min = 144.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(container)
            .clickable(onClick = onClick),
    ) {
        // Static vector artwork reuses the existing hero rendering path.
        if (health.indicator != ModuleHealthIndicator.Pending) {
            Icon(
                painter = painterResource(when (health.indicator) {
                    ModuleHealthIndicator.Ready -> R.drawable.ic_module_status_ready
                    ModuleHealthIndicator.Warning -> R.drawable.ic_module_status_warning
                    else -> R.drawable.ic_module_status_unavailable
                }),
                contentDescription = null,
                tint = accent.copy(alpha = 0.22f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 28.dp, y = 28.dp)
                    .size(128.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 18.dp),
        ) {
            Text(
                text = health.title,
                color = foreground,
                style = MiuixTheme.textStyles.title3,
            )
            Text(
                text = "版本：${BuildConfig.VERSION_NAME} · OriginOS 7",
                color = foreground,
                style = MiuixTheme.textStyles.body2,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = "${health.summary}",
                color = foreground,
                style = MiuixTheme.textStyles.body2,
            )
        }
    }
}




@Composable
fun OriginSettings(detail: String? = null, close: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("origin_ui", Context.MODE_PRIVATE) }
    val remote = OriginApp.preferences
    val scoped = OriginApp.scoped
    val health = when {
        remote == null -> ModuleHealth(ModuleHealthIndicator.Unavailable, "框架未连接", "请在 LSPosed 启用 OriginModifier")
        !scoped -> ModuleHealth(ModuleHealthIndicator.Warning, "系统界面未授权", "请勾选 com.android.systemui")
        else -> ModuleHealth(ModuleHealthIndicator.Ready, "LSPosed 已连接", "系统界面已在作用域内")
    }
    val dark = isSystemInDarkTheme()
    val colors = remember(dark) { MhmPresetColors.material(dark) }
    var root by rememberSaveable { mutableStateOf("home") }
    var section by rememberSaveable { mutableIntStateOf(prefs.getInt("home_section", 1)) }
    val wide = isWideSettingsLayout()
    val home = detail == null && root == "home"
    val scroll = MiuixScrollBehavior(canScroll = { home && !wide })
    val glassScroll = rememberScrollState()
    val systemScroll = rememberScrollState()
    val detailScroll = rememberScrollState()
    val observer = rememberTopBarMaterialScrollObserver(if (wide) 2 else section)
    LaunchedEffect(home, section, wide, observer) {
        if (home) snapshotFlow { (if (wide) maxOf(glassScroll.value, systemScroll.value)
            else if (section == 0) glassScroll.value else systemScroll.value).toFloat() }
            .collect(observer::updateAbsoluteScrollDistance)
    }
    var pageProgress by remember(detail, root) { mutableFloatStateOf(0f) }
    val progress = if (home) observer.progress else pageProgress
    val buttonProgress by animateFloatAsState(progress.coerceIn(0f, 1f), tween(220, easing = FastOutSlowInEasing), label = "toolbar")
    var showRestart by rememberSaveable { mutableStateOf(false) }
    val restart = { showRestart = true }
    fun open(label: String) {
        context.startActivity(Intent(context, DetailSettingsActivity::class.java).putExtra("page", label))
    }
    val items = floatingItems()
    MiuixTheme(colors = remember(colors) { MhmPresetColors.miuix(colors, dark) }) {
        CompositionLocalProvider(LocalTopBarButtonMaterialProgress provides buttonProgress) {
        MaterialTheme(colorScheme = colors) {
            DeadlinerMiuixScaffold(
                scrollProgress = progress,
                navigationItems = if (detail == null) items else emptyList(), selectedKey = root,
                onNavigationSelected = { root = it.key }, navigationAction = { RestartScopeGlassButton(restart) },
                topBar = {
                    if (home) Column(Modifier.fillMaxWidth()) {
                        TopAppBar(title = "主页", largeTitle = "主页", color = Color.Transparent, scrollBehavior = scroll,
                            actions = { if (wide) RestartScopeTopBarButton(restart) })
                        if (!wide) TabRow(tabs = listOf("柔光玻璃", "系统界面"), selectedTabIndex = section,
                            onTabSelected = { section = it; prefs.edit().putInt("home_section", it).apply() },
                            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
                    } else if (detail != null) SmallTopAppBar(detail, Color.Transparent, MiuixTheme.colorScheme.onSurface,
                        navigationIcon = { BackIconButton(close) }, actions = { if (detail != "捐赠" && detail != "默认助理") RestartScopeTopBarButton(restart) })
                    else if (wide) TopAppBar(title = "关于", color = Color.Transparent, actions = { RestartScopeTopBarButton(restart) })
                    else Spacer(Modifier.fillMaxWidth().height(88.dp))
                },
                modifier = if (home) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier,
                bottomBar = {
                    if (detail == null) {
                        val inset = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
                        Row(Modifier.fillMaxWidth().navigationEdgeMask(coverageHeight = MiuixFloatingTabBarDefaults.Height + 36.dp + inset)
                            .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            MiuixFloatingTabBar(items, root, onItemSelected = { root = it.key })
                            Spacer(Modifier.width(12.dp))
                            RestartScopeGlassButton(restart)
                        }
                    }
                },
                overlay = { OriginRestartDialog(showRestart) { showRestart = false } },
            ) { padding ->
                when {
                    home && wide -> Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { OriginDashboard(padding, glassScroll, 0, true, health, ::open) }
                        Box(Modifier.weight(1f)) { OriginDashboard(padding, systemScroll, 1, true, health, ::open) }
                    }
                    home -> OriginDashboard(padding, if (section == 0) glassScroll else systemScroll, section, false, health, ::open)
                    detail == null -> OriginAbout(padding, { pageProgress = it }, ::open)
                    detail == "应用显示缩放" -> AppDensityPage(remote, Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp))
                    detail == "状态栏" -> StatusIconEditor(remote, padding) { pageProgress = it }
                    detail == "捐赠" -> DonationSettingsPage(padding) { pageProgress = it }
                    else -> SettingsScrollPage(padding, { pageProgress = it }, detailScroll) {
                        when (detail) {
                            "底栏柔光玻璃参数调节" -> OriginGlassSettings()
                            "Font Scales" -> FontScalePage(remote, scoped)
                            "系统桌面" -> DesktopCornerControls(remote)
                            "默认助理" -> AssistantSettings(remote)
                            "变形器与桌面" -> {
                                var selected by remember(remote) { mutableIntStateOf(remote?.getInt("bound_level", -1) ?: -1) }
                                SettingsSection(topLabel = "桌面、卡片和通知圆角生效的档位") {
                                    listOf("所有档位", "档位 0 · 5 dp", "档位 1 · 系统默认", "档位 2 · 21 dp", "档位 3 · 30 dp").forEachIndexed { i, title ->
                                        SettingItem(title, if (selected == i - 1) "已选择" else "", enabled = remote != null,
                                            onClick = { selected = i - 1; remote?.edit()?.putInt("bound_level", selected)?.apply() })
                                    }
                                }
                                if (selected >= 0) OriginControl(remote, "system_corner_dp", "所选档位的系统公共圆角", 48, 24)
                                SettingsSection {
                                    NavigationSettingItem("桌面圆角", "统一调整图标、文件夹封面、卡片和搜索框", onClick = { open("系统桌面") })
                                    NavigationSettingItem("系统公共元素", "修改公共圆角后，在原生设置中重新选择绑定档位", onClick = {
                                        context.startActivity(Intent("com.bbk.launcher2.action.COMMON_ELEMENTS_SETTINGS_ACTIVITY").setPackage("com.bbk.launcher2"))
                                    })
                                    NavigationSettingItem("系统图标样式", "打开桌面原生图标设置", onClick = {
                                        context.startActivity(Intent("com.bbk.launcher2.action.ICON_SETTINGS_ACTIVITY").setPackage("com.bbk.launcher2"))
                                    })
                                }
                            }
                            "通知/控制中心" -> {
                                OriginControl(remote, "qs", "控制中心默认圆角", 48, 24)
                                OriginControl(remote, "qs_music", "音乐卡", 48, 24)
                                OriginControl(remote, "qs_iot", "连接中心", 48, 24)
                                OriginControl(remote, "qs_connection", "左上角 Wi-Fi 组合卡片", 48, 24)
                                OriginControl(remote, "qs_tile", "普通快捷磁贴", 48, 24)
                                OriginControl(remote, "qs_brightness", "亮度条", 48, 24)
                                OriginControl(remote, "qs_volume", "音量条", 48, 24)
                                OriginControl(remote, "notification", "通知卡片", 48, 24)
                            }
                            "Hook 诊断" -> HookDiagnosticsPage()
                            "兼容与恢复" -> SettingsSection {
                                NavigationSettingItem("Hook 诊断", "查看目标进程和注入点", onClick = { open("Hook 诊断") })
                                SettingItem(health.title, health.summary)
                                OriginApp.scopeNames.sorted().forEach { SettingItem(it, "已加入作用域") }
                            }

                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
internal fun StatusBarGeneralControls(remote: SharedPreferences?, allowCompact: Boolean, defaultCompact: Boolean) {
    val oldScale = remember(remote) { remote?.getInt(StatusBarScale.LEGACY, -1) ?: -1 }
    OriginControl(remote, StatusBarScale.CLOCK, "时钟缩放", 130, 100,
        min = 70, label = "时钟大小", percent = true, storedDefault = oldScale,
        summary = "调整状态栏的小时钟，100% 为系统大小")
    OriginControl(remote, StatusBarScale.ICONS, "图标缩放", 130, 100,
        min = 70, label = "图标大小", percent = true, storedDefault = oldScale,
        summary = "调整状态栏和锁屏顶栏的图标，锁屏左侧运营商也随之缩放")
    var hide by remember(remote) { mutableStateOf(remote?.getBoolean("hide_network_arrows", false) ?: false) }
    var compact by remember(remote, defaultCompact) { mutableStateOf(remote?.getBoolean("compact_status_icons", defaultCompact) ?: defaultCompact) }
    SettingsSection(topLabel = "网络与间距") {
        SettingsSwitchItem("隐藏网络箭头", "隐藏 Wi-Fi 和移动数据的上下行指示", hide, {
            hide = it; remote?.edit()?.putBoolean("hide_network_arrows", it)?.apply()
        }, enabled = remote != null)
        SettingsSwitchItem("紧凑图标间距", "状态图标之间最多保留 1 dp", compact, {
            compact = it; remote?.edit()?.putBoolean("compact_status_icons", it)?.apply()
        }, enabled = remote != null && allowCompact)
    }
    OriginControl(remote, "left_edge", "左边距", 64, 20, label = "边距",
        summary = "调整时钟或锁屏运营商到屏幕左侧的距离")
    OriginControl(remote, "right_edge", "右边距", 64, 20, label = "边距",
        summary = "调整状态栏和锁屏电池到屏幕右侧的距离")
}

@Composable
private fun OriginDashboard(padding: PaddingValues, scroll: ScrollState, section: Int, wide: Boolean,
    health: ModuleHealth, open: (String) -> Unit) {
    SettingsScrollPage(padding, {}, scroll) {
        if (wide) Text(if (section == 0) "柔光玻璃" else "系统界面", style = MiuixTheme.textStyles.title2, modifier = Modifier.padding(vertical = 12.dp))
        if (section == 0) {
            SettingsSection { NavigationSettingItem("捐赠", "支持 OriginModifier 的持续开发", onClick = { open("捐赠") },
                leadingContent = { HomeSystemIcon(R.drawable.ic_home_donation, Color(0xFFC52C79)) }) }
            SettingsSection { NavigationSettingItem("底栏柔光玻璃参数调节", "预览与自定义", onClick = { open("底栏柔光玻璃参数调节") }) }
        } else {
            ModuleStatusHero(health) { open("兼容与恢复") }
            SettingsSection {
                NavigationSettingItem("Hook 诊断", "检查注入、回调和失败原因", onClick = { open("Hook 诊断") })
                NavigationSettingItem("默认助理", "用 Gemini 接管蓝心小 V 的唤起手势", onClick = { open("默认助理") })
                NavigationSettingItem("变形器与桌面", "档位绑定、系统公共圆角", onClick = { open("变形器与桌面") })
            }
            SettingsSection {
                OriginEntry("通知/控制中心", R.drawable.ic_home_bottom_panel_close, Color(0xFF2565E8), open)
                OriginEntry("系统桌面", R.drawable.ic_home_home, Color(0xFF5276C7), open)
                OriginEntry("状态栏", R.drawable.ic_home_signal_cellular_alt, Color(0xFF087EBA), open)
                OriginEntry("Font Scales", R.drawable.ic_home_settings, Color(0xFF607D8B), open)
                OriginEntry("应用显示缩放", R.drawable.ic_home_apps, Color(0xFF5276C7), open)
            }
        }
    }
}

@Composable
private fun OriginEntry(title: String, icon: Int, tint: Color, open: (String) -> Unit) {
    NavigationSettingItem(title, "", onClick = { open(title) }, leadingContent = { HomeSystemIcon(icon, tint) })
}
@Composable internal fun SettingsScrollPage(
    padding: PaddingValues,
    onScroll: (Float) -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable () -> Unit,
) {
    val progress by remember(scrollState) { derivedStateOf { (scrollState.value / 32f).coerceIn(0f, 1f) } }
    LaunchedEffect(progress) { onScroll(progress) }
    Column(Modifier.fillMaxSize().verticalScroll(scrollState).padding(padding).padding(horizontal = 16.dp).padding(bottom = 82.dp)) { content() }
}

internal fun Context.openWebPage(url: String) {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

/** Directly adapted from Deadliner's AboutSettings floating-glow backdrop. */
@Composable
internal fun AboutFloatingBackground(modifier: Modifier = Modifier, alpha: Float) {
    val transition = rememberInfiniteTransition(label = "aboutFloatingBackground")
    val horizontalOffset = transition.animateFloat(-0.12f, 0.12f, infiniteRepeatable(tween(7_500, easing = LinearEasing), RepeatMode.Reverse), label = "aboutBackgroundHorizontalOffset")
    val verticalOffset = transition.animateFloat(0.08f, -0.08f, infiniteRepeatable(tween(5_600, easing = LinearEasing), RepeatMode.Reverse), label = "aboutBackgroundVerticalOffset")
    val accentOffset = transition.animateFloat(-0.08f, 0.1f, infiniteRepeatable(tween(6_400, easing = LinearEasing), RepeatMode.Reverse), label = "aboutBackgroundAccentOffset")
    val gold = colorResource(R.color.origin_gold)
    val copper = colorResource(R.color.origin_copper)
    val orangeGold = colorResource(R.color.origin_orange_gold)
    val surface = MaterialTheme.colorScheme.surface
    Canvas(modifier) {
        drawRect(surface)
        if (alpha <= 0f) return@Canvas
        val radius = maxOf(size.width, size.height) * 0.9f
        fun center(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        val first = center(0.18f + horizontalOffset.value, 0.22f + verticalOffset.value)
        val second = center(0.86f - horizontalOffset.value, 0.66f - verticalOffset.value)
        val third = center(0.52f + accentOffset.value, 0.96f - accentOffset.value)
        drawCircle(Brush.radialGradient(listOf(gold.copy(alpha = 0.22f * alpha), gold.copy(alpha = 0f)), first, radius), radius, first)
        drawCircle(Brush.radialGradient(listOf(copper.copy(alpha = 0.18f * alpha), copper.copy(alpha = 0f)), second, radius), radius * 0.86f, second)
        drawCircle(Brush.radialGradient(listOf(orangeGold.copy(alpha = 0.16f * alpha), orangeGold.copy(alpha = 0f)), third, radius * 0.7f), radius * 0.72f, third)
    }
}

@Composable
private fun OriginAbout(padding: PaddingValues, onScroll: (Float) -> Unit, open: (String) -> Unit) {
    val layoutDirection = LocalLayoutDirection.current
    val scroll = rememberScrollState()
    val wide = isWideSettingsLayout()
    val progress by remember { derivedStateOf { (scroll.value / 320f).coerceIn(0f, 1f) } }
    LaunchedEffect(progress) { onScroll(progress) }
    val information: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().height(if (wide) 260.dp else 404.dp)
            .padding(top = if (wide) 36.dp else 180.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(painterResource(R.drawable.ic_about_hypermodifier), null, Modifier.size(96.dp))
            Text("OriginModifier", style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
            Text("v${BuildConfig.VERSION_NAME}", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        SettingsSection(topLabel = "关于与致谢", containerAlpha = 0.5f + progress * 0.5f) {
            AuthorRow("AritxOnly", "authors/aritxonly.jpg", "https://github.com/AritxOnly")
            SettingItem("酷安 @科林斯家族一代目", "感谢 CSEntry 原作者提供桌面抽屉模块入口")
        }
    }
    val moduleContent: @Composable () -> Unit = {
        SettingsSection(topLabel = "模块", containerAlpha = 0.5f + progress * 0.5f) {
            NavigationSettingItem("兼容与恢复", "查看框架连接与作用域", onClick = { open("兼容与恢复") })
            NavigationSettingItem("捐赠", "", onClick = { open("捐赠") })
        }
        SettingsSection(topLabel = "使用的库", containerAlpha = 0.5f + progress * 0.5f) {
            SettingItem("LSPosed API", "模块运行时 API 102")
            SettingItem("MIUIX Compose", "界面组件、图标与模糊效果")
            SettingItem("Jetpack Compose", "Android 声明式界面")
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (progress < 1f) AboutFloatingBackground(Modifier.fillMaxSize(), alpha = 1f - progress)
        if (wide) {
            Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(padding).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)
                    .padding(horizontal = 16.dp).padding(bottom = 82.dp)) { information() }
                Column(Modifier.weight(1f)
                    .padding(horizontal = 16.dp).padding(bottom = 82.dp)) { moduleContent() }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(
                start = padding.calculateLeftPadding(layoutDirection),
                end = padding.calculateRightPadding(layoutDirection),
                bottom = padding.calculateBottomPadding(),
            ).padding(horizontal = 16.dp).padding(bottom = 82.dp)) {
                information()
                moduleContent()
            }
        }
    }
}

