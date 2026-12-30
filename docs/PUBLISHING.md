# PICO VibeLab 发布手册

本文记录 **PICO 空间清理**从源码到 PICO VibeLab 送审的实际流程。平台规则会更新，正式提交前以 [PICO 开发者站](https://developer-cn.picoxr.com/) 和 VibeLab 页面为准；文末列出本次提交的基线。

## 1. 两条发布路线

| 路线 | 产物 | 用途 |
|---|---|---|
| GitHub Release | 开发者签名 APK、源码压缩包、校验值 | 直接安装到头显，或留存可复现的源码版本 |
| PICO VibeLab | 公开 GitHub 仓库 + 完整 40 位 commit SHA | 平台拉取源码、云端构建、签名、人工审核和上架 |

**VibeLab 不收本地编译的 APK。** 平台审核和构建都锁定提交的 commit。已送审版本不可原地改写；更新必须产生新 commit、新版本号和新的送审记录。

## 2. 本次 v1.4.0 基线

- 应用展示名：`PICO 空间清理`
- 包名：`com.picospace.cleaner`，首次提交后保持不变
- 公开仓库：<https://github.com/liangzhong122-hue/dafeiyu-butler>
- 平台工程目录：仓库根目录就是 Gradle 工程根目录
- 构建版本：`1.4.0`（`versionCode 9`）
- 锁定源码：以本版本在 VibeLab 送审记录中的完整 40 位 commit SHA 为准，必须等于公开仓库当时的 `main` HEAD
- 应用类型：Android Spatial；分类：应用
- 对外联系邮箱：`theseus55555@Foxmail.com`
- 本次送审的平台任务编号、状态和云端结果保存在工作区的私有发布记录；审核通过和实际公开上架是两个独立状态

### 历史基线：v1.3.0

- 提交版本：`1.3.0`（`versionCode 8`）
- 提交 commit：`1c5dfce28367c0974a3d97b39c180136a41a63ca`
- 截至 2026-12-29：云端构建通过，PICO 人工审核中；历史记录不被 v1.4.0 草稿或送审覆盖

GitHub 的 Release 标签和 APK 用于直接安装；VibeLab 上架记录以平台实际构建的版本为准。

## 3. 平台工程硬要求

依据本次保存的 VibeLab 云端打包要求 `vibelab-requirements.txt`：

| 项目 | 要求 | 本项目取值 |
|---|---|---|
| 提交内容 | GitHub 仓库及完整 40 位 commit；一个仓库一个应用 | 源码仓库 `dafeiyu-butler` |
| 工程类型 | 完整 Android Gradle 工程；仅一个 Application 模块；APK，不支持 AAB 或 Split APK | `:app` |
| Gradle Wrapper | 8.13 | `gradle-8.13-bin.zip` |
| Android Gradle Plugin | 8.13.x | `8.13.2` |
| SDK | compileSdk/targetSdk 为 35 或 36；minSdk 不高于 35 | 均为 35 |
| JDK | 云端使用 JDK 17；工程 Java/Kotlin 目标不高于 17 | 源码目标 11 |
| PICO Spatial SDK | 从公开的 Volcengine Maven 仓库拉取 | BOM `6.3.4`、Compose UI SDK |
| 原生工具链 | 只有 C/C++ 源码时才需要配置 NDK/CMake | 本项目为纯 Java/Kotlin，不声明 NDK/CMake |
| Wrapper 文件 | 提交 `gradlew`、`gradlew.bat`、`gradle/wrapper/` 及 wrapper JAR | 均已入库 |
| 依赖 | 全部能从公开 Maven 仓库获取，不使用 `mavenLocal()` | 是 |
| 本地预检 | 在工程根目录执行 release 构建并产出唯一 APK | `./gradlew assembleRelease` |

以下内容不得提交到公开仓库：

- `local.properties`、本机 SDK 绝对路径、`org.gradle.java.home`。
- keystore、私钥、签名口令、GitHub token、PICO 登录 Cookie、部署密钥。
- `build/`、APK、签名输出、调试日志和带账号信息的抓包内容。
- 云端打包不需要的 Node 构建步骤；需要预生成的内容应作为工程资源提交。

### 签名边界

仓库中的 `release` **不配置签名**，平台会统一签名。给同事或头显直接安装的已签名 APK 是另一条流水线：先由未签名 release 产物完成 zipalign，再用仓库外的本地 keystore 和 `apksigner` 签名、验签。**不要把本地签名配置写回公开工程的构建脚本。**

换电脑时备份好本地签名材料；丢失签名证书意味着以后无法用同一证书给直接安装用户升级，只能换包名或让用户卸载重装。签名材料和口令不写入本文档、源码或 Git。

## 4. 上架素材规范与本次产物

以下限制来自本次 VibeLab 前端校验和实际成功上传的结果。

| 素材／字段 | 规格或限制 | 本项目实际值 |
|---|---|---|
| 应用图标 | JPG/JPEG/PNG，宽高必须为 1024 × 1024 px，1:1，不超过 4 MB | `work-icon.png`，1024 × 1024 RGBA，约 60 KB |
| 横版封面 | 16:9；本项目使用 2560 × 1440 JPG | `work-poster.jpg`，约 617 KB |
| 详情图 | 宽屏 16:9；本次上传 3 张，每张低于 0.5 MB | `work-detail-01.jpg` 至 `work-detail-03.jpg`，2560 × 1440 |
| 应用名称 | 最多 50 字符 | `PICO 空间清理` |
| 一句话简介 | 最多 80 字符 | `查看应用、安装包、视频和大文件占用，在头显里管理空间。` |
| 详细介绍 | 最多 1000 字符 | 约 396 字符，说明用途、统计口径和权限 |
| 版本名称 | 最多 50 字符 | `1.4.0` |
| 更新说明 | 最多 1000 字符 | 说明分色粗条、卡片跳转、五种排序、动态版本号与原图标整理 |
| 联系邮箱 | 必填，有效邮箱，最多 50 字符 | `theseus55555@Foxmail.com` |
| 标签 | 单选 | `vibelab_server_vibe_app_tag_utility`（实用工具） |
| 语言 | 主语言及本地化素材 | `zh-CN` |

本次图片保存在工作区 `_android_build/vibelab-assets/`，生成脚本为 `_android_build/make_vibelab_assets.py`，图标源为 `_android_build/make_v140_app_icon.py`。脚本只生成宣传图，不参与 APK 构建。

### 配图叙事

1. **图标**：沿用原应用的深青底、青绿色存储柱与金色星芒，不使用人物或卡通草稿。
2. **横版封面**：左上为原应用图标和产品名，右侧是 v1.4.0 的「空间总览」，展示加粗构成条、图例、实测数字与四张占用卡片。
3. **详情一「粗条看构成，一眼找到占用大户」**：用总览构成条和同口径图例说明应用、安装包、视频、其他大文件与未细分部分，强调点击卡片直达栏目。
4. **详情二「每个应用，都有清楚的大小账本」**：展示总占用、安装包、应用数据、缓存的五种排序，以及 TV 的三项明细；清缓存走系统页面。
5. **详情三「清理之前，先确认」**：展示安装包、视频、其他大文件的分区与实测数量，强调由用户主动勾选并二次确认。

宣传文案和最终交付品牌都用 **PICO 空间清理**；仓库名 `dafeiyu-butler` 保留为历史标识，不改变应用展示名。v1.4.0 的图标和海报不再使用鲸鱼女仆草稿。图片上的存储数字来自真实头显测量值，图注注明为界面示意，不把宣传图冒充系统截图。

## 5. 从代码到送审：操作顺序

### 第一步：准备版本

1. 在 `app/build.gradle.kts` 同时递增 `versionCode` 和 `versionName`。
2. 核对侧栏和总览从 `BuildConfig.VERSION_NAME` 读取的版本号；v1.4.0 已移除旧硬编码，无需另改 Java 常量。
3. 更新 `README.md`、版本说明及隐私说明；对外联系邮箱统一为 `theseus55555@Foxmail.com`。
4. 审核新权限、SDK、依赖来源和第三方许可；不要把签名、Cookie、token、内部日志路径写进公开内容。

### 第二步：本地构建与头显验收

```powershell
cd <仓库根目录>
./gradlew.bat assembleRelease
```

本地检查 APK 的包名、版本、SDK、权限及未签名状态，然后按发布路线处理：

- VibeLab：不提交该未签名 APK，只提交源码 commit。
- 直接安装：在仓库之外对 release APK 做 zipalign 和签名，再验签、`adb install -r`，最后在真机复测。普通 Windows PowerShell 可能要用 `./gradlew.bat` 或 `.\gradlew.bat`。

最低回归项见 [开发维护指南](DEVELOPMENT.md#6-回归检查清单)。

### 第三步：公开源码

确认 `git status` 只有预期源码，然后提交、推送：

```powershell
git diff --check
git add app docs README.md PRIVACY.md
git commit -m "Release: describe the version and user-visible changes"
git push origin main
git rev-parse HEAD
```

最后一条输出完整 40 位 SHA，提交到 VibeLab。轻量 tag 或 GitHub Release 不代替平台的 commit 字段。已送审的 commit 不可 force-push 改历史；修问题就做新提交。

### 第四步：生成并上传素材

素材要与当前版本名称、功能、品牌一致。上传图床后保留返回的正式资源 URI，不要只保存本地路径。VibeLab 前端会把资源 URI 映射到表单资源引用；实际保存后，接口里显示的是 `tos-cn-…` 对象路径。

本次使用的 PICO 创作者站素材上传走火山引擎 ImageX。实测容易出错的两点是：

- 图片上传后，展示／关联资源要使用带签名得到的完整 ImageX URI，不是去掉前缀后的对象 key。
- 上传时显式传目录 `dafeiyu-butler/v140`；签名函数本身不需要这个目录参数。`v140` 是素材目录名，不是 APK 版本字段。v1.3.0 的旧图仍在 `v130`，不要覆盖历史送审资源。

这些是站点前端行为，不是稳定公开协议。站改版后应重新观察请求，不要盲重放旧请求或把 Cookie 写入脚本和仓库。

### 第五步：填写 VibeLab 表单

本次表单与保存接口的关键映射：

| 界面概念 | 保存字段 |
|---|---|
| 应用名称／短句／详情 | `assets[0].name` / `slogan` / `description` |
| 图标 | `assets[0].icon`，资源 URI 或保存后的对象路径 |
| 横版封面 | `assets[0].cover_art.landscape` |
| 详情图 | `assets[0].detail_images[]` |
| 标签 | `assets[0].tags[]`，单元素数组 |
| 语言 | `assets[0].language_code = "zh-CN"` |
| 版本说明 | `assets[0].version_notes` |
| 应用类型、商店分类 | `features_and_release_config.app_type = 2`、`category = 2` |
| 空间能力 | `features` 为正整数 JSON 字符串；v1.4.0 包含控制器、手势追踪与视线追踪 |
| 源码仓库 | `repo_url`、`repo_visibility = 1`（公开） |
| 锁定提交 | `commit_sha`，必须是完整小写 40 位十六进制 |
| 版本名 | `version_name` |
| 联系信息 | `contact_email`，必填；`review_notes` 可选 |
| AI 信息 | `ai_tool`、`ai_model`；本次分别为 `DeepSeek Harness`、`DeepSeek-Chat` |

注意：

- 保存应用草稿是 `/api/v1/apps/save`，元素包括 `assets`、`drafts`、`features_and_release_config`。新建时草稿引用为 `app_id: "0"`、`version_id: "0"`、`row_version: 0`、`release_channel: 1`。
- 保存草稿和送审是两步。先保存并取得服务端返回的真实草稿引用，再调用 `/api/v1/app-versions/review-submissions`，请求体为 `{"drafts":[保存返回的草稿引用]}`。
- 后续更新版本应从已有应用进入平台的更新流程，使用新版本草稿引用；不要把首次创建的 ID 当作永久版本 ID。
- 提交前核对 `commit_sha` 就是当前公开分支 HEAD，且该 commit 内版本名、更新说明、素材文案和联系邮箱一致。
- `review_notes` 可说明测试重点和权限用途，但不能用审核备注承诺实际不存在的行为。

## 6. 送审后如何判断状态

本次实际观察到的版本状态值：

| 值 | 状态 | 含义 |
|---:|---|---|
| 1 | Draft | 草稿，可编辑 |
| 2 | In review | 平台审核中 |
| 3 | Review failed | 审核未通过，需要按意见修改 |
| 4 | Review succeeded | 审核通过 |
| 5 | Cloud build validating | 平台正在构建／校验 |
| 6 | Build failed | 云端构建失败 |

本次流程是：保存草稿（版本状态 1）→ 送审 → 版本状态 5 → 状态 2。云端构建通过后才进入人工审核。查询应用详情时看到应用记录的 `status=2` 时，还要看 `editing_version.status`、`activity`、`review_records` 和通知，不能只凭一个数字宣称已公开上架。最终可见性以应用详情里的上架字段和 PICO 应用库实际搜索为准。

送审响应中的 `build_task_id` 仅用于本次云端构建；`review_id` 指向本次审核；文档中的示例 ID 不是以后创建工作的固定参数。

如果失败：

- 云端构建失败：先核对 SDK/AGP/Wrapper/JDK、唯一 Application 模块、未签名 release 能否构建、依赖是否公开可得、是否只产出一个 release APK。
- 人工审核退回：逐条阅读 `rejection_issues` 和站内通知，修改后做新的 commit，更新版本号并重新送审。平台不会自动用分支最新代码重建旧审核。

## 7. 版本更新清单

- [x] 递增 `versionCode` 和 `versionName`，界面版本标签改为自动读取构建配置。
- [ ] 更新隐私说明、权限用途、第三方依赖及 README。
- [ ] 在 PICO Space Pro 上做一次完整回归；涉及删除流程的验证只用自建测试文件。
- [ ] 检查公开仓库无密钥、token、Cookie、keystore、`local.properties`、构建产物和内部日志。
- [ ] 本地未签名 release 构建成功：`./gradlew assembleRelease`。
- [ ] 如果发布直接安装包：在仓库外签名并验签，确认安装与版本号；上传 GitHub Release 和 SHA-256。
- [ ] 如需上 PICO VibeLab：推送源码得到新 commit SHA，在已有应用下创建／填写新版本草稿。
- [ ] 更新素材并核对品牌、版本号、窗口行为截图；上传后确认图片链接可访问且文件不混淆。
- [ ] 保存草稿并回读确认；再提交审核，记录新的 `review_id` 和 `build_task_id`。
- [ ] 跟踪到人工审核结果；通过后验证商店页、安装来源、版本号和线上隐私／联系信息。

## 8. 规则来源

- PICO 开发者站：<https://developer-cn.picoxr.com/>
- 本次保存的 VibeLab 云端打包要求：工作区 `_android_build/vibelab-requirements.txt`（Android Spatial 部分），记录的是此次提交时页面内容。
- 本次工程配置：仓库内 `app/build.gradle.kts`、`gradle.properties`、`gradle/wrapper/gradle-wrapper.properties`、`AndroidManifest.xml`。
- 账号会话、签名口令、本地自动化脚本仅留在开发机，不进入 Git。
