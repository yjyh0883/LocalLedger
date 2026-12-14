package com.localledger.data.db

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

fun AccountEntity.toDomain(): Account = Account(
    id = id,
    name = name,
    accountType = AccountType.fromWire(accountType),
    currency = currency,
    initialBalanceCents = initialBalanceCents,
    currentBalanceCents = currentBalanceCents,
    billingDay = billingDay,
    dueDay = dueDay,
    isDefault = isDefault == 1,
    includeInNetWorth = includeInNetWorth == 1,
    archived = archived == 1,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun Account.toEntity(): AccountEntity = AccountEntity(
    id = id,
    name = name,
    accountType = accountType.wire,
    currency = currency,
    initialBalanceCents = initialBalanceCents,
    currentBalanceCents = currentBalanceCents,
    billingDay = billingDay,
    dueDay = dueDay,
    isDefault = if (isDefault) 1 else 0,
    includeInNetWorth = if (includeInNetWorth) 1 else 0,
    archived = if (archived) 1 else 0,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    parentId = parentId,
    name = name,
    icon = icon,
    colorHex = colorHex,
    txType = TxType.fromWire(txType),
    sortOrder = sortOrder,
    isSystem = isSystem == 1
)

fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    parentId = parentId,
    name = name,
    icon = icon,
    colorHex = colorHex,
    txType = txType.wire,
    sortOrder = sortOrder,
    isSystem = if (isSystem) 1 else 0
)

fun ImportBatchEntity.toDomain(): ImportBatch = ImportBatch(
    id = id,
    sourceType = sourceType,
    agentName = agentName,
    totalCount = totalCount,
    importedCount = importedCount,
    duplicateCount = duplicateCount,
    skippedCount = skippedCount,
    status = BatchStatus.fromWire(status),
    createdAtEpochMs = createdAtEpochMs
)

fun ImportBatch.toEntity(): ImportBatchEntity = ImportBatchEntity(
    id = id,
    sourceType = sourceType,
    agentName = agentName,
    totalCount = totalCount,
    importedCount = importedCount,
    duplicateCount = duplicateCount,
    skippedCount = skippedCount,
    status = status.wire,
    createdAtEpochMs = createdAtEpochMs
)

fun TransactionEntity.toDomain(): Transaction = Transaction(
    id = id,
    occurredAtEpochMs = occurredAtEpochMs,
    occurredDate = occurredDate,
    occurredMonth = occurredMonth,
    occurredTime = occurredTime,
    txType = TxType.fromWire(txType),
    amountCents = amountCents,
    currency = currency,
    accountId = accountId,
    toAccountId = toAccountId,
    categoryId = categoryId,
    merchantRaw = merchantRaw,
    merchantNorm = merchantNorm,
    note = note,
    includeInStats = includeInStats == 1,
    source = TxSource.fromWire(source),
    importBatchId = importBatchId,
    matchedBy = matchedBy,
    confidenceScore = confidenceScore,
    dedupHash = dedupHash,
    rawPayload = rawPayload,
    deletedAtEpochMs = deletedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun Transaction.toEntity(): TransactionEntity = TransactionEntity(
    id = id,
    occurredAtEpochMs = occurredAtEpochMs,
    occurredDate = occurredDate,
    occurredMonth = occurredMonth,
    occurredTime = occurredTime,
    txType = txType.wire,
    amountCents = amountCents,
    currency = currency,
    accountId = accountId,
    toAccountId = toAccountId,
    categoryId = categoryId,
    merchantRaw = merchantRaw,
    merchantNorm = merchantNorm,
    note = note,
    includeInStats = if (includeInStats) 1 else 0,
    source = source.wire,
    importBatchId = importBatchId,
    matchedBy = matchedBy,
    confidenceScore = confidenceScore,
    dedupHash = dedupHash,
    rawPayload = rawPayload,
    deletedAtEpochMs = deletedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun RuleEntity.toDomain(): Rule = Rule(
    id = id,
    name = name,
    priority = priority,
    enabled = enabled == 1,
    matchField = RuleMatchField.fromWire(matchField),
    matchType = RuleMatchType.fromWire(matchType),
    pattern = pattern,
    minAmountCents = minAmountCents,
    maxAmountCents = maxAmountCents,
    timeSlot = timeSlot?.let { TimeSlot.fromWire(it) },
    targetCategoryId = targetCategoryId,
    targetAccountId = targetAccountId,
    setIncludeInStats = setIncludeInStats == 1,
    customNote = customNote
)

fun Rule.toEntity(): RuleEntity = RuleEntity(
    id = id,
    name = name,
    priority = priority,
    enabled = if (enabled) 1 else 0,
    matchField = matchField.wire,
    matchType = matchType.wire,
    pattern = pattern,
    minAmountCents = minAmountCents,
    maxAmountCents = maxAmountCents,
    timeSlot = timeSlot?.wire,
    targetCategoryId = targetCategoryId,
    targetAccountId = targetAccountId,
    setIncludeInStats = if (setIncludeInStats) 1 else 0,
    customNote = customNote
)

fun MemoryProfileEntity.toDomain(): MemoryProfile = MemoryProfile(
    id = id,
    memoryScope = MemoryScope.fromWire(memoryScope),
    matchKey = matchKey,
    amountBucket = AmountBucket.fromWire(amountBucket),
    timeSlot = TimeSlot.fromWire(timeSlot),
    preferredAccountId = preferredAccountId,
    preferredCategoryId = preferredCategoryId,
    preferredTxType = preferredTxType?.let { TxType.fromWire(it) },
    preferredIncludeInStats = preferredIncludeInStats?.let { it == 1 },
    preferredNote = preferredNote,
    hitCount = hitCount,
    decayScore = decayScore,
    isPinned = isPinned == 1,
    lastUsedEpochMs = lastUsedEpochMs
)

fun MemoryProfile.toEntity(): MemoryProfileEntity = MemoryProfileEntity(
    id = id,
    memoryScope = memoryScope.wire,
    matchKey = matchKey,
    amountBucket = amountBucket.wire,
    timeSlot = timeSlot.wire,
    preferredAccountId = preferredAccountId,
    preferredCategoryId = preferredCategoryId,
    preferredTxType = preferredTxType?.wire,
    preferredIncludeInStats = preferredIncludeInStats?.let { if (it) 1 else 0 },
    preferredNote = preferredNote,
    hitCount = hitCount,
    decayScore = decayScore,
    isPinned = if (isPinned) 1 else 0,
    lastUsedEpochMs = lastUsedEpochMs
)
