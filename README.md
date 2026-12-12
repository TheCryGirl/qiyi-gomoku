# 棋弈五子棋 (QiYi Gomoku)

离线 Android 五子棋摆棋与复盘工具。内置 Rapfi 引擎（运行时可自备二进制与权重），支持 15×15 棋盘、多种比赛开局、引擎分析与胜率、连续分析和棋盘翻转。

## 功能

- **比赛开局**：无禁手、有禁手、Swap2、三手交换五手两打、塔拉山口-10（十打）、索索夫-8（八打）。
- **开局流程**：位置约束（天元 / 3×3 / 5×5 / 7×7 / 9×9）、交换、打点、点选保留；十打/八打会拒绝互为旋转或镜像对称的候选点；开局阶段可撤销（阶段、交换记录、声明数与盘面一起回退）。
- **引擎分析**：首选、候选、实际搜索深度、Rapfi 自报胜率；开局阶段和空盘也可分析，引擎没给的数据显示为「—」，不估算。
- **连续分析**：左键开启后按上一轮 PV 跟随，右键单次分析不自动续算，命中时先显示「上轮预测」，新结果返回后替换；复用引擎进程与搜索缓存。
- **日常与复盘**：点「深度复盘」展开真实候选和完整变化，宽屏棋盘与控制区分栏；标题栏或设置可切换日夜，不重置对局。棋谱仅列当前可追溯的实战记录，旧静态盘面不推断顺序。
- **界面**：自绘棋盘、翻转视角、摆棋素材、两步确认、撤销、自动保存局面。

## 版本

当前源码对应 **2.1.0**（`versionCode 11`），包名 `com.qiyi.gomoku`，minSdk 29 / targetSdk 35，仅 arm64-v8a。

## 试用包

源码树不包含 APK、Rapfi 二进制和权重。Release [`v2.1.0`](https://github.com/TheCryGirl/qiyi-gomoku/releases/tag/v2.1.0) 附带本分支构建的调试签名 APK，内含 Rapfi 与权重，仅供本地试用，尚未在真机上验收。Release `v1.3.0` 对应 1.x。

2.1.0 对比赛开局的底盘执行可达性校验，有历史时可从选择弹窗继续撤销；损坏盘面不会自动覆盖原档。

## 构建

需要本机已装的 JDK 17、Android SDK 35 和 Gradle 8.11。仓库没有提交 Gradle Wrapper，也不要直接照抄作者电脑上的 `org.gradle.java.home`：

```powershell
$env:JAVA_HOME = '<你的 JDK 17>'
gradle --offline :app:assembleDebug
```

引擎配置和许可文本按 LF 入库。清单里的字节数和 SHA-256 以**实际打进 APK 的文件**为准；在会把文本转成 CRLF 的 Windows 检出上，复制进应用前请先核对，不要拿工作区字节去对清单。

本仓库**不包含**以下第三方文件，构建出的 APK 在分析前需要自行补齐：

- `app/src/main/jniLibs/arm64-v8a/librapfi.so`（Rapfi 可执行文件，GPLv3）
- `app/src/main/assets/rapfi/*.lz4`、`*.bin`（Rapfi 权重，CC0）

`app/src/main/assets/engine-manifest.properties` 记录了这些文件的文件名、大小与 SHA-256，补齐后会按清单校验。没有引擎与权重时，摆棋、开局、棋谱等功能仍可离线使用，分析会明确提示引擎不可用。

## 测试

纯 JVM 测试不依赖设备，覆盖棋盘模型、开局状态机、协议解析、引擎进程复用等：

```powershell
pwsh -NoProfile -File testtools/run-tests.ps1
```

`testtools` 里的一些脚本默认从相邻的离线 Android 环境取 JDK/Gradle；换机器时请按 `-GameToolsRoot` 或脚本内说明调整。

## 第三方与许可

- 应用源码：MIT，见 [LICENSE](LICENSE)。
- Rapfi：GPLv3；Rapfi 权重：CC0 1.0。仓库不 redistribution 这些文件，详见 [NOTICE.md](NOTICE.md)。
- 本项目不是 Rapfi 官方项目，也不代表其作者。

## 声明

引擎分析结果来自真实引擎输出；本仓库未附带权重，也未在真机上做棋力测评，不承诺等级分或胜率。
