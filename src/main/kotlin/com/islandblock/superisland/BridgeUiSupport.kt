package com.islandblock.superisland

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

internal const val PREFS_NAME = "superisland"
internal const val KEY_THEME_MODE = "app_theme_mode"
internal const val KEY_THEME_COLOR = "app_theme_color"
internal const val KEY_UI_STYLE = "app_ui_style"
internal const val UI_STYLE_MIUIX = "miuix"
internal const val UI_STYLE_COUI = "coui"
internal const val KEY_OLD_ACCENT = "app_theme_accent"
internal const val KEY_PREFER_NATIVE = "native_island_priority"
internal const val KEY_THIRD_PARTY_APPS = "third_party_island_apps"
internal const val KEY_SYSTEM_APPS_DISABLED = "system_island_disabled_apps"
internal const val KEY_LIVE = "bridge_live_activities"
internal const val KEY_HEADSET = "close_island_on_headphone"
internal const val KEY_DSH = "auto_close_dsh_tasks"
internal const val KEY_VOICE = "bridge_voice"
internal const val KEY_EVENT_ACCESS = "event_access_enabled"
internal const val KEY_EVENT_NOTIFICATIONS = "event_notifications"
internal const val KEY_EVENT_CALL = "event_calls"
internal const val KEY_EVENT_CLOCK = "event_clocks"
internal const val KEY_EVENT_RECORDING = "event_recording"
internal const val KEY_EVENT_SCREEN_RECORDING = "event_screen_recording"
internal const val KEY_EVENT_POWER = "event_power"
internal const val KEY_EVENT_AUDIO = "event_audio"
internal const val KEY_EVENT_SWITCHES = "event_switches"
internal const val EXTRA_OPEN_EVENT_ACCESS = "open_event_access"

internal const val PROJECT_URL =
    "https://github.com/Aurora-dotcom/SuperIslandEventAccess"
internal const val STAR_PROJECT_URL = "https://astraflow.cc/island/"
internal const val LEGACY_BRIDGE_PACKAGE = "com.islandblock.starbridge"
internal const val LSPOSED_PACKAGE = "org.lsposed.manager"
internal const val STAR_PACKAGE = "com.astraflow.tool"

internal const val MODULE_PURPOSE =
    "把官方应用的通知、小米实时活动 / 焦点通知、系统状态等桥接到星流「星河岛」；首页「应用上岛」可分别开关系统应用和第三方应用；首页「超级岛事件接入」可接管原生超级岛事件并分别开关各事件分类；设置里可切换 Miuix / COUI 两套界面风格。\n" +
        "默认用 LSPosed 屏蔽小米原生超级岛，全部显示星流卡；开启「原生岛优先」后保留原生岛，并自动隐藏同应用会重复的星流桥接卡。\n" +
        "主要功能运行在 SystemUI（com.android.systemui）；系统设置进程只用于注入首页入口，屏幕录制进程用于隐藏原生录屏悬浮窗并把控制转移到岛上；不启动后台服务，也不申请通知使用权。"

internal const val MODULE_INFO =
    "作用域：com.android.systemui（功能 Hook）、com.android.settings（设置首页入口）、com.miui.screenrecorder（录屏上岛）。\n" +
        "桥接、原生岛检测和屏蔽都在系统界面进程内运行。\n" +
        "默认屏蔽只隐藏原生超级岛窗口，不修改 miui.focus.* 等通知数据；开启「原生岛优先」时不屏蔽原生岛。\n" +
        "功能开关通过 XposedService 写入 RemotePreferences，hook 实时读取；修改设置后会刷新当前卡片。\n" +
        "更新模块后，请点首页左上角的重启按钮，或直接重启手机。"

internal const val MODULE_HELP =
        "1. 在 LSPosed 中启用「小米超级岛事件接入」，作用域勾选系统界面；录屏上岛需要再勾选屏幕录制，系统设置首页入口需要再勾选设置。\n" +
        "2. 打开星流 → 外部应用接入 → 允许「小米超级岛事件接入」。\n" +
        "3. 修改设置后会自动刷新当前卡片；如果功能没有立即生效，请点首页左上角的重启按钮。\n" +
        "4. 系统应用默认全部上岛，可在首页「应用上岛 → 系统应用」中逐个关闭；第三方应用默认不上岛，需在「应用上岛 → 第三方应用」中逐个打开。\n" +
        "5. 设置 → 界面风格可以切换 Miuix / COUI 两套界面，切换后会重新加载页面。\n" +
        "6. 首页「原生岛优先」默认关闭（屏蔽原生岛、只显示星流卡）；开启后保留原生岛，并隐藏同应用重复的星流卡。\n" +
        "7. 首页「超级岛事件接入」总开关关闭后会交还原生超级岛，关闭某个分类只隐藏该分类的岛卡、不影响通知中心。切换总开关后若没有立即生效，请点首页左上角的重启按钮。\n" +
        "8. 「录屏上岛」开启后会隐藏系统录屏悬浮窗，并在岛上提供开始录屏、停止、录屏文件、设置和关闭；需要把屏幕录制加入 LSPosed 作用域，切换该设置后需重新打开录屏。\n" +
        "本机调试：http://127.0.0.1:18792/log"

internal const val EVENT_ACCESS_HELP =
    "1. 超级岛事件接入\n" +
        "本模块接管小米超级岛的状态栏胶囊和展开卡片，并交给星流显示。关闭总开关后交还原生超级岛，保留各分类设置。\n\n" +
        "2. 分类显示\n" +
        "总开关开启时，关闭某个分类，星流和原生状态栏都不显示该类活动；关闭全部分类也会保留接管。通知中心、桌面和锁屏各自的原厂卡片照常使用。\n\n" +
        "3. 运行状态\n" +
        "更新模块、切换总开关或原生岛没有立即恢复时，点首页左上角的重启按钮，让最新 Hook 重新加载。\n\n" +
        "4. 系统状态\n" +
        "可分别接入录屏、录音、语音服务、充电与电量提示、音频设备和系统开关。录屏上岛隐藏小米屏幕录制悬浮窗，同时把开始录屏、停止、录屏文件、设置和关闭都显示在岛上，需要在 LSPosed 中勾选屏幕录制作用域；星流自己的超高帧录屏、常驻充电岛和隐私提示按星流各自设置显示。"

internal const val CHANGELOG =
    "1.0.0\n应用与模块正式更名为「小米超级岛事件接入」，版本号改为 1.0.0；功能与 3.28.0 一致。\n\n" +
        "3.28.0\n录屏上岛接管原生录屏悬浮窗：录屏 App 的待开始和录制中悬浮窗全部隐藏，改为在星流岛上提供开始录屏、停止、录屏文件、设置和关闭，计时与录屏状态保持同步；需要把「屏幕录制」加入 LSPosed 作用域。\n\n" +
        "3.27.0\n新增「录屏上岛」：直接检测小米屏幕录制服务，录制中在星流岛显示录屏卡，含计时和停止按钮，不再依赖通知栏通知；原「系统状态 → 屏幕录制」开关更名为「录屏上岛」，需要把「屏幕录制」加入 LSPosed 作用域。\n\n" +
        "3.26.0\n新增系统设置首页入口：将系统设置加入 LSPosed 作用域后，「超级岛接入」会显示在设置首页顶部「我的设备」下方，点击直接打开模块。\n\n" +
        "3.25.0\n移除「维护」入口，重启系统界面改回首页左上角独立按钮；首页与设置页的所有卡片和实心按钮改为半透明毛玻璃配色，Miuix/COUI 两套界面同步。\n\n" +
        "3.24.0\n移除首页重复的重启入口：顶部左侧圆形重启键和功能键卡片里的「重启系统界面」按钮，保留「维护」中的重启入口；「发送测试卡片」改为整行按钮。\n\n" +
        "3.23.0\n主页改成与设置页同款：渐变背景、品牌图标/标题/副标题/版本、滚动后出现的顶栏、左上重启和右上设置入口；移除底部导航，设置页改为由右上角齿轮进入。\n\n" +
        "3.22.0\n设置页重做：渐变背景、滚动后出现的返回顶栏、项目卡片、设备/模块信息卡片、浅色/深色外观预览和跟随系统开关；保留主题颜色、Miuix/COUI 切换、使用帮助、更新日志和赞助入口。两套界面同步，设置页隐藏底部导航。\n\n" +
        "3.21.0\n移除星流入口注入并撤回星流 App 作用域，修复 3.19/3.20 出现的星流闪退与 LSPosed RemotePreferences 连接异常；超级岛事件接入功能保留。升级后如 LSPosed 仍未连接，请重启设备。\n\n" +
        "3.20.0\n紧急关闭星流入口注入：该功能在 3.19.0 导致星流闪退，现默认关闭，可在首页「桥接设置」手动打开「启用星流入口注入（实验性）」；关闭时需强停并重开星流。超级岛事件接入功能不受影响。\n\n" +
        "3.19.0\n新增星流 App 内的“小米超级岛事件接入”入口：在星流「系统与应用接入」中显示，点击直接打开本模块的事件接入分区。入口注入按星流 2.3.1.4 适配，需要 LSPosed 作用域包含星流 App，并重启星流；星流升级后入口可能失效。\n\n" +
        "3.18.0\n新增「超级岛事件接入」：首页可总开关接管/还原原生超级岛，分类控制应用通知、来电、计时、实时活动和火车行程；系统状态拆分为录屏、录音、语音服务、充电与电量、音频设备和系统开关；新增使用说明。\n\n" +
        "3.17.0\n移除调节音量上岛功能，避免音量卡片的兼容问题；系统状态中的充电、音频设备、手电筒等卡片保留。\n\n" +
        "3.16.0\n系统应用也可逐个开关（默认全部开启），首页重新分为系统应用、第三方应用和桥接设置区域；同一应用强制只保留一个岛卡；Miuix 和 COUI 底部悬浮栏加入半透明实时模糊。\n\n" +
        "3.15.0\n修复多项稳定性问题：补齐「自动收起 DSH 任务卡」开关同步，未允许 DSH Go 上岛时不再撤下它的通知；修改设置后即时刷新已有岛卡；修复关闭第三方应用或实时活动后旧行程计时器误删卡片；修正 Hook 诊断状态和版本不一致提示；减少原生岛日志刷屏并限制日志文件大小；清理旧后台服务及若干兼容性问题。\n\n" +
        "3.14.0\n新增 COUI（ColorOS 风格）第二套界面，可在设置里的「界面风格」切换 Miuix / COUI；首页重新排布：运行状态下方集中 2×2 功能键（重启系统界面、发送测试卡片、打开星流、打开 LSPosed），随后是第三方应用列表和桥接开关。\n\n" +
        "3.13.0\n首页重新排布：运行状态下方直接显示第三方应用列表，可搜索并逐项开关；设置页移除该入口。\n\n" +
        "3.12.0\n官方应用全部自动上岛；第三方应用默认不上岛，在设置页「第三方应用上岛」中逐项打开后才会显示。\n\n" +
        "3.11.0\n设置页新增赞助入口，内嵌裁剪好的微信支付、支付宝二维码。\n\n" +
        "3.10.0\n重新默认屏蔽小米原生超级岛，只显示星流卡；「原生岛优先」保留为可选开关，开启后才保留原生岛并隐藏重复星流卡。\n\n" +
        "3.9.0\n新增「原生岛优先」：保留小米原生岛，并在原生岛显示时自动隐藏同应用的星流重复卡；关闭后恢复屏蔽原生岛、全部由星流显示。\n\n" +
        "3.8.0\n设置页使用 Miuix OS3 流动渐变背景；显示完整营销机型；同应用的重复通知只保留更详细的一张。\n\n" +
        "3.7.0\n设置页改成居中图标、柔光渐变背景与设备信息卡片的布局。\n\n" +
        "3.6.0\nApp UI 改为直接引用 Miuix 0.9.5-rc05 Compose 组件。\n\n" +
        "3.5.0\n音量岛改为默认紧凑显示，停止调节约 1.5 秒后自动收起。\n\n" +
        "3.4.0\n新增音量上岛、设置页和主题配色。"

internal data class DeviceInfo(
    val model: String,
    val androidVersion: String,
    val systemVersion: String,
)

internal fun isSupportedSuperIslandSystem(): Boolean {
    if (Build.VERSION.SDK_INT < 35) return false
    val manufacturer = Build.MANUFACTURER.orEmpty()
    val brand = Build.BRAND.orEmpty()
    return manufacturer.equals("Xiaomi", ignoreCase = true)
        || brand.equals("Xiaomi", ignoreCase = true)
        || brand.equals("Redmi", ignoreCase = true)
        || brand.equals("POCO", ignoreCase = true)
}

internal data class ThirdPartyApp(
    val label: String,
    val pkg: String,
)

internal fun loadThirdPartyAllowed(context: Context): Set<String> {
    return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getStringSet(KEY_THIRD_PARTY_APPS, emptySet())
        ?.toSet()
        ?: emptySet()
}

internal fun saveThirdPartyAllowed(
    context: Context,
    packages: Set<String>,
): Boolean {
    val copy = packages.toSet()
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putStringSet(KEY_THIRD_PARTY_APPS, copy)
        .apply()
    return XposedPrefs.setStringSet(KEY_THIRD_PARTY_APPS, copy)
}

internal fun listThirdPartyApps(context: Context): List<ThirdPartyApp> {
    val pm = context.packageManager
    val ownPackage = context.packageName
    val apps = try {
        pm.getInstalledApplications(0)
    } catch (_: Throwable) {
        emptyList()
    }
    val result = ArrayList<ThirdPartyApp>()
    for (info in apps) {
        val pkg = info.packageName ?: continue
        if (pkg == ownPackage || pkg == STAR_PACKAGE || pkg == LSPOSED_PACKAGE
            || pkg == "android") {
            continue
        }
        if (IconCache.isSystemLike(context, pkg)) continue
        val launchable = try {
            pm.getLaunchIntentForPackage(pkg) != null
        } catch (_: Throwable) {
            false
        }
        if (!launchable) continue
        val label = try {
            pm.getApplicationLabel(info).toString()
        } catch (_: Throwable) {
            ""
        }
        result.add(ThirdPartyApp(label.ifBlank { pkg }, pkg))
    }
    return result.sortedWith(
        compareBy<ThirdPartyApp> { it.label.lowercase() }.thenBy { it.pkg },
    )
}

internal fun listSystemApps(context: Context): List<ThirdPartyApp> {
    val pm = context.packageManager
    val ownPackage = context.packageName
    val apps = try {
        pm.getInstalledApplications(0)
    } catch (_: Throwable) {
        emptyList()
    }
    val result = ArrayList<ThirdPartyApp>()
    for (info in apps) {
        val pkg = info.packageName ?: continue
        if (pkg == ownPackage || pkg == STAR_PACKAGE || pkg == LSPOSED_PACKAGE
            || pkg == "com.android.systemui" || pkg == "miui.systemui.plugin") {
            continue
        }
        if (!IconCache.isSystemLike(context, pkg)) continue
        val label = try {
            pm.getApplicationLabel(info).toString()
        } catch (_: Throwable) {
            ""
        }
        result.add(ThirdPartyApp(label.ifBlank { pkg }, pkg))
    }
    return result.sortedWith(
        compareBy<ThirdPartyApp> { it.label.lowercase() }.thenBy { it.pkg },
    )
}

internal fun loadSystemAppsDisabled(context: Context): Set<String> {
    return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getStringSet(KEY_SYSTEM_APPS_DISABLED, emptySet())
        ?.toSet()
        ?: emptySet()
}

internal fun saveSystemAppsDisabled(
    context: Context,
    packages: Set<String>,
): Boolean {
    val copy = packages.toSet()
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putStringSet(KEY_SYSTEM_APPS_DISABLED, copy)
        .apply()
    return XposedPrefs.setStringSet(KEY_SYSTEM_APPS_DISABLED, copy)
}

internal fun loadUiStyle(context: Context): String {
    val style = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_UI_STYLE, UI_STYLE_MIUIX)
    return if (style == UI_STYLE_COUI) UI_STYLE_COUI else UI_STYLE_MIUIX
}

internal fun saveUiStyle(context: Context, style: String) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_UI_STYLE, style)
        .apply()
}

internal data class BridgeSnapshot(
    val reachable: Boolean = false,
    val moduleVersion: String? = null,
    val engineRunning: Boolean = false,
    val listenerConnected: Boolean = false,
    val sdkState: String? = null,
    val lastEvent: String? = null,
    val lastResult: String? = null,
    val remotePrefsAvailable: Boolean = false,
)

internal data class ToggleSpec(
    val key: String,
    val title: String,
    val summary: String,
    val defaultValue: Boolean = true,
)

internal val BLOCK_TOGGLES = listOf(
    ToggleSpec(
        KEY_PREFER_NATIVE,
        "原生岛优先",
        "默认关闭：屏蔽小米原生超级岛，只显示星流卡；开启：保留原生岛，自动隐藏同应用重复的星流桥接卡。切换后建议重启系统界面",
        false,
    ),
)

internal val BRIDGE_TOGGLES = listOf(
    ToggleSpec(
        KEY_HEADSET,
        "耳机连接后收起岛",
        "蓝牙/有线耳机连接成功后关闭音频和蓝牙连接卡，原通知保留",
    ),
    ToggleSpec(
        KEY_DSH,
        "自动收起 DSH 任务卡",
        "DSH Go 任务超过 30 秒无更新时自动撤下任务通知，避免完成后残留（需先允许 DSH Go 上岛）",
    ),
)

internal val EVENT_MASTER_TOGGLES = listOf(
    ToggleSpec(
        KEY_EVENT_ACCESS,
        "启用超级岛事件接入",
        "接管小米超级岛并交给星流显示；关闭后交还原生超级岛，保留下面各分类设置",
        true,
    ),
)

internal val EVENT_CATEGORY_TOGGLES = listOf(
    ToggleSpec(
        KEY_EVENT_NOTIFICATIONS,
        "应用通知",
        "普通应用通知及官方应用的普通通知；关闭后通知中心等原厂位置不受影响",
    ),
    ToggleSpec(
        KEY_EVENT_CALL,
        "来电与通话",
        "来电响铃和通话中状态",
    ),
    ToggleSpec(
        KEY_EVENT_CLOCK,
        "计时与闹钟",
        "闹钟、计时器与秒表",
    ),
    ToggleSpec(
        KEY_LIVE,
        "实时活动",
        "小米焦点通知、第三方实时活动与火车行程；关闭后这类通知不再作为超级岛活动显示",
    ),
)

internal val EVENT_STATE_TOGGLES = listOf(
    ToggleSpec(
        KEY_EVENT_SCREEN_RECORDING,
        "录屏上岛",
        "隐藏系统录屏悬浮窗，开始、停止、录屏文件、设置和关闭都在岛上（需勾选屏幕录制作用域）",
    ),
    ToggleSpec(
        KEY_EVENT_RECORDING,
        "录音",
        "录音机正在录制",
    ),
    ToggleSpec(
        KEY_VOICE,
        "语音服务",
        "麦克风占用提示；已有录音/录屏卡时不重复显示",
    ),
    ToggleSpec(
        KEY_EVENT_POWER,
        "充电与电量提示",
        "开始充电、低电量与充满提示",
    ),
    ToggleSpec(
        KEY_EVENT_AUDIO,
        "音频设备",
        "蓝牙/有线音频设备连接与断开",
    ),
    ToggleSpec(
        KEY_EVENT_SWITCHES,
        "系统开关",
        "响铃/静音、勿扰、飞行模式、省电模式和手电筒",
    ),
)

internal val BRIDGE_SETTINGS = BLOCK_TOGGLES + BRIDGE_TOGGLES

internal fun loadThemeColor(prefs: SharedPreferences): Int? {
    if (prefs.contains(KEY_THEME_COLOR)) {
        val color = prefs.getInt(KEY_THEME_COLOR, 0)
        return color.takeIf { it != 0 }
    }
    return when (prefs.getString(KEY_OLD_ACCENT, "blue")) {
        "purple" -> 0xFF7A5CFA.toInt()
        "pink" -> 0xFFE55292.toInt()
        "mint" -> 0xFF12A877.toInt()
        "sunset" -> 0xFFE18312.toInt()
        else -> null
    }
}

internal fun parseBridgeState(raw: String?): BridgeSnapshot {
    if (raw == null) return BridgeSnapshot()
    val values = HashMap<String, String>()
    for (line in raw.lineSequence()) {
        val index = line.indexOf('=')
        if (index > 0) values[line.substring(0, index)] = line.substring(index + 1)
    }
    return BridgeSnapshot(
        reachable = true,
        moduleVersion = values["moduleVersion"],
        engineRunning = values["engineRunning"] == "true",
        listenerConnected = values["listenerConnected"] == "true",
        sdkState = values["sdkState"],
        lastEvent = values["lastEvent"],
        lastResult = values["lastResult"],
        remotePrefsAvailable = values["xposedPrefs"] == "true",
    )
}

internal suspend fun fetchBridgeSnapshot(): BridgeSnapshot = withContext(Dispatchers.IO) {
    parseBridgeState(httpGet("/state"))
}

internal fun httpGet(path: String): String? {
    var connection: HttpURLConnection? = null
    return try {
        val opened = URL("http://127.0.0.1:${LocalLogServer.PORT}$path")
            .openConnection() as HttpURLConnection
        connection = opened
        opened.connectTimeout = 500
        opened.readTimeout = 700
        opened.requestMethod = "GET"
        if (opened.responseCode != 200) return null
        val body = StringBuilder()
        BufferedReader(InputStreamReader(opened.inputStream)).use { reader ->
            var line: String?
            while (true) {
                line = reader.readLine() ?: break
                body.append(line).append('\n')
            }
        }
        body.toString()
    } catch (_: Throwable) {
        null
    } finally {
        connection?.disconnect()
    }
}

internal fun shortStarState(state: String?): String = when (state) {
    null -> "未启动"
    "READY" -> "已连接"
    "WAITING" -> "等待中"
    "NOT_INSTALLED" -> "未安装"
    "REJECTED" -> "被拒绝"
    else -> state
}

internal fun friendlyStarState(state: String?): String = when (state) {
    null -> "未启动"
    "READY" -> "已连接"
    "WAITING" -> "等待星流 / 启动作业"
    "NOT_INSTALLED" -> "未安装可用星流"
    "REJECTED" -> "星流拒绝了本应用"
    else -> state
}

internal fun statusDetail(bridge: BridgeSnapshot, currentAppVersion: String? = null): String {
    if (!bridge.reachable) {
        return "等待 SystemUI hook 响应。首次更新模块后，请点首页左上角的重启按钮加载新 hook。"
    }
    val lines = ArrayList<String>()
    val hookVersion = bridge.moduleVersion?.takeIf { it.isNotEmpty() }
    hookVersion?.let {
        lines.add("模块版本：$it")
        if (!currentAppVersion.isNullOrEmpty() && it != currentAppVersion) {
            lines.add("Hook 版本与 App 不一致，请点首页左上角的重启按钮加载最新 Hook")
        }
    }
    if (bridge.engineRunning && !bridge.remotePrefsAvailable) {
        lines.add("Hook 尚未连接到 LSPosed 偏好，设置可能不生效；请检查 LSPosed 作用域并重启系统界面")
    }
    if (!bridge.engineRunning) {
        lines.add("SystemUI hook 已加载，但桥接引擎还没有启动。")
        bridge.lastResult?.takeIf { it.isNotEmpty() }?.let { lines.add("最近结果：$it") }
        lines.add("请再点首页左上角的重启按钮，或查看日志。")
        return lines.joinToString("\n")
    }
    if (bridge.sdkState == "READY") {
        lines.add("星流已就绪")
    } else {
        lines.add("星流：${friendlyStarState(bridge.sdkState)}")
    }
    bridge.lastEvent?.takeIf { it.isNotEmpty() }?.let { lines.add("最近事件：$it") }
    bridge.lastResult?.takeIf { it.isNotEmpty() }?.let { lines.add("最近结果：$it") }
    if (bridge.lastEvent == null && bridge.lastResult == null && bridge.sdkState == "READY") {
        lines.add("桥接已就绪，等待系统事件。")
    }
    return lines.joinToString("\n")
}

internal fun isPackageInstalled(context: Context, packageName: String): Boolean {
    return try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: Throwable) {
        false
    }
}

internal fun openPackage(context: Context, packageName: String, failureMessage: String) {
    try {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
        } else {
            Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
        }
    } catch (_: Throwable) {
        Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
    }
}

internal fun openUrl(context: Context, url: String) {
    try {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(view)
    } catch (_: Throwable) {
        Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show()
    }
}

internal fun displayUrl(url: String): String {
    return url.removePrefix("https://").removePrefix("http://")
}

internal fun appVersion(context: Context): String {
    return try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
    } catch (_: Throwable) {
        "1.0.0"
    }
}

internal fun readDeviceInfo(): DeviceInfo {
    // HyperOS exposes the marketing name separately from Build.MODEL. Prefer it
    // so the card can show e.g. "Xiaomi 17 Ultra by Leica" instead of a short
    // model code.
    val marketingModel = listOf(
        "ro.product.marketname",
        "ro.product.odm.marketname",
        "ro.product.vendor.marketname",
        "ro.product.system.marketname",
        "ro.product.model",
    ).asSequence()
        .mapNotNull { readSystemProperty(it)?.trim() }
        .firstOrNull { it.isNotBlank() }
    val rawModel = marketingModel
        ?: Build.MODEL?.takeIf { it.isNotBlank() }
        ?: "未知设备"
    val model = withManufacturer(rawModel)
    val androidVersion = Build.VERSION.RELEASE?.takeIf { it.isNotBlank() }
        ?: Build.VERSION.SDK_INT.toString()
    val systemVersion = listOf(
        "ro.mi.os.version.incremental",
        "ro.mi.os.version.name",
        "ro.miui.ui.version.name",
        "ro.build.version.incremental",
        "ro.build.display.id",
    ).mapNotNull { readSystemProperty(it) }
        .firstOrNull { it.isNotBlank() }
        ?: Build.VERSION.INCREMENTAL?.takeIf { it.isNotBlank() }
        ?: "未知"
    return DeviceInfo(
        model = model,
        androidVersion = androidVersion,
        systemVersion = systemVersion,
    )
}

private fun withManufacturer(name: String): String {
    val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
    if (manufacturer.isEmpty() || name.startsWith(manufacturer, ignoreCase = true)) {
        return name
    }
    return "$manufacturer $name"
}

private fun readSystemProperty(key: String): String? {
    return try {
        val type = Class.forName("android.os.SystemProperties")
        val method = type.getMethod("get", String::class.java)
        (method.invoke(null, key) as? String)?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }
}

internal fun testCard(context: Context, onDone: (Boolean) -> Unit) {
    Toast.makeText(context, "正在通过 SystemUI hook 发送测试卡片", Toast.LENGTH_SHORT).show()
    Thread {
        val ok = httpGet("/test")?.contains("ok") == true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (ok) {
                Toast.makeText(context, "测试卡片已发送，正在返回桌面", Toast.LENGTH_SHORT).show()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    onDone(true)
                }, 350L)
            } else {
                Toast.makeText(
                    context,
                    "测试卡片发送失败：桥接未就绪，请先重启系统界面",
                    Toast.LENGTH_SHORT,
                ).show()
                onDone(false)
            }
        }
    }.also { it.isDaemon = true }.start()
}

internal fun restartSystemUi(context: Context) {
    Toast.makeText(context, "正在重启系统界面…", Toast.LENGTH_SHORT).show()
    Thread {
        val httpOk = httpGet("/restart-systemui")?.contains("ok") == true
        if (!httpOk) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(
                    context,
                    "未找到 SystemUI hook，正在请求 root 权限",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            val ok = restartSystemUiByRoot()
            if (!ok) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(
                        context,
                        "自动重启失败，请手动重启系统界面或手机",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }.also { it.isDaemon = true }.start()
}

private fun restartSystemUiByRoot(): Boolean {
    val command =
        "kill -9 $(pidof com.android.systemui) || pkill -9 -f com.android.systemui || killall com.android.systemui"
    val suCandidates = arrayOf("su", "/system/bin/su", "/system/xbin/su", "/sbin/su")
    var process: Process? = null
    for (su in suCandidates) {
        try {
            process = ProcessBuilder(su, "-c", command)
                .redirectErrorStream(true)
                .start()
            break
        } catch (_: Throwable) {
        }
    }
    val proc = process ?: return false
    return try {
        proc.inputStream.bufferedReader().use { reader ->
            while (reader.readLine() != null) {
                // Drain output; root managers may print prompts here.
            }
        }
        val code = proc.waitFor()
        code == 0 || code == 137
    } catch (_: Throwable) {
        false
    } finally {
        try {
            proc.destroy()
        } catch (_: Throwable) {
        }
    }
}
