<div align="center">

<img src="docs/images/app-icon.png" width="104" alt="MIXFLIP 外屏投放">

<h1>MIXFLIP 外屏投放</h1>

<p><strong>基于 Xiaomi MIX Flip 2 打造的外屏投放工具</strong></p>

<p>在内屏像做项目一样，把图片、动图、视频、文字和背景色拼成想要的外屏画面，一键投放到 4.01 英寸外屏；也支持从其他应用通过系统分享直接投屏。</p>

</div>

[![License](https://img.shields.io/badge/license-GPL--3.0--only-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-12%2B-3DDC84.svg)](https://developer.android.com)
[![Version](https://img.shields.io/badge/version-1.4-2F81F7.svg)](https://github.com/wpbkj/mixflipbackscreen/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-2024.09-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![Miuix](https://img.shields.io/badge/UI-Miuix%200.2.9-2F81F7.svg)](https://github.com/compose-miuix-ui/miuix)

![MIXFLIP 外屏投放](docs/images/hero.png)

> 非小米官方应用，与 Xiaomi / MIX 无关联。本应用源代码以 **GPL-3.0-only** 许可发布，详见 [LICENSE](LICENSE)。

*English summary: Turn the Xiaomi MIX Flip 2 cover display into your own canvas. Add images, GIFs, animated WebP, videos and text components freely, arrange them on a cover-screen preview, save whole projects with thumbnails, then present them on the outer display in real time.*

---

## ✨ 功能特性

- **组件随意添加**：在一个项目里自由加入图片、GIF、动态 WebP、视频和文字组件，也可以只放文字。
- **所见即所得的预览**：内屏按外屏 1208×1392 的比例实时预览画面，投放后继续编辑会实时同步到外屏。
- **直接操作组件**：单击组件即可选中并拖动；双指缩放与旋转；文字组件双击即可编辑，右上角 × 删除组件。
- **文字样式**：字体、粗体、斜体、阴影、描边、底色，以及预设颜色和自定义取色（色相 / 饱和度 / 明度滑条、#RRGGBB 输入）；文字始终在编辑框内居中显示。
- **画面与背景**：整个项目可设置预设或自定义背景色；支持“避让镜头”一键把画面移出摄像头遮挡区域；支持画面旋转和跟随系统方向旋转。
- **项目式历史**：历史里保存的是完整项目，而不是零散素材。一个项目会生成一张合成缩略图，可新建项目、点击切换项目，长按项目出现删除确认后再删除。
- **外屏实时投放**：图片、动图、视频在内屏和外屏同步显示，动图与视频循环播放；再次编辑、拖动或改变背景会立即反映到外屏。
- **系统方向适配**：不锁屏方向时，预览会随屏幕方向旋转，摄像头区域也会跟着一起旋转，而不是固定在左上角。
- **关于与开源许可**：Miuix 风格关于页面，包含作者、GitHub 链接、开源组件说明以及应用与第三方许可证全文。
- **检查更新**：启动时及关于页可检查 GitHub Releases 最新版本并提示更新。
- **系统分享直达**：在相册或其他应用中分享图片、视频或文字到「MIXFLIP 外屏投放」，应用会自动打开并将分享内容作为一个新项目显示在预览中，随后自动点亮外屏开始投放。

## 🧭 使用流程

![使用流程](docs/images/workflow.png)

1. 点击 **添加素材** 选择图片 / GIF / 动态 WebP / 视频，点击 **添加文字** 新建文字组件，可添加任意多个。
2. 单击选中组件后拖动，双指围绕手指焦点缩放和旋转；双击文字组件编辑内容和样式；点击右上角 × 删除组件。
3. 点击 **背景色** 设置项目背景，点击 **避让镜头** 整体适配摄像头安全区，点击 **旋转 90°** 或旋转手机调整画面方向。
4. 点击 **投放到外屏**，外屏立刻显示当前项目；点击 **取消投放** 结束投放并恢复内屏状态。

也可以在其他应用中选择 **分享 → MIXFLIP 外屏投放**：图片、视频和文字会自动加入新项目并显示在预览中，随后自动开启外屏投放。

新添加的组件位于最上层，多个组件按添加先后顺序区分上下层。

![组件操作](docs/images/gestures.png)

## 🖼️ 界面截图

<table>
<tr>
<td align="center" width="50%">
<img src="docs/images/screenshot-main.png" width="300" alt="内屏编辑"><br>
<b>内屏预览与编辑</b><br>
自由添加素材与文字，直接拖动、缩放、旋转
</td>
<td align="center" width="50%">
<img src="docs/images/screenshot-outer-image.png" width="440" alt="外屏投放"><br>
<b>外屏实际投放</b><br>
只显示最终画面，不包含选中框与编辑界面
</td>
</tr>
</table>

<table>
<tr>
<td align="center" width="33%">
<img src="docs/images/screenshot-text-editor.png" width="270" alt="文字编辑"><br>
<b>文字编辑</b><br>
字体、颜色与样式
</td>
<td align="center" width="33%">
<img src="docs/images/screenshot-background.png" width="270" alt="背景颜色"><br>
<b>背景颜色</b><br>
预设色板与自定义颜色
</td>
<td align="center" width="33%">
<img src="docs/images/screenshot-color-picker.png" width="270" alt="自定义颜色"><br>
<b>自定义取色</b><br>
色相 / 饱和度 / 明度与 HEX
</td>
</tr>
</table>

<table>
<tr>
<td align="center" width="50%">
<img src="docs/images/screenshot-video.png" width="300" alt="视频预览"><br>
<b>视频 / 动图组件</b><br>
支持 GIF、动态 WebP 与视频，循环播放
</td>
<td align="center" width="50%">
<img src="docs/images/screenshot-outer-video.png" width="440" alt="外屏视频"><br>
<b>外屏播放视频</b><br>
竖屏视频按原始比例正确显示
</td>
</tr>
</table>

<table>
<tr>
<td align="center" width="50%">
<img src="docs/images/screenshot-projects.png" width="300" alt="项目历史"><br>
<b>项目历史</b><br>
完整画面缩略图，支持新建、切换与确认删除
</td>
<td align="center" width="50%">
<img src="docs/images/screenshot-main-empty.png" width="300" alt="新建项目"><br>
<b>新建项目</b><br>
从空白画布开始，自由添加第一个组件
</td>
</tr>
</table>

## 📁 项目与历史

- 每次保存的是**一个完整项目**：包含背景色、全部素材组件与文字组件、它们的位置、缩放、旋转与样式。
- 历史区域只展示**项目缩略图**，不会把项目里的每个图片或视频单独列出来。
- 点击历史中的项目即可切换并恢复整个画面；点击 **新建项目** 开始新的创作。
- 长按项目后会出现垃圾桶图标和暗色遮罩，需要再点击一次才真正删除；点击“取消删除”或空白处可取消。
- 素材文件会按项目引用保存，删除项目时只清理不再被其他项目使用的素材。

## ⚙️ 安装与要求

- 目标设备：**Xiaomi MIX Flip 2**（在 Android 17 / HyperOS 4 上实机测试）。
- 最低系统版本：Android 12（`minSdk 31`）；`targetSdk 36`。
- 安装包可从 [GitHub Releases](https://github.com/wpbkj/mixflipbackscreen/releases) 下载。
- 应用通过系统 `device_state` 命令点亮外屏，在实测设备上可直接使用，部分系统版本或设备策略可能限制该接口。
- 应用仅声明 `INTERNET` 权限用于检查更新，不读取相册以外的存储空间；图片和视频通过系统 Photo Picker 选择。

## ⚠️ 已知问题与限制

- **投放后不停止就直接关闭应用，外屏不会自动停止。** 这是当前已知问题。请在退出前先点击 **取消投放**；如果忘记停止，重新打开应用时应用会自动检测并关闭上一次未结束的投放。
- 应用主要针对 Xiaomi MIX Flip 2 开发，其他折叠屏设备的外屏行为可能不同。
- “检查更新”需要访问 GitHub API；无网络或 API 限流时会跳过检查。
- 自动旋转依赖系统方向设置，不同系统版本的旋转动画与布局可能略有差异。
- 本应用为非官方项目，与小米公司无关；点亮外屏使用隐藏系统接口，系统更新后可能失效。

## 🛠️ 构建

环境：JDK 17 或更高（本项目使用 JDK 21 构建）、Android SDK 36。

```bash
# Debug
./gradlew :app:assembleDebug

# Release（需要签名配置）
cp keystore.properties.example keystore.properties
# 编辑 keystore.properties 填入自己的 keystore 路径、别名与密码
./gradlew :app:assembleRelease
```

Release 构建默认启用 R8 代码压缩与资源压缩；输出位于 `app/build/outputs/apk/`。

## 🧱 技术栈与架构

- Kotlin 2.0.21、Jetpack Compose、Miuix 0.2.9、AndroidX
- 内屏预览与外屏展示共用同一份 `SceneState`，通过 `OuterStageView` 渲染图片、动图、视频与文字组件
- 外屏通过 `Presentation` 显示在 Display 1；`DeviceState` 负责内外屏同时点亮与恢复
- 项目数据保存为 JSON 与合成 PNG 缩略图，素材和项目缩略图分别保存在应用私有目录

![架构概览](docs/images/architecture.png)

## 📂 项目结构

```text
app/src/main/java/com/wpbkj/mixflipbackscreen/
├── MainActivity.kt        # 主界面、编辑面板与项目交互
├── SceneState.kt          # 组件状态、操作与序列化
├── StageItemViews.kt      # 图片 / 视频 / 文字组件视图
├── OuterStageView.kt      # 舞台视图、选中框与触摸手势
├── TextOverlay.kt         # 文字排版、样式、框选与手势
├── OuterImageView.kt      # 图片与动图渲染
├── OuterVideoView.kt      # 视频播放（TextureView + MediaPlayer）
├── ProjectStore.kt        # 项目文件、缩略图与素材清理
├── DeviceState.kt         # 内外屏点亮与恢复
└── UpdateChecker.kt       # GitHub Releases 版本检查

docs/images/               # README 截图与示意图
THIRD_PARTY_NOTICES.md     # 第三方组件与许可证说明
```

## 🖊️ 关于与开源许可

<table>
<tr>
<td align="center" width="50%">
<img src="docs/images/screenshot-about.png" width="300" alt="关于页面"><br>
<b>关于页面</b>
</td>
<td align="center" width="50%">
<img src="docs/images/screenshot-about-licenses.png" width="300" alt="开源许可"><br>
<b>开源引用</b>
</td>
</tr>
<tr>
<td align="center" width="50%">
<img src="docs/images/screenshot-license-gpl.png" width="300" alt="应用许可证"><br>
<b>本应用 · GPL-3.0</b>
</td>
<td align="center" width="50%">
<img src="docs/images/screenshot-license-apache.png" width="300" alt="第三方许可证"><br>
<b>第三方 · Apache-2.0</b>
</td>
</tr>
</table>

- 本应用源码以 **GNU General Public License v3.0 only（GPL-3.0-only）** 发布，详见 [LICENSE](LICENSE)。
- 应用内“关于 → 开源许可”提供“本应用 · GPL-3.0”和“第三方 · Apache-2.0”许可证全文。
- 第三方组件（Miuix、Jetpack Compose、AndroidX、Kotlin 等）的版权与许可说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 👤 作者

**WPBKJ**

- GitHub：[@wpbkj](https://github.com/wpbkj)
- 项目地址：<https://github.com/wpbkj/mixflipbackscreen>

## 📝 更新记录

### v1.4

- 新增系统分享接收能力：支持从其他应用分享图片、视频、文字（含图片加文字）到本应用。
- 接收分享后自动新建项目，将分享内容加入预览；应用未打开时会直接启动，并自动点亮外屏开始投放。
- 已在已有投放、应用停留在关于页以及外屏状态异常等场景下验证分享后的预览与外屏同步。

### v1.3

- 移除文字编辑中的“对齐”选项，文字始终在编辑框内居中显示。
- 修复输入文字或颜色代码时，键盘弹出/收起导致页面重绘出现白边的问题：统一窗口背景并避免输入法引起的二次窗口缩放；同时将 `imePadding()` 限定到编辑浮层，优化键盘弹出动画、减少掉帧。

### v1.2

- 改为项目式多组件画布，可添加多个图片 / 视频 / 文字组件，按添加顺序分层。
- 支持组件右上角 × 删除、双击文字编辑、整体避让镜头。
- 修复竖屏视频显示比例异常，以及新添加文字层级错误的问题。
- 新增背景颜色设置与自定义取色，替换原复位按钮。
- 项目历史改为保存完整画面缩略图，长按删除增加二次确认。
- 完善关于页面、开源许可页与检查更新功能。

### v1.1

- 支持图片、GIF、动态 WebP、视频与文字叠加的内屏预览和外屏投放。
- 支持拖动、缩放、旋转、避让镜头、历史记录与关于页面。
- 发布签名 Release 包并完成 GitHub 仓库与 Releases 上传。
