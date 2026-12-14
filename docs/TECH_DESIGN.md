# 简账 · LocalLedger — KMP 技术架构与工程设计文档（TECH_DESIGN）

| 文档属性 | 内容 |
| :--- | :--- |
| **对应产品文档** | [PRD.md](./PRD.md)（v1.1，个人自用 / 非商业化 / KMP 路线） |
| **基线原型参考** | [localledger.html](../localledger.html) / [方案.txt](../方案.txt) |
| **适用范围** | `shared` 核心共享模块、`androidApp` 主力移动端、`desktopApp`（可选大屏对账端） |

---

## 1. 架构目标与技术栈定稿

### 1.1 目标平台分层
- **Android（主力日常端，API 26+）**：承担每日 3 秒极速记账、语音录入、Share Sheet 接收外部 Agent 账单与截图、Glance 桌面小组件快记及生物识别锁屏。
- **Desktop JVM（可选辅助伴侣端，Windows / macOS）**：复用同一套 Compose UI 与核心引擎，用于大屏核对年度微信/支付宝 CSV、批量审核历史长截图与调试自定义规则。
- **iOS（架构预留）**：`commonMain` 严禁直接依赖 `android.*` 或 `java.io.File` / `java.security.*`，保留未来无痛接入 `iosMain` 的能力。

### 1.2 定型技术栈与核心依赖

| 层级 | 选型方案 | 推荐版本 / 依赖坐标 | 选型说明 |
| :--- | :--- | :--- | :--- |
| **语言与构建** | Kotlin Multiplatform + Gradle (KTS) | Kotlin 2.1+ / KSP 2.x | 单一核心语言，编译期保障跨端一致性 |
| **共享 UI** | Compose Multiplatform (CMP) | CMP 1.8+ (Material 3) | Android 即原生 Compose，同时免费获得 Desktop 端 |
| **本地数据库** | Room KMP + `sqlite-bundled` | `androidx.room:room-runtime:2.7+`<br>`androidx.sqlite:sqlite-bundled:2.5+` | `@Entity`/`@Dao`/AutoMigration 支持完善，内置统一 SQLite 避免系统版本差异 |
| **异步与并发** | Kotlinx Coroutines + Flow | `kotlinx-coroutines-core:1.10+` | 驱动单向数据流（UDF）与数据库响应式查询 |
| **序列化与时间** | Kotlinx Serialization & Datetime | `kotlinx-serialization-json`<br>`kotlinx-datetime` | 零反射 JSON 解析（Agent Schema / 迁移包）与跨端时区安全日期处理 |
| **网络通信** | Ktor Client (OkHttp / CIO) | `io.ktor:ktor-client-core:3.x` | 调用个人 BYOK Vision/LLM 接口与个人 WebDAV 加密备份 |
| **图表可视化** | Compose `Canvas` + Vico（可选） | 自绘基础组件 | 环形图、分类进度条、31 天柱状图自绘轻量可控、零依赖包冲突 |
| **安全与平台能力** | Android Keystore / EncryptedPrefs / BiometricPrompt | `androidx.biometric`<br>`androidx.security:security-crypto` | 保护 BYOK Key 与 WebDAV 凭据；迁移包统一应用层 AES-256-GCM 加密 |

### 1.3 核心架构原则
1. **Single Source of Truth**：所有账本算账、5 级智能预填、时间衰减记忆学习、跨源去重与中文口语解析全部放在 `commonMain`，UI 与平台层不得包含业务计算逻辑。
2. **整数分金额红线**：全链路金额一律使用 64 位整数分（`Long`，字段后缀 `Cents`），仅在 UI 展示与外部 JSON/CSV 导入导出边界做格式化转换。
3. **薄 `expect`/`actual` 边界**：仅对文件选择、系统语音识别、图片缩放/切片、生物识别、安全键值存储与平台加解密原语抽象轻量接口。
4. **个人自用零过度设计**：不使用多 Module 微服务式拆分，采用单 `shared` 模块 + 单向数据流；暂不为全端 SQLCipher C-interop 卡住进度，优先保证 OS 沙盒 + 生物识别锁 + AES-256-GCM 迁移包闭环，在 `androidMain` 预留 `SupportFactory` 扩展位。

---

## 2. 模块结构与分层依赖

### 2.1 工程目录结构

```text
LocalLedger/
├── docs/
│   ├── PRD.md
│   └── TECH_DESIGN.md
├── shared/
│   └── src/
│       ├── commonMain/kotlin/com/localledger/
│       │   ├── domain/
│       │   │   ├── model/                 # Transaction, Account, Category, Rule, MemoryProfile, ImportBatch
│       │   │   ├── engine/
│       │   │   │   ├── MerchantNormalizer.kt
│       │   │   │   ├── SmartFillEngine.kt
│       │   │   │   ├── MemoryLearner.kt
│       │   │   │   ├── DedupEngine.kt
│       │   │   │   └── ChineseVoiceParser.kt
│       │   │   └── protocol/
│       │   │       ├── AgentImportSchema.kt
│       │   │       └── CsvImporter.kt
│       │   ├── data/
│       │   │   ├── db/                    # AppDatabase, Entities, DAOs, LedgerRepository (ACID 事务)
│       │   │   ├── ai/                    # ByokVisionClient, LongScreenshotSplitter, PiiMasker
│       │   │   └── backup/                # MigrationCodec (.json / .lledger.enc), WebDavSyncClient
│       │   ├── platform/                  # expect 接口：CryptoProvider, SecurePrefs, SpeechEngine, FilePicker
│       │   └── ui/
│       │       ├── theme/                 # Emerald 主题色板（沿用原型 #2EAE67）
│       │       ├── state/                 # DetailsVm, AnalyticsVm, RulesMemoryVm, BatchReviewVm, DataVm
│       │       ├── screens/               # DetailsTab, AnalyticsTab, SmartTab, DataTab
│       │       └── modals/                # VoiceSheet, TxFormSheet, AgentImportSheet, BatchReviewModal
│       ├── commonTest/kotlin/com/localledger/   # 引擎、事务、去重、CSV 与 Agent Schema 单元测试
│       ├── androidMain/                   # Room Driver, Biometric, Glance 小组件桥接, Share Intent 解析, AES/PBKDF2
│       ├── desktopMain/                   # JVM SQLite Driver, JFileChooser, Java Cryptography
│       └── iosMain/                       # 预留平台 actual 实现
├── androidApp/                            # AndroidManifest (ACTION_SEND, Deep Link), MainActivity, Glance Widget
└── desktopApp/                            # （可选）JVM Desktop 启动壳
```

### 2.2 分层依赖图

```mermaid
flowchart TD
    UI["Compose Multiplatform UI\n（4-Tab / 语音弹窗 / 批量审核工作台）"] --> VM["State & UseCases\n（ViewModel + StateFlow）"]
    VM --> Domain["Domain Engines (Pure Kotlin)\nSmartFill / MemoryLearner / Dedup / VoiceNLP / CSV"]
    VM --> Repo["LedgerRepository\n（Room ACID 事务 + 余额联动）"]
    Repo --> DB["Room KMP + sqlite-bundled"]
    VM --> AI["BYOK Vision/LLM & WebDAV\n（Ktor Client）"]
    VM --> Backup["MigrationCodec\n（.json / .lledger.enc AES-GCM）"]
    DB --> Actual["Platform Actuals\n（Android / Desktop / iOS）"]
    AI --> Actual
    Backup --> Actual
```

---

## 3. 本地数据库设计（Room KMP 精确 DDL 与事务规范）

### 3.1 SQLite 表结构 DDL

```sql
-- 1. 账户表
CREATE TABLE IF NOT EXISTS accounts (
    id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL,
    account_type TEXT NOT NULL,              -- cash|debit_card|credit_card|wechat|alipay|transit|other
    currency TEXT NOT NULL DEFAULT 'CNY',
    initial_balance_cents INTEGER NOT NULL DEFAULT 0,
    current_balance_cents INTEGER NOT NULL DEFAULT 0,
    billing_day INTEGER,                     -- 信用卡账单日 1..31
    due_day INTEGER,                         -- 信用卡还款日 1..31
    is_default INTEGER NOT NULL DEFAULT 0,
    include_in_net_worth INTEGER NOT NULL DEFAULT 1,
    archived INTEGER NOT NULL DEFAULT 0,
    created_at_epoch_ms INTEGER NOT NULL,
    updated_at_epoch_ms INTEGER NOT NULL
);

-- 2. 分类表
CREATE TABLE IF NOT EXISTS categories (
    id TEXT NOT NULL PRIMARY KEY,
    parent_id TEXT,
    name TEXT NOT NULL,
    icon TEXT NOT NULL,
    color_hex TEXT NOT NULL,
    tx_type TEXT NOT NULL,                   -- expense|income
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_system INTEGER NOT NULL DEFAULT 0
);

-- 3. 导入批次表
CREATE TABLE IF NOT EXISTS import_batches (
    id TEXT NOT NULL PRIMARY KEY,
    source_type TEXT NOT NULL,               -- agent_json|screenshot_ocr|wechat_csv|alipay_csv|v1_json
    agent_name TEXT,
    total_count INTEGER NOT NULL,
    imported_count INTEGER NOT NULL,
    duplicate_count INTEGER NOT NULL DEFAULT 0,
    skipped_count INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'committed', -- committed|rolled_back
    created_at_epoch_ms INTEGER NOT NULL
);

-- 4. 账单明细表
CREATE TABLE IF NOT EXISTS transactions (
    id TEXT NOT NULL PRIMARY KEY,
    occurred_at_epoch_ms INTEGER NOT NULL,
    occurred_date TEXT NOT NULL,             -- YYYY-MM-DD（本地时区，加速按日分组）
    occurred_month TEXT NOT NULL,            -- YYYY-MM（加速月度筛选）
    occurred_time TEXT NOT NULL,             -- HH:mm
    tx_type TEXT NOT NULL,                   -- expense|income|transfer
    amount_cents INTEGER NOT NULL,           -- 恒正整数分
    currency TEXT NOT NULL DEFAULT 'CNY',
    account_id TEXT NOT NULL,
    to_account_id TEXT,                      -- 仅 transfer 必填
    category_id TEXT,
    merchant_raw TEXT NOT NULL DEFAULT '',
    merchant_norm TEXT NOT NULL DEFAULT '',
    note TEXT NOT NULL DEFAULT '',
    include_in_stats INTEGER NOT NULL DEFAULT 1,
    source TEXT NOT NULL,                    -- manual|voice|agent_json|screenshot_ocr|wechat_csv|alipay_csv
    import_batch_id TEXT,
    matched_by TEXT NOT NULL DEFAULT 'manual', -- rule:<id>|memory:<id>|smart|manual
    confidence_score REAL,
    dedup_hash TEXT NOT NULL,
    raw_payload TEXT,
    deleted_at_epoch_ms INTEGER,             -- 非空表示软删除
    created_at_epoch_ms INTEGER NOT NULL,
    updated_at_epoch_ms INTEGER NOT NULL,
    FOREIGN KEY (account_id) REFERENCES accounts(id),
    FOREIGN KEY (to_account_id) REFERENCES accounts(id),
    FOREIGN KEY (category_id) REFERENCES categories(id),
    FOREIGN KEY (import_batch_id) REFERENCES import_batches(id)
);

CREATE INDEX IF NOT EXISTS idx_tx_month_deleted ON transactions(occurred_month, deleted_at_epoch_ms, occurred_at_epoch_ms DESC);
CREATE INDEX IF NOT EXISTS idx_tx_dedup_hash ON transactions(dedup_hash, deleted_at_epoch_ms);
CREATE INDEX IF NOT EXISTS idx_tx_fuzzy_window ON transactions(tx_type, amount_cents, occurred_at_epoch_ms);
CREATE INDEX IF NOT EXISTS idx_tx_batch ON transactions(import_batch_id);
CREATE INDEX IF NOT EXISTS idx_tx_account ON transactions(account_id, deleted_at_epoch_ms);

-- 5. 自定义规则表
CREATE TABLE IF NOT EXISTS rules (
    id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL,
    priority INTEGER NOT NULL,               -- 升序排列，数字越小越优先
    enabled INTEGER NOT NULL DEFAULT 1,
    match_field TEXT NOT NULL DEFAULT 'any', -- any|merchant|note
    match_type TEXT NOT NULL DEFAULT 'contains', -- contains|regex|exact
    pattern TEXT NOT NULL,
    min_amount_cents INTEGER,
    max_amount_cents INTEGER,
    time_slot TEXT,                          -- 可选：morning|noon|afternoon|evening|night
    target_category_id TEXT,
    target_account_id TEXT,
    set_include_in_stats INTEGER NOT NULL DEFAULT 1,
    custom_note TEXT NOT NULL DEFAULT ''
);

-- 6. 账户账单记忆表
CREATE TABLE IF NOT EXISTS memory_profiles (
    id TEXT NOT NULL PRIMARY KEY,
    memory_scope TEXT NOT NULL,              -- merchant|merchant_context|source_default
    match_key TEXT NOT NULL,                 -- 归一化商户名 或 source:<渠道>
    amount_bucket TEXT NOT NULL DEFAULT 'any', -- any|0-30|30-100|100-500|500+
    time_slot TEXT NOT NULL DEFAULT 'any',   -- any|morning|noon|afternoon|evening|night
    preferred_account_id TEXT,
    preferred_category_id TEXT,
    preferred_tx_type TEXT,
    preferred_include_in_stats INTEGER,
    preferred_note TEXT,
    hit_count INTEGER NOT NULL DEFAULT 1,
    decay_score REAL NOT NULL DEFAULT 1.0,
    is_pinned INTEGER NOT NULL DEFAULT 0,    -- 1=用户锁定，优先级 P2 且不被自动覆盖
    last_used_epoch_ms INTEGER NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_memory_profile
    ON memory_profiles(memory_scope, match_key, amount_bucket, time_slot);
CREATE INDEX IF NOT EXISTS idx_memory_key ON memory_profiles(match_key, is_pinned DESC, decay_score DESC);
```

### 3.2 Room KMP 组装与可选 SQLCipher 扩展位

```kotlin
@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        ImportBatchEntity::class,
        TransactionEntity::class,
        RuleEntity::class,
        MemoryProfileEntity::class
    ],
    version = 1,
    exportSchema = true
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun ruleDao(): RuleDao
    abstract fun memoryDao(): MemoryDao
    abstract fun importBatchDao(): ImportBatchDao
}

expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase>

// 平台工厂：默认使用 BundledSQLiteDriver，androidMain 预留按需切换 SQLCipher SupportFactory 的开关
expect class DatabaseFactory {
    fun build(enableEncryption: Boolean = false): AppDatabase
}
```

### 3.3 ACID 事务与余额一致性规范
所有写入均通过 `AppDatabase.useWriterConnection` / `@Transaction` 执行，严禁在 ViewModel 层分步修改账单与余额：

1. **余额变动增量公式 `applyBalanceDelta(tx, sign: +1 | -1)`**：
   - `expense`：`account_id` 余额变更 `-sign * amount_cents`；
   - `income`：`account_id` 余额变更 `+sign * amount_cents`；
   - `transfer`：`account_id` 余额变更 `-sign * amount_cents`，同时 `to_account_id` 余额变更 `+sign * amount_cents`。
2. **新增 / 编辑 / 软删除**：
   - 新增：`insert(tx)` + `applyBalanceDelta(tx, +1)`；
   - 编辑：`applyBalanceDelta(oldTx, -1)` → `update(newTx)` → `applyBalanceDelta(newTx, +1)`；
   - 软删除：`markDeleted(txId, now)` + `applyBalanceDelta(tx, -1)`。
3. **批量导入与整批撤销**：
   - `commitImportBatch(batch, items)`：写入 `import_batches(status = 'committed')` → 批量插入勾选交易 → 按受影响 `account_id` 汇总净变动并一次性更新账户余额 → 触发异步 `MemoryLearner.learnBatch(...)`。
   - `rollbackImportBatch(batchId)`：查询该批次内所有 `deleted_at_epoch_ms IS NULL` 的交易 → 汇总各账户逆向增量（`-delta`）并更新余额 → 批量标记 `deleted_at_epoch_ms = now` → 将 `import_batches.status` 更新为 `'rolled_back'`。

---

## 4. 核心领域引擎接口与算法设计（`commonMain` 纯 Kotlin）

### 4.1 商户名归一化（`MerchantNormalizer`）
用于抹平不同渠道导出的门店后缀、平台包装词与全角符号差异：

```kotlin
object MerchantNormalizer {
    private val trailingBranchRegex = Regex("""[（(][^）)]{1,18}(?:店|分店|广场店|中心店|旗舰店|专营店|小程序)[）)]$""")
    private val prefixRegex = Regex("""^(?:美团外卖[-—]?|美团平台商户[-—]?|微信转账[-—]?|支付宝[-—]?)""")

    fun normalize(raw: String): String {
        val halfWidth = toHalfWidth(raw).trim()
        val noPrefix = prefixRegex.replace(halfWidth, "").trim()
        val noBranch = trailingBranchRegex.replace(noPrefix, "").trim()
        return (if (noBranch.isNotEmpty()) noBranch else halfWidth).lowercase()
    }
}
```

### 4.2 五级智能预填引擎（`SmartFillEngine`）

```kotlin
sealed interface MatchAttribution {
    data class Rule(val ruleId: String, val ruleName: String) : MatchAttribution
    data class PinnedMemory(val memoryId: String) : MatchAttribution
    data class ContextMemory(val memoryId: String) : MatchAttribution
    data class MerchantMemory(val memoryId: String) : MatchAttribution
    data class SemanticKeyword(val label: String) : MatchAttribution
    data class SourceDefault(val source: String) : MatchAttribution
    data object Manual : MatchAttribution
}

data class SmartFillInput(
    val merchantRaw: String,
    val note: String,
    val amountCents: Long,
    val txTypeHint: TxType?,          // 外部若已确定则优先尊重，否则推断
    val occurredHour: Int?,           // 0..23，用于时段分桶
    val entrySource: TxSource
)

data class SmartFillResult(
    val txType: TxType,
    val categoryId: String?,
    val accountId: String?,
    val includeInStats: Boolean,
    val suggestedNote: String?,
    val primaryAttribution: MatchAttribution,
    val accountAttribution: MatchAttribution? // 若账户由次级优先级补齐，单独标明归因
)
```

- **字段级级联补全规则**（关键设计）：
  1. 严格按 **P1 显式规则 → P2 锁定记忆 → P3 动态记忆（先 `merchant_context` 后 `merchant`）→ P4 内置语义关键词 → P5 入口默认记忆 & 全局默认账户** 依次评估；
  2. 若 P1 规则命中但未配置 `target_account_id`，**不覆盖其已决定的 `category_id` 与 `include_in_stats`**，继续向 P2 → P3 → P5 查询仅用于补全空缺的 `accountId`；同理适用于任何部分命中层。

### 4.3 账户账单记忆自学习引擎（`MemoryLearner`）

- **分桶定义**：
  - `AmountBucket`：`B_0_30`（`<= 3000`）、`B_30_100`（`3001..10000`）、`B_100_500`（`10001..50000`）、`B_500_PLUS`（`> 50000`）、`ANY`。
  - `TimeSlot`：`MORNING`（05–10）、`NOON`（11–14）、`AFTERNOON`（15–17）、`EVENING`（18–22）、`NIGHT`（23–04）、`ANY`。
- **指数衰减权重更新**（每次保存或修改非转账账单触发，30 天半衰期 $\lambda = \frac{\ln 2}{30} \approx 0.0231$）：
  $$\text{newScore} = \text{oldScore} \times e^{-0.0231 \times \Delta t_{\text{days}}} + 1.0$$
- **防污染与锁定规则**：
  - 当匹配到 `is_pinned = 1` 的锁定记忆时，**不修改其推荐配置**，仅递增 `hit_count` 与刷新 `last_used_epoch_ms`；
  - 动态学习记忆（`is_pinned = 0`）仅当 `hit_count >= 2 || decay_score >= 1.5` 时才在 P3 自动预填中生效，防止偶发一次异常消费污染后续习惯；
  - 若同一 `match_key` 下用户在「不同账户/分类」之间切换，衰减分竞争胜出者自动成为首选；`source_default` 仅记录最近一次或高频渠道账户（如 `source:agent_json`、`source:wechat_csv`）。

### 4.4 跨源双重去重引擎（`DedupEngine`）

```kotlin
sealed interface DedupResult {
    data object Unique : DedupResult
    data class ExactDuplicate(val existingTxId: String) : DedupResult
    data class FuzzyDuplicate(val existingTxId: String, val similarity: Double) : DedupResult
}
```

1. **精确指纹哈希**：`SHA-256("${occurredDate}|${occurredTime}|${txType}|${amountCents}|${merchantNorm}")`；
2. **模糊时间窗匹配**：在 `transactions` 索引 `idx_tx_fuzzy_window` 中查询 `[occurred_at - 180_000ms, occurred_at + 180_000ms]` 且 `tx_type`、`amount_cents` 相同的未删除记录；
3. 计算双方 `merchant_norm` 相似度（若互为子串直接判 `0.90`，否则计算归一化 Levenshtein 相似度 `1.0 - dist / maxLen`）；若 `similarity >= 0.60`，判定为 `FuzzyDuplicate`（批量审核工作台默认取消勾选并并排展示库中已有记录供对照）。

### 4.5 中文口语解析与多笔拆单（`ChineseVoiceParser`）
- **拆单分词**：按中文标点（`，。；！？`）及消费连接词（`然后|还有|顺便|以及|又`）切分候选片段；仅保留含有效金额词的片段（如「今天中午」纯时间前缀合并给后续片段）。
- **数字解析**：先解析 `15块5` / `15.5元` 等阿拉伯口语小数，再解析中文数词（`三十八块`、`两块二`、`五百`），输出整数分 `amountCents`。
- **相对时间**：基于 `kotlinx-datetime` 的 `Clock.System.now()` 动态解析 `今天/昨天/前天/昨晚/早饭/中午/晚上`（彻底消除原型中硬编码 `'2026-12-14'` 的问题）。
- **静默直存判定**：当用户开启「高置信静默直存」且 `segments.size == 1 && amountCents > 0 && merchantNorm.isNotEmpty()` 且 `SmartFillResult` 命中 `Rule / PinnedMemory / ContextMemory / MerchantMemory` 时允许静默落库并弹 3 秒可撤销 Toast。

### 4.6 CSV 导入清洗（`CsvImporter`）
- 自动按行扫描表头（支持微信支付 16 行注释表头与支付宝账单表头），自动识别 UTF-8 BOM 与 GBK 编码，过滤中性交易（如内部理财申赎按规则或默认标记 `include_in_stats = 0`），统一清洗 `¥`/`￥`/千分位逗号后转整数分并经 `DedupEngine` + `SmartFillEngine` 送入审核或入库。

---

## 5. 外部 Agent 截图识别与批量导入协议规范

### 5.1 标准导入 JSON Schema v1 与 Kotlin 模型

```kotlin
@Serializable
data class AgentImportEnvelope(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("agent_name") val agentName: String = "ExternalAgent",
    @SerialName("batch_id") val batchId: String? = null,
    val items: List<AgentBillItem>
)

@Serializable
data class AgentBillItem(
    @SerialName("occurred_at") val occurredAt: String,         // ISO-8601 或 YYYY-MM-DD HH:mm
    @SerialName("tx_type") val txType: String = "expense",     // expense|income|transfer
    val amount: String,                                        // 字符串十进制如 "13.00"，避免 JSON 浮点精度丢失
    val currency: String = "CNY",
    val merchant: String = "",
    val note: String = "",
    @SerialName("payment_channel_hint") val paymentChannelHint: String? = null,
    @SerialName("category_hint") val categoryHint: String? = null,
    val confidence: Double = 0.85,
    @SerialName("source_ref") val sourceRef: String? = null
)
```

- **强校验规则**：
  - `schema_version` 仅接受 `"1.0"`；
  - `amount` 通过正则 `^\d+(?:\.\d{1,2})?$` 解析并直接拆分元/角/分拼接为 `Long`（禁止 `toDouble() * 100`）；
  - `confidence < 0.75` 或日期年份缺失时自动标记为低置信度，在 `BatchReviewModal` 中高亮标黄置顶。

### 5.2 外部 Agent / 内置 VLM 通用系统提示词（System Prompt）
可直接提供给手机系统助手、第三方多模态 Agent 或内置 BYOK Vision 客户端：

```text
你是一个个人记账账单识别助手。请从用户提供的消费截图（可能包含微信记账小程序历史明细、微信/支付宝账单列表或单笔支付详情页）中提取每一条独立交易记录，并严格输出符合以下规范的纯 JSON（不要输出任何 Markdown 解释文字或代码块以外的多余文本）：

{
  "schema_version": "1.0",
  "agent_name": "VisionExtractor",
  "items": [
    {
      "occurred_at": "YYYY-MM-DDTHH:mm:00+08:00",
      "tx_type": "expense | income | transfer",
      "amount": "13.00",
      "currency": "CNY",
      "merchant": "商户或交易对方名称",
      "note": "商品或备注（可选）",
      "payment_channel_hint": "如：微信零钱 / 招行信用卡 / 支付宝（无法确认可为 null）",
      "category_hint": "如：餐饮 / 交通 / 购物（无法确认可为 null）",
      "confidence": 0.95
    }
  ]
}

约束：
1. 严禁提取页面顶部的「月度总支出 / 日小计 / 汇总」行，只提取单笔明细。
2. amount 必须为正数字符串（保留两位小数），去除 ¥ 符号。
3. 若截图中年份缺失、文字被截断或金额模糊，必须将 confidence 设为低于 0.75 的数值，以便用户人工核对。
4. 若截图无任何有效交易，返回 {"schema_version":"1.0","items":[]}。
```

### 5.3 Android 接入通道与内置长截图处理
1. **System Share Sheet & Deep Link**：在 `androidApp/AndroidManifest.xml` 中注册 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`（支持 `image/*`、`application/json`、`text/plain`）以及 Deep Link `localledger://import`。
2. **剪贴板安全读取**：不在后台常驻监听剪贴板；仅当用户进入「Agent 导入」页或主动点击「读取剪贴板 JSON」时触发探测与 Schema 校验。
3. **内置长截图切片与脱敏（BYOK VLM 通道）**：
   - 当输入图片 `height / width > 2.5` 时，`LongScreenshotSplitter` 按目标高度自动切分为带 **15% 纵向重叠区**的切片；
   - 外发前可由 `PiiMasker`（Android ML Kit 端侧文字识别）检测并遮罩 15–19 位银行卡号、18 位身份证号与 11 位手机号；
   - 切片并发请求个人配置的 OpenAI-Compatible Vision API，合并结果后经 `DedupEngine` 自动消去重叠区重复项，再送入 `BatchReviewModal`；**图片字节数组全程仅驻留内存，审核弹窗关闭即释放**。

---

## 6. 数据安全、迁移包与个人备份设计

### 6.1 本地安全与凭据存储
- **应用锁**：支持冷启动及后台切回超 60 秒触发系统 `BiometricPrompt` 生物识别验证；首页顶栏支持一键隐藏/显示金额（`****`）。
- **敏感凭据**：BYOK VLM API Key、WebDAV 密码统一保存在 Android `EncryptedSharedPreferences`（底层密钥受 Android Keystore 硬件保护），不进入数据库明文表，也不随迁移包导出。

### 6.2 完整迁移包格式（兼容 v1.0 原型）
- **明文包（`.lledger.json`）**：`formatVersion: 2`，完整导出 `accounts`、`categories`、`rules`、`memory_profiles`、`import_batches`、`transactions`。导入时若检测到 `version: "1.0"`（来自 [localledger.html](../localledger.html)），自动执行 `V1MigrationAdapter`：补齐默认账户、将浮点 `amount` 四舍五入转换为 `amount_cents`、生成 `merchant_norm` 与 `SHA-256` 去重指纹。
- **加密包（`.lledger.enc`）**：自定义紧凑 JSON 封装 `LLENC1`：
  - 使用用户口令 + 随机 16 字节 `salt`，经 **PBKDF2-HMAC-SHA256（210,000 次迭代）** 派生 256-bit 密钥；
  - 使用随机 12 字节 `iv` 进行 **AES-256-GCM** 认证加密（自带防篡改 Tag），输出 Base64 密文包。

### 6.3 个人 WebDAV 加密备份
- 通过 Ktor Client 直连个人 WebDAV（如坚果云、群晖 NAS 或 Alist），仅上传 `.lledger.enc` 加密文件；
- 支持手动「立即备份到 WebDAV」及配置「每日记账后自动增量检测上传（按日期快照保留最近 14 份）」，恢复前先自动在本地生成一份兜底快照，防止误操作覆盖。

---

## 7. 单元测试与验证策略（`commonTest` 核心测试矩阵）

在启动 UI 开发前，优先在 `shared/src/commonTest` 建齐以下 6 组纯 Kotlin 测试套件：

| 测试套件 | 核心验证点 | 通过标准 |
| :--- | :--- | :--- |
| **`LedgerTransactionTest`** | 整数分算账、转账双账户联动、编辑回退、批次导入与 `rollbackImportBatch` | 连续 1,000 笔随机小数转分加减零误差；整批撤销后所有受影响账户余额 100% 回归初始值 |
| **`SmartFillAndMemoryTest`** | P1–P5 优先级冲突消解、部分字段级联补全、指数衰减更新、`isPinned` 保护 | 存在显式规则时 100% 压过记忆；单次异常消费不突破 `hitCount >= 2` 门槛；锁定记忆不被覆盖 |
| **`DedupEngineTest`** | 精确哈希去重、±3 分钟时间窗边界（179s vs 181s）、商户名变体相似度 | 重复召回率 100%，同日同金额不同商户误杀率 0% |
| **`ChineseVoiceParserTest`** | 100+ 真实中文口语、中文数字小数、相对时间与多笔连说拆单 | 金额识别率 ≥ 98%，多笔拆单准确覆盖常见连接词 |
| **`CsvImporterTest`** | 脱敏真实微信 16 行表头 CSV、支付宝 CSV、空行与重复文件二次导入 | 零乱码、正确剔除中性交易、二次导入新增 0 笔 |
| **`AgentSchemaAndCodecTest`** | 合法/缺字段/非法金额 Agent JSON 解析、v1 原型 JSON 无损升级、`.lledger.enc` 加解密 | 畸形 JSON 安全报错不崩溃；加密包错口令明确失败、正确口令 100% 还原 |
