# LocalLedger KMP Agent Guidelines

> 技术栈：`Kotlin 2.1.20` · `Room KMP 2.7.1` · `Compose Multiplatform 1.8.1`（`:shared` + `:androidApp`）  
> 核心红线：全链路金额使用 64 位整数分 `Long`（`*Cents`）；`commonMain` 严禁引入 `android.*` 或 `java.*`。

## 工程与防报错铁律

1. **代码与写入粒度**：单个 `.kt` 文件尽量不超过 **300 行**（硬上限 350 行）；单次 `write_file` / `edit_file` 控制在 **200 行以内**。大模块按业务域拆文件（UI 拆 Screen / Components / Dialogs；State 与 Repo 按职责拆分），或先写接口骨架再增量补全，严禁单轮并发生成多个超大文件。
2. **禁止全量读取高噪文件**：严禁整文件读取 `localledger.html`、`shared/schemas/**/*.json`、`build/`、`.gradle/`、`.kotlin/`。确需参考时只读取 ≤ 120 行的局部范围，或派发只读 `research` 子代理提炼结论。
3. **强制走降噪构建脚本**：禁止裸跑 `./gradlew` 或 `gradlew.bat`。所有编译与测试统一使用：
   `powershell -ExecutionPolicy Bypass -File scripts/kmp-verify.ps1 -Mode <fast|ui|android|full> [-TestFilter <pattern>]`
   仅在精简报错摘要不足时，按行范围读取 `build/logs/last-verify-<mode>.log`。
4. **分级验证阶梯**：修改 `commonMain` 引擎或数据库后优先跑 `-Mode fast`；修改 Compose UI 后跑 `-Mode ui`；垂直切片收尾验收跑 `-Mode android`。
5. **垂直切片与会话保鲜**：每次只交付 1 个垂直切片（约 3–5 个文件、总新增 ≤ 400 行）；验收通过后即停止扩张，提示用户提交 Git Commit，并新开会话或执行 `/compact`。
6. **敏感样例与长模板隔离**：VLM System Prompt、CSV/JSON 批量测试样例独立存放于测试资源或 fixture 文件，避免与加密/正则代码混在同一次大生成中。

## 按需技能

- 进行 KMP 功能切片开发、大文件拆分或核对版本 API 写法时，请加载 `.agents/skills/kmp-dev/SKILL.md`。


## 沟通与说明

- 面向用户或开发者的说明	开发者认知有限，不得迎合开发者。
