# PICO 空间清理 · AI 开发约束

本文件适用于整个仓库。接手前先读 `docs/WORKBUDDY-HANDOFF.md`，再按任务读 `docs/DEVELOPMENT.md` 或 `docs/PUBLISHING.md`。

## 项目身份

- 产品名：**PICO 空间清理**；历史名称“大肥鱼管家”对应仓库 `dafeiyu-butler`。
- 正式包名：`com.picospace.cleaner`。正式空间窗口容器 ID：`PicoSpaceCleanerHome`。`com.picospace.cleaner.stage` 仅供隔离验证，不能进入发布包。
- 平台：PICO Space Pro / Android Spatial；源码基线：`1.4.0`，`versionCode 9`，提交 `8ac39f43c1c4c9001ce99d8a81d328b3d7600a8f`。后续版本号必须递增且更新文档。
- 用户界面、说明和提交回复以简体中文为主。视觉主色是深蓝、青绿、金色；当前正式图标是深青底、青绿色存储柱、金色星芒，不是早期卡通草稿。

## 不可破坏的约束

- 不申请 `INTERNET` 或新增云服务/遥测；统计、扫描和文件操作留在设备本地。
- 删除前必须由用户勾选并确认；只处理明确选中的普通文件。禁止静默删除、递归清空共享存储、删除系统应用数据或用测试名义动用户原有文件。
- 不把 keystore、口令、GitHub/PICO/GitHub token、cookie、签名后私有材料写进源码、公开文档、提交、发布包或技能插件。不要把历史归档里的凭证复制到新位置。
- 不主动 commit、push、创建 release、安装到真机、提交审核或删除云端版本；这些动作由当前用户指令明确授权后再做。
- 不修改 `C:\Users\These\.dsh`、DSH 工作区、其他工程或全局工具链来绕过构建问题；只改本仓库与明确的项目交付目录。
- 旧 `_android_build` 归档不是源码副本，含历史日志与临时试验；不要整目录载入模型或上传，更不要在其中直接修代码。

## 开发方法

1. 先看 `git status --short --branch`、`git log -5 --oneline`、当前版本与相关文档。保留用户未提交的改动。
2. 核心 Java 与 Kotlin 代码在 `app/src/main/java/com/picospace/cleaner/`，资源和 PICO Spatial 窗口配置在 `app/src/main/res/`，发布/权限/版本在 `app/build.gradle.kts` 与 `AndroidManifest.xml`。
3. 先复现/定位，再给最小修改。统计口径变化必须核对总览、顶部数值、列表、图例是否一致，区分系统应用统计与共享存储文件扫描，不能重复累加。
4. 旋转、窗口缩放、字体与列表行高变化都需重新看真实头显，因为 PICO 的弹出窗口和系统设置返回行为与手机不同。
5. 测试只用自己新建且命名的测试数据；记录实际动作和结果。未做真机验证就明确写未做。
6. 完成前运行 `git diff --check`、相关构建/测试及文档一致性检查。提交只包含源码、资源和公开说明。

## 构建与发布

- 本机 WorkBuddy 专用技能 `pico-android-release-qa` 负责引导离线 release、对齐、签名、APK 元数据验证和真机验收；项目专用 `pico-space-cleaner-maintainer` 负责接手工作流。先读本机私有环境清单，不要把机器路径和签名配置写进公开提交。
- 本地 Windows 发布脚本与 GitHub/VibeLab 云构建是两条签名链：正式商店版本以云构建为准；本地真机覆盖安装必须使用与已安装正式版相同证书。不要把未签名包或 `.stage` 包交付。
- 更新 PICO VibeLab 时必须用新 commit、新版本名和本次素材送审，保留历史在线版本。审核状态要现查并区分草稿、云端构建、人工审核和正式上线。
- 交接事实、版本记录、未完成项写入 `docs/` 或 `docs/RELEASE-NOTES.md`。聊天里说过不等于已写入仓库，旧 APK 存在不等于当前源码可复现。

## 当前方向

v1.4.0 的约定功能已提交审核，没有其他已批准但尚未实现的需求。下一次实质修改前先确认审核反馈、现有在线版本和用户优先级；把建议、已授权事项、已完成事项分开记录。
