---
name: kmp-dev
description: >-
  Use this skill when implementing KMP features, refactoring oversized Compose/Repository
  files, or verifying builds in LocalLedger (:shared + :androidApp). Provides the
  vertical-slice workflow, kmp-verify.ps1 usage, file splitting templates, and pinned APIs.
---

# LocalLedger KMP 开发与防报错作业规范

## 1. 垂直切片 5 步作业流（1 切片 = 1 会话 = 1 Commit）

1. **只读定界**：仅读取本切片直接相关的 2–4 个接口/模型文件与 `docs/TECH_DESIGN.md` 对应章节；严禁全量读取 `localledger.html` 或 `shared/schemas/*.json`。
2. **接口先行**：先定义或扩展 `domain/`、`data/`、`PlatformBridge` 的小骨架，保证单次写入/编辑 ≤ 200 行。
3. **实现与单测同步**：`commonMain` 逻辑/DB 变更必须附带对应的 `commonTest` 或 `jvmTest` 用例；长文本 Prompt 与 CSV/JSON 样例放入独立 fixture 文件。
4. **分级验证**：按从快到慢阶梯执行 `scripts/kmp-verify.ps1`，先跑 `fast` 再跑 `ui` / `android`。
5. **停下交付**：汇总变更文件、验证结果与后续切片建议，提示用户执行 Git Commit 并开启新会话或 `/compact`。

---

## 2. 降噪构建脚本 `scripts/kmp-verify.ps1`

所有构建与测试统一使用本脚本，完整日志会落盘到 `build/logs/last-verify-<Mode>.log`，终端仅输出耗时、状态与去重后的关键报错摘要。

| Mode | 执行的 Gradle 任务 | 适用场景 |
| :--- | :--- | :--- |
| `fast` | `:shared:jvmTest`（可配 `-TestFilter`） | 修改 Domain 引擎、协议解析、Room DAO/Repo 或单测后 |
| `ui` | `:shared:compileKotlinJvm :shared:compileDebugKotlinAndroid` | 修改 Compose Multiplatform UI、State 或 `expect/actual` 后 |
| `android` | `:androidApp:compileDebugKotlin :androidApp:assembleDebug` | 修改 `androidApp/`、Manifest、桥接层或切片收尾验收 |
| `full` | `:shared:jvmTest :shared:compileDebugKotlinAndroid :androidApp:assembleDebug` | 阶段里程碑全量验收 |

常用命令示例：
```powershell
powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode fast
powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode fast -TestFilter "*DedupEngineTest*"
powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode ui
powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode android
```

---

## 3. 大文件拆分模板（控制单文件 ≤ 300 行）

- **Compose 页面**：`XxxScreen.kt`（顶层布局与状态组装） + `XxxComponents.kt`（纯展示卡片/条目） + `XxxDialogs.kt`（弹窗与 BottomSheet）。
- **State / Controller**：保留薄协调器 `LedgerController.kt` 持有 `StateFlow` 与子模块委托，按域拆出 `DetailsActions.kt`、`AnalyticsReducer.kt`、`SmartRuleActions.kt`、`VoiceSessionHandler.kt`、`BackupImportActions.kt`。
- **Repository**：按聚合根拆为 `LedgerRepository.kt`（核心入口与初始化） + `TransactionRepoOps.kt` + `AccountRepoOps.kt` + `RuleMemoryRepoOps.kt` + `ImportBatchRepoOps.kt`。

---

## 4. 长会话与报错止损规范

- **单轮串行写入**：每轮最多执行 1 次 `write_file` / `edit_file`（≤ 200 行，`.agents/hooks/guard.js` 在 220 行 / 11 KB 处硬拦截）；涉及 `PlatformCrypto`、一次性 Token 防重放与畸形载荷测试样例必须分层分轮落盘。
- **双阈值收敛**：收到钩子 `30 步 / 180 KB` 提醒时只做收敛验证不再开新文件；达到 `55 步 / 350 KB` 时立即停手并提示用户提交 Git Checkpoint 后执行 `/compact` 或新开会话。
- **若遇到 `generation error / Output retries exhausted`**：属于执行器/模型侧连续丢弃响应，严禁在原会话原地重试大生成；应新开会话先跑 `git status --short` 与 `scripts/kmp-verify.ps1` 保住已落盘成果，再拆小步骤继续。
- 精确依赖版本与 API 写法速查见 [api-pins.md](./references/api-pins.md)。
