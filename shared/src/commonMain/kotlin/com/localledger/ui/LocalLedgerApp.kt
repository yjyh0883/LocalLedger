package com.localledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.Account
import com.localledger.domain.model.Rule
import com.localledger.domain.model.Transaction
import com.localledger.ui.modals.AccountFormDialog
import com.localledger.ui.modals.AgentBatchReviewModal
import com.localledger.ui.modals.CategoryFormDialog
import com.localledger.ui.modals.ClipboardSniffDialog
import com.localledger.ui.modals.PassphraseDialog
import com.localledger.ui.modals.PasteJsonImportDialog
import com.localledger.ui.modals.RuleFormDialog
import com.localledger.ui.modals.TxFormSheet
import com.localledger.ui.modals.VoiceSheet
import com.localledger.ui.screens.AnalyticsScreen
import com.localledger.ui.screens.DataScreen
import com.localledger.ui.screens.DetailsScreen
import com.localledger.ui.screens.SmartScreen
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerTab
import com.localledger.ui.theme.LedgerColors
import com.localledger.ui.theme.LocalLedgerTheme

private data class QuickRulePrompt(
    val merchant: String,
    val categoryId: String,
    val accountId: String
)

@Composable
fun LocalLedgerApp(controller: LedgerController) {
    val state by controller.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var showTxSheet by remember { mutableStateOf(false) }
    var editingTx by remember { mutableStateOf<Transaction?>(null) }
    var showVoiceSheet by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<Rule?>(null) }
    var showRuleDialog by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<Account?>(null) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var passphraseDialogMode by remember { mutableStateOf<Boolean?>(null) } // true=export, false=import
    var showPasteJsonDialog by remember { mutableStateOf(false) }
    var quickRulePrompt by remember { mutableStateOf<QuickRulePrompt?>(null) }

    LaunchedEffect(state.toast?.id) {
        val t = state.toast ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = t.text,
            actionLabel = t.actionLabel,
            duration = if (t.actionLabel != null) SnackbarDuration.Short else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            t.onAction?.invoke()
        }
        controller.dismissToast()
    }

    LocalLedgerTheme {
        if (state.isLocked) {
            BiometricLockOverlay(onUnlock = { controller.requestBiometricUnlock() })
            return@LocalLedgerTheme
        }

        Scaffold(
            containerColor = LedgerColors.CanvasBg,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                NavigationBar(containerColor = Color.White) {
                    LedgerTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            LedgerTab.DETAILS -> Icons.AutoMirrored.Filled.List
                            LedgerTab.ANALYTICS -> Icons.Filled.Info
                            LedgerTab.SMART -> Icons.Filled.Star
                            LedgerTab.DATA -> Icons.Filled.Settings
                        }
                        NavigationBarItem(
                            selected = state.selectedTab == tab,
                            onClick = { controller.selectTab(tab) },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = LedgerColors.Emerald600,
                                selectedTextColor = LedgerColors.Emerald600,
                                indicatorColor = LedgerColors.Emerald50,
                                unselectedIconColor = LedgerColors.TextSecondary,
                                unselectedTextColor = LedgerColors.TextSecondary
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (state.selectedTab) {
                    LedgerTab.DETAILS -> DetailsScreen(
                        state = state,
                        controller = controller,
                        onOpenManualModal = { tx ->
                            editingTx = tx
                            showTxSheet = true
                        },
                        onOpenVoiceModal = {
                            showVoiceSheet = true
                        }
                    )

                    LedgerTab.ANALYTICS -> AnalyticsScreen(
                        state = state,
                        controller = controller,
                        onOpenTx = { tx ->
                            editingTx = tx
                            showTxSheet = true
                        }
                    )

                    LedgerTab.SMART -> SmartScreen(
                        state = state,
                        controller = controller,
                        onOpenRuleForm = { rule ->
                            editingRule = rule
                            showRuleDialog = true
                        },
                        onOpenAccountForm = { acc ->
                            editingAccount = acc
                            showAccountDialog = true
                        },
                        onOpenCategoryForm = { showCategoryDialog = true }
                    )

                    LedgerTab.DATA -> DataScreen(
                        state = state,
                        controller = controller,
                        onRequestExportEncrypted = { passphraseDialogMode = true },
                        onRequestImportEncrypted = { passphraseDialogMode = false },
                        onRequestPasteJson = { showPasteJsonDialog = true }
                    )
                }
            }
        }

        if (showTxSheet) {
            TxFormSheet(
                existing = editingTx,
                state = state,
                controller = controller,
                onDismiss = {
                    showTxSheet = false
                    editingTx = null
                },
                onCategoryChangedPrompt = { merchant, newCategoryId, accountId ->
                    quickRulePrompt = QuickRulePrompt(merchant, newCategoryId, accountId)
                }
            )
        }

        if (showVoiceSheet) {
            VoiceSheet(
                state = state,
                controller = controller,
                onDismiss = { showVoiceSheet = false }
            )
        }

        if (showRuleDialog) {
            RuleFormDialog(
                existing = editingRule,
                categories = state.categories,
                accounts = state.activeAccounts,
                onDismiss = {
                    showRuleDialog = false
                    editingRule = null
                },
                onSave = { controller.saveRule(it) }
            )
        }

        if (showAccountDialog) {
            AccountFormDialog(
                existing = editingAccount,
                onDismiss = {
                    showAccountDialog = false
                    editingAccount = null
                },
                onSave = { controller.saveAccount(it) },
                onToggleArchive = { acc -> controller.setAccountArchived(acc.id, !acc.archived) }
            )
        }

        if (showCategoryDialog) {
            CategoryFormDialog(
                onDismiss = { showCategoryDialog = false },
                onSave = { name, icon, colorHex, txType ->
                    controller.saveCategory(name, icon, colorHex, txType)
                }
            )
        }

        passphraseDialogMode?.let { isExport ->
            PassphraseDialog(
                isExport = isExport,
                onDismiss = { passphraseDialogMode = null },
                onConfirm = { pass, replace ->
                    if (isExport) {
                        controller.exportEncryptedBackup(pass)
                    } else {
                        controller.importEncryptedViaPicker(pass, replace)
                    }
                }
            )
        }

        if (showPasteJsonDialog) {
            PasteJsonImportDialog(
                onDismiss = { showPasteJsonDialog = false },
                onImport = { raw, replace ->
                    controller.importPlainJsonRawText(raw, replace)
                }
            )
        }

        quickRulePrompt?.let { prompt ->
            AlertDialog(
                onDismissRequest = { quickRulePrompt = null },
                title = { Text("一键创建自动规则？", fontWeight = FontWeight.Bold) },
                text = {
                    Text("已将「${prompt.merchant}」调整为新分类，是否同时创建包含该商户关键词的自动分类规则？")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            controller.createQuickRuleForMerchant(prompt.merchant, prompt.categoryId, prompt.accountId)
                            quickRulePrompt = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
                    ) {
                        Text("创建规则")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { quickRulePrompt = null }) { Text("暂不需要") }
                }
            )
        }

        state.clipboardSniffResult?.let { detected ->
            ClipboardSniffDialog(
                detected = detected,
                onDismiss = { controller.agentImport.dismissClipboardSniff() },
                onConfirm = { controller.agentImport.importFromClipboardSniff() }
            )
        }

        state.agentReviewSession?.let { session ->
            AgentBatchReviewModal(
                session = session,
                state = state,
                controller = controller,
                onDismiss = { controller.agentImport.dismissReview() }
            )
        }
    }
}

@Composable
private fun BiometricLockOverlay(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) {
        onUnlock()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LedgerColors.CanvasBg)
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(LedgerColors.Emerald50, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "已锁定",
                tint = LedgerColors.Emerald600,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("简账 · LocalLedger 已锁定", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("请使用指纹、面容或锁屏凭据解锁查看账本", fontSize = 13.sp, color = LedgerColors.TextSecondary)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onUnlock,
            colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
        ) {
            Text("点击解锁", fontWeight = FontWeight.Bold)
        }
    }
}
