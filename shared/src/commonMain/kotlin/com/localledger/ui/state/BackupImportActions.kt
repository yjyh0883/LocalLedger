package com.localledger.ui.state

import com.localledger.data.backup.MigrationCodec
import com.localledger.data.db.LedgerRepository
import com.localledger.platform.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

internal class BackupImportActions(
    private val repository: LedgerRepository,
    private val bridge: PlatformBridge,
    private val scope: CoroutineScope,
    private val timeZone: TimeZone,
    private val filterState: MutableStateFlow<FilterSnapshot>,
    private val nowEpochMs: () -> Long,
    private val todayDateString: () -> String,
    private val showToast: (text: String) -> Unit
) {
    fun exportPlainJson() {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val snapshot = repository.exportBackupSnapshot(nowEpochMs())
            val json = MigrationCodec.encodeV2Json(snapshot)
            val date = todayDateString()
            filterState.update { it.copy(isBusy = false) }
            bridge.exportFile("LocalLedger_${date}.lledger.json", "application/json", json) { res ->
                res.onSuccess { showToast("已导出明文迁移包：$it") }
                    .onFailure { showToast("导出取消或失败：${it.message}") }
            }
        }
    }

    fun exportEncryptedBackup(passphrase: String) {
        if (passphrase.length < 4) {
            showToast("加密口令至少需要 4 位")
            return
        }
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val resText = runCatching {
                val snapshot = repository.exportBackupSnapshot(nowEpochMs())
                MigrationCodec.encodeEncrypted(snapshot, passphrase)
            }
            filterState.update { it.copy(isBusy = false) }
            resText.onSuccess { enc ->
                val date = todayDateString()
                bridge.exportFile("LocalLedger_${date}.lledger.enc", "application/octet-stream", enc) { res ->
                    res.onSuccess { showToast("已导出 AES-256 加密包：$it") }
                        .onFailure { showToast("导出取消或失败：${it.message}") }
                }
            }.onFailure { err ->
                showToast("加密导出失败：${err.message}")
            }
        }
    }

    fun exportCsv() {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val csv = repository.exportCsvText()
            val date = todayDateString()
            filterState.update { it.copy(isBusy = false) }
            bridge.exportFile("LocalLedger_${date}.csv", "text/csv", csv) { res ->
                res.onSuccess { showToast("已导出 CSV：$it") }
                    .onFailure { showToast("导出取消或失败：${it.message}") }
            }
        }
    }

    fun importCsvViaPicker() {
        bridge.importFile(listOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")) { res ->
            res.onSuccess { (_, content) -> importCsvRawText(content) }
                .onFailure { showToast("读取 CSV 失败：${it.message}") }
        }
    }

    fun importCsvRawText(csvText: String) {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val summary = runCatching { repository.importCsvContent(csvText, nowEpochMs(), timeZone) }
            filterState.update { it.copy(isBusy = false) }
            summary.onSuccess { s ->
                showToast("CSV 导入完成：新增 ${s.imported} 笔，去重跳过 ${s.duplicates} 笔")
            }.onFailure { err ->
                showToast("CSV 解析失败：${err.message}")
            }
        }
    }

    fun importPlainJsonViaPicker(replaceExisting: Boolean) {
        bridge.importFile(listOf("application/json", "text/plain", "*/*")) { res ->
            res.onSuccess { (_, content) -> importPlainJsonRawText(content, replaceExisting) }
                .onFailure { showToast("读取 JSON 失败：${it.message}") }
        }
    }

    fun importPlainJsonRawText(rawJson: String, replaceExisting: Boolean) {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val result = runCatching {
                val snapshot = MigrationCodec.decodeJsonAuto(rawJson, timeZone = timeZone)
                repository.restoreBackupSnapshot(snapshot, replaceExisting, nowEpochMs())
            }
            filterState.update { it.copy(isBusy = false) }
            result.onSuccess { s ->
                val modeText = if (s.replacedAll) "覆盖恢复" else "去重合并"
                showToast("${modeText}成功：导入 ${s.importedTransactions} 笔（跳过重复 ${s.skippedDuplicates} 笔）")
            }.onFailure { err ->
                showToast("JSON 迁移包解析失败：${err.message}")
            }
        }
    }

    fun importEncryptedViaPicker(passphrase: String, replaceExisting: Boolean) {
        if (passphrase.isEmpty()) {
            showToast("请输入解密口令")
            return
        }
        bridge.importFile(listOf("application/octet-stream", "application/json", "*/*")) { res ->
            res.onSuccess { (_, content) ->
                importEncryptedRawText(content, passphrase, replaceExisting)
            }.onFailure { showToast("读取加密包失败：${it.message}") }
        }
    }

    fun importEncryptedRawText(encryptedJson: String, passphrase: String, replaceExisting: Boolean) {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val result = runCatching {
                val snapshot = MigrationCodec.decodeEncrypted(encryptedJson, passphrase)
                repository.restoreBackupSnapshot(snapshot, replaceExisting, nowEpochMs())
            }
            filterState.update { it.copy(isBusy = false) }
            result.onSuccess { s ->
                val modeText = if (s.replacedAll) "覆盖恢复" else "去重合并"
                showToast("解密${modeText}成功：导入 ${s.importedTransactions} 笔")
            }.onFailure {
                showToast("解密失败：口令错误或文件已损坏")
            }
        }
    }

    fun rollbackImportBatch(batchId: String) {
        scope.launch {
            val count = repository.rollbackImportBatch(batchId, nowEpochMs())
            showToast("已整批撤销并回滚 $count 笔账单及余额")
        }
    }
}
