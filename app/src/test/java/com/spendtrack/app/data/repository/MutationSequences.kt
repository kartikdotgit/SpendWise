package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.local.OwedDirection.*
import com.spendtrack.app.data.local.TransactionType.*
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.sync.NoOpSyncCoordinator
import com.spendtrack.app.sync.SyncCoordinator
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncStatus
import com.spendtrack.app.sync.SyncTables
import com.spendtrack.app.testutil.MoneyOracle
import com.spendtrack.app.testutil.Paise
import com.spendtrack.app.ui.dashboard.NetWorthCalculator
import com.spendtrack.app.ui.dashboard.TopBudgetsCalculator
import java.lang.Math.addExact
import java.lang.Math.negateExact
import java.lang.Math.subtractExact
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

// Same commands and hand-worked assertions for the existing fake and RoomLab.
// A Room checkpoint compares every column across close/reopen, so never cache the repository.
internal class MutationLedger(
    private val database: () -> SpendTrackDatabase,
    val snapshot: () -> Any,
    val trace: (String) -> Unit,
) {
    val db get() = database()
    val repo get() = FinanceRepository(db)
    val date = LocalDate.of(2026, 11, 5).toEpochDay()

    suspend fun cash() = db.accounts().getById(1)!!.balancePaise
    suspend fun tx(id: Long) = requireNotNull(db.transactions().getById(id))
    suspend fun due() = db.owed().getAll().fold(0L) { net, row ->
        if (row.direction == OWED_TO_ME) addExact(net, row.amountPaise) else subtractExact(net, row.amountPaise)
    }

    suspend fun summary() = PersonalLedgerCalculator.consolidateByPerson(
        db.owed().getAll(), db.settlementAllocations().getAll()
    ).single()

    suspend fun mark(label: String): Any {
        val state = snapshot()
        val rows = db.owed().getAll().sortedBy { it.id }
        val payments = db.transactions().getAll().sortedBy { it.id }
        val links = db.settlementAllocations().getAll().sortedBy { it.id }
        trace("$label bank=${cash()} card=${db.accounts().getById(2)!!.balancePaise} N=${due()} " +
            "tx(id,type,amount,account,dest,source,excluded,keep,wallet,round,self)=" +
            payments.map { listOf(it.id, it.type, it.amountPaise, it.accountId, it.destinationAccountId,
                it.originalExpenseId, it.isExcludedFromCalculations, it.keepInAccountBalance,
                it.affectsWalletBalance, it.isSettlementRoundoff, it.mySharePaise) } +
            " owed(id,name,dir,left,original,repaid,source,linked,flag)=" +
            rows.map { listOf(it.id, it.personName, it.direction, it.amountPaise, it.originalAmountPaise,
                it.repaidAmountPaise, it.sourceTransactionId, it.linkedTransactionId, it.isSettlement) } +
            " links(id,tx,owed,name,dir,amount,wallet)=" + links.map { listOf(it.id, it.settlementTransactionId,
                it.owedId, it.personName, it.direction, it.appliedPaise, it.affectedAccountBalance) } +
            " cards=" + db.cardPayments().getAll().map { it.id to it.transactionId })
        val ids = payments.map { it.id }.toSet()
        assertEquals(payments.size, payments.distinctBy { it.syncId }.size)
        for (row in rows) {
            assertEquals(row.originalAmountPaise, addExact(row.amountPaise, row.repaidAmountPaise))
            assertTrue(row.amountPaise >= 0 && row.repaidAmountPaise >= 0)
            listOfNotNull(row.sourceTransactionId, row.linkedTransactionId).forEach { assertTrue(it in ids) }
        }
        for (link in links) {
            assertTrue(link.id > 0 && link.appliedPaise > 0)
            assertTrue(link.settlementTransactionId in ids)
            val target = rows.singleOrNull { it.id == link.owedId }
            assertNotNull("Allocation #${link.id} points to missing obligation #${link.owedId}", target)
            assertEquals(target!!.direction, link.direction)
        }
        return state
    }

    suspend fun money(bank: Long, net: Long = 0, card: Long = 10_000) {
        assertEquals(listOf(bank, net, card), listOf(cash(), due(), db.accounts().getById(2)!!.balancePaise))
    }

    suspend fun reporting(personal: Long, earned: Long = 0) {
        val transactions = db.transactions().getAll()
        val spent = transactions.map { it.categoryId }.distinct().fold(0L) { sum, category ->
            addExact(sum, TopBudgetsCalculator.calculateCategorySpendingPaise(transactions, category, "2026-11"))
        }
        val income = transactions.filter { it.type == INCOME && !it.isExcludedFromReports && it.recordAsIncome }
            .fold(0L) { sum, tx -> addExact(sum, tx.amountPaise) }
        assertEquals("personal spend and reportable income", personal to earned, spent to income)
    }

    suspend fun conserved(beforeBank: Long, beforeDue: Long, adjustment: Long = 0) {
        val reduction = subtractExact(beforeDue, due())
        val change = subtractExact(cash(), beforeBank)
        assertEquals("signed reduction=$reduction bank delta=$change adjustment=$adjustment",
            reduction, addExact(change, adjustment))
    }

    suspend fun reject(label: String, command: suspend () -> Unit) {
        val before = snapshot()
        val failure = runCatching { command() }.exceptionOrNull()
        val after = mark("$label failure=$failure")
        assertEquals(label, listOf(true, true), listOf(failure is IllegalArgumentException ||
            failure is IllegalStateException || failure is ArithmeticException, before == after))
    }

    suspend fun inverseAgain(id: Long) {
        val before = snapshot()
        repo.deleteTransaction(id)
        assertEquals("Replayed delete changed state", before, snapshot())
    }

    suspend fun row(id: Long, original: Long, paid: Long, direction: OwedDirection = OWED_TO_ME,
                    name: String = "Ava"): OwedEntity {
        val r = db.owed().getById(id)!!
        assertEquals(listOf(id, name, direction, original, paid, subtractExact(original, paid)),
            listOf(r.id, r.personName, r.direction, r.originalAmountPaise, r.repaidAmountPaise, r.amountPaise))
        return r
    }

    // Signed values identify both the target and its direction, even for a zero total.
    suspend fun allocations(id: Long, vararg expected: Pair<Long, Long>, wallet: Boolean = true, name: String = "Ava") {
        val links = db.settlementAllocations().getByTransactionId(id)
        assertEquals(expected.size, links.size)
        assertEquals(expected.toMap(), links.associate {
            assertEquals(id, it.settlementTransactionId)
            assertEquals(name, it.personName)
            assertEquals(wallet, it.affectedAccountBalance)
            assertEquals(tx(id).dateEpochDay, it.dateEpochDay)
            it.owedId to if (it.direction == OWED_TO_ME) it.appliedPaise else negateExact(it.appliedPaise)
        })
    }

    suspend fun settlement(id: Long, signed: Long) {
        val t = tx(id)
        assertEquals(if (signed > 0) INCOME else EXPENSE, t.type)
        assertEquals(signed, if (t.type == INCOME) t.amountPaise else negateExact(t.amountPaise))
        assertEquals(1L, t.accountId)
        assertTrue(t.isExcludedFromReports && t.affectsWalletBalance && !t.isSettlementRoundoff)
        assertTrue(t.keepInAccountBalance || db.settlementAllocations().getByTransactionId(id).any { it.affectedAccountBalance })
    }

    fun entry(amount: Long, type: TransactionType = EXPENSE) = TransactionEntity(
        dateEpochDay = date, description = "Dinner", amountPaise = amount, accountId = 1, categoryId = 0, type = type)

    suspend fun dinner(): Long {
        val source = repo.addTransaction(entry(6_000).copy(isShared = true, mySharePaise = 2_000, sharedWith = "Ava",
            categoryId = db.categories().getAll().single { it.externalKey == "default_expense_food_dining" }.id))
        val owed = db.owed().getBySourceTransactionId(source).single().id
        mark("dinner")
        money(4_000, 4_000)
        assertEquals(source, row(owed, 4_000, 0).sourceTransactionId)
        assertEquals(2_000L, tx(source).mySharePaise)
        assertFalse(tx(source).isExcludedFromReports)
        reporting(2_000)
        return owed
    }

    suspend fun collect(owed: Long, amount: Long = 2_000): Long {
        val id = repo.settleOwed(owed, amount, 1, date + 1)
        mark("receipt A")
        money(addExact(4_000, amount), subtractExact(4_000, amount))
        assertEquals(row(owed, 4_000, amount).sourceTransactionId, tx(id).originalExpenseId)
        settlement(id, amount)
        reporting(2_000)
        conserved(4_000, 4_000)
        allocations(id, owed to amount)
        return id
    }

    private fun magnitude(value: Long) = if (value < 0) negateExact(value) else value

    suspend fun add(id: Long, signed: Long) = db.owed().insert(OwedEntity(
        id = id, personName = "Ava", amountPaise = magnitude(signed),
        originalAmountPaise = magnitude(signed), direction = if (signed > 0) OWED_TO_ME else I_OWE,
        dateEpochDay = date))

    suspend fun restoreLegacy(vararg origins: Pair<Long, Long>) {
        val backup = BackupRepository(db)
        val payload = JSONObject(backup.export())
        assertEquals(1, payload.getInt("version"))
        val rows = payload.getJSONArray("owed")
        for ((carry, origin) in origins) {
            val legacy = (0 until rows.length()).map { rows.getJSONObject(it) }.single { it.getLong("id") == carry }
            assertEquals(origin, legacy.getLong("source"))
            legacy.remove("source")
            legacy.put("linkedTransactionId", origin).put("isSettlement", true)
        }
        backup.restore(payload.toString())
        mark("v1 legacy")
        for ((carry, origin) in origins) {
            val restored = db.owed().getById(carry)!!
            assertTrue(restored.isSettlement && restored.sourceTransactionId == null)
            assertEquals(origin, restored.linkedTransactionId)
        }
    }

    // Mirror the entire four-row seed for a paid advance. Keep the origin as real linked cash.
    suspend fun advance(legacy: Boolean, outgoing: Boolean = false, mixed: Boolean = false): Long {
        db.accounts().update(db.accounts().getById(1)!!.copy(balancePaise = 100_000))
        val person = repo.createPerson("Ava")
        fun signed(amount: Long) = if (outgoing) negateExact(amount) else amount
        val original = listOf(400L, 4_650L, 10_000L, -10_000L).map(::signed)
        original.forEachIndexed { i, amount -> add(i + 1L, amount) }
        money(100_000, signed(5_050))
        val id = repo.addTransaction(entry(10_000, if (outgoing) EXPENSE else INCOME).copy(dateEpochDay = date + 1))
        val bank = if (outgoing) 90_000L else 110_000L
        money(bank, signed(5_050))
        repo.linkTransactionToSettlement(id, person)
        mark("advance")
        val carry = db.owed().getBySourceTransactionId(id).single()
        assertEquals(5L, carry.id)
        assertFalse(carry.isSettlement)
        assertNull(carry.linkedTransactionId)
        if (legacy) restoreLegacy(5L to id)
        money(bank, signed(-4_950))
        conserved(100_000, signed(5_050))
        reporting(0)
        settlement(id, signed(10_000))
        if (!outgoing) assertFalse(tx(id).recordAsIncome)
        allocations(id, 1L to original[0], 2L to original[1], 3L to original[2], 4L to original[3])
        original.forEachIndexed { i, amount ->
            row(i + 1L, magnitude(amount), magnitude(amount), if (amount > 0) OWED_TO_ME else I_OWE)
        }
        row(5, 4_950, 0, if (outgoing) OWED_TO_ME else I_OWE)
        if (mixed) {
            add(11, signed(-10_000))
            add(12, signed(70_000))
            money(bank, signed(55_050))
            mark("mixed")
        }
        return id
    }

    suspend fun net(amount: Long) = repo.settlePersonNet("ava", amount, 1, date + 2)
}

internal abstract class MutationSequences {
    abstract fun scenario(block: suspend MutationLedger.() -> Unit)

    @Test fun ir02_replayBothReceiptsAndRejectDelayedReversal() = scenario {
        val owed = dinner()
        val model = MoneyOracle(Paise(bank = 4_000, due = 4_000))
        val effect = Paise.settlement(2_000)
        fun receipt() = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = date + 1)
        val a = receipt()
        val b = receipt()
        assertNotEquals(a.syncId, b.syncId)
        val first = repo.confirmSettlement(a)
        val firstId = first.cashTransactionId!!
        val firstTx = tx(firstId)
        val firstLink = db.settlementAllocations().getByTransactionId(firstId).single()
        assertEquals(a.syncId, firstTx.syncId)
        assertEquals(2_000L, firstLink.appliedPaise)
        val once = mark("A committed before acknowledgement")
        model.post("A", effect)
        assertEquals(first, repo.confirmSettlement(a))
        model.post("A", effect).let { money(it.bank, it.due) }
        assertEquals(once, snapshot())
        val second = repo.confirmSettlement(b)
        val secondId = second.cashTransactionId!!
        assertNotEquals(firstId, secondId)
        assertEquals(b.syncId, tx(secondId).syncId)
        assertEquals(firstTx.description, tx(secondId).description)
        model.post("B", effect).let { money(it.bank, it.due) }
        val both = mark("A and B")
        assertEquals(first, repo.confirmSettlement(a))
        assertEquals(second, repo.confirmSettlement(b))
        assertEquals(both, snapshot())
        allocations(firstId, owed to 2_000L)
        allocations(secondId, owed to 2_000L)
        conserved(4_000, 4_000)
        repo.deleteTransaction(secondId)
        val reversed = mark("only B reversed")
        inverseAgain(secondId)
        model.reverse("B")
        try {
            repo.confirmSettlement(b)
            fail("Replayed a reversed payment")
        } catch (_: SettlementReversedException) {
            assertEquals(reversed, snapshot())
        }
        model.post("B", effect).let { money(it.bank, it.due) }
        assertEquals(firstTx, tx(firstId))
        assertEquals(listOf(firstLink), db.settlementAllocations().getAll())
        val marker = db.syncQueries().getTransactionBySyncId(b.syncId)!!
        assertNotNull(marker.deletedAt)
        assertEquals("", marker.description)
        assertEquals(0L, marker.amountPaise)
        assertTrue(db.syncQueries().getDirtyTransactions().none { it.syncId == b.syncId })
    }

    @Test fun ir02_conflictingDeliveryAndEditPreserveOriginalIdentity() = scenario {
        val owed = dinner()
        val a = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = date + 1)
        val first = repo.confirmSettlement(a).cashTransactionId!!
        val original = tx(first)
        val link = db.settlementAllocations().getByTransactionId(first)
        val b = SettlementCommand(a.target, a.direction, a.amountPaise, a.accountId, dateEpochDay = date + 1)
        val second = repo.confirmSettlement(b)
        val id = second.cashTransactionId!!
        repo.updateTransaction(tx(id).copy(amountPaise = 1_500))
        val edited = mark("edited B")
        assertEquals(b.syncId, tx(id).syncId)
        assertEquals(second, repo.confirmSettlement(b))
        assertEquals(edited, snapshot())
        listOf(
            b.copy(amountPaise = 1_500), b.copy(target = SettlementTarget.Owed(owed + 1)),
            b.copy(target = SettlementTarget.Person("ava")), b.copy(direction = I_OWE),
            b.copy(accountId = 2), b.copy(roundOff = true), b.copy(dateEpochDay = date),
            b.copy(note = "Changed"), b.copy(syncId = original.syncId),
        ).forEach { conflict ->
            assertTrue(runCatching { repo.confirmSettlement(conflict) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(edited, snapshot())
        }
        assertEquals(original, tx(first))
        assertEquals(link, db.settlementAllocations().getByTransactionId(first))
        allocations(id, owed to 1_500L)
        money(7_500, 500)
        conserved(4_000, 4_000)
    }

    @Test fun ir02_outgoingPartialThenFullAndLateReplay() = scenario {
        add(1, -4_000)
        val a = SettlementCommand(SettlementTarget.Owed(1), I_OWE, 2_000, 1, dateEpochDay = date)
        val b = SettlementCommand(SettlementTarget.Owed(1), I_OWE, 2_000, 1, dateEpochDay = date)
        val first = repo.confirmSettlement(a)
        money(8_000, -2_000)
        val second = repo.confirmSettlement(b)
        val both = mark("two outgoing")
        money(6_000)
        conserved(10_000, -4_000)
        for ((command, result) in listOf(a to first, b to second)) {
            assertEquals(result, repo.confirmSettlement(command))
            assertEquals(both, snapshot())
            settlement(result.cashTransactionId!!, -2_000)
            allocations(result.cashTransactionId, 1L to -2_000L)
        }
    }

    @Test fun ir02_mixedGroupAndZeroCashReplay() = scenario {
        val owed = dinner()
        add(9, -1_000)
        val command = SettlementCommand(SettlementTarget.Person("ava"), OWED_TO_ME, 2_800, 1, true, date + 1)
        val group = repo.confirmSettlement(command)
        val settled = mark("opposing obligations and group")
        assertEquals(group, repo.confirmSettlement(command))
        assertEquals(settled, snapshot())
        money(6_800)
        conserved(4_000, 3_000, 200)
        allocations(group.cashTransactionId!!, owed to 3_800L, 9L to -1_000L)
        allocations(group.roundOffTransactionId!!, owed to 200L, wallet = false)
        repo.deleteTransaction(group.cashTransactionId, deleteLinkedSettlementGroup = true)
        reject("reversed group") { repo.confirmSettlement(command) }
        money(4_000, 3_000)
        val close = SettlementCommand(SettlementTarget.Owed(9), I_OWE, 0, null, true, date + 1)
        val waiver = repo.confirmSettlement(close)
        val waived = mark("non-cash")
        assertNull(waiver.cashTransactionId)
        assertEquals(waiver, repo.confirmSettlement(close))
        assertEquals(waived, snapshot())
        allocations(waiver.roundOffTransactionId!!, 9L to -1_000L, wallet = false)
        money(4_000, 4_000)
        conserved(4_000, 3_000, -1_000)
        repo.deleteTransaction(waiver.roundOffTransactionId)
        reject("reversed waiver") { repo.confirmSettlement(close) }
        money(4_000, 3_000)
    }

    @Test fun ir02_linkedExistingPaymentAndNewEqualPaymentRemainSeparate() = scenario {
        val owed = dinner()
        val person = db.people().getByNormalizedName("ava")!!.id
        val paid = repo.addTransaction(entry(2_000, INCOME).copy(
            description = "Settlement from Ava: Dinner", dateEpochDay = date + 1))
        money(6_000, 4_000)
        repo.linkTransactionToSettlement(paid, person)
        val linked = mark("link existing cash")
        repo.linkTransactionToSettlement(paid, person)
        assertEquals(linked, snapshot())
        money(6_000, 2_000)
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1,
            dateEpochDay = date + 1, note = tx(paid).description)
        val another = repo.confirmSettlement(command).cashTransactionId!!
        assertNotEquals(paid, another)
        allocations(paid, owed to 2_000L)
        allocations(another, owed to 2_000L)
        money(8_000)
        conserved(4_000, 4_000)
        repo.deleteTransaction(another)
        money(6_000, 2_000)
        allocations(paid, owed to 2_000L)
    }

    @Test fun ir02_activeReceiptSurvivesV1AndSyncedReversal() = scenario {
        val owed = dinner()
        val command = SettlementCommand(SettlementTarget.Owed(owed), OWED_TO_ME, 2_000, 1, dateEpochDay = date + 1)
        val receipt = repo.confirmSettlement(command)
        val id = receipt.cashTransactionId!!
        val backup = BackupRepository(db)
        val payload = backup.export()
        assertEquals(1, JSONObject(payload).getInt("version"))
        backup.restore(payload)
        val restored = mark("active receipt v1")
        assertEquals(command.syncId, tx(id).syncId)
        assertEquals(receipt, repo.confirmSettlement(command))
        assertEquals(restored, snapshot())
        money(6_000, 2_000)
        allocations(id, owed to 2_000L)
        // Synthetic server acknowledgement. No network or real coordinator.
        db.transactions().update(tx(id).copy(syncStatus = SyncStatus.SYNCED, serverUpdatedAt = 123))
        repo.deleteTransaction(id)
        val deleted = db.syncQueries().getTransactionBySyncId(command.syncId)!!
        assertEquals(SyncStatus.PENDING_DELETE, deleted.syncStatus)
        assertEquals(123L, deleted.serverUpdatedAt)
        assertNotNull(deleted.deletedAt)
        reject("synced reversal") { repo.confirmSettlement(command) }
        money(4_000, 4_000)
    }

    @Test fun ir02_netDirectionAndGroupedOutgoingRetry() = scenario {
        add(1, -4_000)
        add(2, 1_000)
        val person = SettlementTarget.Person("ava")
        reject("direction changed") {
            repo.confirmSettlement(SettlementCommand(person, OWED_TO_ME, 2_900, 1, true, date))
        }
        val command = SettlementCommand(person, I_OWE, 2_900, 1, true, date)
        val group = repo.confirmSettlement(command)
        val settled = mark("outgoing with opposing principal")
        money(7_100)
        conserved(10_000, -3_000, -100)
        allocations(group.cashTransactionId!!, 1L to -3_900L, 2L to 1_000L)
        allocations(group.roundOffTransactionId!!, 1L to -100L, wallet = false)
        assertEquals(group, repo.confirmSettlement(command))
        assertEquals(settled, snapshot())
    }

    @Test fun ir02_equalReceiptsThenUndoOnlyTheSecond() = scenario {
        val owed = dinner()
        val a = collect(owed)
        val b = repo.settleOwed(owed, 2_000, 1, date + 1)
        mark("receipt B")
        val both = cash() to due()
        val links = db.settlementAllocations().getAll().map { it.settlementTransactionId to it.appliedPaise }
        val payments = db.transactions().getAll().filter { it.originalExpenseId != null }
        val repaid = db.owed().getById(owed)!!.repaidAmountPaise
        repo.deleteTransaction(b)
        mark("undo B")
        inverseAgain(b)
        assertEquals("A=$a B=$b links=$links", listOf(8_000L, 0L, 4_000L, true, 6_000L, 2_000L),
            listOf(both.first, both.second, repaid, a != b, cash(), due()))
        assertEquals(setOf(a to 2_000L, b to 2_000L), links.toSet())
        assertEquals(2, payments.size)
        assertTrue(payments.all { it.amountPaise == 2_000L && it.isExcludedFromReports && it.keepInAccountBalance })
        row(owed, 4_000, 2_000)
        allocations(a, owed to 2_000L)
        assertNull(db.transactions().getById(b))
    }

    @Test fun ir02_equalReceiptsThenEditOnlyTheSecond() = scenario {
        val owed = dinner()
        val a = collect(owed)
        val b = repo.settleOwed(owed, 2_000, 1, date + 1)
        mark("receipt B")
        val prior = cash()
        repo.updateTransaction(tx(b).copy(amountPaise = 1_500))
        mark("edit B")
        money(7_500, 500)
        assertEquals(8_000L, prior)
        assertNotEquals(a, b)
        row(owed, 4_000, 3_500)
        settlement(a, 2_000)
        settlement(b, 1_500)
        allocations(a, owed to 2_000L)
        allocations(b, owed to 1_500L)
    }

    @Test fun opposingSharesAndGroupedWriteOffReverseTogether() = scenario {
        val owed = dinner()
        add(9, -1_000)
        money(4_000, 3_000)
        val group = repo.settlePersonWithRoundOff("ava", 2_800, 1, date + 1)
        val payment = group.cashTransactionId!!
        val adjustment = group.roundOffTransactionId!!
        mark("grouped cash and write-off")
        money(6_800)
        conserved(4_000, 3_000, 200)
        reporting(2_200)
        settlement(payment, 2_800)
        allocations(payment, owed to 3_800L, 9L to -1_000L)
        allocations(adjustment, owed to 200L, wallet = false)
        val writeOff = tx(adjustment)
        assertEquals(200L, writeOff.amountPaise)
        assertEquals(EXPENSE, writeOff.type)
        assertTrue(writeOff.isSettlementRoundoff && !writeOff.affectsWalletBalance && writeOff.accountId == 0L)
        assertNotNull(group.settlementGroupId)
        assertEquals(group.settlementGroupId, writeOff.settlementGroupId)
        assertEquals(group.settlementGroupId, tx(payment).settlementGroupId)
        reject("group amount edit") { repo.updateTransaction(tx(payment).copy(amountPaise = 2_700)) }
        repo.deleteTransaction(payment, deleteLinkedSettlementGroup = true)
        mark("group inverse")
        money(4_000, 3_000)
        row(owed, 4_000, 0)
        row(9, 1_000, 0, I_OWE)
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        assertEquals(1, db.transactions().getAll().size)
        reporting(2_000)
        inverseAgain(payment)
    }

    @Test fun groupedOverpaymentRejectsPartialDelete() = scenario {
        val owed = dinner()
        val group = repo.settlePersonWithRoundOff("ava", 4_100, 1, date + 1)
        val payment = group.cashTransactionId!!
        val adjustment = group.roundOffTransactionId!!
        mark("overpayment plus non-cash income")
        money(8_100)
        conserved(4_000, 4_000, -100)
        reporting(2_000, 100)
        settlement(payment, 4_100)
        allocations(payment, owed to 4_000L)
        allocations(adjustment)
        val t = tx(adjustment)
        assertEquals(INCOME, t.type)
        assertEquals(100L, t.amountPaise)
        assertTrue(t.isSettlementRoundoff && !t.affectsWalletBalance)
        assertEquals(tx(payment).settlementGroupId, t.settlementGroupId)
        reject("partial group deletion") { repo.deleteTransaction(adjustment) }
        repo.deleteTransaction(adjustment, true)
        mark("paired inverse")
        money(4_000, 4_000)
        row(owed, 4_000, 0)
        assertTrue(db.settlementAllocations().getAll().isEmpty())
    }

    @Test fun ir03_excludedSingleSource() = provenance(applied = false, multi = false)
    @Test fun ir03_appliedSingleSource() = provenance(applied = true, multi = false)
    @Test fun ir03_excludedMultipleSources() = provenance(applied = false, multi = true)
    @Test fun ir03_appliedMultipleSources() = provenance(applied = true, multi = true)

    private fun provenance(applied: Boolean, multi: Boolean) = scenario {
        val owed = dinner()
        val extra = if (multi) repo.addTransaction(entry(1_000).copy(
            isShared = true, mySharePaise = 500, sharedWith = "Ava")) else null
        val other = extra?.let { db.owed().getBySourceTransactionId(it).single().id }
        val before = if (multi) 3_000L else 4_000L
        val amount = if (multi) 4_500L else 1_000L
        val total = if (multi) 4_500L else 4_000L
        val posted = if (applied) addExact(before, amount) else before
        val receipt = repo.addTransaction(entry(amount, INCOME).copy(
            dateEpochDay = date + 1, isExcludedFromCalculations = !applied))
        money(posted, total)
        repo.linkTransactionToSettlement(receipt, db.people().getByNormalizedName("ava")!!.id)
        mark("linked applied=$applied multi=$multi")
        money(posted, subtractExact(total, amount))
        assertTrue(tx(receipt).isExcludedFromReports && !tx(receipt).recordAsIncome)
        if (other == null) allocations(receipt, owed to amount, wallet = applied)
        else allocations(receipt, owed to 4_000L, other to 500L, wallet = applied)
        reporting(if (multi) 2_500 else 2_000)
        val history = NetWorthCalculator.reconstructHistoricalAccounts(db.accounts().getAll(),
            db.transactions().getAll(), date, db.settlementAllocations().getAll()).single { it.id == 1L }
        repo.deleteTransaction(receipt)
        mark("delete linked historical=${history.balancePaise}")
        inverseAgain(receipt)
        assertEquals("cutoff and inverse", listOf(before, before), listOf(history.balancePaise, cash()))
        money(before, total)
        row(owed, 4_000, 0)
        other?.let { row(it, 500, 0) }
        assertTrue(db.settlementAllocations().getAll().isEmpty())
    }

    @Test fun ir03_excludedEditAndUnlinkPreserveProvenanceThroughRestore() = scenario {
        val owed = dinner()
        val id = repo.addTransaction(entry(1_000, INCOME).copy(isExcludedFromCalculations = true))
        repo.linkTransactionToSettlement(id, db.people().getByNormalizedName("ava")!!.id)
        BackupRepository(db).apply { restore(export()) }
        mark("v1 excluded")
        allocations(id, owed to 1_000L, wallet = false)
        money(4_000, 3_000)
        repo.updateTransaction(tx(id).copy(amountPaise = 1_500))
        mark("excluded edit")
        val edited = listOf(cash(), due())
        val link = db.settlementAllocations().getByTransactionId(id).single()
        assertTrue(repo.unlinkTransactionFromSettlement(id))
        mark("excluded unlink")
        assertEquals(listOf(4_000L, 2_500L), edited)
        assertEquals(owed, link.owedId)
        assertFalse(link.affectedAccountBalance)
        assertEquals(1_500L, link.appliedPaise)
        money(4_000, 4_000)
        assertNull(tx(id).originalExpenseId)
    }

    private suspend fun MutationLedger.cutoffBank() = NetWorthCalculator.reconstructHistoricalAccounts(
        db.accounts().getAll(), db.transactions().getAll(), date, db.settlementAllocations().getAll()
    ).single { it.id == 1L }.balancePaise

    @Test fun ir03_preFixExcludedLinkSurvivesRestoreEditReplayAndDelete() = scenario {
        val owed = dinner()
        val person = db.people().getByNormalizedName("ava")!!.id
        val id = repo.addTransaction(entry(1_000, INCOME).copy(isExcludedFromCalculations = true, dateEpochDay = date + 1))
        val identity = tx(id).syncId
        val link = repo.linkTransactionToSettlement(id, person)
        // Exact old representation: default wallet bit and a source, but an explicit false allocation.
        db.transactions().update(tx(id).copy(affectsWalletBalance = true, keepInAccountBalance = false))
        val allocation = db.settlementAllocations().getByTransactionId(id).single()
        assertEquals(link, allocation.id)
        BackupRepository(db).apply { restore(export()) }
        mark("pre-fix non-wallet v1")
        assertEquals(identity, tx(id).syncId)
        assertTrue(tx(id).affectsWalletBalance)
        assertEquals(row(owed, 4_000, 1_000).sourceTransactionId, tx(id).originalExpenseId)
        assertEquals(allocation.syncId, db.settlementAllocations().getByTransactionId(id).single().syncId)
        allocations(id, owed to 1_000L, wallet = false)
        assertEquals(4_000L, cutoffBank())
        val oracle = MoneyOracle(Paise(bank = 4_000, due = 4_000))
        val linked = oracle.post("excluded", Paise.settlement(0, 1_000))
        money(linked.bank, linked.due)
        repo.updateTransaction(tx(id).copy(amountPaise = 1_500, isExcludedFromCalculations = false))
        val edited = oracle.edit("excluded", Paise.settlement(0, 1_500))
        money(edited.bank, edited.due)
        conserved(4_000, 3_000, 500)
        row(owed, 4_000, 1_500)
        allocations(id, owed to 1_500L, wallet = false)
        assertEquals(identity, tx(id).syncId)
        assertFalse(tx(id).affectsWalletBalance)
        assertEquals(4_000L, cutoffBank())
        val after = mark("edited non-wallet")
        repo.linkTransactionToSettlement(id, person, excludeFromCalculations = false)
        assertEquals(after, snapshot())
        repo.deleteTransaction(id)
        val undone = oracle.reverse("excluded")
        money(undone.bank, undone.due)
        conserved(4_000, 2_500, -1_500)
        row(owed, 4_000, 0)
        allocations(id)
        assertNull(db.transactions().getById(id))
        inverseAgain(id)
    }

    @Test fun ir03_nonWalletAcrossSourcesUnlinkRelinkAndDelete() = scenario {
        val owed = dinner()
        val other = add(9, 2_000)
        val person = db.people().getByNormalizedName("ava")!!.id
        val id = repo.addTransaction(entry(4_500, INCOME).copy(affectsWalletBalance = false, dateEpochDay = date + 1))
        val identity = tx(id).syncId
        repo.updateTransactionAndLinkSettlement(tx(id).copy(isExcludedFromCalculations = true), person)
        money(4_000, 1_500)
        conserved(4_000, 6_000, 4_500)
        allocations(id, owed to 4_000L, other to 500L, wallet = false)
        row(owed, 4_000, 4_000)
        row(other, 2_000, 500)
        assertEquals(4_000L, cutoffBank())
        assertTrue(repo.unlinkTransactionFromSettlement(id))
        val unlinked = mark("non-wallet unlink")
        assertFalse(repo.unlinkTransactionFromSettlement(id))
        assertEquals(unlinked, snapshot())
        money(4_000, 6_000)
        conserved(4_000, 1_500, -4_500)
        row(owed, 4_000, 0)
        row(other, 2_000, 0)
        allocations(id)
        assertFalse(tx(id).affectsWalletBalance)
        assertFalse(tx(id).keepInAccountBalance)
        assertNull(tx(id).originalExpenseId)
        repo.linkTransactionToSettlement(id, person, excludeFromCalculations = false)
        allocations(id, owed to 4_000L, other to 500L, wallet = false)
        assertEquals(identity, tx(id).syncId)
        money(4_000, 1_500)
        repo.deleteTransaction(id)
        money(4_000, 6_000)
        inverseAgain(id)
    }

    @Test fun ir03_cashLinkEditMovesOnlyTheOriginalEffectToCard() = scenario {
        val owed = dinner()
        val id = repo.addTransaction(entry(1_000, INCOME).copy(dateEpochDay = date + 1))
        val identity = tx(id).syncId
        money(5_000, 4_000)
        val person = db.people().getByNormalizedName("ava")!!.id
        val link = repo.linkTransactionToSettlement(id, person)
        val linked = mark("cash link")
        assertEquals(link, repo.linkTransactionToSettlement(id, person))
        assertEquals(linked, snapshot())
        money(5_000, 3_000)
        conserved(4_000, 4_000)
        repo.updateTransaction(tx(id).copy(accountId = 2, amountPaise = 1_500))
        money(4_000, 2_500, card = 8_500)
        Paise(bank = cash() - 5_000, cardDebt = 8_500 - 10_000L, due = due() - 3_000).checkPosting()
        assertEquals(identity, tx(id).syncId)
        allocations(id, owed to 1_500L)
        row(owed, 4_000, 1_500)
        val history = NetWorthCalculator.reconstructHistoricalAccounts(db.accounts().getAll(),
            db.transactions().getAll(), date, db.settlementAllocations().getAll())
        assertEquals(mapOf(1L to 4_000L, 2L to 10_000L), history.associate { it.id to it.balancePaise })
        assertTrue(repo.unlinkTransactionFromSettlement(id))
        money(4_000, 4_000, card = 8_500)
        row(owed, 4_000, 0)
        allocations(id)
        assertTrue(tx(id).keepInAccountBalance)
        repo.deleteTransaction(id)
        money(4_000, 4_000)
        inverseAgain(id)
    }

    private suspend fun MutationLedger.refuseAmbiguous(id: Long) {
        val person = db.people().getByNormalizedName("ava")!!.id
        suspend fun refused(action: suspend () -> Unit) {
            val before = snapshot()
            val failure = runCatching { action() }.exceptionOrNull()
            assertEquals("Rejected mutation must leave every row unchanged", before, snapshot())
            assertTrue(failure.toString(), failure is IllegalStateException &&
                failure.message.orEmpty().contains("wallet", ignoreCase = true))
        }
        refused { repo.updateTransaction(tx(id).copy(amountPaise = 900)) }
        refused { repo.linkTransactionToSettlement(id, person) }
        refused { repo.updateTransactionAndLinkSettlement(tx(id).copy(description = "Edited"), person) }
        refused { repo.unlinkTransactionFromSettlement(id) }
        refused { repo.deleteTransaction(id) }
    }

    @Test fun ir03_failedCashEditRollsBackWalletAndAllocationThenRetries() = scenario {
        val owed = dinner()
        val id = collect(owed, 1_000)
        val edited = tx(id).copy(amountPaise = 1_500)
        val before = snapshot()
        val writes = mutableListOf<String>()
        SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
            override fun onLocalMutation(table: String) {
                writes += table
                if (writes.count { it == SyncTables.SETTLEMENT_ALLOCATIONS } == 2) {
                    error("Injected after replacement allocation")
                }
            }
        })
        try {
            val failure = runCatching { repo.updateTransaction(edited) }.exceptionOrNull()
            assertEquals("Injected after replacement allocation", failure?.message)
            assertTrue(SyncTables.ACCOUNTS in writes && SyncTables.TRANSACTIONS in writes)
        } finally {
            SyncCoordinatorProvider.reset()
        }
        assertEquals(before, snapshot())
        money(5_000, 3_000)
        row(owed, 4_000, 1_000)
        allocations(id, owed to 1_000L)
        repo.updateTransaction(edited)
        mark("cash edit retry")
        assertEquals(edited.syncId, tx(id).syncId)
        money(5_500, 2_500)
        conserved(5_000, 3_000)
        row(owed, 4_000, 1_500)
        allocations(id, owed to 1_500L)
        repo.deleteTransaction(id)
        money(4_000, 4_000)
        inverseAgain(id)
    }

    @Test fun ir03_mixedAllocationFlagsRejectEveryInverse() = scenario {
        val owed = dinner()
        add(9, 2_000)
        val id = repo.addTransaction(entry(4_500, INCOME))
        repo.linkTransactionToSettlement(id, db.people().getByNormalizedName("ava")!!.id)
        val other = db.settlementAllocations().getByTransactionId(id).single { it.owedId == 9L }
        db.settlementAllocations().update(other.copy(affectedAccountBalance = false))
        db.transactions().update(tx(id).copy(keepInAccountBalance = false))
        refuseAmbiguous(id)
        money(8_500, 1_500)
        row(owed, 4_000, 4_000)
        row(9, 2_000, 500)
    }

    @Test fun ir03_walletVetoConflictingWithPaidAllocationIsAmbiguous() = scenario {
        val owed = dinner()
        val id = collect(owed, 1_000)
        db.transactions().update(tx(id).copy(affectsWalletBalance = false, keepInAccountBalance = false))
        refuseAmbiguous(id)
        money(5_000, 3_000)
        allocations(id, owed to 1_000L)
    }

    @Test fun ir03_sourceAndMatchingDescriptionAloneDoNotProveCash() = scenario {
        val owed = dinner()
        val source = row(owed, 4_000, 0).sourceTransactionId
        val id = db.transactions().insert(entry(1_000, INCOME).copy(originalExpenseId = source,
            description = "Settlement from Ava", isExcludedFromCalculations = true))
        refuseAmbiguous(id)
        reject("ambiguous receipt on shared source") { repo.deleteTransaction(source!!) }
        money(4_000, 4_000)
        row(owed, 4_000, 0)
    }

    @Test fun ir03_legacyLinkedOwedAloneDoesNotProveCash() = scenario {
        dinner()
        val id = db.transactions().insert(entry(1_000, INCOME).copy(isExcludedFromCalculations = true))
        db.owed().insert(OwedEntity(personName = "Ava", amountPaise = 0, originalAmountPaise = 1_000,
            repaidAmountPaise = 1_000, direction = OWED_TO_ME, linkedTransactionId = id, isSettlement = true))
        refuseAmbiguous(id)
        money(4_000, 4_000)
    }

    @Test fun ir03_v1MissingAllocationFlagCannotDefaultToCash() = scenario {
        val owed = dinner()
        val id = repo.addTransaction(entry(1_000, INCOME).copy(isExcludedFromCalculations = true))
        repo.linkTransactionToSettlement(id, db.people().getByNormalizedName("ava")!!.id)
        val backup = BackupRepository(db)
        val payload = JSONObject(backup.export())
        val link = payload.getJSONArray("settlementAllocations").getJSONObject(0)
        assertEquals(false, link.remove("affectedAccountBalance"))
        reject("lost wallet flag") { backup.restore(payload.toString()) }
        money(4_000, 3_000)
        allocations(id, owed to 1_000L, wallet = false)
    }

    @Test fun ir03_oldNonCashAllocationSurvivesSourceDeletion() = scenario {
        val owed = dinner()
        val source = row(owed, 4_000, 0).sourceTransactionId!!
        val id = repo.addTransaction(entry(1_000, INCOME).copy(isExcludedFromCalculations = true))
        repo.linkTransactionToSettlement(id, db.people().getByNormalizedName("ava")!!.id)
        db.transactions().update(tx(id).copy(affectsWalletBalance = true))
        val identity = tx(id).syncId
        allocations(id, owed to 1_000L, wallet = false)
        repo.deleteTransaction(source)
        mark("source detached")
        money(10_000)
        assertNull(db.owed().getById(owed))
        allocations(id)
        assertEquals(identity, tx(id).syncId)
        assertNull(tx(id).originalExpenseId)
        assertFalse(tx(id).affectsWalletBalance)
        assertFalse(tx(id).keepInAccountBalance)
        repo.deleteTransaction(id)
        money(10_000)
        inverseAgain(id)
    }

    @Test fun ir03_oldNonCashDoesNotAlterInterestOrAuditHistory() = scenario {
        val owed = dinner()
        val account = db.accounts().getById(1)!!
        db.accounts().update(account.copy(balancePaise = 1_004_000, interestRateBps = 500,
            interestCreditFrequency = InterestCreditFrequency.DAILY.name))
        val id = repo.addTransaction(entry(1_000, INCOME).copy(isExcludedFromCalculations = true, dateEpochDay = date + 1))
        repo.linkTransactionToSettlement(id, db.people().getByNormalizedName("ava")!!.id)
        db.transactions().update(tx(id).copy(affectsWalletBalance = true))
        val before = mark("interest cutoff")
        val today = LocalDate.ofEpochDay(date + 2)
        val preview = repo.previewMissingDailyInterest(1, date, today)
        assertEquals(1_004_000L, preview.missingDays.first().eodBalancePaise)
        assertEquals(-6_000L, repo.auditDataHealth(today).balanceAudits.single { it.account.id == 1L }.ledgerNetPaise)
        assertEquals(before, snapshot())
        allocations(id, owed to 1_000L, wallet = false)
        money(1_004_000, 3_000)
    }

    @Test fun ir03_provenLegacyRecoveryReversesOnce() = scenario {
        val owed = dinner()
        val original = row(owed, 4_000, 0)
        db.owed().update(original.copy(amountPaise = 3_000, repaidAmountPaise = 1_000))
        db.accounts().update(db.accounts().getById(1)!!.copy(balancePaise = 5_000))
        val id = db.transactions().insert(entry(1_000, INCOME).copy(originalExpenseId = original.sourceTransactionId,
            description = "Settlement from Ava", isExcludedFromCalculations = true,
            keepInAccountBalance = true, dateEpochDay = date + 1))
        BackupRepository(db).apply { restore(export()) }
        mark("legacy kept recovery")
        money(5_000, 3_000)
        allocations(id)
        assertEquals(4_000L, cutoffBank())
        repo.deleteTransaction(id)
        money(4_000, 4_000)
        conserved(5_000, 3_000)
        row(owed, 4_000, 0)
        assertNull(db.transactions().getById(id))
        inverseAgain(id)
    }

    @Test fun ir18_explicitUnlinkThenReplayAndRelink() = scenario {
        val owed = dinner()
        val receipt = collect(owed, 1_000)
        assertTrue(repo.unlinkTransactionFromSettlement(receipt))
        val unlinked = mark("explicit unlink")
        money(5_000, 4_000)
        row(owed, 4_000, 0)
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        assertNull(tx(receipt).originalExpenseId)
        assertTrue(tx(receipt).keepInAccountBalance)
        assertFalse(repo.unlinkTransactionFromSettlement(receipt))
        assertEquals(unlinked, snapshot())
        repo.linkTransactionToSettlement(receipt, db.people().getByNormalizedName("ava")!!.id)
        mark("relink")
        money(5_000, 3_000)
        allocations(receipt, owed to 1_000L)
        repo.deleteTransaction(receipt)
        mark("delete relink")
        money(4_000, 4_000)
    }

    @Test fun ir04_renameThenEditPreservesOwedIdentity() = scenario {
        val owed = dinner()
        val receipt = collect(owed, 1_000)
        val person = db.people().getByNormalizedName("ava")!!.id
        repo.renamePerson(person, "Bea")
        mark("rename")
        money(5_000, 3_000)
        row(owed, 4_000, 1_000, name = "Bea")
        val linkedName = db.settlementAllocations().getByTransactionId(receipt).single().personName
        repo.updateTransaction(tx(receipt).copy(amountPaise = 1_500))
        mark("edited after rename")
        money(5_500, 2_500)
        assertEquals(listOf("Bea" to 2_500L), db.owed().getAll().map { it.personName to it.amountPaise })
        assertEquals("Bea", linkedName)
        allocations(receipt, owed to 1_500L, name = "Bea")
        row(owed, 4_000, 1_500, name = "Bea")
        assertEquals(person, db.people().getByNormalizedName("bea")!!.id)
    }

    @Test fun ir04_originalScenarioOracleConservationAndExactReversal() = scenario {
        val model = MoneyOracle(Paise(bank = 10_000, cardDebt = 10_000))
        val owed = dinner()
        model.post("dinner", Paise.sharedExpense(6_000, 2_000, 4_000))
        val receipt = collect(owed, 1_000)
        model.post("receipt", Paise.settlement(1_000))

        val person = db.people().getByNormalizedName("ava")!!
        val owedBefore = db.owed().getById(owed)!!
        val allocBefore = db.settlementAllocations().getByTransactionId(receipt).single()
        val receiptBefore = tx(receipt)
        val sourceTxBefore = tx(owedBefore.sourceTransactionId!!)

        repo.renamePerson(person.id, "Bea")
        val renamed = mark("oracle rename Ava->Bea")
        assertEquals(model.snapshot.totals.bank, cash())
        assertEquals(model.snapshot.totals.due, due())
        assertEquals(person.id, db.people().getByNormalizedName("bea")!!.id)
        assertEquals(person.syncId, db.people().getByNormalizedName("bea")!!.syncId)
        assertNull(db.people().getByNormalizedName("ava"))
        assertEquals(owedBefore.syncId, db.owed().getById(owed)!!.syncId)
        assertEquals(allocBefore.syncId, db.settlementAllocations().getByTransactionId(receipt).single().syncId)
        assertEquals(receiptBefore.syncId, tx(receipt).syncId)
        assertEquals(sourceTxBefore.syncId, tx(sourceTxBefore.id).syncId)
        assertEquals("Bea", tx(sourceTxBefore.id).sharedWith)

        val expectedEdited = model.edit("receipt", Paise.settlement(1_500))
        repo.updateTransaction(tx(receipt).copy(amountPaise = 1_500))
        mark("oracle edited 1000->1500")
        money(expectedEdited.bank, expectedEdited.due)
        assertEquals(5_500L, cash())
        assertEquals(2_500L, due())
        assertEquals(receiptBefore.syncId, tx(receipt).syncId)
        assertEquals(listOf("Bea" to 2_500L), db.owed().getAll().map { it.personName to it.amountPaise })
        allocations(receipt, owed to 1_500L, name = "Bea")
        row(owed, 4_000, 1_500, name = "Bea")
        conserved(10_000 - 6_000, 4_000)

        val expectedReversed = model.reverse("receipt")
        repo.deleteTransaction(receipt)
        mark("oracle reversed after rename")
        money(expectedReversed.bank, expectedReversed.due)
        assertEquals(4_000L, cash())
        assertEquals(4_000L, due())
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        row(owed, 4_000, 0, name = "Bea")
        inverseAgain(receipt)
    }

    @Test fun ir04_renameWithMultipleOpenPartialFullLinkedAndSchedules() = scenario {
        val model = MoneyOracle(Paise(bank = 10_000, cardDebt = 10_000))
        val catId = db.categories().getAll().single { it.externalKey == "default_expense_food_dining" }.id
        val o1 = dinner() // 4,000 OWED_TO_ME
        model.post("dinner1", Paise.sharedExpense(6_000, 2_000, 4_000))
        val split2 = SharedExpenseHelper.serialize(
            SplitDetails("You", SplitMethod.CUSTOM, listOf("You", "Ava"), mapOf("You" to 1_000L, "Ava" to 2_000L))
        )
        val s2 = repo.addTransaction(
            entry(3_000).copy(
                categoryId = catId, isShared = true, mySharePaise = 1_000,
                sharedWith = "Ava", splitDetails = split2, dateEpochDay = date + 1,
            )
        )
        model.post("dinner2", Paise.sharedExpense(3_000, 1_000, 2_000))
        val o2 = db.owed().getBySourceTransactionId(s2).single().id
        val o3 = db.owed().insert(
            OwedEntity(
                personName = "Ava", amountPaise = 1_500, originalAmountPaise = 1_500,
                direction = OWED_TO_ME, dateEpochDay = date + 2,
            )
        )
        val scheduleId = repo.addRecurringTransaction(
            RecurringTransactionEntity(
                description = "Shared WiFi", amountPaise = 1_000, categoryId = catId, accountId = 1,
                startDateEpochDay = date + 10, nextOccurrenceEpochDay = date + 10,
                isShared = true, mySharePaise = 500, sharedWith = "Ava",
            ),
            todayEpochDay = date,
        )

        val avaId = db.people().getByNormalizedName("ava")!!.id
        // Fully settle o1 (4,000), link an existing receipt to o2 (1,000), partially settle o3 (500)
        val fullReceipt = repo.settleOwed(o1, 4_000, 1, date + 3)
        val existingIncome = repo.addTransaction(
            entry(1_000, INCOME).copy(dateEpochDay = date + 3, description = "UPI Ava")
        )
        repo.linkTransactionToSettlement(existingIncome, avaId)
        val partialReceipt = repo.settleOwed(o3, 500, 1, date + 3)

        // Add opposing I_OWE (500) and settle net 1,000 spanning o4 (-500), o2 (1,000), o3 (500)
        val o4 = db.owed().insert(
            OwedEntity(
                personName = "Ava", amountPaise = 500, originalAmountPaise = 500,
                direction = I_OWE, dateEpochDay = date + 2,
            )
        )
        val manualModel = MoneyOracle(Paise(bank = model.snapshot.totals.bank, cardDebt = 10_000, due = 7_000))
        manualModel.post("full", Paise.settlement(4_000))
        manualModel.post("linked", Paise.settlement(1_000))
        manualModel.post("partial", Paise.settlement(500))
        val multiReceipt = repo.settlePersonNet("ava", 1_000, 1, date + 4)
        manualModel.post("multi", Paise.settlement(1_000))

        val beforeRenameBank = cash()
        repo.renamePerson(avaId, "Bea")
        mark("rename across full, partial, multi, linked, recurring")
        assertEquals(beforeRenameBank, cash())
        assertEquals(manualModel.snapshot.totals.due, due())
        row(o1, 4_000, 4_000, name = "Bea")
        row(o2, 2_000, 2_000, name = "Bea")
        row(o3, 1_500, 1_000, name = "Bea")
        row(o4, 500, 500, I_OWE, name = "Bea")
        allocations(fullReceipt, o1 to 4_000L, name = "Bea")
        allocations(existingIncome, o2 to 1_000L, name = "Bea")
        allocations(partialReceipt, o3 to 500L, name = "Bea")
        allocations(multiReceipt, o4 to -500L, o2 to 1_000L, o3 to 500L, name = "Bea")
        assertEquals("Bea", db.recurringTransactions().getById(scheduleId)!!.sharedWith)
        val s2Split = SharedExpenseHelper.deserialize(tx(s2).splitDetails)!!
        assertEquals(listOf("You", "Bea"), s2Split.participants)
        assertEquals(mapOf("You" to 1_000L, "Bea" to 2_000L), s2Split.shares)

        // Edit fully settled receipt down (4,000 -> 3,500), reverse multi, edit linked existing receipt (1,000 -> 1,500)
        repo.updateTransaction(tx(fullReceipt).copy(amountPaise = 3_500))
        manualModel.edit("full", Paise.settlement(3_500))
        repo.deleteTransaction(multiReceipt)
        manualModel.reverse("multi")
        repo.updateTransaction(tx(existingIncome).copy(amountPaise = 1_500))
        manualModel.edit("linked", Paise.settlement(1_500))
        mark("post-rename edits across full/linked/multi")

        money(manualModel.snapshot.totals.bank, manualModel.snapshot.totals.due)
        row(o1, 4_000, 4_000, name = "Bea")
        row(o2, 2_000, 1_500, name = "Bea")
        row(o3, 1_500, 500, name = "Bea")
        row(o4, 500, 500, I_OWE, name = "Bea")
        allocations(existingIncome, o4 to -500L, o1 to 500L, o2 to 1_500L, name = "Bea")

        // Collect exact net remainder under Bea (o2: 500 + o3: 1,000 = 1,500)
        val netClose = repo.settlePersonNet("bea", 1_500, 1, date + 5)
        manualModel.post("netClose", Paise.settlement(1_500))
        money(manualModel.snapshot.totals.bank, 0)
        allocations(netClose, o2 to 500L, o3 to 1_000L, name = "Bea")
        assertTrue(db.owed().getAll().all { it.personName == "Bea" && it.amountPaise == 0L })
    }

    @Test fun ir04_renameWithExcludedNonCashAndGroupedRoundOffSettlements() = scenario {
        val o1 = dinner()
        val o2 = db.owed().insert(
            OwedEntity(
                personName = "Ava", amountPaise = 3_000, originalAmountPaise = 3_000,
                direction = OWED_TO_ME, dateEpochDay = date + 1,
            )
        )
        val nonCashId = repo.addTransaction(
            entry(1_000, INCOME).copy(
                dateEpochDay = date + 1, isExcludedFromCalculations = true,
                affectsWalletBalance = false, description = "Gift offset",
            )
        )
        val avaId = db.people().getByNormalizedName("ava")!!.id
        repo.linkTransactionToSettlement(nonCashId, avaId, excludeFromCalculations = true)
        val grouped = repo.settleOwedWithRoundOff(o2, 2_400, 1, date + 2)
        val cashId = grouped.cashTransactionId!!
        val roundOffId = grouped.roundOffTransactionId!!
        money(6_400, 3_000)

        repo.renamePerson(avaId, "Bea")
        mark("rename with non-cash and grouped round-off")
        money(6_400, 3_000)
        allocations(nonCashId, o1 to 1_000L, wallet = false, name = "Bea")
        allocations(cashId, o2 to 2_400L, wallet = true, name = "Bea")
        allocations(roundOffId, o2 to 600L, wallet = false, name = "Bea")

        // Delete non-cash receipt -> zero bank change, Bea o1 restored to 4,000
        repo.deleteTransaction(nonCashId)
        money(6_400, 4_000)
        row(o1, 4_000, 0, name = "Bea")

        // Atomic group delete -> reverses 2,400 cash and 600 round-off, Bea o2 restored to 3,000
        repo.deleteTransaction(cashId, deleteLinkedSettlementGroup = true)
        money(4_000, 7_000)
        row(o2, 3_000, 0, name = "Bea")
        assertTrue(db.settlementAllocations().getAll().isEmpty())
    }

    @Test fun ir04_renameWithCurrentCarryAndReplay() = carryAfterRename(legacy = false)
    @Test fun ir04_renameWithLegacyCarryAndReplay() = carryAfterRename(legacy = true)

    private fun carryAfterRename(legacy: Boolean) = scenario {
        val origin = advance(legacy, mixed = true)
        val preCommand = SettlementCommand(SettlementTarget.Person("ava"), OWED_TO_ME, 1_000, 1, dateEpochDay = date + 2)
        val preReceipt = repo.confirmSettlement(preCommand).cashTransactionId!!
        money(111_000, 54_050)

        val avaId = db.people().getByNormalizedName("ava")!!.id
        repo.renamePerson(avaId, "Bea")
        mark("rename carry legacy=$legacy")
        money(111_000, 54_050)
        row(5, 4_950, 4_950, I_OWE, name = "Bea")
        row(11, 10_000, 10_000, I_OWE, name = "Bea")
        row(12, 70_000, 15_950, OWED_TO_ME, name = "Bea")
        allocations(origin, 1L to 400L, 2L to 4_650L, 3L to 10_000L, 4L to -10_000L, name = "Bea")
        allocations(preReceipt, 5L to -4_950L, 11L to -10_000L, 12L to 15_950L, name = "Bea")

        // Replaying the pre-rename keyed command returns the exact prior receipt with zero extra cash
        assertEquals(preReceipt, repo.confirmSettlement(preCommand).cashTransactionId)
        money(111_000, 54_050)

        // Dependent origin change remains blocked under Bea; editing preReceipt works under Bea
        reject("dependent origin under Bea") { repo.deleteTransaction(origin) }
        repo.updateTransaction(tx(preReceipt).copy(amountPaise = 55_050))
        money(165_050, 0)
        allocations(preReceipt, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L, name = "Bea")

        // Reverse preReceipt and verify delayed replay of pre-rename command rejects
        repo.deleteTransaction(preReceipt)
        reject("delayed replay after rename and reversal") { repo.confirmSettlement(preCommand) }
        money(110_000, 55_050)
        row(5, 4_950, 0, I_OWE, name = "Bea")
        row(11, 10_000, 0, I_OWE, name = "Bea")
        row(12, 70_000, 0, OWED_TO_ME, name = "Bea")

        // Re-settle via Bea command, reverse, then reverse unused origin under Bea
        val beaCommand = SettlementCommand(SettlementTarget.Person("bea"), OWED_TO_ME, 55_050, 1, dateEpochDay = date + 3)
        val beaReceipt = repo.confirmSettlement(beaCommand).cashTransactionId!!
        assertEquals(beaReceipt, repo.confirmSettlement(beaCommand).cashTransactionId)
        money(165_050, 0)
        repo.deleteTransaction(beaReceipt)
        reject("delayed replay of Bea command") { repo.confirmSettlement(beaCommand) }
        repo.deleteTransaction(origin)
        money(100_000, 65_050)
        assertNull(db.owed().getById(5))
    }

    @Test fun ir04_caseOnlyWhitespaceSequentialReuseAndPortableRestore() = scenario {
        val owed = dinner()
        val receipt = collect(owed, 1_000)
        val personId = db.people().getByNormalizedName("ava")!!.id
        val personSync = db.people().getById(personId)!!.syncId

        // Case-only renames + whitespace normalization
        repo.renamePerson(personId, "ava")
        assertEquals("ava", db.people().getById(personId)!!.name)
        assertEquals("ava", db.owed().getById(owed)!!.personName)
        assertEquals("ava", db.settlementAllocations().getByTransactionId(receipt).single().personName)

        repo.renamePerson(personId, "  AVA   Maria  ")
        assertEquals("AVA Maria", db.people().getById(personId)!!.name)
        assertEquals("ava maria", db.people().getById(personId)!!.normalizedName)
        assertEquals("AVA Maria", db.owed().getById(owed)!!.personName)
        assertEquals("AVA Maria", db.settlementAllocations().getByTransactionId(receipt).single().personName)

        // Sequential renames to Bea then Cara
        repo.renamePerson(personId, "Bea")
        repo.renamePerson(personId, "Cara")
        assertEquals(personSync, db.people().getById(personId)!!.syncId)
        row(owed, 4_000, 1_000, name = "Cara")
        allocations(receipt, owed to 1_000L, name = "Cara")

        // Reuse the old name "Ava" for a genuinely separate person
        val newAvaId = repo.createPerson("Ava")
        assertNotEquals(personId, newAvaId)
        assertNotEquals(personSync, db.people().getById(newAvaId)!!.syncId)
        // New Ava with equal opposing manual entries can square off without Cara's allocations interfering
        val newAvaMin = db.owed().insert(
            OwedEntity(
                personName = "Ava", amountPaise = 500, originalAmountPaise = 500,
                direction = I_OWE, dateEpochDay = date + 2,
            )
        )
        val newAvaPlus = db.owed().insert(
            OwedEntity(
                personName = "Ava", amountPaise = 500, originalAmountPaise = 500,
                direction = OWED_TO_ME, dateEpochDay = date + 2,
            )
        )
        assertEquals(2, repo.squareOffPersonBalances("ava"))
        row(newAvaMin, 500, 500, I_OWE, name = "Ava")
        row(newAvaPlus, 500, 500, OWED_TO_ME, name = "Ava")
        row(owed, 4_000, 1_000, name = "Cara")

        val newAvaOwed = db.owed().insert(
            OwedEntity(
                personName = "Ava", amountPaise = 2_000, originalAmountPaise = 2_000,
                direction = OWED_TO_ME, dateEpochDay = date + 2,
            )
        )

        // Editing Cara's receipt never touches new Ava
        repo.updateTransaction(tx(receipt).copy(amountPaise = 1_500))
        money(5_500, 4_500) // Cara 2,500 + new Ava 2,000
        row(owed, 4_000, 1_500, name = "Cara")
        row(newAvaOwed, 2_000, 0, name = "Ava")
        allocations(receipt, owed to 1_500L, name = "Cara")

        // Portable v1 export/restore preserves both Cara and new Ava and post-restore edits
        val exported = BackupRepository(db).export()
        BackupRepository(db).restore(exported)
        mark("v1 restore Cara and new Ava")
        val caraAfter = db.people().getByNormalizedName("cara")!!
        val avaAfter = db.people().getByNormalizedName("ava")!!
        assertNotEquals(caraAfter.id, avaAfter.id)
        row(owed, 4_000, 1_500, name = "Cara")
        row(newAvaOwed, 2_000, 0, name = "Ava")
        allocations(receipt, owed to 1_500L, name = "Cara")

        repo.deleteTransaction(receipt)
        money(4_000, 6_000) // Cara 4,000 + new Ava 2,000
        row(owed, 4_000, 0, name = "Cara")
        row(newAvaOwed, 2_000, 0, name = "Ava")
    }

    @Test fun ir04_collisionDivergenceAndStaleCommandRejection() = scenario {
        val owed = dinner()
        val receipt = collect(owed, 1_000)
        val sourceTx = tx(db.owed().getById(owed)!!.sourceTransactionId!!)
        val preRenameOwed = db.owed().getById(owed)!!
        val preRenameCommand = SettlementCommand(SettlementTarget.Person("ava"), OWED_TO_ME, 3_000, 1, dateEpochDay = date + 2)
        val avaId = db.people().getByNormalizedName("ava")!!.id

        // Collision with existing active PersonEntity
        repo.createPerson("Bea")
        reject("existing person Bea") { repo.renamePerson(avaId, "Bea") }
        reject("existing person bea case") { repo.renamePerson(avaId, "  bea  ") }
        reject("reserved You") { repo.renamePerson(avaId, "You") }
        reject("reserved Me") { repo.renamePerson(avaId, "me") }

        // Collision with OwedEntity lacking PersonEntity
        db.owed().insert(
            OwedEntity(
                personName = "Cara", amountPaise = 0, originalAmountPaise = 100,
                repaidAmountPaise = 100, direction = OWED_TO_ME,
            )
        )
        reject("existing settled owed without PersonEntity") { repo.renamePerson(avaId, "Cara") }

        // Collision with shared recurring schedule lacking PersonEntity
        val catId = db.categories().getAll().single { it.externalKey == "default_expense_food_dining" }.id
        repo.addRecurringTransaction(
            RecurringTransactionEntity(
                description = "Club", amountPaise = 500, categoryId = catId, accountId = 1,
                startDateEpochDay = date, nextOccurrenceEpochDay = date + 30,
                isShared = true, mySharePaise = 250, sharedWith = "Dev",
            ),
            todayEpochDay = date,
        )
        reject("existing recurring schedule without PersonEntity") { repo.renamePerson(avaId, "Dev") }

        // Valid rename to unused "Elena"
        repo.renamePerson(avaId, "Elena")
        mark("renamed to Elena")

        // Stale pre-rename commands/editors fail cleanly without mutating financial records
        reject("stale person settlement command") { repo.confirmSettlement(preRenameCommand) }
        reject("stale OwedManageDialog update") {
            repo.updateOwed(preRenameOwed.copy(note = "Stale note"))
        }
        reject("stale shared expense editor") {
            repo.updateTransaction(sourceTx.copy(description = "Stale dinner"))
        }

        // Direct updateOwed cannot silently reassign counterparty on partially settled obligation
        val liveElenaOwed = db.owed().getById(owed)!!
        reject("direct updateOwed counterparty change") {
            repo.updateOwed(liveElenaOwed.copy(personName = "Bea"))
        }

        // Pre-existing corrupted historical divergence (stale alloc text "Ava" vs owed "Elena" while new Ava exists)
        val alloc = db.settlementAllocations().getByTransactionId(receipt).single()
        db.settlementAllocations().update(alloc.copy(personName = "Ava"))
        val newAvaId = repo.createPerson("Ava")
        val newAvaOwed = db.owed().insert(
            OwedEntity(
                personName = "Ava", amountPaise = 2_000, originalAmountPaise = 2_000,
                direction = OWED_TO_ME, dateEpochDay = date + 2,
            )
        )
        // Rename rejects pre-existing corrupted divergence without silently rewriting historical allocations
        reject("divergent historical allocation") { repo.renamePerson(avaId, "Farah") }
        reject("divergent historical allocation on reused name") { repo.renamePerson(newAvaId, "Gina") }

        // Future edit on receipt STILL resolves Elena via owedId and never touches new Ava!
        repo.updateTransaction(tx(receipt).copy(amountPaise = 1_500))
        money(5_500, 4_500)
        row(owed, 4_000, 1_500, name = "Elena")
        row(newAvaOwed, 2_000, 0, name = "Ava")
        allocations(receipt, owed to 1_500L, name = "Elena")
    }

    @Test fun ir04_injectedRenameFailuresRestoreCompleteSnapshotAndRetry() = scenario {
        val catId = db.categories().getAll().single { it.externalKey == "default_expense_food_dining" }.id
        val owed = dinner()
        val receipt = collect(owed, 1_000)
        val schedId = repo.addRecurringTransaction(
            RecurringTransactionEntity(
                description = "Shared", amountPaise = 500, categoryId = catId, accountId = 1,
                startDateEpochDay = date, nextOccurrenceEpochDay = date + 30,
                isShared = true, mySharePaise = 250, sharedWith = "Ava",
            ),
            todayEpochDay = date,
        )
        val avaId = db.people().getByNormalizedName("ava")!!.id
        val before = mark("before rename failure injection")

        for (faultTable in listOf(
            SyncTables.TRANSACTIONS,
            SyncTables.OWED,
            SyncTables.SETTLEMENT_ALLOCATIONS,
            SyncTables.RECURRING_TRANSACTIONS,
            SyncTables.PEOPLE,
        )) {
            SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
                override fun onLocalMutation(table: String) {
                    if (table == faultTable) {
                        if (faultTable == SyncTables.PEOPLE) throw CancellationException("Cancel rename at $table")
                        error("Abort rename at $table")
                    }
                }
            })
            try {
                val err = runCatching { repo.renamePerson(avaId, "Bea") }.exceptionOrNull()
                assertNotNull("Missing abort for $faultTable", err)
            } finally {
                SyncCoordinatorProvider.reset()
            }
            assertEquals("Snapshot mutated on $faultTable rollback", before, snapshot())
            row(owed, 4_000, 1_000, name = "Ava")
            allocations(receipt, owed to 1_000L, name = "Ava")
            assertEquals("Ava", db.recurringTransactions().getById(schedId)!!.sharedWith)
        }

        repo.renamePerson(avaId, "Bea")
        mark("retried rename after injected failures")
        row(owed, 4_000, 1_000, name = "Bea")
        allocations(receipt, owed to 1_000L, name = "Bea")
        assertEquals("Bea", db.recurringTransactions().getById(schedId)!!.sharedWith)
        repo.updateTransaction(tx(receipt).copy(amountPaise = 1_500))
        money(5_500, 2_500)
        row(owed, 4_000, 1_500, name = "Bea")
    }

    @Test fun ir05_changePayerAfterReceipt() = unsafeShare {
        it.copy(splitDetails = SharedExpenseHelper.serialize(SplitDetails(
            payer = "Ava", splitMethod = SplitMethod.CUSTOM, participants = listOf("You", "Ava"),
            shares = mapOf("You" to 2_000L, "Ava" to 4_000L))))
    }

    @Test fun ir05_shrinkBelowPaid() = unsafeShare { it.copy(mySharePaise = 5_000) }
    @Test fun ir05_removePaidParticipant() = unsafeShare { it.copy(isShared = false, sharedWith = "", mySharePaise = null) }
    @Test fun ir05_reassignPaidParticipant() = unsafeShare { it.copy(sharedWith = "Bea") }

    private fun unsafeShare(edit: (TransactionEntity) -> TransactionEntity) = scenario {
        val owed = dinner()
        val receipt = collect(owed, 3_000)
        val expense = tx(tx(receipt).originalExpenseId!!)
        reject("paid share") { repo.updateTransaction(edit(expense)) }
        money(7_000, 1_000)
        row(owed, 4_000, 3_000)
        allocations(receipt, owed to 3_000L)
    }

    @Test fun ir05_paidBoundaryIncreaseNoOpAndInverse() = scenario {
        val owed = dinner()
        val receipt = collect(owed, 3_000)
        val source = tx(receipt).originalExpenseId!!
        for ((self, share) in listOf(2_000L to 4_000L, 3_000L to 3_000L, 1_000L to 5_000L)) {
            repo.updateTransaction(tx(source).copy(mySharePaise = self))
            mark("share $share")
            money(7_000, subtractExact(share, 3_000))
            reporting(self)
            assertEquals(self, tx(source).mySharePaise)
            row(owed, share, 3_000)
            allocations(receipt, owed to 3_000L)
        }
        repo.deleteTransaction(receipt)
        mark("reverse after increase")
        money(4_000, 5_000)
        row(owed, 5_000, 0)
        inverseAgain(receipt)
    }

    @Test fun sw03_staleRename() = scenario {
        val stale = db.accounts().getById(1)!!
        val id = repo.addTransaction(entry(1_000))
        money(9_000)
        repo.updateAccount(stale.copy(name = "Renamed"))
        mark("stale rename")
        assertEquals("Renamed", db.accounts().getById(1)!!.name)
        assertEquals(SyncStatus.PENDING_CREATE, tx(id).syncStatus)
        assertEquals(1_000L, tx(id).amountPaise)
        money(9_000)
    }

    @Test fun sw06_identicalCardPaymentsDeleteOnlyOne() = scenario {
        repo.payCard(2, 1, 1_000, date)
        reporting(0)
        val first = db.cardPayments().getAll().single()
        money(9_000, card = 9_000)
        repo.payCard(2, 1, 1_000, date)
        mark("two payments")
        money(8_000, card = 8_000)
        val second = db.cardPayments().getAll().single { it.id != first.id }
        val a = first.transactionId!!
        val b = second.transactionId!!
        assertNotEquals(a, b)
        for (id in listOf(a, b)) {
            val t = tx(id)
            assertEquals(listOf(TRANSFER, 1L, 2L, 1_000L, date), listOf(t.type, t.accountId,
                t.destinationAccountId, t.amountPaise, t.dateEpochDay))
        }
        val peer = tx(b)
        repo.deleteTransaction(a)
        mark("delete first payment")
        inverseAgain(a)
        money(9_000, card = 9_000)
        reporting(0)
        assertEquals(listOf(peer), db.transactions().getAll())
        assertEquals(listOf(second), db.cardPayments().getAll())
    }

    private suspend fun MutationLedger.legacyCredit(card: Boolean = false): TransactionEntity {
        val account = db.accounts().getById(if (card) 2 else 1)!!
        db.accounts().update(account.copy(balancePaise = if (card) 8_000 else 12_000))
        val id = db.transactions().insert(entry(2_000, TRANSFER).copy(accountId = account.id,
            description = "Legacy import credit", externalHash = "synthetic-credit"))
        mark("historical credit")
        return tx(id)
    }

    @Test fun sw09_bankHistory() = history(false)
    @Test fun sw09_cardHistory() = history(true)
    private fun history(card: Boolean) = scenario {
        val credit = legacyCredit(card)
        val prior = NetWorthCalculator.reconstructHistoricalAccounts(db.accounts().getAll(),
            listOf(credit), date - 1).single { it.id == credit.accountId }
        repo.deleteTransaction(credit.id)
        mark("credit inverse")
        money(10_000)
        inverseAgain(credit.id)
        assertEquals(10_000L, prior.balancePaise)
    }

    @Test fun sw09_descriptionOnlyPreservesCredit() = scenario {
        val prior = legacyCredit()
        val before = snapshot()
        try {
            repo.updateTransaction(prior.copy(description = "Renamed credit"))
        } catch (e: IllegalArgumentException) {
            assertEquals(before, snapshot())
            fail("Proven credit metadata rejected: ${e.message}")
        }
        mark("metadata")
        assertEquals("Renamed credit", tx(prior.id).description)
        assertEquals(prior.syncId, tx(prior.id).syncId)
        money(12_000)
    }

    @Test fun sw09_convertBankCreditToFundedTransfer() = scenario {
        val prior = legacyCredit()
        repo.updateTransaction(prior.copy(destinationAccountId = 2))
        mark("convert")
        assertEquals(prior.syncId, tx(prior.id).syncId)
        assertEquals(2L, tx(prior.id).destinationAccountId)
        val bank = cash()
        val card = db.accounts().getById(2)!!.balancePaise
        repo.deleteTransaction(prior.id)
        mark("conversion inverse")
        assertEquals(listOf(8_000L, 8_000L, 10_000L), listOf(bank, card, cash()))
        money(10_000)
    }

    @Test fun sw14_lastValidCreditThenOverflow() = scenario {
        db.accounts().update(db.accounts().getById(1)!!.copy(balancePaise = subtractExact(Long.MAX_VALUE, 1)))
        val id = repo.addTransaction(entry(1, INCOME))
        mark("last valid credit")
        money(Long.MAX_VALUE)
        reject("max + 1") { repo.addTransaction(entry(1, INCOME)) }
        assertEquals(id, db.transactions().getAll().single().id)
    }

    @Test fun sw14_secondLegOverflowLeavesBothAccountsIntact() = scenario {
        db.accounts().update(db.accounts().getById(2)!!.copy(balancePaise = Long.MIN_VALUE))
        reject("card minimum minus one") { repo.addTransaction(entry(1, TRANSFER).copy(destinationAccountId = 2)) }
    }

    @Test fun sw14_editOverflow() = scenario {
        db.accounts().update(db.accounts().getById(1)!!.copy(balancePaise = subtractExact(Long.MAX_VALUE, 1)))
        val id = repo.addTransaction(entry(1, INCOME))
        money(Long.MAX_VALUE)
        reject("edited credit") { repo.updateTransaction(tx(id).copy(amountPaise = 2)) }
    }

    @Test fun sw14_inverseOverflow() = scenario {
        db.accounts().update(db.accounts().getById(1)!!.copy(balancePaise = Long.MAX_VALUE))
        val expense = repo.addTransaction(entry(1))
        repo.addTransaction(entry(1, INCOME))
        money(Long.MAX_VALUE)
        reject("inverse at maximum") { repo.deleteTransaction(expense) }
    }

    @Test fun sw36_linkedPrincipalCannotBeResetBeforeInverse() = scenario {
        val loan = repo.addLoan(LoanEntity(name = "Synthetic", originalPrincipalPaise = 10_000,
            currentOutstandingPaise = 10_000, interestRateBps = 0, emiPaise = 2_000, nextDueEpochDay = date,
            remainingTenureMonths = 5, principalPaidPaise = 0, interestPaidPaise = 0))
        val receipt = repo.repayLoan(loan, 1, 2_000, date)
        val payment = tx(receipt)
        assertTrue(payment.isLoanRepayment && payment.isExcludedFromReports && payment.originalExpenseId == loan)
        money(8_000)
        reporting(0)
        val paid = db.loans().getById(loan)!!
        assertEquals(2_000L, paid.principalPaidPaise)
        assertEquals(8_000L, paid.currentOutstandingPaise)
        val before = snapshot()
        val failure = runCatching { repo.updateLoanDetails(paid.copy(
            principalPaidPaise = 0, currentOutstandingPaise = 10_000)) }.exceptionOrNull()
        val changed = before != mark("reset loan=${db.loans().getById(loan)}")
        money(8_000)
        assertEquals(payment, tx(receipt))
        repo.deleteTransaction(receipt)
        val restored = db.loans().getById(loan)!!
        mark("inverse loan=$restored")
        inverseAgain(receipt)
        money(10_000)
        assertEquals(listOf(true, false, 10_000L, 0L), listOf(failure is IllegalArgumentException ||
            failure is IllegalStateException, changed, restored.currentOutstandingPaise, restored.principalPaidPaise))
    }

    @Test fun ir21_currentGroupedCarry() = groupedCarry(false)
    @Test fun ir21_legacyGroupedCarry() = groupedCarry(true)

    private fun groupedCarry(legacy: Boolean) = scenario {
        advance(legacy)
        val group = repo.settlePersonWithRoundOff("ava", 4_900, 1, date + 2)
        val payment = group.cashTransactionId!!
        val adjustment = group.roundOffTransactionId!!
        mark("carry payment with 50 waived")
        val actual = listOf(cash(), due(), tx(payment).type, tx(adjustment).type)
        val links = db.settlementAllocations().getAll().filter { it.settlementTransactionId in setOf(payment, adjustment) }
        assertEquals(group.settlementGroupId, tx(payment).settlementGroupId)
        assertEquals(group.settlementGroupId, tx(adjustment).settlementGroupId)
        assertTrue(tx(adjustment).isSettlementRoundoff && !tx(adjustment).affectsWalletBalance)
        assertEquals(50L, tx(adjustment).amountPaise)
        reject("grouped carry edit") { repo.updateTransaction(tx(payment).copy(amountPaise = 4_800)) }
        repo.deleteTransaction(payment, true)
        mark("carry group inverse")
        money(110_000, -4_950)
        row(5, 4_950, 0, I_OWE)
        assertEquals(listOf(105_100L, 0L, EXPENSE, INCOME), actual)
        assertEquals(2, links.size)
        assertTrue(links.all { it.owedId == 5L && it.direction == I_OWE })
        assertEquals(mapOf(payment to (4_900L to true), adjustment to (50L to false)),
            links.associate { it.settlementTransactionId to (it.appliedPaise to it.affectedAccountBalance) })
    }

    @Test fun ir21_legacyOverLimitRejectsWithoutMutation() = scenario {
        advance(true, mixed = true)
        reject("one above true principal") { net(55_051) }
    }

    @Test fun ir21_currentOverLimitRejectsWithoutMutation() = scenario {
        advance(false, mixed = true)
        reject("one above true principal") { net(55_051) }
    }

    @Test fun ir21_sw14_walletOverflowRejectsSettlement() = scenario {
        db.accounts().update(db.accounts().getById(1)!!.copy(balancePaise = Long.MAX_VALUE))
        add(1, 1)
        reject("settlement wallet overflow") { net(1) }
    }

    @Test fun ir21_currentSuggestedThenZero() = suggested(false)
    @Test fun ir21_legacySuggestedThenZero() = suggested(true)

    private fun suggested(legacy: Boolean) = scenario {
        val origin = advance(legacy, mixed = true)
        val expected = MoneyOracle(Paise(bank = 110_000, due = 55_050))
            .post("net", Paise.settlement(55_050))
        val before = cash()
        val first = summary()
        val id = net(first.netAmountPaise)
        val checkpoint = mark("first suggested=${first.netSignedPaise}")
        val bank = cash()
        val netAfter = due()
        val second = summary()
        val attempt = runCatching { net(second.netAmountPaise.coerceAtLeast(1)) }
        val final = mark("second suggested=${second.netSignedPaise} result=$attempt")
        reporting(0)
        val delta = subtractExact(bank, before)
        val again = subtractExact(cash(), bank)
        assertEquals("wallet Δ=$delta,$again excess=${subtractExact(addExact(delta, again), 55_050)}",
            listOf(55_050L, OWED_TO_ME, 55_050L, 0L, 0L, 0L, 0L, expected.bank, expected.due, true, true),
            listOf(first.netSignedPaise, first.netDirection, delta, netAfter, second.netSignedPaise,
                again, subtractExact(netAfter, due()), cash(), due(),
                attempt.exceptionOrNull() is IllegalArgumentException, checkpoint == final))
        assertNotEquals(origin, id)
        settlement(id, 55_050)
        allocations(id, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
        assertEquals(7, db.owed().getAll().size)
        assertTrue(db.owed().getAll().all { it.amountPaise == 0L })
    }

    @Test fun ir21_currentPartialThenFullPayment() = partial(false, false)
    @Test fun ir21_currentPartialThenFullReceipt() = partial(false, true)
    @Test fun ir21_legacyPartialThenFullPayment() = partial(true, false)
    @Test fun ir21_legacyPartialThenFullReceipt() = partial(true, true)

    private fun partial(legacy: Boolean, outgoing: Boolean) = scenario {
        val origin = advance(legacy, outgoing)
        val direction = if (outgoing) OWED_TO_ME else I_OWE
        val first = if (outgoing) 2_000L else -2_000L
        val rest = if (outgoing) 2_950L else -2_950L
        val start = if (outgoing) 90_000L else 110_000L
        val suggestion = summary()
        val a = net(2_000)
        mark("partial suggested=${suggestion.netSignedPaise}")
        val partial = listOf(cash(), due(), db.owed().getById(5)!!.repaidAmountPaise)
        val b = net(2_950)
        mark("complete")
        assertEquals(listOf(addExact(start, first), rest, 2_000L, addExact(start, addExact(first, rest)), 0L),
            partial + listOf(cash(), due()))
        assertEquals(addExact(first, rest), suggestion.netSignedPaise)
        assertEquals(direction, suggestion.netDirection)
        assertEquals(1, suggestion.pendingEntryCount)
        assertNotEquals(a, b)
        settlement(a, first)
        settlement(b, rest)
        allocations(a, 5L to first)
        allocations(b, 5L to rest)
        val carry = row(5, 4_950, 4_950, direction)
        assertEquals(origin, carry.linkedTransactionId ?: carry.sourceTransactionId)
        reject("no principal") { net(1) }
        repo.deleteTransaction(b)
        mark("partial restored")
        money(addExact(start, first), rest)
        row(5, 4_950, 2_000, direction)
        allocations(a, 5L to first)
        inverseAgain(b)
    }

    @Test fun ir21_currentCorrectAmountThenInverse() = followUp(false, false)
    @Test fun ir21_legacyCorrectAmountThenInverse() = followUp(true, false)
    @Test fun ir21_currentEditThenInverse() = followUp(false, true)
    @Test fun ir21_legacyEditThenInverse() = followUp(true, true)

    private fun followUp(legacy: Boolean, edit: Boolean) = scenario {
        val origin = advance(legacy, mixed = true)
        val opening = db.owed().getAll().associateBy { it.id }
        val originalLinks = db.settlementAllocations().getAll().associateBy { it.id }
        val id = net(55_050)
        mark("correct input")
        money(165_050)
        conserved(110_000, 55_050)
        val syncId = tx(id).syncId
        val initial = db.settlementAllocations().getByTransactionId(id)
        val amount = if (edit) 50_000L else 55_050L
        if (edit) {
            repo.updateTransaction(tx(id).copy(amountPaise = amount, dateEpochDay = date + 3))
            mark("follow-up edit")
        }
        val remaining = subtractExact(55_050, amount)
        money(addExact(110_000, amount), remaining)
        conserved(165_050, 0)
        settlement(id, amount)
        assertEquals(syncId, tx(id).syncId)
        val applied = db.settlementAllocations().getByTransactionId(id)
        val rows = db.owed().getAll().associateBy { it.id }
        val postedDay = tx(id).dateEpochDay
        repo.deleteTransaction(id)
        mark("follow-up inverse")
        conserved(addExact(110_000, amount), remaining)
        money(110_000, 55_050)
        assertEquals(listOf(origin), db.transactions().getAll().map { it.id })
        assertEquals(originalLinks, db.settlementAllocations().getAll().associateBy { it.id })
        assertEquals(opening, db.owed().getAll().associate { it.id to it.copy(updatedAt = opening.getValue(it.id).updatedAt) })
        inverseAgain(id)
        fun signed(links: List<SettlementAllocationEntity>) = links.associate {
            assertTrue(it.affectedAccountBalance && it.settlementTransactionId == id && it.personName == "Ava")
            it.owedId to if (it.direction == OWED_TO_ME) it.appliedPaise else negateExact(it.appliedPaise)
        }
        assertEquals(mapOf(5L to -4_950L, 11L to -10_000L, 12L to subtractExact(70_000, remaining)), signed(applied))
        assertTrue(applied.all { it.dateEpochDay == postedDay })
        assertEquals(mapOf(5L to -4_950L, 11L to -10_000L, 12L to 70_000L), signed(initial))
        assertEquals(remaining, rows.getValue(12).amountPaise)
        assertEquals(4_950L, rows.getValue(5).repaidAmountPaise)
        assertEquals(10_000L, rows.getValue(11).repaidAmountPaise)
    }

    @Test fun ir21_currentOriginDeleteWithDependencies() = dependent(false, false)
    @Test fun ir21_legacyOriginDeleteWithDependencies() = dependent(true, false)
    @Test fun ir21_currentOriginEditWithDependencies() = dependent(false, true)
    @Test fun ir21_legacyOriginEditWithDependencies() = dependent(true, true)

    private fun dependent(legacy: Boolean, edit: Boolean) = scenario {
        // Establish a valid dependent allocation BEFORE projecting its origin into historical v1.
        // An excluded legacy carry could otherwise pass this test without any dependent at all.
        val origin = advance(false, mixed = true)
        val follow = net(55_050)
        if (legacy) restoreLegacy(5L to origin)
        allocations(follow, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
        money(165_050)
        val before = mark("dependent")
        val followCash = tx(follow)
        val result = runCatching {
            if (edit) repo.updateTransaction(tx(origin).copy(amountPaise = 9_000))
            else repo.deleteTransaction(origin)
        }
        val after = mark("origin edit=$edit result=$result")
        if (result.isFailure) {
            assertTrue(result.exceptionOrNull() is IllegalArgumentException || result.exceptionOrNull() is IllegalStateException)
            assertEquals(before, after)
        } else {
            assertEquals(followCash, tx(follow))
            if (edit) {
                assertEquals(9_000L, tx(origin).amountPaise)
                money(164_050, 1_000)
            } else {
                assertNull(db.transactions().getById(origin))
                money(155_050, 10_000)
            }
            // Do not prescribe which valid reallocation the owner must choose.
            val links = db.settlementAllocations().getByTransactionId(follow)
            assertEquals(55_050L, links.fold(0L) { n, l ->
                if (l.direction == OWED_TO_ME) addExact(n, l.appliedPaise) else subtractExact(n, l.appliedPaise)
            })
            assertTrue(links.all { it.personName == "Ava" && it.affectedAccountBalance })
        }
    }

    @Test fun ir21_legacyZeroRejectsWithoutCash() = zero(true)
    @Test fun ir21_currentZeroRejectsWithoutCash() = zero(false)
    private fun zero(legacy: Boolean) = scenario {
        advance(legacy)
        add(11, 4_950)
        money(110_000)
        reject("offsetting net") { net(4_950) }
        assertNull(summary().netDirection)
        assertEquals(0L, summary().netAmountPaise)
    }

    @Test fun ir21_multipleLegacyCarries() = multiple(true)
    @Test fun ir21_multipleCurrentCarries() = multiple(false)
    private fun multiple(legacy: Boolean) = scenario {
        repo.createPerson("Ava")
        val origins = listOf(200L, 300L).mapIndexed { i, amount ->
            val id = repo.addTransaction(entry(amount, INCOME).copy(isExcludedFromCalculations = false))
            val owed = db.owed().insert(OwedEntity(id = 201L + i, personName = "Ava", amountPaise = amount,
                originalAmountPaise = amount, direction = I_OWE, sourceTransactionId = id, dateEpochDay = date))
            owed to id
        }
        if (legacy) restoreLegacy(*origins.toTypedArray())
        add(11, 900)
        add(12, -100)
        money(10_500, 300)
        val offer = summary()
        val id = net(offer.netAmountPaise)
        mark("multiple suggested=${offer.netSignedPaise}")
        conserved(10_500, 300)
        money(10_800)
        assertEquals(300L, offer.netSignedPaise)
        settlement(id, 300)
        allocations(id, 201L to -200L, 202L to -300L, 11L to 900L, 12L to -100L)
        assertTrue(db.owed().getAll().all { it.amountPaise == 0L })
    }

    @Test fun ir21_legacyNonCash() = nonCash(true)
    @Test fun ir21_currentNonCash() = nonCash(false)
    private fun nonCash(legacy: Boolean) = scenario {
        val origin = advance(false)
        val payment = net(4_850)
        allocations(payment, 5L to -4_850L)
        if (legacy) restoreLegacy(5L to origin)
        money(105_150, -100)
        val result = repo.settlePersonWithRoundOff("ava", 0, null, date + 3)
        val id = result.roundOffTransactionId!!
        mark("zero cash")
        val adjustment = tx(id)
        assertNull(result.cashTransactionId)
        assertEquals(0L, adjustment.accountId)
        assertTrue(adjustment.isSettlementRoundoff && !adjustment.affectsWalletBalance)
        assertEquals(100L, adjustment.amountPaise)
        conserved(105_150, -100, -100)
        assertEquals(listOf(INCOME, 105_150L, 0L), listOf(adjustment.type, cash(), due()))
        allocations(id, 5L to -100L, wallet = false)
        repo.deleteTransaction(id)
        mark("waiver inverse")
        money(105_150, -100)
        row(5, 4_950, 4_850, I_OWE)
        inverseAgain(id)
    }

    @Test fun ir21_legacyPartialDependentThenExactInverse() = partialDependent(true)
    @Test fun ir21_currentPartialDependentThenExactInverse() = partialDependent(false)

    private fun partialDependent(legacy: Boolean) = scenario {
        val origin = advance(legacy)
        val payment = repo.settleOwed(5, 2_000, 1, date + 2)
        money(108_000, -2_950)
        conserved(110_000, -4_950)
        allocations(payment, 5L to -2_000L)
        val carry = row(5, 4_950, 2_000, I_OWE)
        val links = db.settlementAllocations().getAll()
        val originIdentity = tx(origin).syncId
        repo.updateTransaction(tx(origin).copy(description = "Reviewed payment"))
        mark("dependent metadata edit")
        assertEquals("Reviewed payment", tx(origin).description)
        assertEquals(originIdentity, tx(origin).syncId)
        assertEquals(carry, db.owed().getById(5))
        assertEquals(links, db.settlementAllocations().getAll())
        money(108_000, -2_950)
        reject("partially consumed origin") { repo.deleteTransaction(origin) }
        reject("dependent account change") { repo.updateTransaction(tx(origin).copy(accountId = 2)) }
        reject("dependent amount change") { repo.updateTransaction(tx(origin).copy(amountPaise = 9_999)) }
        reject("dependent unlink") { repo.unlinkTransactionFromSettlement(origin) }
        reject("direct carry deletion") { repo.deleteOwed(carry) }
        reject("direct carry reassignment") { repo.updateOwed(carry.copy(personName = "Bea")) }
        repo.deleteTransaction(payment)
        row(5, 4_950, 0, I_OWE)
        money(110_000, -4_950)
        repo.deleteTransaction(origin)
        mark("unused origin inverse")
        money(100_000, 5_050)
        conserved(110_000, -4_950)
        assertTrue(db.settlementAllocations().getAll().isEmpty())
        assertNull(db.owed().getById(5))
        listOf(400L, 4_650L, 10_000L, 10_000L).forEachIndexed { i, amount ->
            row(i + 1L, amount, 0, if (i == 3) I_OWE else OWED_TO_ME)
        }
        inverseAgain(origin)
    }

    @Test fun ir21_legacyKeyedFullAndPortableInverse() = keyedFull(true)
    @Test fun ir21_currentKeyedFullAndPortableInverse() = keyedFull(false)

    private fun keyedFull(legacy: Boolean) = scenario {
        val origin = advance(legacy, mixed = true)
        val command = SettlementCommand(SettlementTarget.Person("ava"), OWED_TO_ME, 55_050, 1, dateEpochDay = date + 2)
        val payment = repo.confirmSettlement(command)
        val receipt = payment.cashTransactionId!!
        val links = db.settlementAllocations().getByTransactionId(receipt).associate { it.id to it.syncId }
        val once = mark("keyed 55050")
        assertEquals(payment, repo.confirmSettlement(command))
        assertEquals(once, snapshot())
        reject("new confirmation at zero") {
            repo.confirmSettlement(SettlementCommand(command.target, OWED_TO_ME, 55_050, 1))
        }
        val payload = BackupRepository(db).export()
        BackupRepository(db).restore(payload)
        val restored = mark("v1 complete")
        assertEquals(payment, repo.confirmSettlement(command))
        assertEquals(restored, snapshot())
        assertEquals(links, db.settlementAllocations().getByTransactionId(receipt).associate { it.id to it.syncId })
        money(165_050)
        conserved(110_000, 55_050)
        allocations(receipt, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
        row(5, 4_950, 4_950, I_OWE)
        row(11, 10_000, 10_000, I_OWE)
        row(12, 70_000, 70_000)
        reject("restored dependent origin") { repo.deleteTransaction(origin) }
        repo.deleteTransaction(receipt)
        reject("delayed carry redelivery") { repo.confirmSettlement(command) }
        money(110_000, 55_050)
        row(5, 4_950, 0, I_OWE)
        row(11, 10_000, 0, I_OWE)
        row(12, 70_000, 0)
    }

    @Test fun ir21_legacyReturnOnCardWithNewExcess() = scenario {
        val origin = advance(true, outgoing = true)
        val payment = repo.addTransaction(entry(6_000, INCOME).copy(accountId = 2, dateEpochDay = date + 2))
        money(90_000, 4_950, 4_000)
        repo.linkTransactionToSettlement(payment, db.people().getByNormalizedName("ava")!!.id)
        val excess = db.owed().getBySourceTransactionId(payment).single()
        mark("second advance to card")
        money(90_000, -1_050, 4_000)
        Paise(cardDebt = -6_000, due = subtractExact(due(), 4_950)).checkPosting()
        row(5, 4_950, 4_950)
        row(excess.id, 1_050, 0, I_OWE)
        allocations(payment, 5L to 4_950L)
        reject("advance consumed by new excess") { repo.deleteTransaction(origin) }
        val refund = net(1_050)
        allocations(refund, excess.id to -1_050L)
        money(88_950, 0, 4_000)
        reject("nested dependency") { repo.deleteTransaction(payment) }
        repo.deleteTransaction(refund)
        repo.deleteTransaction(payment)
        mark("reversed nested excess")
        money(90_000, 4_950)
        row(5, 4_950, 0)
        assertNull(db.owed().getById(excess.id))
        repo.deleteTransaction(origin)
        money(100_000, -5_050)
        conserved(90_000, 4_950)
    }

    @Test fun ir21_historicalDeductionIsNotPrincipalAfterV1() = scenario {
        add(1, 1_000)
        val paid = repo.addTransaction(entry(400, INCOME))
        db.owed().insert(OwedEntity(id = 2, personName = "Ava", amountPaise = 400, direction = OWED_TO_ME,
            originalAmountPaise = 400, linkedTransactionId = paid, isSettlement = true))
        val payload = BackupRepository(db).export()
        BackupRepository(db).restore(payload)
        val view = PersonalLedgerCalculator.consolidateByPerson(db.owed().getAll(),
            db.settlementAllocations().getAll(), db.transactions().getAll()).single()
        assertEquals(600L, view.netSignedPaise)
        assertEquals(400L, view.settledLinkedOwedToMePaise)
        reject("cannot collect a deduction") { repo.settleOwed(2, 1, 1) }
        val receipt = net(600)
        allocations(receipt, 1L to 600L)
        row(1, 1_000, 600)
        row(2, 400, 0)
        assertEquals(11_000L, cash())
        reject("deduction already offsets remainder") { net(1) }
    }

    @Test fun ir21_ambiguousLegacyEvidenceRejectsAllCashPaths() = scenario {
        val origin = advance(true, mixed = true)
        val original = tx(origin)
        val carry = row(5, 4_950, 0, I_OWE)
        db.transactions().update(original.copy(amountPaise = 10_001))
        reject("unmatched excess") { net(55_050) }
        reject("single unmatched excess") { repo.settleOwed(5, 1, 1) }
        reject("grouped unmatched excess") { repo.settlePersonWithRoundOff("ava", 55_000, 1) }
        reject("ambiguous origin inverse") { repo.deleteTransaction(origin) }
        db.transactions().update(original)
        db.owed().update(carry.copy(direction = OWED_TO_ME))
        reject("conflicting direction") { net(1) }
        db.owed().update(carry.copy(linkedTransactionId = null))
        reject("missing payment") { net(1) }
        db.owed().update(carry.copy(amountPaise = 4_900, repaidAmountPaise = 50))
        reject("unexplained prior repayment") { net(1) }
        reject("missing dependency") { repo.deleteTransaction(origin) }
        money(110_000, 55_100)
    }

    @Test fun ir21_legacyAndCurrentHistoryAcrossOriginAndFollowUp() = scenario {
        val origin = advance(false)
        val receipt = net(4_950)
        allocations(receipt, 5L to -4_950L)
        for (legacy in listOf(false, true)) {
            if (legacy) restoreLegacy(5L to origin)
            val history = NetWorthCalculator.calculate(db.accounts().getAll(), db.transactions().getAll(),
                emptyList(), emptyList(), db.owed().getAll(), java.time.YearMonth.of(2026, 12),
                todayDate = LocalDate.of(2026, 12, 5), settlementAllocations = db.settlementAllocations().getAll())
            // On 5 Nov the manual seed is open. Both the 6 Nov advance and 7 Nov return lie in the future.
            assertEquals(95_050L, history.previousNetWorthPaise)
            assertEquals(95_050L, history.netWorthPaise)
            assertEquals(0L, history.netWorthDeltaPaise)
        }
    }

    @Test fun ir21_checkedCardEditAndReversalBoundaries() = scenario {
        advance(true, outgoing = true)
        val account = db.accounts().getById(2)!!
        db.accounts().update(account.copy(balancePaise = Long.MIN_VALUE))
        reject("card credit below minimum") { repo.settleOwed(5, 1, 2) }
        db.accounts().update(account.copy(balancePaise = Long.MIN_VALUE + 1))
        val receipt = repo.settleOwed(5, 1, 2)
        row(5, 4_950, 1)
        allocations(receipt, 5L to 1L)
        reject("card edit overflow") { repo.updateTransaction(tx(receipt).copy(amountPaise = 2)) }
        db.accounts().update(account.copy(balancePaise = Long.MAX_VALUE))
        reject("card inverse overflow") { repo.deleteTransaction(receipt) }
        money(90_000, 4_949, Long.MAX_VALUE)
    }

    @Test fun ir21_missingCarryCannotAuthorizeAnIncompleteInverse() = scenario {
        val origin = advance(false)
        db.owed().delete(row(5, 4_950, 0, I_OWE))
        reject("no residual to reverse") { repo.deleteTransaction(origin) }
        reject("cannot unlink with missing excess") { repo.unlinkTransactionFromSettlement(origin) }
        money(110_000)
        allocations(origin, 1L to 400L, 2L to 4_650L, 3L to 10_000L, 4L to -10_000L)
    }

    @Test fun ir21_legacyMixedSettlementRollbackThenRetry() = scenario {
        advance(true, mixed = true)
        val before = snapshot()
        val command = SettlementCommand(SettlementTarget.Person("ava"), OWED_TO_ME, 55_050, 1, dateEpochDay = date + 2)
        var count = 0
        SyncCoordinatorProvider.set(object : SyncCoordinator by NoOpSyncCoordinator {
            override fun onLocalMutation(table: String) {
                if (table == SyncTables.SETTLEMENT_ALLOCATIONS && ++count == 3) error("Abort after third allocation")
            }
        })
        try {
            val failure = runCatching { repo.confirmSettlement(command) }.exceptionOrNull()
            assertEquals("Abort after third allocation", failure?.message)
        } finally {
            SyncCoordinatorProvider.reset()
        }
        assertEquals(before, snapshot())
        assertNull(db.syncQueries().getTransactionBySyncId(command.syncId))
        money(110_000, 55_050)
        val id = repo.confirmSettlement(command).cashTransactionId!!
        mark("three targets retried")
        allocations(id, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
        money(165_050)
        conserved(110_000, 55_050)
    }

    @Test fun ir21_aggregateOverflowLeavesInspectableRowsAndNoOffer() = scenario {
        add(1, Long.MAX_VALUE)
        add(2, 1)
        val rows = db.owed().getAll()
        val view = PersonalLedgerCalculator.forDisplay(rows).single()
        assertTrue(view.needsReview)
        assertNull(view.netDirection)
        assertEquals(rows, view.entries)
        assertFalse(view.canSquareOff)
        val before = snapshot()
        val failure = runCatching { net(1) }.exceptionOrNull()
        assertTrue(failure is ArithmeticException)
        assertEquals(before, snapshot())
    }
}
