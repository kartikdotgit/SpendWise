package com.spendtrack.app.domain

import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType

internal sealed interface SettlementLinkPreview {
    data class Computed(
        val preEditSignedPaise: Long,
        val expectedIsIncome: Boolean,
        val preEditMagnitudePaise: Long,
        val postRemainingPaise: Long,
        val signedPostBalancePaise: Long,
        val exceedsPreEdit: Boolean,
        val excessPaise: Long,
        val directionMismatch: Boolean,
        val pairedRoundOffPaise: Long = 0L,
        val statusText: String,
        val warningText: String?,
    ) : SettlementLinkPreview

    data class Unavailable(val reason: String) : SettlementLinkPreview
}

internal object SettlementLinkPreviewCalculator {

    private fun OwedDirection.signed(amount: Long): Long? =
        if (this == OwedDirection.OWED_TO_ME) amount else checkedNegateOrNull(amount)

    fun calculate(
        tx: TransactionEntity?,
        isIncome: Boolean,
        paise: Long,
        amountsHidden: Boolean,
        linkedPerson: PersonEntity,
        allOwedEntries: List<OwedEntity>,
        linkedSettlementAllocations: List<SettlementAllocationEntity>,
        linkedSettlement: OwedEntity?,
        allSettlementAllocations: List<SettlementAllocationEntity> = emptyList(),
        allTransactions: List<TransactionEntity> = emptyList(),
        hasActiveDbLink: Boolean,
    ): SettlementLinkPreview {
        fun fmt(amount: Long): String =
            if (amountsHidden) HIDDEN_AMOUNT_MASK else formatIndianMoney(amount)

        if (paise < 0L) {
            return SettlementLinkPreview.Unavailable(
                "Settlement preview unavailable — review entered amount."
            )
        }

        val activeOwed = allOwedEntries.filter { it.deletedAt == null }
        val activeAllAlloc = allSettlementAllocations.filter { it.deletedAt == null }
        val activeTxs = allTransactions.filter { it.deletedAt == null }
        val personKey = linkedPerson.normalizedName

        val liveSummary = PersonalLedgerCalculator
            .forDisplay(activeOwed, activeAllAlloc, activeTxs)
            .firstOrNull { it.normalizedName == personKey }
        if (liveSummary?.needsReview == true) {
            return SettlementLinkPreview.Unavailable(
                "Settlement preview unavailable — ${linkedPerson.name}'s balances exceed supported limits and require review."
            )
        }
        val liveNetSigned = liveSummary?.netSignedPaise ?: 0L

        var preEditSigned = liveNetSigned
        var pairedWaiverMagnitude = 0L
        var pairedOverpayRoundOff = 0L

        if (hasActiveDbLink && tx != null && tx.id > 0L) {
            val activeTxAlloc = linkedSettlementAllocations.filter { it.deletedAt == null }
            val owedById = activeOwed.associateBy { it.id }

            var txAllocSigned = 0L
            for (alloc in activeTxAlloc) {
                if (alloc.appliedPaise <= 0L) {
                    return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — linked allocation has invalid amount."
                    )
                }
                val owedRow = owedById[alloc.owedId]
                    ?: return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — original obligation history is missing."
                    )
                if (PersonalLedgerCalculator.normalizePersonKey(owedRow.personName) != personKey) {
                    return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — linked obligations belong to a different counterparty."
                    )
                }
                val signedApplied = alloc.direction.signed(alloc.appliedPaise)
                    ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                txAllocSigned = checkedAddOrNull(txAllocSigned, signedApplied)
                    ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
            }

            val ownedRowsById = LinkedHashMap<Long, OwedEntity>()
            for (row in activeOwed) {
                if (row.linkedTransactionId == tx.id || (!tx.isShared && row.sourceTransactionId == tx.id)) {
                    ownedRowsById[row.id] = row
                }
            }
            if (linkedSettlement != null && linkedSettlement.deletedAt == null) {
                ownedRowsById.putIfAbsent(linkedSettlement.id, linkedSettlement)
            }
            val ownedRows = ownedRowsById.values.toList()

            var carryContributionToLive = 0L
            var legacyDeductionContributionToLive = 0L
            var origCarrySigned = 0L
            var hasLegacyDeduction = false

            for (row in ownedRows) {
                if (PersonalLedgerCalculator.normalizePersonKey(row.personName) != personKey) {
                    return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — linked entry belongs to a different counterparty."
                    )
                }
                if (row.amountPaise < 0L || row.repaidAmountPaise < 0L) {
                    return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — invalid obligation balance."
                    )
                }
                val totalCheck = checkedAddOrNull(row.amountPaise, row.repaidAmountPaise)
                    ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                if (row.originalAmountPaise != 0L && row.originalAmountPaise != totalCheck) {
                    return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — obligation totals are inconsistent."
                    )
                }
                val isPrincipalRow = PersonalLedgerCalculator.isPrincipal(row, tx)
                if (isPrincipalRow) {
                    val livePart = row.direction.signed(row.amountPaise)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    carryContributionToLive = checkedAddOrNull(carryContributionToLive, livePart)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    val origAmount = if (row.originalAmountPaise > 0L) row.originalAmountPaise else row.amountPaise
                    val origSigned = row.direction.signed(origAmount)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    origCarrySigned = checkedAddOrNull(origCarrySigned, origSigned)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                } else {
                    if (activeTxAlloc.isNotEmpty()) {
                        return SettlementLinkPreview.Unavailable(
                            "Settlement preview unavailable — conflicting legacy and allocation settlement links."
                        )
                    }
                    hasLegacyDeduction = true
                    val expectedDir = SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type)
                    if (row.amountPaise != tx.amountPaise || row.direction != expectedDir) {
                        return SettlementLinkPreview.Unavailable(
                            "Settlement preview unavailable — legacy link does not match payment."
                        )
                    }
                    val signedDed = row.direction.signed(row.amountPaise)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    val negDed = checkedNegateOrNull(signedDed)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    legacyDeductionContributionToLive = checkedAddOrNull(legacyDeductionContributionToLive, negDed)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                }
            }

            var pairedWaiverSigned = 0L
            val groupId = tx.settlementGroupId
            if (!groupId.isNullOrBlank()) {
                val origPending = tx.originalPendingPaise
                val actualSettled = tx.actualSettledPaise
                if (activeTxs.isNotEmpty()) {
                    val sibling = activeTxs.firstOrNull {
                        it.id != tx.id && it.settlementGroupId == groupId && it.isSettlementRoundoff
                    } ?: return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — paired round-off entry is missing."
                    )
                    val siblingAlloc = activeAllAlloc.filter { it.settlementTransactionId == sibling.id }
                    if (siblingAlloc.isNotEmpty()) {
                        for (alloc in siblingAlloc) {
                            if (alloc.appliedPaise <= 0L) {
                                return SettlementLinkPreview.Unavailable(
                                    "Settlement preview unavailable — paired waiver amount is invalid."
                                )
                            }
                            val owedRow = owedById[alloc.owedId]
                                ?: return SettlementLinkPreview.Unavailable(
                                    "Settlement preview unavailable — paired waiver obligation is missing."
                                )
                            if (PersonalLedgerCalculator.normalizePersonKey(owedRow.personName) != personKey) {
                                return SettlementLinkPreview.Unavailable(
                                    "Settlement preview unavailable — paired waiver belongs to a different counterparty."
                                )
                            }
                            val signedApplied = alloc.direction.signed(alloc.appliedPaise)
                                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                            pairedWaiverSigned = checkedAddOrNull(pairedWaiverSigned, signedApplied)
                                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                        }
                        val waiverMag = checkedAbsOrNull(pairedWaiverSigned)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                        if (waiverMag != sibling.amountPaise) {
                            return SettlementLinkPreview.Unavailable(
                                "Settlement preview unavailable — paired round-off does not match its allocations."
                            )
                        }
                        if (tx.amountPaise > 0L) {
                            val txExpectedDir = SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type)
                                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — unsupported type.")
                            val txDirSigned = txExpectedDir.signed(tx.amountPaise)
                                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                            val netAccounted = checkedSubOrNull(txAllocSigned, origCarrySigned)
                                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                            if (activeTxAlloc.isEmpty() || netAccounted != txDirSigned) {
                                return SettlementLinkPreview.Unavailable(
                                    "Settlement preview unavailable — recorded allocations do not match paired payment history."
                                )
                            }
                        } else if (txAllocSigned != 0L) {
                            return SettlementLinkPreview.Unavailable(
                                "Settlement preview unavailable — zero-cash write-off has unexpected cash allocations."
                            )
                        }
                        pairedWaiverMagnitude = waiverMag
                    } else if (
                        origPending != null &&
                        actualSettled != null &&
                        actualSettled > origPending &&
                        checkedSubOrNull(actualSettled, origPending) == sibling.amountPaise
                    ) {
                        val txExpectedDir = SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — unsupported type.")
                        val pendingDirSigned = txExpectedDir.signed(origPending)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                        val netAccounted = checkedSubOrNull(txAllocSigned, origCarrySigned)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                        if (tx.amountPaise != actualSettled || (origPending > 0L && activeTxAlloc.isEmpty()) || netAccounted != pendingDirSigned) {
                            return SettlementLinkPreview.Unavailable(
                                "Settlement preview unavailable — recorded allocations do not match overpayment round-off history."
                            )
                        }
                        pairedOverpayRoundOff = sibling.amountPaise
                    } else {
                        return SettlementLinkPreview.Unavailable(
                            "Settlement preview unavailable — paired round-off breakdown is incomplete."
                        )
                    }
                } else {
                    if (origPending == null || actualSettled == null || origPending < 0L || actualSettled <= 0L) {
                        return SettlementLinkPreview.Unavailable(
                            "Settlement preview unavailable — paired round-off history is unavailable."
                        )
                    }
                    if (actualSettled < origPending) {
                        val waiver = checkedSubOrNull(origPending, actualSettled)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                        val cashDir = SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — unsupported type.")
                        pairedWaiverSigned = cashDir.signed(waiver)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                        pairedWaiverMagnitude = waiver
                    } else if (actualSettled > origPending) {
                        pairedOverpayRoundOff = checkedSubOrNull(actualSettled, origPending)
                            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    }
                }
            } else if (tx.amountPaise > 0L) {
                if (activeTxAlloc.isNotEmpty()) {
                    val txExpectedDir = SettlementTransactionMatcher.requiredDirectionForTransactionType(tx.type)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — unsupported type.")
                    val txDirSigned = txExpectedDir.signed(tx.amountPaise)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    val netAccounted = checkedSubOrNull(txAllocSigned, origCarrySigned)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                    if (netAccounted != txDirSigned) {
                        return SettlementLinkPreview.Unavailable(
                            "Settlement preview unavailable — recorded allocations do not match payment history."
                        )
                    }
                } else if (!hasLegacyDeduction && ownedRows.isEmpty()) {
                    return SettlementLinkPreview.Unavailable(
                        "Settlement preview unavailable — linked obligation history could not be verified."
                    )
                }
            }

            val negTxAlloc = checkedNegateOrNull(txAllocSigned)
                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
            val negWaiver = checkedNegateOrNull(pairedWaiverSigned)
                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
            val totalLiveShift = checkedAddOrNull(
                negTxAlloc,
                checkedAddOrNull(
                    carryContributionToLive,
                    checkedAddOrNull(legacyDeductionContributionToLive, negWaiver)
                        ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow."),
                ) ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow."),
            ) ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")

            preEditSigned = checkedSubOrNull(liveNetSigned, totalLiveShift)
                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
        }

        if (preEditSigned == 0L) {
            return SettlementLinkPreview.Computed(
                preEditSignedPaise = 0L,
                expectedIsIncome = isIncome,
                preEditMagnitudePaise = 0L,
                postRemainingPaise = 0L,
                signedPostBalancePaise = 0L,
                exceedsPreEdit = false,
                excessPaise = 0L,
                directionMismatch = false,
                pairedRoundOffPaise = 0L,
                statusText = "Linked (${fmt(paise)})",
                warningText = null,
            )
        }

        val expectedIsIncome = preEditSigned > 0L
        val preMag = checkedAbsOrNull(preEditSigned)
            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")

        if (isIncome != expectedIsIncome) {
            val dirDesc = if (expectedIsIncome) "owes you" else "you owe"
            val expectedTypeLabel = if (expectedIsIncome) "Income" else "Expense"
            return SettlementLinkPreview.Computed(
                preEditSignedPaise = preEditSigned,
                expectedIsIncome = expectedIsIncome,
                preEditMagnitudePaise = preMag,
                postRemainingPaise = preMag,
                signedPostBalancePaise = preEditSigned,
                exceedsPreEdit = false,
                excessPaise = 0L,
                directionMismatch = true,
                statusText = "Direction mismatch · ${linkedPerson.name} $dirDesc ${fmt(preMag)}",
                warningText = if (paise > 0L) {
                    "Switch transaction to $expectedTypeLabel or unlink before saving."
                } else null,
            )
        }

        val txAmtText = fmt(paise)
        val preMagText = fmt(preMag)
        val effectiveCashContribution = if (pairedWaiverMagnitude > 0L) {
            checkedAddOrNull(paise, pairedWaiverMagnitude)
                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
        } else if (pairedOverpayRoundOff > 0L) {
            (checkedSubOrNull(paise, pairedOverpayRoundOff)
                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow."))
                .coerceAtLeast(0L)
        } else {
            paise
        }

        val signedSettlementDelta = if (isIncome) {
            checkedNegateOrNull(effectiveCashContribution)
        } else {
            effectiveCashContribution
        } ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")

        val signedPost = checkedAddOrNull(preEditSigned, signedSettlementDelta)
            ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
        val postSameSign = if (isIncome) signedPost else {
            checkedNegateOrNull(signedPost)
                ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
        }

        return when {
            postSameSign == 0L -> {
                val statusText = when {
                    pairedWaiverMagnitude > 0L ->
                        "Settles $txAmtText + ${fmt(pairedWaiverMagnitude)} round-off of $preMagText (Paid in full)"
                    pairedOverpayRoundOff > 0L ->
                        "Settles $txAmtText (incl. ${fmt(pairedOverpayRoundOff)} round-off) of $preMagText (Paid in full)"
                    else ->
                        "Settles $txAmtText of $preMagText (Paid in full)"
                }
                SettlementLinkPreview.Computed(
                    preEditSignedPaise = preEditSigned,
                    expectedIsIncome = expectedIsIncome,
                    preEditMagnitudePaise = preMag,
                    postRemainingPaise = 0L,
                    signedPostBalancePaise = 0L,
                    exceedsPreEdit = false,
                    excessPaise = 0L,
                    directionMismatch = false,
                    pairedRoundOffPaise = maxOf(pairedWaiverMagnitude, pairedOverpayRoundOff),
                    statusText = statusText,
                    warningText = null,
                )
            }
            postSameSign > 0L -> {
                SettlementLinkPreview.Computed(
                    preEditSignedPaise = preEditSigned,
                    expectedIsIncome = expectedIsIncome,
                    preEditMagnitudePaise = preMag,
                    postRemainingPaise = postSameSign,
                    signedPostBalancePaise = signedPost,
                    exceedsPreEdit = false,
                    excessPaise = 0L,
                    directionMismatch = false,
                    pairedRoundOffPaise = pairedWaiverMagnitude,
                    statusText = "Settles $txAmtText of $preMagText (${fmt(postSameSign)} remaining)",
                    warningText = null,
                )
            }
            else -> {
                val excess = checkedAbsOrNull(postSameSign)
                    ?: return SettlementLinkPreview.Unavailable("Settlement preview unavailable — amount overflow.")
                SettlementLinkPreview.Computed(
                    preEditSignedPaise = preEditSigned,
                    expectedIsIncome = expectedIsIncome,
                    preEditMagnitudePaise = preMag,
                    postRemainingPaise = 0L,
                    signedPostBalancePaise = signedPost,
                    exceedsPreEdit = true,
                    excessPaise = excess,
                    directionMismatch = false,
                    pairedRoundOffPaise = 0L,
                    statusText = "Settles $txAmtText of $preMagText (Exceeds by ${fmt(excess)})",
                    warningText = if (paise > 0L && preMag > 0L) {
                        "Warning: $txAmtText exceeds ${linkedPerson.name}'s current owed balance of $preMagText."
                    } else null,
                )
            }
        }
    }
}
