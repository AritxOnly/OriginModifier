package com.aritxonly.myhypermodifier

import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aritxonly.deadliner.ui.navigation.ImmersiveTextTabRow
import com.aritxonly.myhypermodifier.StatusIconConfig.Geometry
import com.aritxonly.myhypermodifier.StatusIconConfig.Kind
import com.aritxonly.myhypermodifier.StatusIconConfig.Style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private val kinds = listOf(Kind.BATTERY, Kind.WIFI, Kind.MOBILE, Kind.OTHER)
private val Kind.label get() = when (this) {
    Kind.BATTERY -> "电池"
    Kind.WIFI -> "Wi-Fi"
    Kind.MOBILE -> "移动信号"
    Kind.OTHER -> "其他状态"
}
private val Style.label get() = when (this) {
    Style.SYSTEM -> "系统"
    Style.COLOR_OS -> "ColorOS"
    Style.COLOR_REDRAW, Style.VIVO_REDRAW -> "重绘"
    Style.ANDROID -> "原生安卓"
}

private enum class Sample(val label: String, val battery: Int, val signal: Int, val charging: Boolean) {
    NORMAL("常规", 73, 4, false), LOW("弱信号", 15, 1, false), POWER("充电", 54, 4, true)
}

private class IconEditorState(private val prefs: SharedPreferences?) {
    val styles = mutableStateMapOf<Kind, Style>()
    val dimensions = mutableStateMapOf<Kind, Geometry>()
    private val saved = mutableMapOf<Kind, Geometry>()

    init {
        for (kind in kinds) {
            styles[kind] = if (prefs != null) StatusIconConfig.style(prefs, kind) else when (kind) {
                Kind.MOBILE -> Style.VIVO_REDRAW
                Kind.WIFI -> Style.COLOR_REDRAW
                else -> Style.SYSTEM
            }
            val value = StatusIconConfig.geometry(prefs, kind)
            dimensions[kind] = value
            saved[kind] = value
        }
    }

    fun select(kind: Kind, style: Style) {
        if (styles[kind] == style) return
        styles[kind] = style
        prefs?.let { StatusIconConfig.setStyle(it, kind, style) }
    }

    fun commit(kind: Kind) {
        val value = dimensions.getValue(kind)
        if (saved[kind] == value) return
        saved[kind] = value
        prefs?.let { StatusIconConfig.setGeometry(it, kind, value) }
    }

    fun reset(kind: Kind) {
        prefs?.let { StatusIconConfig.reset(it, kind) }
        styles[kind] = Style.SYSTEM
        dimensions[kind] = StatusIconConfig.DEFAULT_GEOMETRY
        saved[kind] = StatusIconConfig.DEFAULT_GEOMETRY
    }
}

private enum class Parameter(val label: String, val range: IntRange, val percent: Boolean = false) {
    WIDTH("槽位宽度", 0..64), SIZE("图标大小", 50..150, true), HEIGHT("图标高度", 50..150, true),
    START("起始边距", -1..24), END("末端边距", -1..24);

    fun read(g: Geometry) = when (this) {
        WIDTH -> g.slotWidthDp().coerceAtLeast(0)
        SIZE -> g.sizePercent()
        HEIGHT -> g.heightPercent()
        START -> g.startMarginDp()
        END -> g.endMarginDp()
    }

    fun replace(g: Geometry, v: Int) = Geometry(
        if (this == WIDTH) (if (v == 0) -1 else v) else g.slotWidthDp(),
        if (this == SIZE) v else g.sizePercent(),
        if (this == HEIGHT) v else g.heightPercent(),
        if (this == START) v else g.startMarginDp(),
        if (this == END) v else g.endMarginDp(),
    )

    fun format(value: Int) = when {
        value == -1 || this == WIDTH && value == 0 -> "系统"
        percent -> "${value}%"
        else -> "${value} dp"
    }
}

@Composable
internal fun StatusIconEditor(prefs: SharedPreferences?, padding: PaddingValues, onScroll: (Float) -> Unit) {
    val state = remember(prefs) { IconEditorState(prefs) }
    var kind by rememberSaveable { mutableStateOf(Kind.BATTERY) }
    var sample by rememberSaveable { mutableStateOf(Sample.POWER) }
    var darkInk by rememberSaveable { mutableStateOf(false) }
    var stockHeight by remember(prefs) { mutableIntStateOf((prefs?.getInt("stock_battery_height", 95) ?: 95).coerceIn(50, 150)) }
    var stockCorners by remember(prefs) { mutableIntStateOf((prefs?.getInt(OriginAppHooks.STOCK_BATTERY_CORNERS, OriginAppHooks.DEFAULT_STOCK_BATTERY_CORNERS) ?: 10).coerceIn(0, 100)) }
    val scroll = rememberScrollState()
    val progress by remember(scroll) { derivedStateOf { (scroll.value / 32f).coerceIn(0f, 1f) } }
    LaunchedEffect(progress) { onScroll(progress) }
    val editingKind = kind
    val geometry = state.dimensions.getValue(editingKind)
    val scope = rememberCoroutineScope()
    // Accessibility setProgress can update a Miuix slider without a gesture-finished callback.
    LaunchedEffect(state, editingKind, geometry) {
        delay(180)
        state.commit(editingKind)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, state, editingKind) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) state.commit(editingKind)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            state.commit(editingKind)
        }
    }
    val wifiStyle = state.styles.getValue(Kind.WIFI)
    val compactWifi = remember(prefs, wifiStyle) { StatusIconConfig.wifiPrefersCompactSpacing(prefs, wifiStyle) }
    val defaultCompact = compactWifi || state.styles.any { (slot, style) -> slot != Kind.WIFI && style.prefersCompactSpacing() }
    val chrome = previewChrome(prefs, defaultCompact)
    val selectKind: (Kind) -> Unit = { next ->
        if (kind != next) {
            state.commit(kind)
            kind = next
            scope.launch { scroll.scrollTo(0) }
        }
    }

    var iosBar by remember(prefs) {
        mutableStateOf(prefs?.getBoolean("ios_status_bar", false) ?: false)
    }

    Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
        // iOS 风格状态栏：可选功能，开启后接管整条状态栏，与图标重绘互斥
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable {
                    val next = !iosBar
                    iosBar = next
                    prefs?.edit()?.putBoolean("ios_status_bar", next)?.apply()
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("iOS 风格状态栏", style = MiuixTheme.textStyles.body1)
                Text(
                    "左侧时钟、右侧信号与电量。开启后下方图标重绘不生效。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Box(
                Modifier
                    .width(44.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (iosBar) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.3f)),
                contentAlignment = if (iosBar) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .padding(3.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White),
                )
            }
        }
        StatusBarSample(state, sample, darkInk, chrome, stockHeight, stockCorners, selectKind,
            onNext = { sample = Sample.entries[(sample.ordinal + 1) % Sample.entries.size] },
            onBackground = { darkInk = !darkInk }, localOnly = prefs == null)
        // The scaffold captures this page as the backdrop of its toolbar. Sampling that same
        // layer inside its contents would put a RenderNode into its own display list.
        ImmersiveTextTabRow(backdrop = null, materialProgress = 0f,
            tabs = kinds.map { it.label }, selectedTabIndex = kinds.indexOf(kind),
            onTabSelected = { selectKind(kinds[it]) }, modifier = Modifier.padding(vertical = 4.dp))
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(bottom = 32.dp)) {
            SettingsSection(topLabel = "${kind.label}样式") {
                Row(Modifier.fillMaxWidth().selectableGroup().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusIconConfig.stylesFor(kind).forEach { style ->
                        StyleOption(kind, style, state.styles[kind] == style, sample, chrome.hideArrows, stockHeight, stockCorners,
                            Modifier.weight(1f), onClick = { state.select(kind, style) })
                    }
                }
                if (kind == Kind.OTHER) Text("以静音为预览，同时调整有对应素材的蓝牙等状态图标。槽位宽度受系统容器限制。",
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
                    style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (state.styles[kind] == Style.SYSTEM) Text("优先预览本机图标，缺少资源时使用 X200 Pro mini 的 OriginOS 7 样本。",
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
                    style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            SettingsSection(topLabel = "${kind.label}布局") {
                Parameter.entries.forEach { param ->
                    val value = param.read(geometry)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(param.label, Modifier.weight(1f), style = MiuixTheme.textStyles.body1)
                            Text(param.format(value), style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.primary)
                        }
                        DeadlinerSlider(value.toFloat(), onValueChange = {
                            state.dimensions[kind] = param.replace(state.dimensions.getValue(kind), it.roundToInt())
                        }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                            .semantics { contentDescription = "${kind.label}${param.label}" },
                            valueRange = param.range.first.toFloat()..param.range.last.toFloat(), steps = 0,
                            onValueChangeFinished = { state.commit(kind) })
                    }
                }
            }
            SettingsSection {
                SettingItem("恢复本组系统样式与布局",
                    "", onClick = { state.reset(kind) })
            }
            if (kind == Kind.BATTERY && state.styles[kind] == Style.SYSTEM) SettingsSection(topLabel = "系统电池") {
                SettingsSliderItemWithLabel("系统电池图标高度", stockHeight.toFloat(), 50f..150f, {
                    stockHeight = it.roundToInt()
                    prefs?.edit()?.putInt("stock_battery_height", stockHeight)?.apply()
                }, valueText = { "${it.roundToInt()}%" })
                SettingsSliderItemWithLabel("系统电池图标圆角", stockCorners.toFloat(), 0f..100f, {
                    stockCorners = it.roundToInt()
                    prefs?.edit()?.putInt(OriginAppHooks.STOCK_BATTERY_CORNERS, stockCorners)?.apply()
                }, valueText = { if (it.roundToInt() == 0) "0%（系统原样）" else "${it.roundToInt()}%" })
            }
            StatusBarGeneralControls(prefs, allowCompact = state.styles.values.any { it != Style.SYSTEM },
                defaultCompact = defaultCompact)
        }
    }
}

private data class BarChrome(val clock: Int, val icons: Int, val left: Int, val right: Int, val compact: Boolean, val hideArrows: Boolean)

private fun readChrome(prefs: SharedPreferences?, defaultCompact: Boolean): BarChrome {
    val old = prefs?.getInt(StatusBarScale.LEGACY, -1) ?: -1
    fun scale(key: String) = (prefs?.getInt(key, old) ?: -1).takeIf { it in 70..130 } ?: 100
    fun inset(key: String) = (prefs?.getInt(key, -1) ?: -1).takeIf { it in 0..64 } ?: 20
    return BarChrome(scale(StatusBarScale.CLOCK), scale(StatusBarScale.ICONS), inset("left_edge"),
        inset("right_edge"), prefs?.getBoolean("compact_status_icons", defaultCompact) ?: defaultCompact,
        prefs?.getBoolean("hide_network_arrows", false) ?: false)
}

@Composable
private fun previewChrome(prefs: SharedPreferences?, defaultCompact: Boolean): BarChrome {
    var value by remember(prefs, defaultCompact) { mutableStateOf(readChrome(prefs, defaultCompact)) }
    val scope = rememberCoroutineScope()
    DisposableEffect(prefs, defaultCompact) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == StatusBarScale.LEGACY || key == StatusBarScale.CLOCK || key == StatusBarScale.ICONS ||
                key == "left_edge" || key == "right_edge" || key == "compact_status_icons" || key == "hide_network_arrows") {
                scope.launch { value = readChrome(prefs, defaultCompact) }
            }
        }
        prefs?.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs?.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

private data class SampleArt(val drawable: Drawable?, val loaded: Boolean)

@Composable
private fun previewArt(kind: Kind, style: Style, sample: Sample, darkInk: Boolean, hideArrows: Boolean? = null): SampleArt {
    val ctx = LocalContext.current
    val configuration = LocalConfiguration.current
    val level = if (kind == Kind.BATTERY) sample.battery else sample.signal
    return key(ctx, configuration, kind, style, level, sample.charging, darkInk, hideArrows) {
        val art by produceState(initialValue = SampleArt(null, false)) {
            value = SampleArt(withContext(Dispatchers.IO) {
                val body = StatusIconArtwork.preview(ctx, kind, style, level, sample.charging, darkInk)
                if (hideArrows == null) body
                else NetworkSample.create(ctx, kind, style, body, sample == Sample.LOW, hideArrows, darkInk)
            }, true)
        }
        art
    }
}

@Composable
private fun StyleOption(kind: Kind, style: Style, selected: Boolean, sample: Sample, hideArrows: Boolean,
    stockHeight: Int, stockCorners: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val art = previewArt(kind, style, sample, colors.surfaceContainer.luminance() > .5f,
        activityHidden(kind, sample, hideArrows))
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.clip(shape).background(if (selected) colors.primary.copy(alpha = .10f) else Color.Transparent)
        .border(1.dp, if (selected) colors.primary else colors.dividerLine, shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 2.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(31.dp), contentAlignment = Alignment.Center) {
            if (art.drawable != null) {
                val d = art.drawable
                val stock = kind == Kind.BATTERY && style == Style.SYSTEM
                val width = artworkWidth(kind, style, d, LocalDensity.current.density)
                val height = width * d.intrinsicHeight / d.intrinsicWidth.coerceAtLeast(1)
                DrawableSample(d, Modifier.size(width.dp, (height * (if (stock) stockHeight / 100f else 1f)).dp),
                    cornerPercent = if (stock) stockCorners else 0)
            }
            else if (art.loaded) Text("无样本", style = MiuixTheme.textStyles.footnote1, color = colors.onSurfaceVariantSummary)
        }
        Text(style.label, style = MiuixTheme.textStyles.footnote1,
            color = if (selected) colors.primary else colors.onSurface)
    }
}

private val previewOrder = listOf(Kind.OTHER, Kind.MOBILE, Kind.WIFI, Kind.BATTERY)
// Approximate the measured 69 / 59 / 66 px slots on the 3.25-density X200 Pro mini.
private fun kindWidth(kind: Kind) = when (kind) {
    Kind.BATTERY -> 21f
    Kind.WIFI -> 18f
    Kind.MOBILE -> 20f
    Kind.OTHER -> 14f
}

private fun activityHidden(kind: Kind, sample: Sample, hideArrows: Boolean): Boolean? = when (kind) {
    Kind.MOBILE -> hideArrows || sample == Sample.POWER
    Kind.WIFI -> hideArrows
    else -> null
}

private fun artworkWidth(kind: Kind, style: Style, drawable: Drawable?, density: Float): Float {
    if (drawable == null || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) return kindWidth(kind)
    // Replacement battery renderers use viewport units. Resource drawables already carry density.
    return if (kind == Kind.BATTERY && style != Style.SYSTEM)
        12f * drawable.intrinsicWidth / drawable.intrinsicHeight
    else drawable.intrinsicWidth / density
}

@Composable
private fun StatusBarSample(state: IconEditorState, sample: Sample, darkInk: Boolean, chrome: BarChrome,
    stockHeight: Int, stockCorners: Int, selectKind: (Kind) -> Unit, onNext: () -> Unit, onBackground: () -> Unit, localOnly: Boolean) {
    val colors = MiuixTheme.colorScheme
    val ink = if (darkInk) Color(0xff1b2028) else Color.White
    val backdrop = remember(darkInk) {
        Brush.linearGradient(if (darkInk) listOf(Color(0xffe1eef0), Color(0xffedf2f4))
            else listOf(Color(0xff103642), Color(0xff18515a), Color(0xff10343b)))
    }
    val art = previewOrder.associateWith { previewArt(it, state.styles.getValue(it), sample, darkInk,
        activityHidden(it, sample, chrome.hideArrows)) }
    // Vivo's wrap-content Wi-Fi group is measured from its layered drawables. Keep the
    // selected image's transparent canvas (including space for the activity indicators).
    val density = LocalDensity.current.density
    fun naturalWidth(kind: Kind) = artworkWidth(kind, state.styles.getValue(kind), art.getValue(kind).drawable, density)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (localOnly) "仅预览 · 框架未连接" else "状态栏预览", Modifier.weight(1f),
                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            PreviewAction(sample.label, "切换预览状态", onNext)
            PreviewAction(if (darkInk) "浅色" else "深色", "切换预览背景", onBackground)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(backdrop).height(64.dp)) {
            val iconFactor = chrome.icons / 100f
            val gap = if (chrome.compact && state.styles.values.any { it != Style.SYSTEM }) 2f else 3.5f
            fun slot(g: Geometry, k: Kind) = if (g.slotWidthDp() < 0) naturalWidth(k) else g.slotWidthDp().toFloat()
            fun displayedGeometry(k: Kind) = StatusIconConfig.spacedGeometry(state.dimensions.getValue(k),
                k == Kind.MOBILE && state.styles[k] == Style.VIVO_REDRAW)
            val speedWidth = 15.5f
            val speedEndPadding = 1f
            val iconSpan = previewOrder.sumOf {
                val g = displayedGeometry(it)
                (slot(g, it) + g.startMarginDp().coerceAtLeast(0) + g.endMarginDp().coerceAtLeast(0)).toDouble()
            }.toFloat() + speedWidth + speedEndPadding + gap * previewOrder.size
            // On the X200 Pro mini the clock digits match the reference icons at 110%.
            val clockScale = chrome.clock / 110f
            val fit = minOf(1f, maxWidth.value /
                    (chrome.left + chrome.right + 50f * clockScale + iconSpan * iconFactor + 5f))
            Text("09:41", modifier = Modifier.align(Alignment.CenterStart).padding(start = (chrome.left * fit).dp),
                fontSize = with(LocalDensity.current) { (16f * clockScale * fit).dp.toSp() }, fontWeight = FontWeight.SemiBold, color = ink)
            PreviewIconRow(Modifier.align(Alignment.CenterEnd).padding(end = (chrome.right * fit).dp),
                arrangement = Arrangement.spacedBy((gap * iconFactor * fit).dp)) {
                for (k in previewOrder) {
                    val g = displayedGeometry(k)
                    val f = fit * iconFactor
                    val shell = k == Kind.BATTERY && state.styles[k] == Style.SYSTEM
                    val asset = art.getValue(k)
                    val d = asset.drawable
                    val baseWidth = naturalWidth(k)
                    val width = baseWidth * f * g.sizePercent() / 100f
                    Box(Modifier.padding(start = (g.startMarginDp().coerceAtLeast(0) * f).dp,
                        end = (g.endMarginDp().coerceAtLeast(0) * f).dp).width((slot(g, k) * f).dp).height(50.dp)
                        .clickable(role = Role.Button) { selectKind(k) }
                        .semantics { contentDescription = "编辑${k.label}样式" },
                        contentAlignment = Alignment.Center) {
                        if (d != null) {
                            val aspect = d.intrinsicHeight.coerceAtLeast(1).toFloat() / d.intrinsicWidth.coerceAtLeast(1)
                            val height = width * aspect * g.heightPercent() / 100f * (if (shell) stockHeight / 100f else 1f)
                            DrawableSample(d, Modifier.requiredSize(width.dp, height.dp), cornerPercent = if (shell) stockCorners else 0)
                        } else if (asset.loaded) Text("–", color = ink, style = MiuixTheme.textStyles.footnote1)
                    }
                    if (k == Kind.OTHER) {
                        val speed = remember { PreviewNetworkSpeed() }
                        Canvas(Modifier.padding(end = (speedEndPadding * f).dp).size((speedWidth * f).dp, (12f * f).dp)
                            .semantics { contentDescription = "示例网速 23.3 KB/s" }) {
                            speed.draw(drawContext.canvas.nativeCanvas, size.width, size.height, darkInk)
                        }
                    }
                }
            }
        }
        if (art.any { (_, a) -> a.loaded && a.drawable == null }) {
            Text("此设备缺少部分预览资源，短横线表示缺少的图标。", color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 4.dp), style = MiuixTheme.textStyles.footnote1)
        }
    }
}

@Composable
private fun PreviewIconRow(modifier: Modifier, arrangement: Arrangement.Horizontal, content: @Composable RowScope.() -> Unit) {
    val config = LocalViewConfiguration.current
    // Hit testing and accessibility bounds must use the same narrow slots. The full-size
    // selector tabs below the preview retain their regular touch targets.
    val slotConfig = remember(config) { object : ViewConfiguration by config {
        override val minimumTouchTargetSize = DpSize.Zero
    } }
    CompositionLocalProvider(LocalViewConfiguration provides slotConfig) {
        Row(modifier, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun PreviewAction(value: String, action: String, onClick: () -> Unit) {
    Text(value, modifier = Modifier.clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 10.dp),
        style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
}

@Composable
private fun DrawableSample(drawable: Drawable, modifier: Modifier, cornerPercent: Int = 0) {
    Canvas(modifier) {
        drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        val canvas = drawContext.canvas.nativeCanvas
        if (drawable is StatusIconArtwork.BatterySample) drawable.draw(canvas, cornerPercent)
        else drawable.draw(canvas)
    }
}
