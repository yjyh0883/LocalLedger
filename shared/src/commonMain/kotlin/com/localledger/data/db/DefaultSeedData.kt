package com.localledger.data.db

import com.localledger.domain.model.Account
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.Category
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.TxType

object DefaultSeedData {
    fun defaultAccounts(nowEpochMs: Long): List<Account> = listOf(
        Account(
            id = "acc_wechat",
            name = "微信零钱",
            accountType = AccountType.WECHAT,
            isDefault = true,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_alipay",
            name = "支付宝",
            accountType = AccountType.ALIPAY,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_cmb_credit",
            name = "招行信用卡",
            accountType = AccountType.CREDIT_CARD,
            billingDay = 5,
            dueDay = 23,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_salary_debit",
            name = "工资储蓄卡",
            accountType = AccountType.DEBIT_CARD,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_transit",
            name = "惠州通交通卡",
            accountType = AccountType.TRANSIT,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        )
    )

    fun defaultCategories(): List<Category> = listOf(
        Category(id = "cat_food", name = "餐饮", icon = "🍜", colorHex = "#2EAE67", txType = TxType.EXPENSE, sortOrder = 1, isSystem = true),
        Category(id = "cat_transport", name = "交通", icon = "🚇", colorHex = "#3B82F6", txType = TxType.EXPENSE, sortOrder = 2, isSystem = true),
        Category(id = "cat_shopping", name = "购物", icon = "🛍️", colorHex = "#F59E0B", txType = TxType.EXPENSE, sortOrder = 3, isSystem = true),
        Category(id = "cat_bills", name = "生活缴费", icon = "⚡", colorHex = "#8B5CF6", txType = TxType.EXPENSE, sortOrder = 4, isSystem = true),
        Category(id = "cat_service", name = "服务", icon = "🧾", colorHex = "#06B6D4", txType = TxType.EXPENSE, sortOrder = 5, isSystem = true),
        Category(id = "cat_fun", name = "娱乐", icon = "🎮", colorHex = "#EC4899", txType = TxType.EXPENSE, sortOrder = 6, isSystem = true),
        Category(id = "cat_transfer", name = "转账", icon = "🔁", colorHex = "#64748B", txType = TxType.EXPENSE, sortOrder = 7, isSystem = true),
        Category(id = "cat_other_exp", name = "其他", icon = "📦", colorHex = "#94A3B8", txType = TxType.EXPENSE, sortOrder = 8, isSystem = true),
        Category(id = "cat_salary", name = "工资", icon = "💰", colorHex = "#10B981", txType = TxType.INCOME, sortOrder = 9, isSystem = true),
        Category(id = "cat_side", name = "兼职", icon = "💼", colorHex = "#14B8A6", txType = TxType.INCOME, sortOrder = 10, isSystem = true),
        Category(id = "cat_redpacket", name = "红包转账", icon = "🧧", colorHex = "#EF4444", txType = TxType.INCOME, sortOrder = 11, isSystem = true),
        Category(id = "cat_other_inc", name = "其他入账", icon = "✨", colorHex = "#64748B", txType = TxType.INCOME, sortOrder = 12, isSystem = true)
    )

    fun defaultRules(): List<Rule> = listOf(
        Rule(
            id = "rule_meituan",
            name = "美团外卖餐饮识别",
            priority = 1,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.CONTAINS,
            pattern = "美团",
            maxAmountCents = 6_000L,
            targetCategoryId = "cat_food",
            setIncludeInStats = true
        ),
        Rule(
            id = "rule_transit",
            name = "公交地铁卡识别",
            priority = 2,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.REGEX,
            pattern = "惠州通|地铁|公交|滴滴|高德打车",
            targetCategoryId = "cat_transport",
            targetAccountId = "acc_transit",
            setIncludeInStats = true
        ),
        Rule(
            id = "rule_ecommerce",
            name = "电商购物识别",
            priority = 3,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.REGEX,
            pattern = "唯品会|淘宝|京东|拼多多|天猫",
            targetCategoryId = "cat_shopping",
            setIncludeInStats = true
        ),
        Rule(
            id = "rule_big_transfer",
            name = "大额转账不计入消费",
            priority = 4,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.REGEX,
            pattern = "转账|红包|还款|信用卡",
            minAmountCents = 20_000L,
            targetCategoryId = "cat_transfer",
            setIncludeInStats = false,
            customNote = "内部/大额资金流转"
        )
    )
}
