package com.islandblock.superisland

import android.app.Activity
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonColors
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.ColorPalette
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.window.WindowDialog

private val StatusGreen = Color(0xFF34C759)
private val StatusAmber = Color(0xFFFF9F0A)
private val StatusRed = Color(0xFFFF3B30)

private val HomeIcon: ImageVector by lazy { MiuixIcons.Symbol.HomeScreen.toImageVector() }
private val SettingsIcon: ImageVector by lazy { MiuixIcons.Symbol.Settings.toImageVector() }
private val NextIcon: ImageVector by lazy { MiuixIcons.Symbol.Next.toImageVector() }
private val BackIcon: ImageVector by lazy { MiuixIcons.Symbol.ChevronBackward.toImageVector() }
private val RefreshIcon: ImageVector by lazy { MiuixIcons.Symbol.Refresh.toImageVector() }

private const val GLASS_CARD_ALPHA_LIGHT = 0.56f
private const val GLASS_CARD_ALPHA_DARK = 0.32f
private const val GLASS_BUTTON_ALPHA_LIGHT = 0.68f
private const val GLASS_BUTTON_ALPHA_DARK = 0.50f

@Composable
private fun Card(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    colors: CardColors? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val base = colors ?: CardDefaults.defaultColors()
    val glass = base.copy(
        color = base.color.copy(
            alpha = if (dark) GLASS_CARD_ALPHA_DARK else GLASS_CARD_ALPHA_LIGHT
        )
    )
    MiuixCard(
        modifier = modifier,
        cornerRadius = cornerRadius,
        colors = glass,
        content = content,
    )
}

@Composable
private fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val alpha = if (dark) GLASS_BUTTON_ALPHA_DARK else GLASS_BUTTON_ALPHA_LIGHT
    val base = colors ?: ButtonDefaults.buttonColors()
    val glass = base.copy(
        color = base.color.copy(alpha = alpha),
        disabledColor = base.disabledColor.copy(alpha = alpha * 0.5f),
    )
    MiuixButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = glass,
        content = content,
    )
}

class MiuixMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val uiStyle = loadUiStyle(this)
        val openEventAccess = intent?.getBooleanExtra(EXTRA_OPEN_EVENT_ACCESS, false) == true
        setContent {
            when (uiStyle) {
                UI_STYLE_COUI -> CouiBridgeRoot(
                    onUiStyleChange = ::applyUiStyle,
                    openEventAccess = openEventAccess,
                )
                else -> MiuixBridgeRoot(
                    onUiStyleChange = ::applyUiStyle,
                    openEventAccess = openEventAccess,
                )
            }
        }
    }

    private fun applyUiStyle(style: String) {
        if (style == loadUiStyle(this)) return
        saveUiStyle(this, style)
        recreate()
    }
}

@Composable
private fun MiuixBridgeRoot(
    onUiStyleChange: (String) -> Unit,
    openEventAccess: Boolean = false,
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val prefs = remember(context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var themeMode by remember {
        mutableStateOf(prefs.getString(KEY_THEME_MODE, "system") ?: "system")
    }
    var themeColorArgb by remember { mutableStateOf(loadThemeColor(prefs)) }
    val systemDark = isSystemInDarkTheme()
    val useMonet = themeColorArgb != null
    val schemeMode = when (themeMode) {
        "light" -> if (useMonet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        "dark" -> if (useMonet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
        else -> if (useMonet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    }
    val controller = remember(schemeMode, themeColorArgb) {
        ThemeController(
            colorSchemeMode = schemeMode,
            keyColor = themeColorArgb?.let { Color(it) },
        )
    }
    val isDarkUi = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    SideEffect {
        val barStyle = if (isDarkUi) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        activity?.enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle,
        )
    }

    MiuixTheme(controller = controller) {
        val onThemeModeChange: (String) -> Unit = { value ->
            themeMode = value
            prefs.edit().putString(KEY_THEME_MODE, value).apply()
        }
        val onThemeColorChange: (Int?) -> Unit = { color ->
            themeColorArgb = color
            if (color == null) {
                prefs.edit()
                    .remove(KEY_THEME_COLOR)
                    .remove(KEY_OLD_ACCENT)
                    .apply()
            } else {
                prefs.edit().putInt(KEY_THEME_COLOR, color).apply()
            }
        }
        BackHandler(enabled = tab == 1) { tab = 0 }
        if (tab == 0) {
            HomeScreen(
                onOpenSettings = { tab = 1 },
                openEventAccess = openEventAccess,
            )
        } else {
            SettingsScreen(
                onBack = { tab = 0 },
                themeMode = themeMode,
                themeColorArgb = themeColorArgb,
                onThemeModeChange = onThemeModeChange,
                onThemeColorChange = onThemeColorChange,
                uiStyle = UI_STYLE_MIUIX,
                onUiStyleChange = onUiStyleChange,
            )
        }
    }
}

@Composable
private fun BridgePageScaffold(
    title: String,
    subtitle: String,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    content: @Composable (PaddingValues, ScrollBehavior) -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = title,
                largeTitle = title,
                subtitle = subtitle,
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = { BridgeBottomBar(selectedTab, onTabSelected, backdrop) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(MiuixTheme.colorScheme.surface),
        ) {
            content(padding, scrollBehavior)
        }
    }
}

@Composable
private fun BridgeBottomBar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    backdrop: Backdrop?,
) {
    GlassNavigationBar(
        items = listOf(
            GlassNavigationItem(icon = HomeIcon, label = "首页"),
            GlassNavigationItem(icon = SettingsIcon, label = "设置"),
        ),
        selectedIndex = selectedTab,
        onSelect = onTabSelected,
        backdrop = backdrop,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

@Composable
private fun HomePageScaffold(
    listState: LazyListState,
    onOpenSettings: () -> Unit,
    onRestart: () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    val showTitle by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    Scaffold(containerColor = Color.Transparent) { padding ->
        Box(Modifier.fillMaxSize()) {
            MiuixFlowBackground(Modifier.fillMaxSize()) {
                content(padding)
            }
            HomeTopBar(
                showTitle = showTitle,
                onRestart = onRestart,
                onOpenSettings = onOpenSettings,
            )
        }
    }
}

@Composable
private fun HomeTopBar(
    showTitle: Boolean,
    onRestart: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .background(
                if (showTitle) {
                    MiuixTheme.colorScheme.surface.copy(alpha = 0.72f)
                } else {
                    Color.Transparent
                }
            )
            .padding(horizontal = 12.dp),
    ) {
        TopBarIconButton(
            icon = RefreshIcon,
            description = "重启系统界面",
            onClick = onRestart,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        if (showTitle) {
            Text(
                text = "小米超级岛事件接入",
                modifier = Modifier.align(Alignment.Center),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
        TopBarIconButton(
            icon = SettingsIcon,
            description = "设置",
            onClick = onOpenSettings,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
private fun TopBarIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(
                MiuixTheme.colorScheme.surface.copy(
                    alpha = if (dark) 0.38f else 0.58f
                )
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(22.dp),
            tint = MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    SettingsSectionHeader(text)
}

@Composable
private fun HomeScreen(
    onOpenSettings: () -> Unit,
    openEventAccess: Boolean = false,
) {
    val context = LocalContext.current
    val version = remember(context) { appVersion(context) }
    val prefs = remember(context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    var snapshot by remember { mutableStateOf(BridgeSnapshot()) }
    var xposedAvailable by remember { mutableStateOf(XposedPrefs.isAvailable()) }
    var eventAccessEnabled by remember {
        mutableStateOf(prefs.getBoolean(KEY_EVENT_ACCESS, true))
    }
    LaunchedEffect(Unit) {
        while (true) {
            snapshot = fetchBridgeSnapshot()
            xposedAvailable = XposedPrefs.isAvailable()
            eventAccessEnabled = prefs.getBoolean(KEY_EVENT_ACCESS, true)
            delay(1000L)
        }
    }
    var showRestartDialog by remember { mutableStateOf(false) }
    var showEventHelp by remember { mutableStateOf(false) }
    val legacyInstalled = remember {
        isPackageInstalled(context, LEGACY_BRIDGE_PACKAGE)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(openEventAccess, legacyInstalled) {
        if (openEventAccess) {
            listState.animateScrollToItem(8 + if (legacyInstalled) 1 else 0)
        }
    }
    HomePageScaffold(
        listState = listState,
        onOpenSettings = onOpenSettings,
        onRestart = { showRestartDialog = true },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = padding.calculateTopPadding() + 64.dp + 8.dp,
                end = 16.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SettingsHero(version, "星流星河岛桥接 · 原生超级岛屏蔽") }
            if (legacyInstalled) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                text = "检测到旧版桥接 App",
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.error,
                            )
                            Text(
                                text = "请卸载「星流系统事件桥」。否则两个通知监听会同时向星流发送卡片，造成重复。",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            item { SectionLabel("运行状态") }
            item {
                StatusCard(
                    bridge = snapshot,
                    xposedAvailable = xposedAvailable,
                )
            }
            item { SectionLabel("功能键") }
            item { FunctionKeysCard() }
            item { SectionLabel("应用上岛") }
            item { SystemAppsCard() }
            item { ThirdPartyAppsCard() }
            item { SectionLabel("超级岛事件接入") }
            item {
                ToggleCard(EVENT_MASTER_TOGGLES) { key, value ->
                    if (key == KEY_EVENT_ACCESS) eventAccessEnabled = value
                }
            }
            item {
                EventAccessStatusCard(
                    bridge = snapshot,
                    xposedAvailable = xposedAvailable,
                    eventAccessEnabled = eventAccessEnabled,
                )
            }
            item { SectionLabel("分类显示") }
            item { ToggleCard(EVENT_CATEGORY_TOGGLES) }
            item { SectionLabel("系统状态") }
            item { ToggleCard(EVENT_STATE_TOGGLES) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    ActionRow(
                        title = "使用说明",
                        summary = "总开关、分类显示和系统状态说明",
                        onClick = { showEventHelp = true },
                    )
                }
            }
            item { SectionLabel("桥接设置") }
            item { ToggleCard(BRIDGE_SETTINGS) }
        }
    }

    WindowDialog(
        show = showRestartDialog,
        title = "重启系统界面",
        summary = if (snapshot.reachable) {
            "会短暂黑屏，约 2–5 秒后系统界面自动恢复。"
        } else {
            "当前 SystemUI hook 尚未加载。将请求 root 权限重启系统界面，如弹出授权请允许。"
        },
        onDismissRequest = { showRestartDialog = false },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = { showRestartDialog = false },
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    showRestartDialog = false
                    restartSystemUi(context)
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("重启")
            }
        }
    }

    WindowDialog(
        show = showEventHelp,
        title = "超级岛事件接入使用说明",
        onDismissRequest = { showEventHelp = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = EVENT_ACCESS_HELP,
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Button(
                onClick = { showEventHelp = false },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("完成")
            }
        }
    }
}

@Composable
private fun EventAccessStatusCard(
    bridge: BridgeSnapshot,
    xposedAvailable: Boolean,
    eventAccessEnabled: Boolean,
) {
    val context = LocalContext.current
    val device = remember { readDeviceInfo() }
    val supported = remember { isSupportedSuperIslandSystem() }
    val currentVersion = remember(context) { appVersion(context) }
    val hookOutdated = !bridge.moduleVersion.isNullOrEmpty()
        && bridge.moduleVersion != currentVersion
    val systemText = if (supported) {
        "${device.systemVersion} · Android ${device.androidVersion}"
    } else {
        "未识别到受支持的 HyperOS"
    }
    val stateText = when {
        !supported -> "当前系统不支持超级岛事件接入"
        !eventAccessEnabled -> "已关闭，原生超级岛由系统接管"
        !bridge.reachable -> "SystemUI Hook 未连接"
        !bridge.engineRunning -> "桥接引擎未运行"
        !bridge.remotePrefsAvailable -> "等待连接 LSPosed 偏好，请重启系统界面"
        !xposedAvailable -> "设置尚未同步到 Hook，请重启系统界面"
        hookOutdated -> "已接管；模块已更新，请重启系统界面"
        else -> "已接管超级岛事件接入"
    }
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "当前系统",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = systemText,
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "当前状态",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = stateText,
                fontSize = 13.sp,
                color = if (!supported) MiuixTheme.colorScheme.error
                else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

private fun starColor(state: String?, gray: Color): Color = when (state) {
    "READY" -> StatusGreen
    "WAITING" -> StatusAmber
    "NOT_INSTALLED", "REJECTED" -> StatusRed
    else -> gray
}

@Composable
private fun StatusCard(
    bridge: BridgeSnapshot,
    xposedAvailable: Boolean,
) {
    val context = LocalContext.current
    val currentVersion = remember(context) { appVersion(context) }
    val gray = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val systemStatus = when {
        !bridge.reachable -> "未连接" to StatusRed
        !bridge.engineRunning -> "未运行" to StatusRed
        !bridge.listenerConnected -> "启动中" to StatusAmber
        else -> "运行中" to StatusGreen
    }
    val starStatus = when {
        !bridge.reachable -> "未连接" to gray
        !bridge.engineRunning -> "未启动" to gray
        else -> shortStarState(bridge.sdkState) to starColor(bridge.sdkState, gray)
    }
    val xposedStatus = if (xposedAvailable) {
        "已连接" to StatusGreen
    } else {
        "未连接" to StatusAmber
    }
    Card(Modifier.fillMaxWidth()) {
        StatusRow(
            title = "SystemUI",
            summary = "系统界面 Hook 服务",
            value = systemStatus.first,
            valueColor = systemStatus.second,
        )
        HorizontalDivider()
        StatusRow(
            title = "星流",
            summary = "星河岛外部应用接入",
            value = starStatus.first,
            valueColor = starStatus.second,
        )
        HorizontalDivider()
        StatusRow(
            title = "LSPosed",
            summary = "RemotePreferences 服务",
            value = xposedStatus.first,
            valueColor = xposedStatus.second,
        )
        HorizontalDivider()
        Column(Modifier.padding(16.dp)) {
            Text(
                text = statusDetail(bridge, currentVersion),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun StatusRow(
    title: String,
    summary: String,
    value: String,
    valueColor: Color,
) {
    BasicComponent(
        title = title,
        summary = summary,
        endActions = {
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = valueColor,
            )
        },
    )
}

@Composable
private fun ToggleCard(
    specs: List<ToggleSpec>,
    onChanged: ((String, Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    Card(Modifier.fillMaxWidth()) {
        specs.forEachIndexed { index, spec ->
            var checked by remember(spec.key) {
                mutableStateOf(prefs.getBoolean(spec.key, spec.defaultValue))
            }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { value ->
                    checked = value
                    val synced = XposedPrefs.setBoolean(spec.key, value)
                    onChanged?.invoke(spec.key, value)
                    if (spec.key == KEY_PREFER_NATIVE) {
                        Toast.makeText(
                            context,
                            if (synced) {
                                "岛来源已保存；如未立即生效，请重启系统界面"
                            } else {
                                "已保存到本地；LSPosed 服务未连接，需先启用模块"
                            },
                            Toast.LENGTH_LONG,
                        ).show()
                    } else if (spec.key == KEY_EVENT_ACCESS) {
                        Toast.makeText(
                            context,
                            if (synced) {
                                "超级岛事件接入已保存；生效可能需要重启系统界面"
                            } else {
                                "已保存到本地；LSPosed 服务未连接，需先启用模块"
                            },
                            Toast.LENGTH_LONG,
                        ).show()
                    } else if (!synced) {
                        Toast.makeText(
                            context,
                            "已保存到本地；LSPosed 服务未连接，当前开关暂未同步",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                title = spec.title,
                summary = spec.summary,
            )
            if (index < specs.lastIndex) HorizontalDivider()
        }
    }
}

@Composable
private fun FunctionKeysCard() {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    testCard(context) { ok ->
                        if (ok) {
                            (context as? Activity)?.moveTaskToBack(true)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("发送测试卡片")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        openPackage(context, STAR_PACKAGE, "没有找到星流")
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("打开星流")
                }
                Button(
                    onClick = {
                        openPackage(context, LSPOSED_PACKAGE, "没有找到 LSPosed")
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("打开 LSPosed")
                }
            }
        }
    }
}

@Composable
private fun SystemAppsCard() {
    val context = LocalContext.current
    val apps = remember(context) { listSystemApps(context) }
    val allPackages = remember(apps) { apps.map { it.pkg }.toSet() }
    val initialEnabled = remember(apps) {
        allPackages - loadSystemAppsDisabled(context)
    }
    AppSelectionCard(
        title = "系统应用",
        summary = "系统应用默认全部上岛；关闭某个开关后，该应用的通知和实时活动不再显示。",
        emptyText = "没有可选择的系统应用",
        apps = apps,
        initialEnabledApps = initialEnabled,
        saveEnabledApps = { ctx, enabled ->
            saveSystemAppsDisabled(ctx, allPackages - enabled)
        },
    )
}

@Composable
private fun ThirdPartyAppsCard() {
    val context = LocalContext.current
    val apps = remember(context) { listThirdPartyApps(context) }
    val initialEnabled = remember(context) { loadThirdPartyAllowed(context) }
    AppSelectionCard(
        title = "第三方应用",
        summary = "第三方应用默认不上岛；打开某个开关后，该应用的通知和实时活动才会显示。",
        emptyText = "没有可选择的第三方应用",
        apps = apps,
        initialEnabledApps = initialEnabled,
        saveEnabledApps = { ctx, enabled -> saveThirdPartyAllowed(ctx, enabled) },
    )
}

@Composable
private fun AppSelectionCard(
    title: String,
    summary: String,
    emptyText: String,
    apps: List<ThirdPartyApp>,
    initialEnabledApps: Set<String>,
    saveEnabledApps: (Context, Set<String>) -> Boolean,
) {
    val context = LocalContext.current
    var enabledApps by remember { mutableStateOf(initialEnabledApps) }
    val searchState = rememberTextFieldState()
    val query = searchState.text.toString().trim()
    val filteredApps = if (query.isEmpty()) {
        apps
    } else {
        apps.filter {
            it.label.contains(query, ignoreCase = true)
                || it.pkg.contains(query, ignoreCase = true)
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = summary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            TextField(
                state = searchState,
                modifier = Modifier.fillMaxWidth(),
                label = "搜索应用",
                useLabelAsPlaceholder = true,
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
            ) {
                items(filteredApps, key = { it.pkg }) { app ->
                    SwitchPreference(
                        title = app.label,
                        summary = app.pkg,
                        checked = enabledApps.contains(app.pkg),
                        insideMargin = PaddingValues(horizontal = 0.dp, vertical = 6.dp),
                        onCheckedChange = { checked ->
                            val updated = if (checked) {
                                enabledApps + app.pkg
                            } else {
                                enabledApps - app.pkg
                            }
                            enabledApps = updated
                            if (!saveEnabledApps(context, updated)) {
                                Toast.makeText(
                                    context,
                                    "已保存到本地；LSPosed 服务未连接，稍后会自动同步",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                }
            }
            if (filteredApps.isEmpty()) {
                Text(
                    text = if (query.isEmpty()) emptyText else "没有匹配的应用",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun ActionRow(title: String, summary: String, onClick: () -> Unit) {
    BasicComponent(
        title = title,
        summary = summary,
        endActions = {
            Icon(
                imageVector = NextIcon,
                contentDescription = null,
                modifier = Modifier.size(width = 9.dp, height = 16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun SettingsScreen(
    onBack: () -> Unit,
    themeMode: String,
    themeColorArgb: Int?,
    onThemeModeChange: (String) -> Unit,
    onThemeColorChange: (Int?) -> Unit,
    uiStyle: String,
    onUiStyleChange: (String) -> Unit,
) {
    val context = LocalContext.current
    var showColorDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }
    var showSponsorDialog by remember { mutableStateOf(false) }
    var draftColor by remember { mutableIntStateOf(0) }
    val version = remember(context) { appVersion(context) }
    val primaryColor = MiuixTheme.colorScheme.primary.toArgb()
    val deviceInfo = remember { readDeviceInfo() }
    val backdrop = rememberLayerBackdrop()
    val listState = rememberLazyListState()
    val showTitle by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }

    Scaffold(
        containerColor = Color.Transparent,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop),
        ) {
            MiuixFlowBackground(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = padding.calculateTopPadding() + 64.dp,
                    end = 16.dp,
                    bottom = padding.calculateBottomPadding() + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item { SettingsHero(version) }
                item { SettingsProjectCard() }
                item { DeviceInfoCard(deviceInfo, version) }
                item { SettingsSectionHeader("外观") }
                item { AppearanceModeSection(themeMode, onThemeModeChange) }
                item {
                    ThemeCard(
                        themeColorArgb = themeColorArgb,
                        uiStyle = uiStyle,
                        onUiStyleChange = onUiStyleChange,
                        onPickColor = {
                            draftColor = themeColorArgb ?: primaryColor
                            showColorDialog = true
                        },
                    )
                }
                item {
                    SettingsMenuCard(
                        onHelp = { showHelpDialog = true },
                        onChangelog = { showChangelogDialog = true },
                        onSponsor = { showSponsorDialog = true },
                    )
                }
            }
            }
            SettingsTopBar(showTitle = showTitle, onBack = onBack)
        }
    }

    WindowDialog(
        show = showColorDialog,
        title = "主题颜色",
        summary = "选择后会以该颜色生成 Miuix 动态配色",
        onDismissRequest = { showColorDialog = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ColorPalette(
                color = Color(draftColor),
                onColorChanged = { draftColor = it.copy(alpha = 1f).toArgb() },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    text = "恢复默认",
                    onClick = {
                        onThemeColorChange(null)
                        showColorDialog = false
                    },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        onThemeColorChange(draftColor)
                        showColorDialog = false
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("应用")
                }
            }
        }
    }

    WindowDialog(
        show = showHelpDialog,
        title = "使用帮助",
        onDismissRequest = { showHelpDialog = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = MODULE_PURPOSE,
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = MODULE_HELP,
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    text = "关闭",
                    onClick = { showHelpDialog = false },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        showHelpDialog = false
                        openPackage(context, STAR_PACKAGE, "没有找到星流")
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("打开星流")
                }
            }
        }
    }

    WindowDialog(
        show = showChangelogDialog,
        title = "更新日志",
        onDismissRequest = { showChangelogDialog = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = CHANGELOG,
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Button(
                onClick = { showChangelogDialog = false },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("知道了")
            }
        }
    }

    WindowDialog(
        show = showSponsorDialog,
        title = "赞助",
        summary = "如果这个模块对你有帮助，欢迎扫码支持开发",
        onDismissRequest = { showSponsorDialog = false },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SponsorQr(
                    resId = R.drawable.sponsor_wechat,
                    label = "微信支付",
                    modifier = Modifier.weight(1f),
                )
                SponsorQr(
                    resId = R.drawable.sponsor_alipay,
                    label = "支付宝",
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "感谢你的支持",
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Button(
                onClick = { showSponsorDialog = false },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("关闭")
            }
        }
    }

}

@Composable
private fun ThemeCard(
    themeColorArgb: Int?,
    uiStyle: String,
    onUiStyleChange: (String) -> Unit,
    onPickColor: () -> Unit,
) {
    FrostedCard(Modifier.fillMaxWidth()) {
        BasicComponent(
            title = "主题颜色",
            summary = themeColorArgb?.let {
                String.format("#%06X", it and 0xFFFFFF)
            } ?: "默认",
            endActions = {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            themeColorArgb?.let { Color(it) }
                                ?: MiuixTheme.colorScheme.primary,
                        ),
                )
            },
            onClick = onPickColor,
        )
        HorizontalDivider()
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "界面风格",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = "切换后会重新加载界面；功能相同，组件风格不同",
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(10.dp))
            val styleNames = listOf("Miuix", "COUI")
            val styleValues = listOf(UI_STYLE_MIUIX, UI_STYLE_COUI)
            TabRow(
                tabs = styleNames,
                selectedTabIndex = styleValues.indexOf(uiStyle).coerceAtLeast(0),
                onTabSelected = { index ->
                    if (styleValues[index] != uiStyle) {
                        onUiStyleChange(styleValues[index])
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FrostedCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        cornerRadius = 30.dp,
        colors = frostedCardColors(),
        content = content,
    )
}

@Composable
private fun frostedCardColors(): CardColors {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    return CardDefaults.defaultColors(
        color = if (dark) {
            Color.White.copy(alpha = 0.10f)
        } else {
            Color.White.copy(alpha = 0.50f)
        },
        contentColor = MiuixTheme.colorScheme.onSurface,
    )
}

@Composable
internal fun SettingsBackdrop() {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val base = if (dark) {
        listOf(Color(0xFF171225), Color(0xFF24172B), Color(0xFF101B2A))
    } else {
        listOf(Color(0xFFF1E6FF), Color(0xFFFFE7F2), Color(0xFFD9ECFF))
    }
    val pink = if (dark) {
        Color(0xFF9B4C82).copy(alpha = 0.22f)
    } else {
        Color(0xFFFFBDD9).copy(alpha = 0.58f)
    }
    val blue = if (dark) {
        Color(0xFF4A78AD).copy(alpha = 0.20f)
    } else {
        Color(0xFFA6D3FF).copy(alpha = 0.58f)
    }
    val lavender = if (dark) {
        Color(0xFF6954AC).copy(alpha = 0.20f)
    } else {
        Color(0xFFC8B5FF).copy(alpha = 0.50f)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = base,
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    ),
                )
                val pinkCenter = Offset(size.width * 0.18f, size.height * 0.34f)
                val blueCenter = Offset(size.width * 0.94f, size.height * 0.08f)
                val lavenderCenter = Offset(size.width * 0.12f, size.height * 0.06f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(pink, Color.Transparent),
                        center = pinkCenter,
                        radius = size.width * 0.85f,
                    ),
                    radius = size.width * 0.85f,
                    center = pinkCenter,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(blue, Color.Transparent),
                        center = blueCenter,
                        radius = size.width * 0.78f,
                    ),
                    radius = size.width * 0.78f,
                    center = blueCenter,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(lavender, Color.Transparent),
                        center = lavenderCenter,
                        radius = size.width * 0.66f,
                    ),
                    radius = size.width * 0.66f,
                    center = lavenderCenter,
                )
            },
    )
}

@Composable
private fun SettingsHero(version: String, subtitle: String? = null) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.hero_app_icon),
            contentDescription = null,
            modifier = Modifier.size(96.dp),
        )
        BasicText(
            text = "小米超级岛事件接入",
            modifier = Modifier.padding(top = 18.dp),
            style = TextStyle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        MiuixTheme.colorScheme.primary,
                        if (dark) Color(0xFFD6B8FF) else Color(0xFFA885FF),
                    ),
                ),
                fontSize = 32.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Text(
            text = version,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun SettingsProjectCard() {
    val context = LocalContext.current
    FrostedCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { openUrl(context, PROJECT_URL) }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.hero_app_icon),
                contentDescription = null,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Crop,
            )
            Column(
                modifier = Modifier
                    .padding(start = 14.dp)
                    .weight(1f),
            ) {
                Text(
                    text = "小米超级岛事件接入",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = "项目主页与源码",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Icon(
                imageVector = NextIcon,
                contentDescription = null,
                modifier = Modifier.size(width = 9.dp, height = 16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}

@Composable
private fun SettingsSectionHeader(text: String) {
    Text(
        text = text,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 12.dp, top = 4.dp),
    )
}

@Composable
private fun AppearanceModeSection(
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = themeMode == "dark" || themeMode == "system" && systemDark
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppearanceModePreviewTile(
                label = "浅色模式",
                darkPreview = false,
                selected = !dark,
                accent = MiuixTheme.colorScheme.primary,
                labelColor = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                onClick = { onThemeModeChange("light") },
            )
            AppearanceModePreviewTile(
                label = "深色模式",
                darkPreview = true,
                selected = dark,
                accent = MiuixTheme.colorScheme.primary,
                labelColor = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                onClick = { onThemeModeChange("dark") },
            )
        }
        Spacer(Modifier.height(14.dp))
        FrostedCard(Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = "跟随系统",
                checked = themeMode == "system",
                onCheckedChange = { follow ->
                    onThemeModeChange(
                        if (follow) "system" else if (systemDark) "dark" else "light"
                    )
                },
            )
        }
    }
}

@Composable
private fun SettingsTopBar(showTitle: Boolean, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .background(
                if (showTitle) {
                    MiuixTheme.colorScheme.surface.copy(alpha = 0.72f)
                } else {
                    Color.Transparent
                }
            )
            .padding(horizontal = 12.dp),
    ) {
        TopBarIconButton(
            icon = BackIcon,
            description = "返回",
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        if (showTitle) {
            Text(
                text = "设置",
                modifier = Modifier.align(Alignment.Center),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun DeviceInfoCard(info: DeviceInfo, version: String) {
    FrostedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 24.dp)) {
            DeviceInfoValue(info.model, "设备型号")
            Spacer(Modifier.height(16.dp))
            DeviceInfoValue(info.androidVersion, "Android 版本")
            Spacer(Modifier.height(16.dp))
            DeviceInfoValue(info.systemVersion, "HyperOS 版本")
            Spacer(Modifier.height(16.dp))
            DeviceInfoValue(version, "模块版本")
        }
    }
}

@Composable
private fun DeviceInfoValue(value: String, label: String) {
    Column {
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun SettingsMenuCard(
    onHelp: () -> Unit,
    onChangelog: () -> Unit,
    onSponsor: () -> Unit,
) {
    FrostedCard(Modifier.fillMaxWidth()) {
        SettingsMenuRow("使用帮助", onHelp)
        HorizontalDivider()
        SettingsMenuRow("更新日志", onChangelog)
        HorizontalDivider()
        SettingsMenuRow("赞助", onSponsor)
    }
}

@Composable
private fun SponsorQr(
    resId: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(resId),
            contentDescription = label,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White),
        )
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun SettingsMenuRow(title: String, onClick: () -> Unit) {
    BasicComponent(
        title = title,
        insideMargin = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        endActions = {
            Icon(
                imageVector = NextIcon,
                contentDescription = null,
                modifier = Modifier.size(width = 9.dp, height = 16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        onClick = onClick,
    )
}
