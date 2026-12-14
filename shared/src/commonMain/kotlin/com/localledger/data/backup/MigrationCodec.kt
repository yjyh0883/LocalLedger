package com.localledger.data.backup

import com.localledger.domain.engine.DedupEngine
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.model.Account
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.AmountBucket
import com.localledger.domain.model.BatchStatus
import com.localledger.domain.model.Category
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.MemoryScope
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.TimeSlot
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import com.localledger.platform.EncryptedPayload
import com.localledger.platform.PlatformCrypto
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class LedgerBackupSnapshot(
    val formatVersion: Int = 2,
    val app: String = "简账 · LocalLedger",
    val exportedAtEpochMs: Long = 0L,
    val accounts: List<BackupAccount> = emptyList(),
    val categories: List<BackupCategory> = emptyList(),
    val rules: List<BackupRule> = emptyList(),
    val memoryProfiles: List<BackupMemoryProfile> = emptyList(),
    val importBatches: List<BackupImportBatch> = emptyList(),
    val transactions: List<BackupTransaction> = emptyList()
)

@Serializable
data class BackupAccount(
    val id: String,
    val name: String,
    val accountType: String,
    val currency: String = "CNY",
    val initialBalanceCents: Long = 0L,
    val currentBalanceCents: Long = 0L,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val isDefault: Boolean = false,
    val includeInNetWorth: Boolean = true,
    val archived: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class BackupCategory(
    val id: String,
    val parentId: String? = null,
    val name: String,
    val icon: String,
    val colorHex: String,
    val txType: String,
    val sortOrder: Int = 0,
    val isSystem: Boolean = false
)

@Serializable
data class BackupRule(
    val id: String,
    val name: String,
    val priority: Int,
    val enabled: Boolean = true,
    val matchField: String = "any",
    val matchType: String = "contains",
    val pattern: String,
    val minAmountCents: Long? = null,
    val maxAmountCents: Long? = null,
    val timeSlot: String? = null,
    val targetCategoryId: String? = null,
    val targetAccountId: String? = null,
    val setIncludeInStats: Boolean = true,
    val customNote: String = ""
)

@Serializable
data class BackupMemoryProfile(
    val id: String,
    val memoryScope: String,
    val matchKey: String,
    val amountBucket: String = "any",
    val timeSlot: String = "any",
    val preferredAccountId: String? = null,
    val preferredCategoryId: String? = null,
    val preferredTxType: String? = null,
    val preferredIncludeInStats: Boolean? = null,
    val preferredNote: String? = null,
    val hitCount: Int = 1,
    val decayScore: Double = 1.0,
    val isPinned: Boolean = false,
    val lastUsedEpochMs: Long = 0L
)

@Serializable
data class BackupImportBatch(
    val id: String,
    val sourceType: String,
    val agentName: String? = null,
    val totalCount: Int,
    val importedCount: Int,
    val duplicateCount: Int = 0,
    val skippedCount: Int = 0,
    val status: String = "committed",
    val createdAtEpochMs: Long
)

@Serializable
data class BackupTransaction(
    val id: String,
    val occurredAtEpochMs: Long,
    val occurredDate: String,
    val occurredMonth: String,
    val occurredTime: String,
    val txType: String,
    val amountCents: Long,
    val currency: String = "CNY",
    val accountId: String,
    val toAccountId: String? = null,
    val categoryId: String? = null,
    val merchantRaw: String = "",
    val merchantNorm: String = "",
    val note: String = "",
    val includeInStats: Boolean = true,
    val source: String = "manual",
    val importBatchId: String? = null,
    val matchedBy: String = "manual",
    val confidenceScore: Double? = null,
    val dedupHash: String = "",
    val rawPayload: String? = null,
    val deletedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class EncryptedMigrationEnvelope(
    val magic: String = "LLENC1",
    val kdf: String = "PBKDF2-HMAC-SHA256",
    val cipher: String = "AES-256-GCM",
    val iterations: Int,
    val salt: String,
    val iv: String,
    val ciphertext: String
)

// Legacy v1.0 DTOs matching localledger.html exportFullJSON()
@Serializable
private data class LegacyV1Snapshot(
    val app: String = "",
    val version: String = "1.0",
    val exportedAt: String = "",
    val transactions: List<LegacyV1Tx> = emptyList(),
    val categories: List<LegacyV1Cat> = emptyList(),
    val rules: List<LegacyV1Rule> = emptyList()
)

@Serializable
private data class LegacyV1Tx(
    val id: String,
    val date: String,
    val time: String = "12:00",
    val type: String = "expense",
    val categoryId: String? = null,
    val amount: Double = 0.0,
    val merchant: String = "",
    val note: String = "",
    val source: String = "manual",
    val includeInStats: Boolean = true,
    val matchedRule: String? = null,
    val dedupHash: String? = null
)

@Serializable
private data class LegacyV1Cat(
    val id: String,
    val name: String,
    val icon: String = "📦",
    val color: String = "#94A3B8",
    val type: String = "expense"
)

@Serializable
private data class LegacyV1Rule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val matchField: String = "any",
    val matchType: String = "contains",
    val pattern: String = "",
    val minAmount: String = "",
    val maxAmount: String = "",
    val targetCategoryId: String? = null,
    val setIncludeInStats: Boolean = true,
    val customNote: String = ""
)

object MigrationCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeV2Json(snapshot: LedgerBackupSnapshot): String = json.encodeToString(snapshot)

    fun decodeJsonAuto(
        rawJson: String,
        defaultAccountId: String = "acc_wechat",
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): LedgerBackupSnapshot {
        val root = json.parseToJsonElement(rawJson) as? JsonObject
            ?: throw IllegalArgumentException("Backup JSON root must be an object")

        val formatVer = root["formatVersion"]?.jsonPrimitive?.intOrNull
        if (formatVer != null && formatVer >= 2) {
            return json.decodeFromString<LedgerBackupSnapshot>(rawJson)
        }

        val v1 = json.decodeFromString<LegacyV1Snapshot>(rawJson)
        return upgradeV1Snapshot(v1, defaultAccountId, timeZone)
    }

    fun encodeEncrypted(snapshot: LedgerBackupSnapshot, passphrase: String): String {
        val plaintext = encodeV2Json(snapshot)
        val enc = PlatformCrypto.aesGcmEncryptWithPassphrase(plaintext, passphrase)
        val envelope = EncryptedMigrationEnvelope(
            iterations = enc.iterations,
            salt = enc.saltBase64,
            iv = enc.ivBase64,
            ciphertext = enc.cipherTextBase64
        )
        return json.encodeToString(envelope)
    }

    fun decodeEncrypted(encryptedJson: String, passphrase: String): LedgerBackupSnapshot {
        val env = json.decodeFromString<EncryptedMigrationEnvelope>(encryptedJson)
        require(env.magic == "LLENC1") { "Unsupported encrypted envelope magic: ${env.magic}" }
        val plaintext = PlatformCrypto.aesGcmDecryptWithPassphrase(
            EncryptedPayload(
                saltBase64 = env.salt,
                ivBase64 = env.iv,
                cipherTextBase64 = env.ciphertext,
                iterations = env.iterations
            ),
            passphrase
        )
        return decodeJsonAuto(plaintext)
    }

    private fun upgradeV1Snapshot(
        v1: LegacyV1Snapshot,
        defaultAccountId: String,
        tz: TimeZone
    ): LedgerBackupSnapshot {
        val categories = v1.categories.mapIndexed { idx, c ->
            BackupCategory(
                id = c.id,
                name = c.name,
                icon = c.icon,
                colorHex = c.color,
                txType = TxType.fromWire(c.type).wire,
                sortOrder = idx,
                isSystem = true
            )
        }

        val rules = v1.rules.mapIndexed { idx, r ->
            BackupRule(
                id = r.id,
                name = r.name,
                priority = idx + 1,
                enabled = r.enabled,
                matchField = RuleMatchField.fromWire(r.matchField).wire,
                matchType = RuleMatchType.fromWire(r.matchType).wire,
                pattern = r.pattern,
                minAmountCents = r.minAmount.takeIf { it.isNotBlank() }?.let { MoneyCents.parseToCents(it) },
                maxAmountCents = r.maxAmount.takeIf { it.isNotBlank() }?.let { MoneyCents.parseToCents(it) },
                targetCategoryId = r.targetCategoryId,
                setIncludeInStats = r.setIncludeInStats,
                customNote = r.customNote
            )
        }

        val txs = v1.transactions.map { t ->
            val txType = TxType.fromWire(t.type)
            val amountCents = MoneyCents.fromDoubleRounded(t.amount)
            val merchantNorm = MerchantNormalizer.normalize(t.merchant)
            val parts = t.date.split("-")
            val y = parts.getOrNull(0)?.toIntOrNull() ?: 2026
            val m = parts.getOrNull(1)?.toIntOrNull() ?: 1
            val d = parts.getOrNull(2)?.toIntOrNull() ?: 1
            val tParts = t.time.split(":")
            val hh = tParts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 12
            val mm = tParts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
            val epochMs = runCatching {
                LocalDateTime(y, m, d, hh, mm, 0, 0).toInstant(tz).toEpochMilliseconds()
            }.getOrDefault(0L)

            val dateStr = "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
            val monthStr = dateStr.substring(0, 7)
            val timeStr = "${hh.toString().padStart(2, '0')}:${mm.toString().padStart(2, '0')}"
            val hash = DedupEngine.computeExactHash(dateStr, timeStr, txType, amountCents, merchantNorm)

            val accountId = when (t.source) {
                "alipay_csv" -> "acc_alipay"
                else -> defaultAccountId
            }

            BackupTransaction(
                id = t.id,
                occurredAtEpochMs = epochMs,
                occurredDate = dateStr,
                occurredMonth = monthStr,
                occurredTime = timeStr,
                txType = txType.wire,
                amountCents = amountCents,
                accountId = accountId,
                categoryId = t.categoryId,
                merchantRaw = t.merchant,
                merchantNorm = merchantNorm,
                note = t.note,
                includeInStats = t.includeInStats,
                source = TxSource.fromWire(t.source).wire,
                matchedBy = if (!t.matchedRule.isNullOrBlank()) "rule:${t.matchedRule}" else "manual",
                dedupHash = hash,
                createdAtEpochMs = epochMs,
                updatedAtEpochMs = epochMs
            )
        }

        val defaultAccounts = listOf(
            BackupAccount(id = "acc_wechat", name = "微信零钱", accountType = AccountType.WECHAT.wire, isDefault = true),
            BackupAccount(id = "acc_alipay", name = "支付宝", accountType = AccountType.ALIPAY.wire),
            BackupAccount(id = "acc_cmb_credit", name = "招行信用卡", accountType = AccountType.CREDIT_CARD.wire, billingDay = 5, dueDay = 23)
        )

        return LedgerBackupSnapshot(
            formatVersion = 2,
            accounts = defaultAccounts,
            categories = categories,
            rules = rules,
            transactions = txs
        )
    }

    fun Account.toBackup() = BackupAccount(
        id, name, accountType.wire, currency, initialBalanceCents, currentBalanceCents,
        billingDay, dueDay, isDefault, includeInNetWorth, archived, createdAtEpochMs, updatedAtEpochMs
    )

    fun BackupAccount.toDomain() = Account(
        id, name, AccountType.fromWire(accountType), currency, initialBalanceCents, currentBalanceCents,
        billingDay, dueDay, isDefault, includeInNetWorth, archived, createdAtEpochMs, updatedAtEpochMs
    )

    fun Category.toBackup() = BackupCategory(
        id, parentId, name, icon, colorHex, txType.wire, sortOrder, isSystem
    )

    fun BackupCategory.toDomain() = Category(
        id, parentId, name, icon, colorHex, TxType.fromWire(txType), sortOrder, isSystem
    )

    fun Rule.toBackup() = BackupRule(
        id, name, priority, enabled, matchField.wire, matchType.wire, pattern,
        minAmountCents, maxAmountCents, timeSlot?.wire, targetCategoryId, targetAccountId,
        setIncludeInStats, customNote
    )

    fun BackupRule.toDomain() = Rule(
        id, name, priority, enabled, RuleMatchField.fromWire(matchField), RuleMatchType.fromWire(matchType),
        pattern, minAmountCents, maxAmountCents, timeSlot?.let { TimeSlot.fromWire(it) },
        targetCategoryId, targetAccountId, setIncludeInStats, customNote
    )

    fun MemoryProfile.toBackup() = BackupMemoryProfile(
        id, memoryScope.wire, matchKey, amountBucket.wire, timeSlot.wire,
        preferredAccountId, preferredCategoryId, preferredTxType?.wire,
        preferredIncludeInStats, preferredNote, hitCount, decayScore, isPinned, lastUsedEpochMs
    )

    fun BackupMemoryProfile.toDomain() = MemoryProfile(
        id, MemoryScope.fromWire(memoryScope), matchKey, AmountBucket.fromWire(amountBucket),
        TimeSlot.fromWire(timeSlot), preferredAccountId, preferredCategoryId,
        preferredTxType?.let { TxType.fromWire(it) }, preferredIncludeInStats, preferredNote,
        hitCount, decayScore, isPinned, lastUsedEpochMs
    )

    fun ImportBatch.toBackup() = BackupImportBatch(
        id, sourceType, agentName, totalCount, importedCount, duplicateCount, skippedCount, status.wire, createdAtEpochMs
    )

    fun BackupImportBatch.toDomain() = ImportBatch(
        id, sourceType, agentName, totalCount, importedCount, duplicateCount, skippedCount,
        BatchStatus.fromWire(status), createdAtEpochMs
    )

    fun Transaction.toBackup() = BackupTransaction(
        id, occurredAtEpochMs, occurredDate, occurredMonth, occurredTime, txType.wire, amountCents,
        currency, accountId, toAccountId, categoryId, merchantRaw, merchantNorm, note, includeInStats,
        source.wire, importBatchId, matchedBy, confidenceScore, dedupHash, rawPayload,
        deletedAtEpochMs, createdAtEpochMs, updatedAtEpochMs
    )

    fun BackupTransaction.toDomain() = Transaction(
        id, occurredAtEpochMs, occurredDate, occurredMonth, occurredTime, TxType.fromWire(txType), amountCents,
        currency, accountId, toAccountId, categoryId, merchantRaw, merchantNorm, note, includeInStats,
        TxSource.fromWire(source), importBatchId, matchedBy, confidenceScore, dedupHash, rawPayload,
        deletedAtEpochMs, createdAtEpochMs, updatedAtEpochMs
    )
}
