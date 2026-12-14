package com.localledger

import com.localledger.data.backup.BackupAccount
import com.localledger.data.backup.BackupTransaction
import com.localledger.data.backup.LedgerBackupSnapshot
import com.localledger.data.backup.MigrationCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse

class EncryptedMigrationCodecTest {

    @Test
    fun encryptedBackupRoundTripAndWrongPassphraseRejection() {
        val snapshot = LedgerBackupSnapshot(
            formatVersion = 2,
            exportedAtEpochMs = 1_765_683_060_000L,
            accounts = listOf(
                BackupAccount(id = "acc_wechat", name = "微信零钱", accountType = "wechat", currentBalanceCents = 12_345L)
            ),
            transactions = listOf(
                BackupTransaction(
                    id = "tx_1",
                    occurredAtEpochMs = 1_765_683_060_000L,
                    occurredDate = "2026-12-14",
                    occurredMonth = "2026-12",
                    occurredTime = "11:31",
                    txType = "expense",
                    amountCents = 1_550L,
                    accountId = "acc_wechat",
                    merchantRaw = "螺蛳粉"
                )
            )
        )

        val encrypted = MigrationCodec.encodeEncrypted(snapshot, passphrase = "MyStrongPassphrase!2026")
        assertFalse(encrypted.contains("螺蛳粉"))
        assertFalse(encrypted.contains("微信零钱"))

        val restored = MigrationCodec.decodeEncrypted(encrypted, passphrase = "MyStrongPassphrase!2026")
        assertEquals(snapshot, restored)

        // Wrong passphrase must fail AES-GCM authentication
        assertFails {
            MigrationCodec.decodeEncrypted(encrypted, passphrase = "WrongPassword")
        }

        // Tampered ciphertext must fail AES-GCM authentication
        val tampered = encrypted.replaceFirst("\"ciphertext\": \"", "\"ciphertext\": \"AA")
        assertFails {
            MigrationCodec.decodeEncrypted(tampered, passphrase = "MyStrongPassphrase!2026")
        }
    }
}
