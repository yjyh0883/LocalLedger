# LocalLedger KMP Agent Guidelines

> 技术栈：`Kotlin 2.1.20` · `Room KMP 2.7.1` · `Compose Multiplatform 1.8.1`（`:shared` + `:androidApp`）  
> 核心红线：全链路金额使用 64 位整数分 `Long`（`*Cents`）；`commonMain` 严禁引入 `android.*` 或 `java.*`。

## 工程与防报错铁律

1. **单文件与单次写入上限**：单个 `.kt` 文件尽量 ≤ **300 行**（硬上限 350 行）；单次 `write_file` / `edit_file` 严格 ≤ **200 行**（`.agents/hooks/guard.js` 在 **220 行 / 11 KB** 处硬拦截）。超过 200 行的新文件必须先写骨架（≤ 150 行），再分次 `edit_file` 补全。
2. **单轮串行写入（严禁并发大生成）**：同一轮响应最多发起 **1 次**写入/编辑工具调用（`write_file` / `edit_file`），严禁单轮并发生成多个文件，避免单次响应 token 过长或工具调用 JSON 截断触发生成重试耗尽。
3. **安全/加密/解析代码与测试样例隔离**：涉及 `PlatformCrypto`（加解密/随机字节）、一次性 Token 防重放、剪贴板探测、Deep Link / Intent / 正则解析的代码，**不得**与 VLM System Prompt、伪造/畸形载荷测试字符串（如长 Base64/JSON/CSV 样本）在同一轮生成；协议实现与测试分层分轮落盘，超过 20 行的新增测试样本独立存放于 `resources/` 或 fixture 文件。
4. **禁止全量读取高噪路径**：严禁整文件读取 `localledger.html`、`shared/schemas/**/*.json`、`build/`、`.gradle/`、`.kotlin/`；读取 `build/logs/last-verify-*.log` 或上述文件局部片段时，必须指定 ≤ 150 行的 `StartLine`/`EndLine`（或派发只读 `research` 子代理提炼结论）。
5. **强制走降噪构建脚本与分级验证**：禁止裸跑 `./gradlew` 或 `gradlew.bat`；统一使用 `powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode <fast|ui|android|full> [-TestFilter <pattern>]`，按 `fast` → `ui` → `android` 阶梯验证，禁止无截断输出超大 `git diff` 或构建日志。
6. **垂直切片与会话保鲜**：单次会话严格收敛在 **≤ 5 个文件、总净新增 ≤ 400 行**（不得将跨层 10+ 文件改动堆进同一轮）。收到钩子 **30 步 / 180 KB** 提醒时只做收敛验证不再开新文件；达到 **55 步 / 350 KB** 时立即停手，提示用户提交 Git Checkpoint 后 `/compact` 或新开会话。
7. **`generation error / Output retries exhausted` 止损 SOP**：该报错属于 Antigravity 执行器/模型侧连续 4 次丢弃响应（规则与钩子用于压低诱因，无法消除平台/模型侧偶发故障）。一旦触发：**禁止在原会话原地点击重试大生成**；应立即新开会话，先跑 `git status --short` 与 `scripts/kmp-verify.ps1` 核验已落盘代码并提交 Checkpoint，再拆小剩余步骤继续。

## 按需技能

- 进行 KMP 功能切片开发、大文件拆分或核对版本 API 写法时，请加载 `.agents/skills/kmp-dev/SKILL.md`。


## 沟通与说明

- 面向用户或开发者的说明	开发者认知有限，不得迎合开发者。
