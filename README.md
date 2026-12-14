# 简账 · LocalLedger

> 一款面向个人自用的 **Local-First（本地优先）每日智能记账应用**，基于 **Kotlin Multiplatform（KMP + Compose Multiplatform）** 架构设计。聚焦「语音快记 + 跨 Agent 截图批量导入 + 账户账单记忆 + 本地可控迁移」，解决每日手动记账繁琐与微信记账生态锁定的痛点。

![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF?style=flat-square)
![Compose Multiplatform](https://img.shields.io/badge/UI-Compose_Multiplatform-4285F4?style=flat-square)
![Local-First](https://img.shields.io/badge/Data-Local--First-2EAE67?style=flat-square)
![Platforms](https://img.shields.io/badge/Platforms-Android%20%7C%20Desktop%20%7C%20iOS(Planned)-slate?style=flat-square)

---

## 为什么做这个项目（痛点直击）

- **彻底脱离封闭生态绑定**：摆脱微信自带记账小程序「无导出、换机丢数据、无法自定义规则、内部转账污染消费统计」的束缚。
- **消除每日重复手动录入**：用**语音一句直记**与**账户账单自动记忆**替代每次手动点选金额、分类与支付账户的繁琐操作。
- **打通 AI Agent 与本地账本**：支持外部多模态 Agent 识图后按标准 JSON 批量推入账单，也支持长截图切片识别，轻松迁出微信记账小程序的历史旧账。
- **100% 本地优先与个人可控**：零强制账号、零云端业务服务器、零商业埋点；全链路整数分记账防止浮点误差，支持加密迁移包与个人 WebDAV 备份。

---

## 核心特性

1. **语音快记（Voice-to-Ledger）**
   - 支持中文口语数字与相对时间解析（如 `15块5`、`三十八块`、`昨晚`、`前天中午`），支持一句话多笔消费自动拆单。
   - 联动规则引擎与账户记忆自动预填分类和账户，支持高置信单笔静默直存与 3 秒快速撤销。
2. **跨 Agent 截图识别与批量导入（Cross-Agent Ingestion）**
   - **开放协议接入**：支持手机系统助手或第三方 Agent 通过 Share Sheet、Deep Link、剪贴板读取截图并推送标准 JSON 批量入库。
   - **内置长截图识图**：支持滚动长截图自动按重叠区切片，调用个人配置的多模态视觉模型（BYOK）提取账单并支持敏感信息脱敏。
   - **批量审核与回滚**：低置信条目高亮标黄置顶、支持原图对照、精确哈希 + ±3 分钟模糊时间窗双重去重，以及按导入批次**一键整批撤销**。
3. **账户账单记忆（Account & Bill Memory）**
   - 三级分层记忆：商户归一化记忆、上下文记忆（商户 + 金额分桶 + 时段分桶）、入口默认记忆，采用 30 天半衰期指数衰减更新权重，支持手动锁定核心配置。
   - **五级确定性预填链路**：`显式自定义规则 (P1) > 锁定记忆 (P2) > 动态记忆 (P3) > 内置语义关键词 (P4) > 入口默认值 (P5)`。
4. **本地数据安全与完整迁移**
   - 支持微信支付（自动跳过 16 行表头并去重）与支付宝 CSV 导入。
   - 支持明文迁移包（`.lledger.json`）、口令加密迁移包（`.lledger.enc`，PBKDF2 + AES-256-GCM）以及个人 WebDAV（坚果云 / NAS）加密同步备份。

---

## 技术架构概览

| 模块 | 选型方案 | 说明 |
| :--- | :--- | :--- |
| **跨端与 UI** | Kotlin Multiplatform + Compose Multiplatform | Android 为主力日常端，兼顾 JVM Desktop 大屏对账，预留 iOS 扩展 |
| **本地数据库** | Room KMP + `sqlite-bundled` | 统一内嵌 SQLite 版本；64 位整数分 `amount_cents` + ACID 余额事务 |
| **核心领域引擎** | `commonMain` 纯 Kotlin | `SmartFillEngine` / `MemoryLearner` / `DedupEngine` / `ChineseVoiceParser` / `CsvImporter` |
| **网络与加密备份** | Ktor Client + `kotlinx-serialization` | 直连个人 BYOK Vision/LLM 接口与个人 WebDAV 加密备份 |
| **隐私与安全** | OS 沙盒 + 生物识别锁 + AES-256-GCM | BYOK 凭据存系统安全存储，迁移包强制认证加密，Android 可选开启 SQLCipher |

```mermaid
flowchart LR
    In["语音 / Agent JSON / 截图 / CSV"] --> Parse["本地解析与商户归一化"]
    Parse --> Engine["5级智能预填 & 双重去重"]
    Engine --> Review["单笔确认卡 / 批量审核工作台"]
    Review --> DB["Room ACID 落库 & 衰减记忆更新"]
```

---

## 仓库目录与快速体验

| 路径 | 说明 |
| :--- | :--- |
| [`./localledger.html`](./localledger.html) | **v1.0 单文件移动端 PWA 交互原型**（零构建，浏览器打开即可体验） |
| [`./docs/PRD.md`](./docs/PRD.md) | **产品需求文档（v1.1）**（个人自用定位、功能边界、验收标准与 4 阶段路线） |
| [`./docs/TECH_DESIGN.md`](./docs/TECH_DESIGN.md) | **KMP 技术架构文档**（Room DDL、核心引擎算法、Agent 协议与 VLM Prompt） |
| [`./方案.txt`](./方案.txt) | 原始痛点分析与初代单文件原型方案记录 |

### 立即体验 v1.0 交互原型（零环境依赖）

```bash
# GitHub
git clone https://github.com/yjyh0883/LocalLedger.git
# 或 Gitee（国内加速）
git clone https://gitee.com/gdsldlfl/local-ledger.git

cd LocalLedger
# 直接用现代浏览器打开 localledger.html 即可完整体验
```

当前原型已可直接交互体验：
- 预置真实感月度账单明细、SVG 环形图统计与「剔除内部转账」开关；
- 浏览器语音识别 / 中文口语解析（支持 `15块5`、`昨晚` 等自然表达）；
- 优先级自定义规则引擎、规则测试沙盒与一键重算历史账单；
- 一键导入模拟微信 16 行表头 CSV（含去重演示）及完整 JSON / CSV 导出。

---

## 外部 Agent 批量导入协议（速览）

外部多模态 Agent 可将截图识别结果按如下 JSON v1 结构推入本应用（完整校验规则与开箱即用的 VLM System Prompt 请见 [`./docs/TECH_DESIGN.md`](./docs/TECH_DESIGN.md)）：

```json
{
  "schema_version": "1.0",
  "agent_name": "SystemAssistant",
  "items": [
    {
      "occurred_at": "2026-12-14T11:31:00+08:00",
      "tx_type": "expense",
      "amount": "13.00",
      "currency": "CNY",
      "merchant": "美团平台商户",
      "note": "午饭外卖",
      "payment_channel_hint": "微信零钱",
      "category_hint": "餐饮",
      "confidence": 0.96
    }
  ]
}
```

---

## 开发路线图（Roadmap）

- [x] **v1.0 原型验证**：完成单文件交互原型 [`localledger.html`](./localledger.html)
- [x] **需求与架构定稿**：完成 [`PRD.md`](./docs/PRD.md)（v1.1）与 [`TECH_DESIGN.md`](./docs/TECH_DESIGN.md)
- [ ] **Phase 1**：初始化 KMP 工程骨架，实现 Room 6 表事务层、`commonMain` 核心引擎及单元测试
- [ ] **Phase 2**：完成 Android 日常可用 MVP（CMP 4-Tab、多账户与转账、语音 v1、记忆 v1、加密迁移包）
- [ ] **Phase 3**：落地跨 Agent 截图批量导入工作台（Share Sheet / 长截图切片 / BYOK VLM / 整批撤销）
- [ ] **Phase 4**：语音多笔拆单与静默直存、Android Glance 小组件、个人 WebDAV 加密备份、Desktop 大屏对账端

---

## 项目说明与致谢

- 本项目为**个人独立开发与日常自用项目**，不涉及任何商业化或第三方数据收集。
- 产品与架构设计过程中参考并致敬了 [ezBookkeeping](https://github.com/mayswind/ezbookkeeping)、[Cashew](https://github.com/jameskokoska/Cashew)、AutoAccounting 与 [Actual Budget](https://github.com/actualbudget/actual) 等优秀开源项目的理念。
