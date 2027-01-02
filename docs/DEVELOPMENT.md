# 开发与维护指南

本文面向继续维护 **PICO 空间清理**。先读 [发布手册](PUBLISHING.md) 了解上传和签名边界，再按本文修改代码。

## 1. 定位和不可破坏的约束

应用帮助 PICO Space Pro 用户查看内部存储、应用占用排行，以及共享存储里的安装包、视频和其他大文件。**无 `INTERNET` 权限是产品设计约束**：后续增加云同步、统计上报、广告、远程配置或 WebView 都会改变隐私承诺，应作为独立产品决策处理。

应用读取的信息不应写入磁盘或上传；扫描结果仅保存在当前进程。文件删除只针对用户明确勾选的共享存储文件；应用清理始终引导到系统页面，不直接强清其他应用数据。

包名 `com.picospace.cleaner` 首次公开后不可更换。每次送审用新 commit 和递增版本号。平台上架构建由 PICO 云端签名；仓库 release 保持未签名。

## 2. 工程地图

```text
app/src/main/
├── AndroidManifest.xml
├── java/com/picospace/cleaner/
│   ├── SpatialApplication.kt      Application()，启动 Spatial mainApp
│   ├── Main.kt                   DefaultWindowContainer + AndroidView 宿主
│   ├── SpatialMainActivity.kt    生命周期桥接与宿主尺寸变化
│   ├── CleanerPanel.java          主要界面、侧栏分组导航、列表、详情、删除交互、信息查看页
│   ├── StorageDonutView.java      总览环形图：粗环、中心已用空间与分色扇区
│   ├── ProportionBarView.java     总览图例每行的占比横条（底轨 + 分色填充）
│   ├── HoverGuard.java            布局后清理非交互控件的焦点与指针/注视高亮
│   ├── UsageBarChartView.java     使用时长 / 估算耗电柱状图总览
│   ├── StorageScanner.java        应用占用统计与共享存储扫描
│   ├── UsageScanner.java          使用时长查询、系统功耗探测与估算回退
│   ├── Models.java                AppStat / FileItem / ScanResult
│   └── UiKit.java                 颜色、dp/sp、圆角背景、按钮等绘制工具
└── res/
    ├── drawable/                  位图应用图标、Dialog 背景
    └── values/                    颜色、名称、主题
```

运行时链路：

```text
SpatialApplication.onCreate
  → mainApp(scope)
    → DefaultWindowContainer(minWidth = 880.dp, minHeight = 520.dp)
      → CleanerSpatialHost
        → AndroidView(factory = CleanerPanel)
          → Java 程序化 View 树
            → StorageScanner：汇总存储、应用、文件
              → 10 个内容页面 + 总览环形图 / 占比横条 + 侧栏“存储管理 / 信息查看 / 空间腾挪”分组导航

SpatialMainActivity
  → onResume(): panel.onHostResume()
  → onConfigurationChanged(): panel.rebuildForHost()
  → onDestroy(): panel.dispose()
```

界面不是 Jetpack Activity XML：**Compose 只负责 PICO Spatial 原生窗口宿主，绝大多数 UI 是 `CleanerPanel` 里直接 new 的 Android View。** 调样式通常改 Java 文件，不必先重写 Compose。

## 3. 数据模型与扫描逻辑

### 3.1 应用占用

`StorageScanner.scanApps()` 通过 `PackageManager.getInstalledApplications()` 取得应用，再通过 `StorageStatsManager.queryStatsForPackage()` 读取系统统计的安装包、数据、缓存大小；必要时回退到 UID 查询或 sourceDir 长度。`AppStat.totalBytes` 为三项之和，`statsAvailable=false` 表示只有降级数据，界面不应把它显示成精确的三项统计。

`AppStat` 同时记录 `uid` 与 `firstInstallTime`（来自 `PackageManager.getPackageInfo`，读取失败为 0）。
`userApp` 区分用户应用和系统应用；默认列表只展示用户应用，并可切换系统应用。应用占用支持总占用、安装包、应用数据、缓存、应用名称与安装时间六种排序字段，并可在升序 / 降序之间切换：数值与安装时间默认降序，名称默认升序；安装时间缺失的应用始终排在末尾；名称按忽略大小写的显示名比较。切换排序会重建排行行，但保留当前选中应用并同步右侧详情。应用缓存清理调用系统应用信息页，不调用其他应用的隐藏 API 直接删除数据。

### 3.2 文件扫描

`StorageScanner.scanFiles()` 从外部共享存储根遍历，跳过 `Android/data`、`Android/obb` 等不可遍历区域，只收普通、正大小文件：

1. 扩展名属于 APK／APKS／XAPK 的归安装包；普通 APK 尝试解析名称、包名和版本。
2. 属于视频扩展名的归视频。
3. 其余且大小不低于 50 MiB 的归其他大文件。
4. 每类按大小降序；记录不可读目录数量及耗时，不因个别文件失败终止整次扫描。

`KIND_APK=1`、`KIND_VIDEO=2`、`KIND_OTHER=3`。`ScanResult.listFor(kind)` 返回对应列表。调整阈值在 `StorageScanner.OTHER_MIN_BYTES`／`OTHER_MIN_LABEL` 及 README 同步；新增扩展名改 `APK_EXT`／`VIDEO_EXT`。判定有先后优先级，新类型不要与现有类别歧义重叠。

应用系统统计和共享存储扫描是不同口径，不能直接把原始数值相加冒充已用空间。总览的「已用／可用／总计」来自系统存储统计；应用统计和文件扫描继续在界面里分开标注。

`StorageDonutView` 将同一快照内的应用、安装包、视频、图片、音乐、其他大文件与未细分部分画成海报风格粗环（`plotted`、`segmentColors`）。可用去向之和超过系统已用时，按比例缩放到已用宽度，避免色段溢出；不足时以中性色「未细分」补齐，不用其他口径的数字填补差额。应用、安装包、视频、图片、音乐、其他大文件卡片的颜色与环形图、图例、详情页占位条一致；色段只表达相对占比，点击目标由总览卡片提供。没有对应文件时该项占比为 0%，图例仍保留一行。

总览只保留环形图，不再提供构成条 / 环形图切换。`StorageDonutView` 位于左侧，右侧纵向图例（`buildDonutLegend()`）每行依次为：色点、名称、`ProportionBarView` 占比横条、百分比文字；横条底轨长度代表系统已用空间（100%），填充比例 = 该项 / 已用，不足 1 像素宽的非零项至少画成轨道高度大小的圆点。修改总览口径时，必须同时核对环形图、横条、图例、卡片和总览说明。

### 3.3 使用时长与耗电

`UsageScanner` 负责“信息查看”下“使用时长”“耗电统计”两页的数据，全程只读本机统计、不持久化：

- 小时 / 日 / 周 / 月都按**日历区间**用 `UsageEvents` 计算：追踪 `ACTIVITY_RESUMED / PAUSED / STOPPED`，只累加落在窗口内的前台区间；周从周一 0 点起算；小时、日与日下的 2 小时时段都从当日 0 点开始追踪，跨整点或跨窗口仍在前台的应用不会被漏算。日统计可再以 `slotHour`（0..22 偶数，-1 为全天）选择每 2 小时时段，`scanUsage(context, period, slotHour)` 将区间截到该时段，未来时段返回空结果并在标签注明“尚未开始”。
- **时间范围滑块**：`RangeSliderView`（自绘双端手柄）用于日 / 周 / 月的时间区间选择；`CleanerPanel.buildRangeSlider()` 配置刻度线与标签（`tickPositions` 与 `labelPositions` / `labelTexts` 分开传入）。日标 00–24（每 2 小时，标签在刻度上）；周在 0–7 的每天分界画刻度线、把周一–周日居中放在 7 个等宽格子里；月按天在 0–当月天数每个分界画刻度线（标尺），把 1日/8日/15日/22日/29日（超出当月则跳过）与当月最后一天（29 天月不重复）居中放进对应日期格子。这样手柄吸附、刻度线和选中色块都与分界对齐，文字居中于格内、两端对称。拖动显示实时区间文字，松手（ACTION_UP）才回调 `startUsageScan(period, startUnit, endUnit)` 触发查询。`UsageScanner.scanUsage(ctx, period, startUnit, endUnit)` 以“周期起点 + 单位偏移”计算 `startMs/endMs`（日=小时、周=天、月=日，右端为开区间），负值回退整段；`UsageSnapshot` 记录 `rangeStartUnit/rangeEndUnit/totalUnits`，`isPartialSnapshot()` 判断是否局部区间。
- **系统使用时间**：`UsageSnapshot.systemUsageMs` 是查询区间内所有应用前台区间的并集（同一时刻多个应用同时在前台只计一次），由 `collectEvents` 维护“当前活跃应用数从 0 变正到回到 0”的区间得到；页面汇总卡、耗电页概览与使用时长柱状图首柱显示该值，各应用占比也以它为分母。不要再把各应用 `foregroundMs` 相加当作总时长展示。
- 不使用 `queryUsageStats(INTERVAL_DAILY / INTERVAL_MONTHLY)`：PICO 实测（B3110，Android 16）日聚合桶从开机时刻起算、月聚合桶从统计初始化时刻起算，并不对齐自然日 / 自然月，直接累加会让“今日 / 本月”混入前日或上月数据。月视图向前探测 45 天，若系统事件保留范围晚于月初（实测约保留近 10 天），在周期标签标注“M月d日起（系统只保留近期事件）”，不把部分数据伪装成整月。
- 耗电：先调用 `SystemHealthManager.takeUidSnapshots(uids)` 读取 `UidHealthStats.MEASUREMENT_*_POWER_MAMS`（CPU / Wi-Fi / 移动网络 / 蓝牙）并换算为 mAh；这是**开机以来累计快照**，不能还原历史小时 / 日 / 周 / 月区间。该接口需要 `android.permission.BATTERY_STATS`（signature|privileged），普通第三方应用调用必抛 `SecurityException`（PICO 实测）；探测失败时 `systemPowerAvailable=false`，界面仅展示 `estimatedMah = 前台小时数 × 350 mAh` 的估算值，并在耗电统计页顶部用醒目的橙色提示卡、标题徽标“估算值 · 非实测”、图表“估算值”徽标以及每行“≈ / 估算 · 占 x%”多处明确标注，不冒充系统实测。
- 页面：侧栏“信息查看”分组下直接并列 `TAB_USAGE`（使用时长）与 `TAB_BATTERY`（耗电统计）两个独立入口，由 `createInfoPage(mode)` 构建；页面内容整体放入一个 `ScrollView`（`buildUsageBody()` / `buildBatteryBody()` 返回的 `LinearLayout` 内不要再嵌 `ScrollView`）。两页共享 `usagePeriod`、`usageSnapshot` 与“显示系统应用”开关；两页均在摘要下方用 `UsageBarChartView` 展示前 8 个应用的柱状图总览（时长用前台时长、耗电用估算值，柱高与数值文案同源），耗电页单独按 `estimatedMah` 降序并显示估算提示与占比条。周期切换会重新查询当前周期；默认只展示用户应用，可勾选显示系统应用。所有查询在后台 executor 执行，并用 `usageGeneration` 丢弃过期结果。

### 3.4 空间腾挪

`TransferManager` 负责“空间挪动”数据与文件操作，`CleanerPanel` 负责页面与提醒：

- 外置卷通过 `StorageManager.getStorageVolumes()` 获取可移除且 mounted 的卷，路径必须用 `StorageVolume.getDirectory()`（PICO Space Pro 上 USB NTFS 盘为 `/mnt/media_rw/<UUID>`，`/storage/<UUID>` 不一定存在）；`MANAGE_EXTERNAL_STORAGE` 可读写该目录。
- 文件搬移：`scanMoveSources()` 只统计共享存储顶层目录/文件（排除 `Android`、隐藏项与提示文件），`walkSize()` 同时按扩展名统计 `MoveSource.videoFiles/imageFiles/musicFiles`，含媒体的来源排在前面（`mediaRank`），页面顶部“快速选择”条（`buildMoveQuickSelectRow()` / `moveQuickChip()`）可一键勾选含视频 / 图片 / 音乐的文件夹；`moveToUsb()` 复制到 `<目标>/files/<时间>_<名称>_<id>`，逐文件 `.part` 写入、SHA-256 校验后改名，写 `transfer-manifest.json` 并记录；全部完成后再删除源文件。删源成功后调用 `writeMoveMarker()` 在原顶层位置写 `<名称>_已搬到U盘.txt`（`MARKER_SUFFIX`，内容含名称、时间、U 盘位置、原位置、大小与恢复方法），恢复或再次扫描时用 `markerFileFor()` / `isMarkerFile()` 定位与过滤。恢复 `restoreFileToOriginal()` 校验后写回原路径、删除 U 盘备份并删除该提示文件。
- 应用备份：读取 `ApplicationInfo.sourceDir`（与 split 字段），仅支持单 APK；复制为 `base.apk` 与 `backup.json`，存放在 `<目标>/apps/<包名>/<版本>_<code>_<时间>/`；重装使用 `ACTION_VIEW` + `content://com.picospace.cleaner.apks/<recordId>/0`（`ApkProvider` 只读提供 U 盘内 base.apk），由系统安装界面完成；需 `REQUEST_INSTALL_PACKAGES`，卸载通过 `ACTION_UNINSTALL_PACKAGE` 并需 `REQUEST_DELETE_PACKAGES`，都需用户系统级确认。拆分 APK 当前直接拒绝备份，避免无法重装。
- 文件夹优先浏览：`supportsFolderView(kind)`（VIDEO / IMAGE / MUSIC）为真时 `FilePage.viewMode` 默认 `VIEW_FOLDERS`；`buildFileFolders()` 按 `FileItem.parent` 分组生成 `FolderEntry`（路径、显示名、数量、总大小，按总大小降序），`FilesAdapter` 以 `getItemViewType` 区分文件夹行与文件行（文件夹行无勾选框，点按 `enterFolder()` 进入 `VIEW_FOLDER_FILES`）；顶部视图切换栏 `buildFileViewSwitch()` 提供「‹ 返回文件夹」「按文件夹 / 全部展示」，`applyFileViewSwitchUi()` 同步选中态与面包屑；文件夹列表时隐藏排序/快速选择栏与批量操作栏、GridView 强制单列。删除后若文件夹变空自动回到文件夹列表。
- 文件页排序与快速选择：`FilesAdapter` 改为读取 `FilePage.items`，由 `updateFilePage()` 调 `sortedFileItems(kind)` 生成排序副本（`fileSortMode`：`FILE_SORT_SIZE/NAME/TYPE`，`fileSortAscending`，默认大小降序；类型按扩展名再按名称）；`buildFileToolbar()` 在文件页顶部生成排序栏（`applyFileSortUi()` 维护选中态与升降序按钮文案）与快速选择栏（`EditText` 阈值 MB + `quickSelectAbove()` + `updateFileQuickHint()` 实时显示“≥ N MB：X 个 · 体积”），阈值仅存内存，各页默认值由 `defaultQuickMb(kind)` 决定：视频 500 MB、图片 1 MB、音乐 1 MB，其余（安装包 / 其他大文件）100 MB。
- 图片与音乐排除系统目录：`StorageScanner.isSystemMediaPath(root, path)` 只对 `KIND_IMAGE` / `KIND_MUSIC` 生效，相对路径中任一段以 `.` 开头（如 `Pictures/.thumbnails`、`Pictures/.gs`）或顶层为 `Android` / `AppSplash` 时不收录。
- 图片缩略图：`CleanerPanel.bindThumb(ImageView, path)` 在 `thumbExecutor` 上用 `decodeThumb()` 按 240px 目标做 `inSampleSize` 采样解码，结果进 `thumbCache`（LruCache，24MB），回调到主线程前比对 `view.getTag()` 防止复用错位；图片列表行与右侧检查器的 `insPreview` 共用该方法，解码失败时回退为“图”徽标 / 隐藏预览。
- 持久化与提醒：记录存于 SharedPreferences `pico_space_transfer`（JSON）；`CleanerPanel` 注册 `StorageManager.StorageVolumeCallback`，并在 `onHostResume()` 调用 `checkMoveReminder()`；若记录所在卷未连接弹出提醒并在页面与记录行标注；本地提醒不依赖后台常驻，应用被系统杀死期间不会弹通知，下次打开时补提醒。
- 限制：`Android/data` 与 `Android/obb` 对其他应用不可读（探针实测 `canRead/canWrite=false`），也不可搬移；应用私有数据/进度无法备份；仅共享存储用户文件与 APK 本体可搬家。不要声称能把应用完整搬家后直接运行。

### 3.5 删除路径

`CleanerPanel.performDelete()` 只处理当前勾选的 `FileItem`，先确认 `MANAGE_EXTERNAL_STORAGE` 权限，再逐项 `File.delete()`，根据实际结果更新释放大小、列表、统计和选中集合；视频删除后通知媒体库刷新，失败项单独汇总。不要改成「扫描后静默全删」。

应用列表的「清理缓存」只打开系统页面。文件扫描不会写入或移动文件。涉及删除的自动化验收必须只使用临时建立的测试文件。

## 4. 界面布局与扩展入口

`CleanerPanel.configureLayout()` 根据宿主宽高和 density 计算布局，并用 `layoutSignature` 避免相同尺寸重复重建：

- 宽度至少 980 dp 时启用左右分栏：左侧文件列表，右侧详情；否则文件详情用 Dialog。
- 分栏时右侧约占内容宽度 42%，列表区约占 58%；窗口加宽会增加右侧可读区域，窗口加高会增加可视条目数。
- 宽屏列表按可用宽度切换 1／2／3 列。
- 较窄或较矮时启用紧凑顶栏和较窄侧栏；最小窗口由 `Main.kt` 约束为 880 × 520 dp。
- `SpatialMainActivity.onConfigurationChanged()` 和宿主 `onSizeChanged()` 都会触发重新配置。

侧栏分为三个默认展开、可点击收起的一级分组：“存储管理”（`TAB_OVERVIEW`、`TAB_APPS` 与 `TAB_FILES_START` 起的五个文件页（安装包 / 视频 / 图片 / 音乐 / 其他大文件，对应 `KIND_APK`..`KIND_OTHER` 1..5））、“信息查看”（`TAB_USAGE`、`TAB_BATTERY`）和“空间腾挪”（`TAB_MOVE_FILES`、`TAB_MOVE_APPS` 两个子项，页面内不再有标签切换，由 `createMovePage()` 按 `currentTab` 决定显示文件搬家或应用备份）；分组状态保存在 `storageGroupExpanded` / `infoGroupExpanded` / `moveGroupExpanded`，由 `applyNavGroupState()` 同步可见性、箭头与无障碍描述。`showTab()` 切到隐藏分组内的栏目时会自动展开该分组。相关位置包括 `buildSidebar()`、`buildNavGroupHeader()`（按 `NAV_GROUP_STORAGE` / `NAV_GROUP_INFO` / `NAV_GROUP_MOVE` 区分）、`buildNavRow()`、`createInfoPage()` 和页面切换。**新增或调整入口时不要只改一个 switch。**

手眼操作尺寸约定（无手柄点按）：主要按钮最小高度 46–50 dp，列表行与侧栏导航行最小高度 44–50 dp，分组标题行 52–54 dp（标题 17.5–18.5 sp 加粗、带半透明强调色底，子栏目 15–15.5 sp 常规中黑，形成层级），周期／排序等切换按钮高度 44–48 dp，应用图标 46–52 dp、功能徽标 42–50 dp；勾选使用自绘 `UiKit.CheckView`（30 dp 方框放在 48–52 dp 触控区内，并实现 `Checkable`），不再使用过小的原生 `CheckBox`。新增可点按控件时不要低于这些尺寸。

指针 / 眼动悬停高亮约定：空间平台会根据 View 的可点击、可聚焦等属性给控件加悬停高亮。`AppTheme` 关闭 `android:defaultFocusHighlightEnabled`；`CleanerPanel.onLayout()` 在布局后 `post` 一次 `HoverGuard.apply()`，把不可点击且不可长按（且不是 `EditText`）的 View 的 `focusable` / `focusableInTouchMode` 清掉，可点击控件保持原样；`createScroll()` / `createGrid()` 生成的滚动容器本身不可点、不可聚焦。因此纯文字、图表、卡片底、滚动区域不会因指针或注视而高亮，只有按钮、卡片、行、滑块、勾选框、输入框这些真正可操作的控件保留高亮。新增自绘视图若不可点，保持默认的 `focusable=false`。

常见维护任务：

- **改文案、颜色、间距**：`CleanerPanel`、`UiKit`、`ProportionBarView`、`res/values/*`。侧栏和总览版本号由 `BuildConfig.VERSION_NAME` 生成，不再手改 Java 中的版本字面量。
- **改总览环形图 / 占比横条**：`StorageDonutView` 与 `ProportionBarView` 只负责绘制；数值来自 `CleanerPanel` 的同一份快照，图例与横条在 `buildDonutLegend()`。调整配色须同时检查概览卡片、图例和详情页的视觉对应关系，并保留不足已用时的灰色校验口径。
- **改应用详情字段**：从 `AppStat` 与 `StorageScanner` 开始，再改 `CleanerPanel` 的应用详情 inspector／dialog。保持系统统计缺失时的降级显示。
- **改排序**：`CleanerPanel` 中 `APP_SORT_LABELS`、`chooseAppSort()`、`toggleAppSortDirection()`、`AppsAdapter.sortItems()` 需同步；排序按钮与方向按钮在 `createAppsPage()` 的筛选行。
- **改信息查看**：数据入口在 `UsageScanner.scanUsage()`；页面在 `createInfoPage()`，两页正文分别为 `buildUsageBody()` 与 `buildBatteryBody()`，周期与日时段选择在 `buildPeriodRow()` / `buildSlotGrid()`，柱状图在 `usageBarChartCard()` 与 `UsageBarChartView`；`SystemHealthManager` 的探测结果以 `UsageSnapshot.systemPowerAvailable` 与 `UsageEntry.systemPowerMah` 表达，不要把它写成周期实测值，估算提示卡与徽标不要删。
- **改文件详情或删除交互**：看 `updateFileInspector()`、`buildFileInspector()`、`performDelete()`；分栏和 Dialog 两条显示路径都需一起改。
- **加一种可清理文件**：先扩展模型和扫描器，再处理分类、图标色、页面、详情、选择集合、删除后刷新和 README；确认与 APK、视频的优先级。
- **加扫描字段**：从 `StorageScanner` 的不可变结果开始，避免在 Adapter 的 `getView()` 内做磁盘、PackageManager 或大量 I/O。
- **改空间窗口**：`Main.kt` 负责原生窗口容器，`SpatialMainActivity` 负责宿主生命周期。PICO 的窗口尺寸、最小宽高、纵横比和标题栏由系统及 WindowContainer 元数据控制；应用适配的是系统允许的窗口范围，不应宣称能绕过系统限制任意缩放。
- **适配新系统版本**：先复核 VibeLab 的 compileSdk/targetSdk/AGP/JDK 要求，再在 PICO Space Pro 验证权限、文件访问、窗口重建及删除流程。

### 性能与线程

扫描和重活不放在主线程；`CleanerPanel` 使用后台 executor 并在主线程更新 UI。后续如果引入协程或新线程池，要在面板销毁时取消，防止回写已销毁 View。大列表当前是程序化 View／适配器方案，新增频繁扫描前先测量耗时、内存和垃圾回收，不要在主线程做递归目录统计。

## 5. 构建、安装与测试

要求：JDK 17+（本次本机用 21 构建）、Android SDK Platform 35、Build-Tools 36.0.0、Gradle 8.13 Wrapper、可访问 Google Maven、Maven Central、Gradle Plugin Portal、PICO 的 Volcengine Maven。`ANDROID_HOME` 由开发者本机环境提供；`local.properties` 不入库。

```powershell
cd <仓库根目录>
./gradlew.bat assembleRelease
```

仓库 release 不签名，产物在 `app/build/outputs/apk/release/`。要直接安装，用仓库外的本地签名密钥完成 zipalign 和 `apksigner`；GitHub Release 的已签名 APK 不应自动回写进源码目录。

头显调试可经 ADB：

```powershell
adb install -r <已签名的兼容 APK>
adb shell pm grant com.picospace.cleaner android.permission.MANAGE_EXTERNAL_STORAGE
adb shell appops set com.picospace.cleaner GET_USAGE_STATS allow
adb shell am force-stop com.picospace.cleaner
adb shell am start -W -n com.picospace.cleaner/.SpatialMainActivity
```

仓库目前只保存源码与构建配置，不包含签名密钥或自动化发布工作流。对外发布时由 VibeLab 或开发者本机在干净环境执行 release 构建；遇到 SDK 写入警告时优先检查 SDK 是否可写，不要为通过构建改坏版本要求。

## 6. 回归检查清单

- 应用库图标、名称与窗口默认尺寸正常；默认窗口及最小窗口下侧栏“存储管理 / 信息查看 / 空间腾挪”三个分组都能展开 / 收起、十一个条目都可点到（存储管理七个、信息查看两个、空间腾挪两个）；总览环形图右侧占比横条与图例可见；主要按钮、勾选框、切换按钮在头显手眼操作下易于点中且不重叠。
- 文件搬家：源顶层目录 / 文件搬到 U 盘并删源后，原位置出现 `<名称>_已搬到U盘.txt` 且内容写明 U 盘位置与恢复方法；该提示文件不会出现在文件搬家列表里；恢复到本体后提示文件自动删除、原内容（含子目录）完整回来。
- 总览数据与系统设置趋势一致；环形图粗环、分色和图例正确，已知去向大于系统已用统计时不会溢出；右侧每行占比横条按同一比例填充、与百分比一致（0% 项仅显示底轨，未细分用灰色）；应用、安装包、视频、图片、音乐、其他大文件卡片分别跳到正确栏目。
- 应用占用排序字段（含安装时间）与升/降序按钮文案、前后行顺序正确；安装时间缺失项排在末尾；切换排序后选中项与右侧详情不丢失；再核对用户／系统切换、无统计降级、系统应用信息跳转。
- 信息查看（使用时长 / 耗电统计两页）：侧栏两页切换与小时 / 日 / 周 / 月切换正确重新查询；“日”下 2 小时时段网格在“全天”与 12 个时段间切换后，摘要、柱状图、排行与详情一致更新，切换周期后时段回到“全天”，未来时段显示空状态；整页可滚动、图表不把列表挤没；无权限时显示授权引导；小时跨整点仍在前台的应用不漏算；日 / 周 / 月数值只包含当前自然日 / 自然周（周一起） / 自然月的事件（不能直接累加 PICO 非对齐聚合桶）；系统使用时间≤各应用前台时长之和，且柱状图首柱与汇总卡一致；两页上方的柱状图总览与列表数值、排序一致且超过 8 个应用时注明其余项；耗电页顶部估算提示卡、标题徽标、图表“估算值”徽标与列表“估算”标注均可见，按估算耗电降序并显示占比条；系统功耗不可用或无权调用时不冒充实测；不产生磁盘写入或网络请求。
- 侧栏、总览显示版本号来自构建配置；应用库图标与包内启动图标一致，发布素材没有混入废弃人物草稿。
- 文件列表每类都能打开；选中、全选／取消、底部计数、详情和返回不串状态。
- 拉宽窗口：右侧详情区域扩展、图标／字段不重叠；拉高窗口：列表可见行数增加；缩窄时切换 Dialog，不崩溃、不出现被裁切的必要按钮。
- 重新进入 App、旋转／调整窗口、后台恢复后不空白；不因重复重建出现多个扫盘任务。
- 每次涉及删除的测试只建立临时测试文件，检查确认框的路径与数量、实际删除、释放大小、失败提示、刷新和媒体库；不拿用户原文件做破坏性测试。
- 拒绝权限时提示和引导正确；应用仍不申请 INTERNET；应用自身崩溃／性能日志和内部路径不入库。

## 7. 空间清理阶段路线回顾

### 阶段 A：检查 PICO 的真实占用

先只读检查 PICO Space Pro 的文件与系统统计：区分内部存储已用、应用统计（含应用数据与缓存）、共享存储 APK、视频及其他大文件。实测存储总量约 209 GiB，主要压力来自应用统计口径，而普通文件合计小得多。这一阶段确定了产品不能只做「按文件大小删文件」，需要同时展示应用数据和统计口径。

### 阶段 B：原生实用工具 v1.0.x

做成纯本地 Java Android 应用：总览、应用排行／详情、三类文件列表、勾选确认删除。v1.0.1 到 v1.0.2 修正了侧栏、显示和交互，v1.0.3 又调整信息栏宽度与自适应；每版都用真实 PICO 设备安装、授权、检查与必要删除测试。这个阶段的教训是：在头显视场里，固定宽度和忽略最小窗口的界面会挤掉必要操作。

### 阶段 C：v1.1.0，接到 PICO Spatial 原生窗口

将界面托管到 PICO Spatial SDK 的 `DefaultWindowContainer` 与 Compose `AndroidView`，保留 Java View 内核以降低重写风险；增加原生窗口元数据、启动 Activity、生命周期和尺寸变化桥接。此阶段确认通过官方组件构建、能在头显运行，但窗口比例变化时仍可能沿用旧布局。

### 阶段 D：v1.2.0，响应式布局

按宿主可用宽高动态配置：宽屏启用右侧常驻详情、窄屏回退 Dialog；高窗口容纳更多条目；布局签名控制重建。验证了多个宽高比例与窗口恢复。局限是程序化 View 的固定行高、最小窗口、侧栏和 PICO 系统窗口上限；它适应当前可获得的尺寸，不等于自由缩放任何内容。

### 阶段 E：v1.3.0，公开发布与平台送审

整理成可公开构建的 Gradle 工程：升级到平台要求的 Wrapper／AGP，release 构建不携带签名，清除 keystore 路径、token、本机路径和内部日志；保留第三方许可证与隐私说明。建立公开仓库、制作商店图标／封面／详情图，上传 PICO VibeLab 草稿并送审。平台锁定源 commit，云端重构建，不接收本地上架 APK。

本次公开发布产物链：

- 提交 `1c5dfce28367c0974a3d97b39c180136a41a63ca` 对应源码与 GitHub `v1.3.0` Release。
- 另用仓库外密钥给 release 构建签名，生成可直接安装的 `PICO-Space-Cleaner-v1.3.0.apk`，发布前复核签名和版本。
- PICO VibeLab 对应 `PICO 空间清理` 的独立上架记录；构建通过后进入人工审核。GitHub Release 发布不等于 PICO 商店已经上架。

### 阶段 F：v1.4.0，总览跳转、应用排序与品牌整理

总览增加分色粗条、图例和四张可点击卡片；应用排行支持五种排序并保留选中详情；侧栏和总览改为从 `BuildConfig.VERSION_NAME` 显示版本。应用图标沿用青绿色存储柱与金色星芒的原图，由矢量源生成位图并与启动资源同步。PICO VibeLab 素材统一更新为 v1.4.0，联系邮箱保持 `theseus55555@Foxmail.com`。真机验收覆盖卡片跳转、五排序及 TV 详情连续性；涉及安装的版本标识与最终发布 ID 的差异见发布记录。

### 阶段 G：v1.5.0，侧栏分组、信息查看与环形图

侧栏重排为“存储管理”和“信息查看”两个默认展开、可点击收起的分组；“信息查看”下使用时长与耗电统计并列成独立页面，均支持小时 / 日 / 月并在页面上方提供柱状图总览（前 8 个应用）。时长按日历区间从活动事件计算；`SystemHealthManager` 探测失败时回退为按前台时长估算，并在耗电页用醒目提示卡、徽标与逐行标注说明估算。应用排行支持字段切换与升 / 降序，并新增安装时间排序与详情展示；总览支持在海报风格环形图与构成条之间切换；侧栏、按钮、勾选框与图标整体放大以适合无手柄手眼操作。版本升至 `1.5.0` / `versionCode 10`。真机验证状态以发布记录与 `RELEASE-NOTES.md` 为准。

### 阶段 H：v1.6.0，空间腾挪（本地构建与真机验证）

新增“空间腾挪”入口（`TAB_MOVE`）与 `TransferManager`、`ApkProvider`、`InstallResultReceiver`：文件搬到 U 盘（SHA-256 校验、删源、可恢复）、应用单 APK 备份到 U 盘、卸载后通过系统安装界面从备份重装、U 盘断开提醒与列表状态。新增 `REQUEST_DELETE_PACKAGES`、`REQUEST_INSTALL_PACKAGES` 权限和本地搬移记录；版本先升至 `1.6.0` / `versionCode 12`，后续本地迭代（空间腾挪完成、侧栏三组、图片 / 音乐分类、范围滑块、占比横条、悬停高亮范围等）合并发布为 `2.0.0` / `versionCode 13`，见阶段 I。真机已验证自建测试文件夹搬移与恢复（4 MiB、含子目录）以及测试应用的备份、卸载、重装和删除备份；拔盘提醒需物理插拔回归。

### 阶段 I：v2.0.0，本地构建（未上架送审）

在 `1.6.0` 基础上完成：空间腾挪（文件搬家 / 应用备份、恢复与重装、U 盘提醒、原位提示文件）；侧栏三分组十一个入口；图片 / 音乐分类与系统目录排除、缩略图预览；文件页排序栏与快速选择栏（默认阈值视频 500 MB、图片 / 音乐 1 MB、其余 100 MB）；视频 / 图片 / 音乐默认文件夹聚合视图；总览固定环形图并在右侧图例内嵌占比横条，去掉构成条与切换；信息查看日 / 周 / 月范围滑块（刻度线在分界、文字居中在格内）；侧栏一级分组标题加大加粗并配强调色底以区分于子栏目；指针 / 眼动悬停高亮仅保留在可操作控件上（`HoverGuard` + 主题关闭默认焦点高亮）。版本升至 `2.0.0` / `versionCode 13`。整体检查与真机走查结果见 `WORKBUDDY-HANDOFF.md`。

### 后续优先事项

1. 增加自动化扫描逻辑测试（扩展名归类、最小阈值、排序、缺失统计降级、权限失败）和布局黄金检查，减少只靠人工点按回归。
2. 若功能继续增长，再把 `CleanerPanel` 按页面／详情／删除控制器拆分，保持无网权限和现有数据行为，不为了架构而重写可用界面。
3. 每次正式发布同时核对包名、窗口容器 ID、签名证书和发布素材；v1.4.0 的正式包与真机验收包使用不同签名，不要让测试 ID 进入正式构建。
