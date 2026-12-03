# engine/ 写范围说明（供引擎接入 Worker 使用）

本目录是 `app` 模块里**唯一**为引擎接入预留的可写范围。UI 与服务层只通过
`EngineRegistry` / `EngineBridge` / `SearchRequest` / `EngineResult` / `EngineCallback`
与引擎交互，接入时**不需要改 UI 代码**。

## 现状

- 目录内含真实适配器 `PikafishEngine`（象棋，UCI）与 `RapfiEngine`（五子棋，Piskvork + Yixin-Board 扩展），
  由 `EngineInstaller` 在资源就绪后通过 `EngineRegistry.install(...)` 挂载；未挂载时仍是
  `UnavailableEngine`，界面明确显示「引擎未接入」，不产生任何分数、胜率或推荐着法。
- 本工程**未打包任何引擎二进制或权重**。

## 热进程：进程复用与「什么时候才会清缓存」

`AbstractEngineBridge` 让每个桥只持有**一条常驻引擎进程**，并只用**一条常驻 worker 线程**
串行处理搜索请求（队列只保留最新一条）。因此连续分析同一局时置换表（TT）与已经加载的权重
一直被复用，不再每轮重启。

每轮只下发「实际局面 + 本轮参数」：

| 引擎 | 握手一次（会清缓存） | 每轮下发（不动缓存） |
|---|---|---|
| Pikafish | `uci`→`uciok`、`setoption name EvalFile/Threads/Hash`、`isready`→`readyok` | `setoption name MultiPV`、`position fen`、`go depth\|movetime` |
| Rapfi | `YXSHOWINFO`、`START n`→`OK`、`INFO THREAD_NUM/HASH_SIZE`、`INFO SEARCH_TYPE`、`INFO RULE`、`INFO SHOW_DETAIL`、`ABOUT` 确认 | `INFO MAX_DEPTH/START_DEPTH/TIMEOUT_TURN/` `SHOW_DETAIL`、`YXBOARD…DONE`、`YXNBEST`、`ABOUT` 就绪屏障 |

**只有这些情况才会清缓存（进程重启）**：进程死亡、握手/排空/屏障超时、
请求的线程数或内存上限变化、Rapfi 的棋规或棋盘尺寸变化、显式 `clearHash()`。
依据：`ucinewgame`→`tt.clear()`（Pikafish `src/uci.cpp:142-143`）、
`INFO SEARCH_TYPE` 无条件 `Search::Engine.clear(true)`（Rapfi `command/gomocup.cpp:375-378`）。

轮间同步：被停止或被新请求顶掉的那一轮，worker 会先发停止命令、**排空旧终局行**
（Pikafish `bestmove` / Rapfi 落子坐标），再开始下一轮；Rapfi 另用 `ABOUT` 作就绪屏障
（它在 `thinking` 期间丢弃普通命令，`gomocup.cpp:802-804`）。同步不上就关掉进程冷启动，
宁可付一次重启也不让旧输出混进新一轮。空闲 45 秒释放进程（`setIdleTimeoutMillis` 可调，
主要供测试），`shutdown()` 立即释放且之后仍可重新分析。

## 目录内文件职责

| 文件 | 职责 |
|---|---|
| `EngineBridge` | 棋种 → 引擎能力：可用性、版本、上限、`search`、`clearHash` |
| `SearchRequest` | 一次搜索的全部输入，含 `requestToken`（防串局）与 `watchdogMillis`（防挂死兜底） |
| `EngineResult` | 引擎真实上报字段；未上报的项必须是 `EngineResult.UNKNOWN` |
| `EngineCallback` | `onProgress` / `onFinished` / `onArrows`（推荐着法箭头） |
| `StopToken` | 停止句柄，要求幂等且不阻塞 UI（只置位，停止命令由 worker 发） |
| `EngineLimits` | 引擎自报上限，用于把设置钳制到合法范围（不写死具体数值） |
| `EngineRegistry` | 唯一挂载点，`install` 后 UI 自动切到真实引擎 |
| `UnavailableEngine` | 未接入时的占位，只报告不可用 |
| `AbstractEngineBridge` | 常驻进程 + 串行 worker + 轮间同步 + 空闲/释放的生命周期 |
| `EngineChannel` | 一条引擎管道：进程 + 输出行队列 + 有界等待（无界队列，绝不丢终局行） |
| `EngineProcess` | 进程启动 / 按行写 / 读干两条流 / 优雅停止与强杀 |

## 接入方必须遵守的硬约束

1. **不跨棋种复用 depth 语义**：`SearchSettings.depth` 是两个引擎各自的深度参数
   （Pikafish `go depth`、Rapfi `INFO MAX_DEPTH`），界面不得把两者当成同一棋力刻度。
   两个引擎的实际上限由 `EngineLimits` 上报，`SearchSettings.clampToEngineLimits` 会取交集。
2. **设置必须真的下发**：`threads` / `hashMb` / `depth` / `moveTimeMillis` 要分别映射到
   Pikafish 的 `setoption name Threads/Hash` + `go depth|movetime`，Rapfi 的
   `INFO THREAD_NUM` / `INFO HASH_SIZE`（或 `MAX_MEMORY`）/ `INFO MAX_DEPTH` / `INFO TIMEOUT_TURN`。
   引擎静默忽略越界值的特性（Pikafish `value_in_range`）意味着客户端**必须自己校验**。
3. **非法局面不进原生引擎**：棋盘被擦空、棋子数量/位置明显不成立（例如象棋缺少将帅）时，
   先返回可读错误，不要直接喂给引擎。
4. **过期结果必须丢弃**：停止、改棋盘、切棋种后 token 自增，旧 token 的 `onProgress` /
   `onFinished` 一律丢弃（验收要求 6）。
5. **不伪造数据**：引擎没给出的分/胜率/节点数保持 `UNKNOWN`，界面显示为「—」。
   五子棋 Rapfi 的 winrate 与象棋 Pikafish 的 cp 分**不是同一量纲**，界面上必须分开表述。
6. **不声称未验证的能力**：构建成功 ≠ 真机棋力通过。未做真机运行测试前，文档与界面
   都不得承诺等级分、胜率或“战胜某水平”。

## 二进制与权重的落点（接入时）

- `.so` 放 `app/src/main/jniLibs/arm64-v8a/`（安装后位于 `nativeLibraryDir`，有执行权限）。
- 权重放 `app/src/main/assets/`，首次启动复制到 `filesDir` 后通过
  `setoption name EvalFile value <绝对路径>` 指定（Pikafish 支持；Rapfi 走 `config.toml`）。
- 本机**没有 NDK**：交叉编译需另行确认安装，或直接使用预编译产物。

## 关于本工程没有 GPL 传染问题的说明

Pikafish 与 Rapfi 均为 GPLv3。若最终分发包含这两个二进制与权重，必须一并提供对应源码与
许可证文本。当前仓库尚未打包任何引擎二进制，`vendor/` 只是源码取证副本。
