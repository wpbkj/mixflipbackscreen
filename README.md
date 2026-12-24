<div align="center">

<img src="docs/images/app-icon.png" width="104" alt="MIXFLIP 外屏投放">

<h1>MIXFLIP 外屏投放</h1>

<p><strong>基于 Xiaomi MIX Flip 2 打造的外屏投放工具</strong></p>

<p>把内屏预览好的图片、GIF、动态 WebP 或视频，一键投放到 4.01 英寸外屏并循环播放。</p>

</div>

[![License](https://img.shields.io/badge/license-GPL--3.0--only-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-12%2B-3DDC84.svg)](https://developer.android.com)
[![Version](https://img.shields.io/badge/version-1.1-2F81F7.svg)](https://github.com/wpbkj/mixflipbackscreen/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-2024.09-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![Miuix](https://img.shields.io/badge/UI-Miuix%200.2.9-2F81F7.svg)](https://github.com/compose-miuix-ui/miuix)

</div>

![MIXFLIP 外屏投放](docs/images/hero.png)

> 非小米官方应用，与 Xiaomi / MIX 无关联。本应用源代码以 **GPL-3.0-only** 许可发布，详见 [LICENSE](LICENSE)。

*English summary: Turn the Xiaomi MIX Flip 2 cover display into a looped media display. Pick an image, GIF, animated WebP or video on the inner screen, compose it on a true-to-scale cover-screen preview, then present it on the outer display.*

---

## ✨ 功能特性

- **内屏 1:1 模拟外屏**：按 1208×1392 的外屏比例实时预览构图。
- **实机校准的摄像头示意**：两枚摄像头以半透明圆形蒙层、虚线圈与镜头内圈标出，位置和大小来自实机照片校准，蒙层不会遮挡图片细节。
- **自由构图**：单指拖动、双指捏合缩放；「避开镜头」自动将素材缩放并移入摄像头外接区域之外的右侧或底部安全区，「复位」随时回到居中铺满。
- **多格式支持**：图片、GIF、动态 WebP、MP4 视频；动图和视频在内屏与外屏循环播放。
- **内外屏同步**：投放后继续在内屏拖动或缩放，外屏画面实时跟随；投放到外屏的画面不含蒙层与参考线。
- **历史素材**：底部保留设置过的素材缩略图，点按切换，长按删除；删除当前素材会自动切换到下一项，删除最后一项清空预览。
- **自动恢复**：重新打开应用会自动显示上一次设置的素材及历史列表。
- **检查更新**：启动时自动（约 12 小时一次）或从「关于 → 检查更新」手动查询 GitHub 最新 Release；有新版本时弹窗提示并跳转下载页面。
- **Miuix 界面**：基于 [Miuix](https://github.com/compose-miuix-ui/miuix) 0.2.9 的深色界面，包含关于页面、作者信息、GitHub 链接、开源组件清单及 GPL-3.0 / Apache-2.0 许可证全文页。
- **轻量、权限极简**：使用系统 Photo Picker 选择素材，不申请存储或悬浮窗权限；仅申请联网权限用于查询 GitHub Release，不需要录屏或 MediaProjection。

---

## 📱 界面截图

| 空状态 | 素材预览 | 避开镜头 |
| --- | --- | --- |
| <img src="docs/images/screenshot-main-empty.png" width="260" alt="空状态"> | <img src="docs/images/screenshot-main.png" width="260" alt="素材预览"> | <img src="docs/images/screenshot-safe.png" width="260" alt="避开镜头"> |

| 视频预览 | GIF 预览 | 关于 |
| --- | --- | --- |
| <img src="docs/images/screenshot-video.png" width="260" alt="视频预览"> | <img src="docs/images/screenshot-gif.png" width="260" alt="GIF 预览"> | <img src="docs/images/screenshot-about.png" width="260" alt="关于页面"> |

| 外屏 · 图片 | 外屏 · GIF | 外屏 · 视频 |
| --- | --- | --- |
| <img src="docs/images/screenshot-outer-image.png" width="300" alt="外屏图片"> | <img src="docs/images/screenshot-outer-gif.png" width="300" alt="外屏 GIF"> | <img src="docs/images/screenshot-outer-video.png" width="300" alt="外屏视频"> |

| 开源许可 · GPL-3.0 | 第三方许可 · Apache-2.0 | 开源组件与引用 |
| --- | --- | --- |
| <img src="docs/images/screenshot-license-gpl.png" width="260" alt="GPL-3.0 许可"> | <img src="docs/images/screenshot-license-apache.png" width="260" alt="Apache-2.0 许可"> | <img src="docs/images/screenshot-about-licenses.png" width="260" alt="开源组件"> |

---

## 🧭 工作原理

![工作原理](docs/images/workflow.png)

本应用不依赖 MediaProjection 录屏，也没有使用 `WindowAreaController`（其在测试设备上需要系统签名级权限 `CONTROL_DEVICE_STATE`，普通应用调用会 `SecurityException`）。核心思路是：

1. 通过隐藏系统接口把折叠屏状态模拟为 **`OPENED_PRESENTATION (5)`**（`cmd device_state state 5`）。此时 display 0（内屏）和 display 1（外屏）同时为 `ON`。
2. 在 **Display 1** 上创建 `android.app.Presentation`，承载 `ImageView`（图片 / GIF / 动态 WebP）或 `TextureView + MediaPlayer`（视频）。
3. 内屏的预览视图与外屏的显示视图共用同一组平移、缩放参数；内屏手势更新 transform 时，两侧同时重绘。
4. 结束投放时执行 `cmd device_state state reset`，恢复物理状态（3），外屏随之关闭。

> 应用优先直接以自身 UID 执行 `cmd device_state`；测试设备上无需 `su` 即可成功（代码仍保留了 `su -c` 回退路径）。

---

## 📐 外屏布局与摄像头避让

![外屏布局与摄像头避让](docs/images/outer-layout.png)

- 外屏在投放态下的逻辑分辨率为 **1208×1392**（`ROTATION_180`），内屏为 **1224×2912**。
- 系统 `DisplayCutout` 给出的保守矩形为 `[0,0][398,728]`；但实机照片校准表明，实际不透光区域是两枚圆形摄像头：
  - 摄像头 1：圆心 `(196, 193)`，半径 `164 px`
  - 摄像头 2：圆心 `(195, 562)`，半径 `163 px`
  - 外接区域约为 `x 32–359, y 29–725`
- 「避开镜头」以 12 px 为边距，在 **右侧安全区**（`x ≥ 360`）和 **底部安全区**（`y ≥ 725`）中，选择能使素材缩放更大的区域并居中放置。
- 「复位」恢复为居中铺满的 100% 构图，摄像头蒙层仍显示，便于判断需要避让的位置。

---

## 🚀 使用方法

1. 展开手机，在内屏打开「MIXFLIP 外屏投放」。
2. 点「选择素材」，在系统照片选择器中选一张图片、GIF、动态 WebP 或视频。
3. 内屏出现外屏比例画布，左上角两枚半透明圆形标示摄像头位置。
4. 拖动、双指缩放调整构图；也可以点「避开镜头」自动避开摄像头区域。
5. 点击「投放到外屏」：外屏点亮并显示与预览一致的画面，动图 / 视频自动循环播放。
6. 投放过程中仍可继续拖动、缩放，外屏实时同步；点「取消投放」恢复为仅内屏预览编辑。
7. 底部「历史素材」点按切换、长按删除；下次打开应用自动恢复上一次设置的素材。
8. 进入「关于」可查看开源组件与许可证，点「检查更新」手动检查 GitHub 最新 Release；检测到新版本时会弹出更新提示，可选择「前往下载」打开下载链接。

> 外屏显示由应用内 `Presentation` 提供，不改变系统桌面；视频播放为静音循环。

---

## 📦 安装与构建

### 下载

- 正式签名 APK 发布后可在 [GitHub Releases](https://github.com/wpbkj/mixflipbackscreen/releases) 下载。应用内「检查更新」读取的也是这里的 `latest` Release。
- Release 构建开启 R8 代码压缩与资源收缩，APK 约 **1.7 MB**（debug 构建约 21 MB）；仓库不包含签名密钥。
- 发布新版本时需同时提升 `app/build.gradle.kts` 中的 `versionCode` / `versionName`，否则客户端不会认为有新版本。

### 从源码构建

环境要求：JDK 17 及以上（开发环境使用 JDK 21）、Android SDK Platform 36、Gradle 8.13（随仓库 Wrapper 提供）。首次构建需要联网下载 Miuix `0.2.9`。

```bash
git clone https://github.com/wpbkj/mixflipbackscreen.git
cd mixflipbackscreen

# macOS / Linux
./gradlew assembleDebug

# Windows
# gradlew.bat assembleDebug

adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` 中的 Android SDK 路径因机器而异，已被 `.gitignore` 忽略，请按本地环境自行配置。

### 构建 Release（正式签名）

Release 构建会开启 `isMinifyEnabled = true`（R8）与 `isShrinkResources = true`，并移除了未使用的 Material3 依赖。签名信息从本地 `keystore.properties` 读取，该文件已被 `.gitignore` 忽略，**请勿提交**。

```bash
# 1. 复制模板并填写自己的发布密钥信息
cp keystore.properties.example keystore.properties

# keystore.properties 示例（路径支持绝对路径或相对项目根目录）
# storeFile=/path/to/your-release-key.jks
# storePassword=your-store-password
# keyAlias=your-key-alias
# keyPassword=your-key-password

# 2. 构建 Release
./gradlew assembleRelease

# 产物与混淆映射文件
# app/build/outputs/apk/release/app-release.apk
# app/build/outputs/mapping/release/mapping.txt
```

未创建 `keystore.properties` 时仍可执行 `assembleRelease`，但产物为未签名 APK，仅适合本地检查。

---

## ✅ 兼容性与验证

### 测试环境

| 项目 | 值 |
| --- | --- |
| 设备 | Xiaomi MIX Flip 2（2505APX7BC） |
| 系统 | Android 17 / HyperOS 4.0.4（测试机已 root，但应用调用 `device_state` 走的是无 `su` 的直接路径） |
| 内屏 | 1224×2912 |
| 外屏 | 1208×1392（Display 1） |
| 应用版本 | v1.1（versionCode 1） |
| minSdk / targetSdk | 31 / 36 |

### 已验证功能

| 场景 | 结果 |
| --- | --- |
| 图片预览、投放、取消投放 | 通过（[预览](docs/images/screenshot-main.png)、[外屏](docs/images/screenshot-outer-image.png)） |
| 拖动 / 双指缩放 / 内外屏同步 | 通过，单指拖动与外屏同步已实机验证；双指缩放手势已实现 |
| 避开镜头 | 通过，自动缩放并移入右侧安全区（[截图](docs/images/screenshot-safe.png)） |
| GIF 动图预览与投放 | 通过，内外屏逐帧循环播放（[预览](docs/images/screenshot-gif.png)、[外屏](docs/images/screenshot-outer-gif.png)） |
| MP4 视频预览与投放 | 通过，循环播放（静音）（[预览](docs/images/screenshot-video.png)、[外屏](docs/images/screenshot-outer-video.png)） |
| 动态 WebP 预览与投放 | 通过，重启后自动恢复并继续播放 |
| 历史素材切换、长按删除、自动恢复 | 通过（含删除当前项、删除最后一项） |
| 关于页面、开源引用、GitHub 链接 | 通过（[截图](docs/images/screenshot-about.png)） |
| GPL-3.0 与 Apache-2.0 许可全文页 | 通过（[GPL](docs/images/screenshot-license-gpl.png)、[Apache](docs/images/screenshot-license-apache.png)） |
| 取消投放后恢复状态 3、外屏关闭 | 通过 |
| Release 构建（R8 + 资源收缩 + 正式签名） | 通过：APK 约 1.7 MB，V2 签名与 zipalign 校验通过；以隔离包名实测选图、预览、投放、取消与关于页 |
| 检查更新 | 通过：以隔离包名对接测试 Release 时，启动自动检查弹出更新弹窗；「关于 → 检查更新」可再次触发，「前往下载」打开对应 APK 资产链接。正式仓库尚未发布 Release 时自动检查静默失败，手动检查会给出失败提示 |

### 限制与注意事项

- **不是通用投屏 / 镜像**：应用只投放选中的图片、动图和视频，不会镜像内屏任意界面，也不能在内屏操作外屏应用。
- **隐藏接口依赖**：`cmd device_state` 不是公开 SDK 接口，不同 HyperOS / ROM 版本可能限制或改变行为；仅在同型号、同版本测试机上完整验证。
- **摄像头校准仅针对 MIX Flip 2**：不同型号、不同内屏方向或外屏旋转逻辑需要重新校准摄像头圆与安全区。
- **无 root 测试范围有限**：虽然本条测试路径未调用 `su`，但仍建议在未 root 的同版本设备上自行测试；若直接命令失败，应用会尝试 `su` 回退。
- **状态恢复**：正常退出/取消投放会执行 `state reset`；若应用进程被系统强制终止，折叠屏状态可能暂时停留在模拟态，重新打开应用并取消投放或重启设备即可恢复。
- **静音视频**：视频投放为静音循环，这是为外屏展示场景做的取舍。
- **检查更新的网络依赖**：检查更新直接请求 GitHub 公共 API（`/repos/wpbkj/mixflipbackscreen/releases/latest`，未登录，受 GitHub 60 次/小时/IP 限流）；网络不可用、被墙或尚未发布 Release 时自动检查静默跳过，手动检查会提示失败原因。
- **更新下载方式**：发现新版本后跳转浏览器/下载器打开 GitHub Release 的 APK 资产（优先选择非 debug/test 的 `.apk`），不执行应用内静默安装。
- **构建体积**：debug 构建约 21 MB，便于调试；发布请使用 `assembleRelease` 并配置 `keystore.properties`，正式签名包约 1.7 MB。

---

## 🗂 项目结构

```text
.
├── app
│   └── src/main
│       ├── java/com/wpbkj/mixflipbackscreen
│       │   ├── MainActivity.kt        # Miuix 界面、预览、历史与关于/许可页
│       │   ├── UpdateChecker.kt       # GitHub Release 最新版本检查与版本号比较
│       │   ├── DeviceState.kt         # device_state 5 / reset 与 su 回退
│       │   ├── OuterImageView.kt      # 图片 / GIF / WebP 绘制、蒙层与手势
│       │   └── OuterVideoView.kt      # 外屏视频播放与手势
│       ├── res                         # 字符串、图标、启动页图标等资源
│       └── assets/licenses            # GPL-3.0 与 Apache-2.0 全文
├── docs/images                        # README 示意图与界面截图
├── gradle/libs.versions.toml          # 依赖版本集中管理
├── app/proguard-rules.pro             # R8 保留行号等基础规则
├── keystore.properties.example        # Release 签名配置模板（真实文件被忽略）
├── LICENSE                            # GPL-3.0-only
├── THIRD_PARTY_NOTICES.md             # 第三方开源组件声明
└── README.md
```

---

## 🧱 技术栈

| 组件 | 版本 / 说明 |
| --- | --- |
| 语言 | Kotlin 2.0.21 |
| UI | Jetpack Compose（BOM 2024.09.00）+ Miuix 0.2.9 |
| AndroidX | core-ktx 1.10.1、activity-compose 1.8.0、lifecycle-runtime-ktx 2.6.1 |
| 构建 | Android Gradle Plugin 8.13.0、Gradle 8.13、JDK 11 字节码目标（开发环境 JDK 21）；Release 开启 R8 压缩与资源收缩 |
| SDK | minSdk 31、compileSdk / targetSdk 36 |
| 媒体 | `ImageDecoder` / `AnimatedImageDrawable`、`MediaPlayer` + `TextureView` |
| 权限 | 仅 `INTERNET`（查询 GitHub Release）；无存储、悬浮窗等危险权限，素材通过系统 Photo Picker 选择 |

---

## ⚖️ 许可证与开源

- 本应用自身源代码以 **GNU General Public License v3.0（`GPL-3.0-only`）** 发布，许可证全文见 [LICENSE](LICENSE)。
- 对应源码仓库：<https://github.com/wpbkj/mixflipbackscreen>。对外分发 APK 时，请遵守 GPL-3.0 的相应源码提供义务。
- 第三方开源组件（Miuix、Jetpack Compose、AndroidX、Kotlin 等）继续遵循各自的 **Apache License 2.0**，版权归各自作者所有；完整组件清单与许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 应用内「关于 → 开源许可」可分别查看「本应用 · GPL-3.0」与「第三方 · Apache-2.0」全文；两份许可证同时打包在 [`app/src/main/assets/licenses/`](app/src/main/assets/licenses)。

---

## 🙏 致谢

- [Miuix](https://github.com/compose-miuix-ui/miuix)：HyperOS 风格的 Compose UI 组件库。
- [Jetpack Compose](https://developer.android.com/jetpack/compose)、[AndroidX](https://androidx.dev)、[Kotlin](https://kotlinlang.org)。
- [Material Icons](https://fonts.google.com/icons)：关于页信息图标来源。

---

## ⚠️ 免责声明

本项目为非官方社区项目，与 Xiaomi、MIX 品牌及相关公司无任何关联。应用依赖隐藏系统接口 `cmd device_state` 实现内外屏同时点亮，该接口可能随系统更新变化；请在了解风险的前提下用于自己的设备，并自行承担因使用本软件产生的任何后果。
