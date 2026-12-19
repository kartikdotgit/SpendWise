package com.spendtrack.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup
import com.spendtrack.app.ui.components.ExpressiveScreenHeader
import com.spendtrack.app.ui.components.ExpressiveSelectionField
import com.spendtrack.app.ui.components.tabular
import com.spendtrack.app.ui.dashboard.CreditCardBillCalculator
import com.spendtrack.app.domain.formatMaskedMoney
import com.spendtrack.app.domain.formatPaiseInput
import com.spendtrack.app.domain.money
import com.spendtrack.app.domain.parsePaise
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.ledger.resolveBoundAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class CardPaymentMode { STATEMENT, FULL, CUSTOM }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CardPaymentScreen(
    accounts: List<AccountEntity>,
    transactions: List<TransactionEntity> = emptyList(),
    initialCardId: Long? = null,
    initialAmountPaise: Long? = null,
    onBack: () -> Unit,
    onPay: (Long, Long, Long) -> Unit,
    amountsHiddenOverride: Boolean? = null,
    onPayResult: (suspend (Long, Long, Long) -> Result<Unit>)? = null,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden
    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    val cards = accounts.filter { it.isCreditCard && it.balancePaise > 0 }
    val sources = accounts.filterNot { it.isCreditCard || it.isSliceAtom }
    val initialCard = remember(cards, initialCardId) {
        // Never silently substitute a different card when a specific card ID was requested.
        initialCardId ?: cards.firstOrNull()?.id
    }
    var selectedCardId by rememberSaveable(initialCardId) { mutableStateOf(initialCard) }
    var selectedSourceId by rememberSaveable(initialCardId) { mutableStateOf(sources.firstOrNull()?.id) }
    var cardMenu by remember { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }

    val cardBinding = resolveBoundAccount(cards, selectedCardId)
    val sourceBinding = resolveBoundAccount(sources, selectedSourceId)
    val card = cardBinding.selectedAccount
    val source = sourceBinding.selectedAccount
    val pendingBill = remember(card, transactions) {
        card?.let { CreditCardBillCalculator.calculatePendingBill(it, transactions) }
    }
    val statementAmountPaise = remember(pendingBill, card, initialCardId, initialAmountPaise) {
        val calculated = pendingBill?.statementAmountPaise
        val matchesRequestedCard = card != null && initialCardId != null && card.id == initialCardId
        if (calculated != null && calculated > 0L) calculated
        else if (matchesRequestedCard && initialAmountPaise != null && initialAmountPaise > 0L) initialAmountPaise
        else card?.balancePaise ?: 0L
    }
    val fullOutstandingPaise = card?.balancePaise ?: 0L

    var paymentMode by rememberSaveable(initialCardId) { mutableStateOf(CardPaymentMode.STATEMENT) }
    var customAmount by rememberSaveable(initialCardId) { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }

    var acknowledgedBalances by remember(initialCardId) {
        mutableStateOf(Triple(card?.id to statementAmountPaise, card?.balancePaise, source?.id to source?.balancePaise))
    }
    val currentBalances = Triple(card?.id to statementAmountPaise, card?.balancePaise, source?.id to source?.balancePaise)
    val balanceOrAccountChanges = buildList {
        if (cardBinding.wasSelectedAccountRemoved) add("Selected credit card is no longer available.")
        if (sourceBinding.wasSelectedAccountRemoved) add("Selected source account is no longer available.")
        if (!cardBinding.wasSelectedAccountRemoved &&
            acknowledgedBalances.first.first == card?.id &&
            card != null &&
            (acknowledgedBalances.first.second != statementAmountPaise || acknowledgedBalances.second != card.balancePaise)
        ) {
            add("Credit card statement or total balance changed.")
        }
        if (!sourceBinding.wasSelectedAccountRemoved &&
            acknowledgedBalances.third.first == source?.id &&
            source != null &&
            acknowledgedBalances.third.second != source.balancePaise
        ) {
            add("Source account balance changed.")
        }
    }
    val requiresReReview = balanceOrAccountChanges.isNotEmpty()
    LaunchedEffect(cards.isNotEmpty(), sources.isNotEmpty()) {
        if (initialCardId == null && selectedCardId == null && !cardBinding.wasSelectedAccountRemoved && cards.isNotEmpty()) {
            val nextCard = cards.first()
            selectedCardId = nextCard.id
            val nextBill = CreditCardBillCalculator.calculatePendingBill(nextCard, transactions)
            val nextStmt = nextBill?.statementAmountPaise?.takeIf { it > 0L } ?: nextCard.balancePaise
            acknowledgedBalances = acknowledgedBalances.copy(
                first = nextCard.id to nextStmt,
                second = nextCard.balancePaise,
            )
        }
        if (selectedSourceId == null && !sourceBinding.wasSelectedAccountRemoved && sources.isNotEmpty()) {
            val nextSrc = sources.first()
            selectedSourceId = nextSrc.id
            acknowledgedBalances = acknowledgedBalances.copy(third = nextSrc.id to nextSrc.balancePaise)
        }
    }

    val amountPaise = when (paymentMode) {
        CardPaymentMode.STATEMENT -> statementAmountPaise
        CardPaymentMode.FULL -> fullOutstandingPaise
        CardPaymentMode.CUSTOM -> parsePaise(customAmount) ?: 0L
    }

    val availableModes = if (fullOutstandingPaise > statementAmountPaise && statementAmountPaise > 0L) {
        listOf(CardPaymentMode.STATEMENT, CardPaymentMode.FULL, CardPaymentMode.CUSTOM)
    } else {
        listOf(CardPaymentMode.STATEMENT, CardPaymentMode.CUSTOM)
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 16.dp)
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            ExpressiveScreenHeader(
                title = "Pay Card Bill",
                subtitle = card?.name,
                onBack = onBack
            )

            // Card selector
            Box(Modifier.fillMaxWidth()) {
                ExpressiveSelectionField(
                    label = "Credit card",
                    value = card?.name ?: "No card due",
                    supportingText = card?.let { "Statement: ${formatMaskedMoney(statementAmountPaise, amountsHidden)}" },
                    leadingIcon = Icons.Default.Payments,
                    leadingTint = MaterialTheme.colorScheme.error,
                    expanded = cardMenu,
                    onClick = { if (cards.isNotEmpty()) cardMenu = true }
                )
                DropdownMenu(cardMenu, { cardMenu = false }) {
                    cards.forEachIndexed { index, item ->
                        val itemBill = CreditCardBillCalculator.calculatePendingBill(item, transactions)
                        val billAmt = itemBill?.statementAmountPaise ?: item.balancePaise
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(item.name, fontWeight = FontWeight.Medium)
                                    Text(
                                        "Statement: ${formatMaskedMoney(billAmt, amountsHidden)} · Total: ${formatMaskedMoney(item.balancePaise, amountsHidden)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            onClick = {
                                haptics.selection()
                                selectedCardId = item.id
                                submitError = null
                                val itemBillAmt = itemBill?.statementAmountPaise ?: item.balancePaise
                                acknowledgedBalances = acknowledgedBalances.copy(
                                    first = item.id to itemBillAmt,
                                    second = item.balancePaise,
                                )
                                cardMenu = false
                            }
                        )
                    }
                }
            }

            // Pay From Source Account
            Box(Modifier.fillMaxWidth()) {
                ExpressiveSelectionField(
                    label = "Pay from",
                    value = source?.name ?: "No account",
                    supportingText = source?.let { "Available: ${formatMaskedMoney(it.balancePaise, amountsHidden)}" },
                    leadingIcon = Icons.Rounded.AccountBalance,
                    leadingTint = MaterialTheme.colorScheme.primary,
                    expanded = sourceMenu,
                    onClick = { if (sources.isNotEmpty()) sourceMenu = true }
                )
                DropdownMenu(sourceMenu, { sourceMenu = false }) {
                    sources.forEachIndexed { index, item ->
                        DropdownMenuItem(
                            text = {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(item.name)
                                    Text(formatMaskedMoney(item.balancePaise, amountsHidden), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            onClick = {
                                haptics.selection()
                                selectedSourceId = item.id
                                submitError = null
                                acknowledgedBalances = acknowledgedBalances.copy(
                                    third = item.id to item.balancePaise,
                                )
                                sourceMenu = false
                            }
                        )
                    }
                }
            }

            // Amount options
            ExpressiveConnectedButtonGroup(
                options = availableModes,
                selected = paymentMode,
                onSelect = { paymentMode = it },
                label = {
                    when (it) {
                        CardPaymentMode.STATEMENT -> "Statement"
                        CardPaymentMode.FULL -> "Full balance"
                        CardPaymentMode.CUSTOM -> "Custom"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            // Amount details card
            val reducedMotion = rememberReducedMotionEnabled()
            Column(Modifier.fillMaxWidth().animateContentSize(SpendTrackMotion.sizeSpec(reducedMotion))) {
                when (paymentMode) {
                    CardPaymentMode.STATEMENT -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Statement Bill Amount",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    formatMaskedMoney(statementAmountPaise, amountsHidden),
                                    style = MaterialTheme.typography.headlineMedium.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                if (fullOutstandingPaise > statementAmountPaise) {
                                    val unbilled = fullOutstandingPaise - statementAmountPaise
                                    Text(
                                        "Total card balance: ${formatMaskedMoney(fullOutstandingPaise, amountsHidden)} (${formatMaskedMoney(unbilled, amountsHidden)} unbilled post-statement charges)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    CardPaymentMode.FULL -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Full Outstanding Balance",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    formatMaskedMoney(fullOutstandingPaise, amountsHidden),
                                    style = MaterialTheme.typography.headlineMedium.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Includes all posted transactions to date",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    CardPaymentMode.CUSTOM -> {
                        OutlinedTextField(
                            value = customAmount,
                            onValueChange = { customAmount = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Payment amount (₹)") },
                            placeholder = { Text(if (amountsHidden) "Enter amount" else formatPaiseInput(statementAmountPaise)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium
                        )
                    }
                }
            }
        }

        // Re-review or error notice if card/source account state changed externally or save failed
        if (requiresReReview) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("CardPaymentReReviewBanner"),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = balanceOrAccountChanges.joinToString(" "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    if (!cardBinding.wasSelectedAccountRemoved && !sourceBinding.wasSelectedAccountRemoved) {
                        OutlinedButton(
                            onClick = {
                                acknowledgedBalances = currentBalances
                                submitError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Review Updated Details")
                        }
                    }
                }
            }
        }
        submitError?.let { msg ->
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("CardPaymentErrorBanner"),
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Docked Action Button at the bottom
        val payInteraction = remember { MutableInteractionSource() }
        val effectivePayResult: suspend (Long, Long, Long) -> Result<Unit> =
            onPayResult ?: { cId, sId, amt -> runCatching { onPay(cId, sId, amt) } }
        Button(
            onClick = {
                val targetCard = card ?: return@Button
                val targetSource = source ?: return@Button
                if (isSubmitting || requiresReReview) return@Button
                isSubmitting = true
                submitError = null
                haptics.confirm()
                coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    val result = try {
                        effectivePayResult(targetCard.id, targetSource.id, amountPaise)
                    } catch (c: CancellationException) {
                        if (currentCoroutineContext().isActive) {
                            Result.failure(IllegalStateException("Payment submission was interrupted. Review and retry.", c))
                        } else {
                            throw c
                        }
                    }
                    isSubmitting = false
                    result.onFailure { err ->
                        submitError = err.message ?: "Unable to submit card payment. Review and retry."
                    }
                }
            },
            enabled = !isSubmitting && !requiresReReview && card != null && source != null && amountPaise in 1..fullOutstandingPaise,
            shapes = ButtonDefaults.shapes(),
            interactionSource = payInteraction,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .pressScale(payInteraction),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            val payLabel = when {
                amountPaise <= 0 -> "Pay Bill"
                amountsHidden && paymentMode != CardPaymentMode.CUSTOM -> when (paymentMode) {
                    CardPaymentMode.STATEMENT -> "Pay Statement Bill"
                    CardPaymentMode.FULL -> "Pay Full Balance"
                    CardPaymentMode.CUSTOM -> "Pay ${money(amountPaise)}"
                }
                else -> "Pay ${money(amountPaise)}"
            }
            Text(
                payLabel,
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
