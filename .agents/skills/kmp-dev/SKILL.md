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

- 收到生命周期钩子的步数提醒（≥ 45 步）时，优先完成当前小测试并收尾，切勿继续开启新模块。
- 若遇到生成重试报错：不要原地盲目重试；检查 `git status` 保住已落盘成果，改为分片写入、`/compact` 或新开会话仅 `@` 目标文件继续。
- 精确依赖版本与 API 写法速查见 [api-pins.md](./references/api-pins.md)。
