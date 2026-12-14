package com.spendtrack.app.sync

import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.engine.MappedPushRow
import com.spendtrack.app.sync.engine.SyncEntityMapper
import com.spendtrack.app.sync.engine.SyncIdMapper
import com.spendtrack.app.sync.remote.*
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEntityAdapterTest {

    private val userId = "user-123"

    @Test
    fun syncEntityMapper_roundTripsAll13EntitiesPreservingFieldsAndNulls() {
        val db = FakeSpendTrackDatabase()
        val mapper = SyncIdMapper(db.syncQueries()).apply {
            register(SyncTables.CATEGORIES, 10L, "cat-sync-10")
            register(SyncTables.ACCOUNTS, 1L, "acc-sync-1")
            register(SyncTables.ACCOUNTS, 2L, "acc-sync-2")
            register(SyncTables.LOANS, 5L, "loan-sync-5")
            register(SyncTables.TRANSACTIONS, 20L, "tx-sync-20")
            register(SyncTables.OWED, 30L, "owed-sync-30")
            register(SyncTables.RECURRING_TRANSACTIONS, 40L, "rec-sync-40")
        }

        // 1. Category
        val cat = CategoryEntity(
            id = 10L, name = "  Food ", isIncomeCategory = false, isSystemFallback = false,
            isSystemCategory = false, colorHex = "#FF0000", iconName = "utensils", isDisabled = false,
            recordAsIncome = true, externalKey = "  ", syncId = "cat-sync-10", updatedAt = 50L,
        )
        val catDto = SyncEntityMapper.categoryToDto(cat, userId)
        assertNull(catDto.externalKey)
        assertEquals("  Food ", SyncEntityMapper.categoryFromRemote(catDto.copy(serverUpdatedAt = 500L), existingId = 10L).name)

        // 2. Account (Slice Atom with parent)
        val acc = TestFixtures.account(
            id = 2L, name = "Emergency Atom", bank = "Slice", isSliceAtom = true,
            parentAccountId = 1L, syncId = "acc-sync-2", updatedAt = 60L,
        )
        val accDto = (SyncEntityMapper.accountToDto(acc, userId, mapper) as MappedPushRow.Ready).dto as AccountRemoteDto
        assertEquals("acc-sync-1", accDto.parentAccountSyncId)
        val accBack = SyncEntityMapper.accountFromRemote(accDto.copy(serverUpdatedAt = 501L), mapper, existingId = 2L)
        assertEquals(1L, accBack.parentAccountId)
        assertTrue(accBack.isSliceAtom)

        // 3. Transaction (with loan repayment & non-cash roundoff allowed zero account)
        val tx = TestFixtures.tx(
            id = 20L, accountId = 0L, categoryId = 10L, amountPaise = 250L,
            isSettlementRoundoff = true, affectsWalletBalance = false,
            settlementGroupId = "  ", externalHash = "  ", originalExpenseId = 5L, isLoanRepayment = true,
            updatedAt = 70L,
        ).copy(syncId = "tx-sync-20")
        val txDto = (SyncEntityMapper.transactionToDto(tx, userId, mapper) as MappedPushRow.Ready).dto as TransactionRemoteDto
        assertNull(txDto.accountSyncId)
        assertEquals("loan-sync-5", txDto.originalExpenseSyncId)
        assertNull(txDto.settlementGroupId)
        assertNull(txDto.externalHash)
        val txBack = SyncEntityMapper.transactionFromRemote(txDto.copy(serverUpdatedAt = 502L), mapper, existingId = 20L)!!
        assertEquals(0L, txBack.accountId)
        assertEquals(5L, txBack.originalExpenseId)
        assertTrue(txBack.isSettlementRoundoff)

        // 4. Budget, Person, Loan, Owed, Allocation, CardPayment, FD, Recurring, Occurrence, MerchantRule
        val budget = BudgetEntity(id = 3L, categoryId = 10L, monthKey = "2026-12", limitPaise = 100_000L, updatedAt = 80L)
        val budgetDto = (SyncEntityMapper.budgetToDto(budget, userId, mapper) as MappedPushRow.Ready).dto as BudgetRemoteDto
        assertEquals(10L, SyncEntityMapper.budgetFromRemote(budgetDto.copy(serverUpdatedAt = 503L), mapper)!!.categoryId)

        val person = PersonEntity(id = 4L, name = "Alice", normalizedName = "alice", updatedAt = 81L)
        val personDto = SyncEntityMapper.personToDto(person, userId)
        assertEquals("alice", SyncEntityMapper.personFromRemote(personDto.copy(serverUpdatedAt = 504L)).normalizedName)

        val loan = LoanEntity(id = 5L, name = "Car Loan", originalPrincipalPaise = 100_000L, currentOutstandingPaise = 90_000L, interestRateBps = 900, emiPaise = 5_000L, nextDueEpochDay = 20800L, remainingTenureMonths = 20, principalPaidPaise = 10_000L, interestPaidPaise = 1_000L, updatedAt = 82L)
        val loanDto = SyncEntityMapper.loanToDto(loan, userId)
        assertEquals("Car Loan", SyncEntityMapper.loanFromRemote(loanDto.copy(serverUpdatedAt = 505L)).name)

        val owed = OwedEntity(id = 30L, personName = "Alice", amountPaise = 500L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 20L, updatedAt = 83L)
        val owedDto = (SyncEntityMapper.owedToDto(owed, userId, mapper) as MappedPushRow.Ready).dto as OwedRemoteDto
        assertEquals("tx-sync-20", owedDto.sourceTransactionSyncId)
        assertEquals(20L, SyncEntityMapper.owedFromRemote(owedDto.copy(serverUpdatedAt = 506L), mapper)!!.sourceTransactionId)

        val alloc = SettlementAllocationEntity(id = 6L, settlementTransactionId = 20L, owedId = 30L, appliedPaise = 500L, personName = "Alice", direction = OwedDirection.OWED_TO_ME, dateEpochDay = 20795L, affectedAccountBalance = true, updatedAt = 84L)
        val allocDto = (SyncEntityMapper.settlementAllocationToDto(alloc, userId, mapper) as MappedPushRow.Ready).dto as SettlementAllocationRemoteDto
        assertEquals(30L, SyncEntityMapper.settlementAllocationFromRemote(allocDto.copy(serverUpdatedAt = 507L), mapper)!!.owedId)

        val cp = CardPaymentEntity(id = 7L, cardAccountId = 1L, sourceAccountId = 0L, amountPaise = 2_000L, dateEpochDay = 20795L, transactionId = 20L, updatedAt = 85L)
        val cpDto = (SyncEntityMapper.cardPaymentToDto(cp, userId, mapper) as MappedPushRow.Ready).dto as CardPaymentRemoteDto
        assertNull(cpDto.sourceAccountSyncId)
        assertEquals(0L, SyncEntityMapper.cardPaymentFromRemote(cpDto.copy(serverUpdatedAt = 508L), mapper)!!.sourceAccountId)

        val fd = FixedDepositEntity(id = 8L, name = "FD1", linkedAccountId = 1L, principalPaise = 50_000L, interestRateBps = 700, startDateEpochDay = 20000L, maturityDateEpochDay = 20365L, maturityAmountPaise = 53_500L, updatedAt = 86L)
        val fdDto = (SyncEntityMapper.fixedDepositToDto(fd, userId, mapper) as MappedPushRow.Ready).dto as FixedDepositRemoteDto
        assertEquals(1L, SyncEntityMapper.fixedDepositFromRemote(fdDto.copy(serverUpdatedAt = 509L), mapper)!!.linkedAccountId)

        val rec = RecurringTransactionEntity(id = 40L, description = "Rent", amountPaise = 20_000L, categoryId = 10L, accountId = 1L, startDateEpochDay = 20700L, nextOccurrenceEpochDay = 20730L, updatedAt = 87L)
        val recDto = (SyncEntityMapper.recurringTransactionToDto(rec, userId, mapper) as MappedPushRow.Ready).dto as RecurringTransactionRemoteDto
        assertEquals(10L, SyncEntityMapper.recurringTransactionFromRemote(recDto.copy(serverUpdatedAt = 510L), mapper)!!.categoryId)

        val occ = RecurringOccurrenceEntity(id = 9L, scheduleId = 40L, occurrenceEpochDay = 20730L, transactionId = 20L, updatedAt = 88L)
        val occDto = (SyncEntityMapper.recurringOccurrenceToDto(occ, userId, mapper) as MappedPushRow.Ready).dto as RecurringOccurrenceRemoteDto
        assertEquals(40L, SyncEntityMapper.recurringOccurrenceFromRemote(occDto.copy(serverUpdatedAt = 511L), mapper)!!.scheduleId)

        val rule = MerchantRuleEntity(normalizedMerchant = "broker", categoryId = 0L, defaultType = TransactionType.TRANSFER, lastUpdatedAt = 89L, updatedAt = 89L)
        val ruleDto = (SyncEntityMapper.merchantRuleToDto(rule, userId, mapper) as MappedPushRow.Ready).dto as MerchantRuleRemoteDto
        assertNull(ruleDto.categorySyncId)
        assertEquals(TransactionType.TRANSFER, SyncEntityMapper.merchantRuleFromRemote(ruleDto.copy(serverUpdatedAt = 512L), mapper)!!.defaultType)
    }

    @Test
    fun syncEntityMapper_defersOnMissingParentFkOnPushAndReturnsNullOnMissingParentOnPull() {
        val emptyMapper = SyncIdMapper(FakeSpendTrackDatabase().syncQueries())
        val orphanTx = TestFixtures.tx(id = 1L, accountId = 999L, categoryId = 10L)
        val pushRes = SyncEntityMapper.transactionToDto(orphanTx, userId, emptyMapper)
        assertTrue(pushRes is MappedPushRow.Deferred)
        assertEquals(SyncTables.CATEGORIES, (pushRes as MappedPushRow.Deferred).missingTargetTable)

        val remoteBudget = com.spendtrack.app.sync.remote.BudgetRemoteDto(
            syncId = "b-1", userId = userId, categorySyncId = "missing-cat-sync", monthKey = "2026-12", limitPaise = 100L, updatedAt = 10L,
        )
        assertNull(SyncEntityMapper.budgetFromRemote(remoteBudget, emptyMapper))
    }

    @Test
    fun syncEntityMapper_rejectsUnknownEnumValuesWithExplicitException() {
        val db = FakeSpendTrackDatabase()
        val mapper = SyncIdMapper(db.syncQueries()).apply {
            register(SyncTables.CATEGORIES, 10L, "cat-sync-10")
            register(SyncTables.ACCOUNTS, 1L, "acc-sync-1")
            register(SyncTables.TRANSACTIONS, 20L, "tx-sync-20")
            register(SyncTables.OWED, 30L, "owed-sync-30")
        }

        assertThrows(SyncInvalidEnumException::class.java) {
            SyncEntityMapper.transactionFromRemote(
                TransactionRemoteDto(
                    syncId = "tx-bad", userId = userId, dateEpochDay = 20_800L,
                    description = "Bad", amountPaise = 100L, categorySyncId = "cat-sync-10",
                    accountSyncId = "acc-sync-1", type = "CRYPTO_SWAP", updatedAt = 10L,
                ),
                mapper,
            )
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            SyncEntityMapper.owedFromRemote(
                OwedRemoteDto(
                    syncId = "owed-bad", userId = userId, personName = "Alex",
                    amountPaise = 500L, direction = "NEITHER", updatedAt = 10L,
                ),
                mapper,
            )
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            SyncEntityMapper.settlementAllocationFromRemote(
                SettlementAllocationRemoteDto(
                    syncId = "alloc-bad", userId = userId, settlementTransactionSyncId = "tx-sync-20",
                    owedSyncId = "owed-sync-30", appliedPaise = 100L, personName = "Alex",
                    direction = "SIDEWAYS", dateEpochDay = 20_800L, updatedAt = 10L,
                ),
                mapper,
            )
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            SyncEntityMapper.fixedDepositFromRemote(
                FixedDepositRemoteDto(
                    syncId = "fd-bad", userId = userId, name = "FD",
                    linkedAccountSyncId = "acc-sync-1", principalPaise = 10_000L, interestRateBps = 700,
                    startDateEpochDay = 20_000L, maturityDateEpochDay = 20_365L, maturityAmountPaise = 10_700L,
                    status = "FROZEN", updatedAt = 10L,
                ),
                mapper,
            )
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            SyncEntityMapper.fixedDepositFromRemote(
                FixedDepositRemoteDto(
                    syncId = "fd-bad-freq", userId = userId, name = "FD",
                    linkedAccountSyncId = "acc-sync-1", principalPaise = 10_000L, interestRateBps = 700,
                    startDateEpochDay = 20_000L, maturityDateEpochDay = 20_365L, maturityAmountPaise = 10_700L,
                    compoundingFrequency = "HOURLY", updatedAt = 10L,
                ),
                mapper,
            )
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            SyncEntityMapper.recurringTransactionFromRemote(
                RecurringTransactionRemoteDto(
                    syncId = "rec-bad", userId = userId, description = "Rent",
                    amountPaise = 1_000L, categorySyncId = "cat-sync-10", accountSyncId = "acc-sync-1",
                    type = "EXPENSE", frequency = "BIWEEKLY", startDateEpochDay = 20_800L,
                    nextOccurrenceEpochDay = 20_800L, updatedAt = 10L,
                ),
                mapper,
            )
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            SyncEntityMapper.merchantRuleFromRemote(
                MerchantRuleRemoteDto(
                    syncId = "mr-bad", userId = userId, normalizedMerchant = "shop",
                    categorySyncId = "cat-sync-10", defaultType = "REFUND_UNKNOWN",
                    lastUpdatedAt = 10L, updatedAt = 10L,
                ),
                mapper,
            )
        }
    }

    @Test fun ir21_remapsPartlyConsumedLegacyAndCurrentOriginsByUuid() {
        val local = SyncIdMapper(FakeSpendTrackDatabase().syncQueries()).apply {
            register(SyncTables.TRANSACTIONS, 1, "origin")
            register(SyncTables.TRANSACTIONS, 2, "follow")
            register(SyncTables.OWED, 5, "carry")
        }
        val peer = SyncIdMapper(FakeSpendTrackDatabase().syncQueries()).apply {
            register(SyncTables.TRANSACTIONS, 32, "origin")
            register(SyncTables.TRANSACTIONS, 68, "follow")
            register(SyncTables.OWED, 101, "carry")
        }
        val missing = SyncIdMapper(FakeSpendTrackDatabase().syncQueries())
        for (legacy in listOf(true, false)) {
            val row = OwedEntity(id = 5, personName = "Ava", amountPaise = 2_950, originalAmountPaise = 4_950,
                repaidAmountPaise = 2_000, direction = OwedDirection.I_OWE, syncId = "carry",
                isSettlement = legacy, linkedTransactionId = if (legacy) 1L else null,
                sourceTransactionId = if (legacy) null else 1L, syncStatus = SyncStatus.SYNCED)
            val dto = (SyncEntityMapper.owedToDto(row, userId, local) as MappedPushRow.Ready).dto as OwedRemoteDto
            assertNull(SyncEntityMapper.owedFromRemote(dto, missing))
            assertEquals(row.copy(id = 101, linkedTransactionId = if (legacy) 32L else null,
                sourceTransactionId = if (legacy) null else 32L), SyncEntityMapper.owedFromRemote(dto, peer, 101))
        }
        for (cash in listOf(true, false)) {
            val link = SettlementAllocationEntity(id = 6, settlementTransactionId = 2, owedId = 5,
                appliedPaise = 2_000, personName = "Ava", direction = OwedDirection.I_OWE, dateEpochDay = 20_800,
                affectedAccountBalance = cash, syncStatus = SyncStatus.SYNCED)
            val dto = (SyncEntityMapper.settlementAllocationToDto(link, userId, local) as MappedPushRow.Ready)
                .dto as SettlementAllocationRemoteDto
            assertNull(SyncEntityMapper.settlementAllocationFromRemote(dto, missing))
            assertEquals(link.copy(id = 9, settlementTransactionId = 68, owedId = 101),
                SyncEntityMapper.settlementAllocationFromRemote(dto, peer, 9))
        }
    }
}
