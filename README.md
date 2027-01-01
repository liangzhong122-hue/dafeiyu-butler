# PICO 空间清理

**PICO 空间清理**是一款面向 PICO Space Pro 的原生 Android Spatial 存储管理工具。它把存储占用、应用数据、安装包、视频和其他大文件集中在一个可缩放的空间窗口里，方便在头显中快速找到空间去向。

- 应用名称：**PICO 空间清理**
- 应用包名：`com.picospace.cleaner`
- 当前版本：`1.5.0`（`versionCode 10`）
- 运行平台：PICO Spatial（Android 15 / API 35 及以上）
- 网络权限：无；应用不申请 `INTERNET`
- 公开仓库：<https://github.com/liangzhong122-hue/dafeiyu-butler>
- 联系邮箱：`theseus55555@Foxmail.com`

## 功能

- **空间总览**：显示内部存储已用、可用和总容量；加粗的构成条以同一统计口径按占比分色，附应用、安装包、视频、其他大文件与未细分图例，可在“构成条 / 环形图”之间切换查看。点应用、安装包、视频或其他大文件卡片可直达对应栏目。
- **应用占用**：按安装包、应用数据、缓存三项查看占用，支持用户应用与系统应用切换；可按总占用、安装包、应用数据、缓存、应用名称、安装时间排序，并切换升序 / 降序。切换排序后保留已选应用详情，点击条目可查看明细与安装时间，也可跳转系统应用信息页清理缓存。
- **侧栏导航**：左侧分为“存储管理”和“信息查看”两个大类，默认展开、可点击收起；存储管理含存储总览、应用占用、安装包、视频文件、其他大文件，信息查看含使用时长、耗电统计。
- **信息查看**：使用时长与耗电统计各自独立成页，均支持小时、日、月切换；选择“日”时还可按每 2 小时一个时段（00–02、02–04 … 22–24）筛选或回到“全天”。页面提供柱状图总览（前 8 个应用）。使用时长按系统活动事件统计前台时长并显示占总时长比例；耗电统计顶部以醒目卡片标注“耗电为估算值，不是系统实测”，按前台时长 × 350 mAh/小时折算并按估算耗电排序，附柱状图总览、相对占比条与估算说明。数据只在本机读取，不保存、不上传。
- **安装包文件**：按体积列出共享存储中的 APK、APKS、XAPK；普通 APK 会尝试解析应用名、包名和版本。
- **视频文件**：按体积列出常见视频格式，支持勾选、全选、删除确认和刷新。
- **其他大文件**：列出不小于 50 MiB、且不属于安装包或视频的普通文件，用于定位大型数据包、压缩包、镜像等。
- **连续空间布局**：内容随窗口尺寸重新排布；在支持的 PICO 系统上可调整窗口比例，放大窗口以显示更多信息。
- **手眼操作优化**：不连接手柄时可直接用手眼点按；侧栏分组展开 / 收起、栏目与周期切换、排序与图表切换、勾选框、全选与删除等主要控件均放大到适合头显点按的触控高度，应用图标与功能徽标同步加大。
- **现有应用图标**：沿用深蓝底、青绿色存储柱与金色星芒的原应用图标，不附加人物形象。

## 文档

- [发布手册](docs/PUBLISHING.md)：PICO VibeLab 平台工程要求、素材规范、送审流程、状态处理和版本清单。
- [开发与维护指南](docs/DEVELOPMENT.md)：工程结构、扫描与删除逻辑、响应式布局、扩展入口、回归检查及各版本阶段回顾。
- [v1.5.0 更新说明](docs/RELEASE-NOTES.md)：侧栏“存储管理 / 信息查看”分组导航、使用时长与耗电统计及柱状图总览、排序升/降序与安装时间、总览环形图切换、手眼操作控件放大。
- [WorkBuddy 接手说明](docs/WORKBUDDY-HANDOFF.md)：v1.4.0 交接状态、验证边界、发布入口与后续优先级。
- [AI 开发约束](AGENTS.md)：自动化接手和修改仓库前必须遵守的边界。

## 权限与删除说明

| 权限 | 用途 |
|---|---|
| `MANAGE_EXTERNAL_STORAGE` | 读取共享存储，统计并管理安装包、视频和其他大文件 |
| `PACKAGE_USAGE_STATS` | 读取系统统计的应用占用、使用时长与按应用功耗信息，用于展示应用占用、使用与耗电排行 |
| `QUERY_ALL_PACKAGES` | 展示设备上的应用列表，并解析安装包对应的应用信息 |

应用占用由系统统计提供，可能与文件扫描结果采用不同的计量口径。删除文件前会显示确认信息；确认后的文件删除会直接释放对应存储空间，请只清理自己确认不再需要的内容。仅查看统计不需要删除任何文件。

## 隐私

PICO 空间清理不申请网络权限，不上传文件、应用列表、使用记录或功耗信息。扫描、统计与耗电估算均在本机完成。详见 [隐私说明](PRIVACY.md)。

发布或素材相关问题可发邮件至 `theseus55555@Foxmail.com`，也可以在公开仓库提交 Issue。请勿在 Issue 中附带隐私文件路径或未公开的签名材料。

## 从源码构建

仓库只包含源码、资源、Gradle 配置与 Gradle Wrapper，不包含签名证书、口令、令牌、本机 SDK 路径或构建产物。

环境要求：

- JDK 17 或更高版本（本项目在 JDK 21 下验证；Java / Kotlin 字节码目标为 11）
- Android SDK Platform 35（Android 15）
- Android SDK Build-Tools 36.0.0
- Gradle Wrapper 8.13、Android Gradle Plugin 8.13.2
- 能访问 Google Maven、Maven Central、Gradle Plugin Portal 与 PICO SDK 的 Volcengine Maven 仓库

Linux / macOS：

```bash
./gradlew assembleRelease
```

Windows：

```powershell
.\gradlew.bat assembleRelease
```

本仓库的 `release` 构建类型不配置签名，供 PICO Vibe Lab 云端打包流程使用；本地生成的未签名 APK 位于 `app/build/outputs/apk/release/`。本机 SDK 位置可通过 `ANDROID_HOME` 环境变量提供，不要提交 `local.properties`。

## 工程结构

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/picospace/cleaner/
│       └── res/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew
├── gradlew.bat
├── docs/
│   ├── PUBLISHING.md
│   ├── DEVELOPMENT.md
│   ├── RELEASE-NOTES.md
│   └── WORKBUDDY-HANDOFF.md
└── gradle/wrapper/
```

界面使用 PICO Spatial SDK 的 `DefaultWindowContainer` 承载 Android View 界面。存储扫描、应用统计和文件操作均在本地 Android 代码中实现。
