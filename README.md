# 小米超级岛事件接入

一个面向 HyperOS 的 LSPosed 模块：接管或监听小米原生「超级岛」事件，把它们桥接到星流「星河岛」显示。

> 这是早期的事件接入 / 星流桥接模块，不是后来专注于「小米超级岛 iOS 化」外观和动画的模块。

项目地址：<https://github.com/Aurora-dotcom/SuperIslandEventAccess>

## 用途

本模块运行在 SystemUI 进程内，把官方应用通知、小米实时活动 / 焦点通知、来电、计时器、火车行程以及系统状态等超级岛事件，转换成星流「星河岛」的外部活动卡片。可以在模块里决定哪些应用、哪些事件分类允许上岛，也可以：

- 默认屏蔽小米原生超级岛，只显示星流卡片；
- 开启「原生岛优先」后保留原生超级岛，并在原生岛显示时隐藏同一应用重复的星流桥接卡；
- 接管原生屏幕录制悬浮窗，改为在星流岛上提供开始录制、停止、查看文件、设置和关闭操作；
- 在 Miuix 和 COUI 两套界面风格之间切换。

模块只处理「超级岛 / 星流桥接」相关逻辑，不修改通知中心、桌面和锁屏里各自的原厂通知卡片。主要桥接和屏蔽代码都在系统界面进程内运行，不申请通知使用权，也不启动常驻后台服务。

## 功能

- 系统应用默认上岛，第三方应用可按应用单独开启。
- 超级岛事件接入总开关，以及应用通知、来电、计时、实时活动、火车行程、录屏、录音、语音服务、充电与电量、音频设备、系统开关等分类开关。
- 原生超级岛屏蔽、「原生岛优先」及重复星流卡片隐藏。
- 系统状态卡片、录屏上岛。
- 设置首页入口（可选，需要设置加入 LSPosed 作用域）。
- Miuix / COUI 两套界面风格。
- 模块内置本机调试日志：`http://127.0.0.1:18792/log`（仅本机回环，不上传）。

## 环境要求

- 已安装 LSPosed，LSPosed API >= 101；模块目标 API 102。
- 小米 / Redmi / POCO 设备，HyperOS 3 或 HyperOS 4，Android 15 及以上。
- 已安装星流「星河岛」（`com.astraflow.tool`）；在星流中开启「外部应用接入」并允许「小米超级岛事件接入」。
- 模块版本：`1.0.0`（versionCode 53）。

## 安装与作用域

1. 安装并启用本模块。
2. LSPosed 作用域：
   - `com.android.systemui`：必要，负责接管、监听和桥接；
   - `com.android.settings`：可选，用于设置首页入口；
   - `com.miui.screenrecorder`：可选，用于录屏上岛。
3. 重启系统界面（或重启手机），打开模块 App，按需设置「超级岛事件接入」和「应用上岛」。
4. 打开星流 → 外部应用接入 → 允许「小米超级岛事件接入」。
5. 修改设置后通常即时生效；没有立即生效时，点模块首页左上角的重启按钮。

## 构建

仓库只包含第一方源码和资源配置；第三方二进制放在本地 `libs/` 中，不随仓库提交。所需 JAR 见 [libs/README.md](libs/README.md)。

```bash
# 需要 Android SDK、JDK 17 和 Android build-tools
export ANDROID_SDK=/path/to/android-sdk
# 如使用默认路径或自定义工具路径，可按 build.sh 顶部变量覆盖
./build.sh
```

默认脚本按作者环境配置了 SDK / aapt2 / d8 的路径，公开仓库不保证这些绝对路径适用于所有机器，请按本机环境修改 `build.sh` 顶部变量。构建产物会输出到 `out/`。

## 目录结构

```text
src/main/java/       事件接入、桥接、Hook、日志与屏幕录制代码
src/main/kotlin/     Compose 界面和 Miuix / COUI 两套设置页
src/main/resources/  LSPosed 模块描述和作用域
res/                 图标和资源
tools/               图标生成辅助脚本
build.sh             构建和打包脚本
build.gradle.kts     Android 构建配置
```

## 已知限制

- 依赖 HyperOS SystemUI 内部类；系统升级后 Hook 名称和结构可能变化。
- 需要星流及其星河岛 SDK；不同版本星流的接口和权限验证可能变化。
- 只适用于 HyperOS 的小米系设备，不是通用的 Android 超级岛实现。
- 当前仓库是源码归档，没有附带构建所需第三方 JAR、签名证书或编译好的 APK。

## 许可证与第三方组件

- 本仓库的原创源码未声明额外的统一开源许可证；请勿在未确认的情况下用于商业分发。
- 星流「星河岛」SDK 使用 PolyForm Noncommercial License 1.0.0，仅限非商业用途；商业使用需向星流取得授权：<https://astraflow.cc/island/download.html>。
- Miuix、COUI、LSPosed / LibXposed 等依赖分别遵循其上游项目许可证。
- `BgEffect*.kt`、`OS2BgFrag.kt`、`OS3BgFrag.kt` 等界面背景文件来自 compose-miuix-ui contributors，文件头保留了 Apache-2.0 版权和 SPDX 声明。

## 声明

本项目与小米 / 星流官方没有隶属关系。使用本模块前请确认设备、系统版本和恢复能力；开启系统 Hook 功能有导致系统界面异常的风险。
