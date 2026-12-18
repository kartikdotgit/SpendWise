package com.spendtrack.app.data.reliability

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.domain.PersonalLedgerCalculator
import com.spendtrack.app.ui.screens.PersonLedgerDetailScreen
import com.spendtrack.app.ui.screens.Spending
import com.spendtrack.app.ui.spending.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomSettlementUiTest {
    @get:Rule val compose = createComposeRule()

    // Real ledger sheet and transaction list, wired to a disposable Room file only.
    @Test fun ir02_confirmTwoDefaultReceiptsThenDeleteSecond() = roomTest {
        val l = ledger()
        val owed = l.dinner()
        val people = listOf(db.people().getByNormalizedName("ava")!!)
        val categories = db.categories().getAll()
        val commands = mutableListOf<SettlementCommand>()
        val ids = mutableListOf<Long>()
        val viewing = mutableStateOf<Long?>(null)
        val accounts = mutableStateOf(db.accounts().getAll())
        val entries = mutableStateOf(db.owed().getAll())
        val links = mutableStateOf(db.settlementAllocations().getAll())
        val payments = mutableStateOf(db.transactions().getAll())
        suspend fun refresh() {
            accounts.value = db.accounts().getAll()
            entries.value = db.owed().getAll()
            links.value = db.settlementAllocations().getAll()
            payments.value = db.transactions().getAll()
        }
        compose.setContent {
            if (viewing.value == null) {
                PersonLedgerDetailScreen(
                    summary = PersonalLedgerCalculator.consolidateByPerson(entries.value, links.value, payments.value).single(),
                    personId = people.single().id, owedEntries = entries.value,
                    settlementAllocations = links.value, transactions = payments.value,
                    accounts = accounts.value, bottomContentPadding = 0.dp, onBack = {},
                    onUpdateOwed = {}, onDeleteOwed = {}, onLinkExistingTransaction = { _, _ -> },
                    onUnlinkSettlement = {}, onSquareOffPerson = {},
                    onNavigateToOriginalTransaction = { viewing.value = it },
                    amountsHiddenOverride = false,
                    onConfirmSettlement = { command ->
                        commands += command
                        runBlocking(Dispatchers.IO) {
                            ids += repo.confirmSettlement(command).cashTransactionId!!
                            refresh()
                        }
                    },
                )
            } else {
                Spending(
                    transactions = payments.value, categories = categories, accounts = accounts.value,
                    owed = entries.value, settlementAllocations = links.value, people = people,
                    bottomContentPadding = 0.dp, listState = rememberLazyListState(),
                    query = "", onQueryChange = {}, categoryFilter = null, onCategoryFilterChange = {},
                    accountFilter = null, onAccountFilterChange = {}, kindFilter = TransactionKindFilter.ALL,
                    onKindFilterChange = {}, amountRange = TransactionAmountRange(), onAmountRangeChange = {},
                    dateFilter = TransactionDateFilter(DateFilterType.ALL_DATES), onDateFilterChange = {},
                    onEdit = {}, onSettings = {}, focusedTransactionId = viewing.value,
                    amountsHiddenOverride = false,
                    remove = { id, both ->
                        assertEquals(ids.last(), id)
                        assertFalse(both)
                        runBlocking(Dispatchers.IO) {
                            repo.deleteTransaction(id)
                            refresh()
                        }
                        viewing.value = null
                    },
                )
            }
        }
        repeat(2) { index ->
            compose.onNodeWithText("Settle").performScrollTo().performClick()
            compose.onNodeWithText("Settle Up with Ava").assertExists()
            if (index == 0) compose.onNode(hasSetTextAction()).performTextReplacement("20")
            // Use the button's accessibility action inside the modal window. An injected
            // touch can miss while the sheet moves in response to text/IME changes.
            compose.onNodeWithText("Confirm (", substring = true).assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            assertEquals(index + 1, commands.size)
            val command = commands.last()
            assertEquals(SettlementTarget.Owed(owed), command.target)
            assertEquals(2_000L, command.amountPaise)
            assertFalse(command.roundOff)
            assertEquals("", command.note)
            l.money(if (index == 0) 6_000 else 8_000, if (index == 0) 2_000 else 0)
            l.allocations(ids.last(), owed to 2_000L)
            l.mark("Compose confirmed receipt ${index + 1}")
        }
        assertNotEquals(ids.first(), ids.last())
        assertNotEquals(commands.first().syncId, commands.last().syncId)
        val first = l.tx(ids.first())
        assertEquals(first.description, l.tx(ids.last()).description)
        compose.onNodeWithText("All Settled").assertExists()
        compose.onAllNodesWithText("View").assertCountEquals(2)[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ids.last(), viewing.value)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Settlement · Ava").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("SpendingTxCard_${ids.last()}").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("ViewerDeleteButton").performClick()
        compose.onNodeWithText("Delete Linked Transaction?").assertExists()
        compose.onNodeWithText("Delete & Restore").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Net Owes You").assertExists()
        l.mark("Compose reversed B")
        l.money(6_000, 2_000)
        l.allocations(ids.first(), owed to 2_000L)
        assertEquals(first, l.tx(ids.first()))
        assertNull(db.transactions().getById(ids.last()))
    }

    @Test fun ir21_legacyNetSheetConfirmsOnceAndRestores() = roomTest {
        val l = ledger()
        l.advance(legacy = true, mixed = true)
        val person = db.people().getByNormalizedName("ava")!!
        val entries = mutableStateOf(db.owed().getAll())
        val links = mutableStateOf(db.settlementAllocations().getAll())
        val payments = mutableStateOf(db.transactions().getAll())
        val accounts = db.accounts().getAll().sortedBy { it.id }
        val commands = mutableListOf<SettlementCommand>()
        suspend fun refresh() {
            entries.value = db.owed().getAll()
            links.value = db.settlementAllocations().getAll()
            payments.value = db.transactions().getAll()
        }
        compose.setContent {
            PersonLedgerDetailScreen(
                summary = PersonalLedgerCalculator.consolidateByPerson(entries.value, links.value, payments.value).single(),
                personId = person.id, owedEntries = entries.value,
                settlementAllocations = links.value, transactions = payments.value,
                accounts = accounts, bottomContentPadding = 0.dp, onBack = {},
                onUpdateOwed = {}, onDeleteOwed = {}, onLinkExistingTransaction = { _, _ -> },
                onUnlinkSettlement = {}, onSquareOffPerson = {}, onNavigateToOriginalTransaction = {},
                amountsHiddenOverride = false,
                onConfirmSettlement = { command ->
                    commands += command
                    runBlocking(Dispatchers.IO) {
                        repo.confirmSettlement(command)
                        refresh()
                    }
                },
            )
        }
        val settle = hasText("Settle Up (", substring = true)
        compose.onNode(settle).performScrollTo().performClick()
        compose.onNodeWithText("Receive settlement from Ava").assertExists()
        compose.onNodeWithText("Confirm (", substring = true).assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        val command = commands.single()
        assertEquals(SettlementTarget.Person("ava"), command.target)
        assertEquals(55_050L, command.amountPaise)
        assertFalse(command.roundOff)
        compose.onNodeWithText("All Settled").assertExists()
        compose.onAllNodes(settle).assertCountEquals(0)
        val once = l.mark("Compose net 55050")
        val id = repo.confirmSettlement(command).cashTransactionId!!
        assertEquals(once, db.snapshot())
        l.money(165_050)
        l.allocations(id, 5L to -4_950L, 11L to -10_000L, 12L to 70_000L)
        repo.deleteTransaction(id)
        refresh()
        compose.waitForIdle()
        compose.onNodeWithText("Net Owes You").assertExists()
        compose.onNode(settle).assertExists()
        l.mark("Compose restored legacy carry")
        l.money(110_000, 55_050)
    }

    @Test
    fun f15_roomRefusalAndRetry_preservesDraftReusesSyncIdAndMatchesOracle() = roomTest {
        val l = ledger()
        val owedId = l.dinner()
        val person = db.people().getByNormalizedName("ava")!!
        val entries = mutableStateOf(db.owed().getAll())
        val links = mutableStateOf(db.settlementAllocations().getAll())
        val payments = mutableStateOf(db.transactions().getAll())
        val accounts = db.accounts().getAll().sortedBy { it.id }
        val commands = mutableListOf<SettlementCommand>()
        var refuseFirst = true
        suspend fun refresh() {
            entries.value = db.owed().getAll()
            links.value = db.settlementAllocations().getAll()
            payments.value = db.transactions().getAll()
        }

        compose.setContent {
            PersonLedgerDetailScreen(
                summary = PersonalLedgerCalculator.consolidateByPerson(entries.value, links.value, payments.value).single(),
                personId = person.id,
                owedEntries = entries.value,
                settlementAllocations = links.value,
                transactions = payments.value,
                accounts = accounts,
                bottomContentPadding = 0.dp,
                onBack = {},
                onUpdateOwed = {},
                onDeleteOwed = {},
                onConfirmSettlement = {},
                onConfirmSettlementResult = { command ->
                    commands += command
                    if (refuseFirst) {
                        refuseFirst = false
                        Result.failure(IllegalStateException("Simulated Room refusal"))
                    } else {
                        runBlocking(Dispatchers.IO) {
                            repo.confirmSettlement(command)
                            refresh()
                        }
                        Result.success(Unit)
                    }
                },
                onLinkExistingTransaction = { _, _ -> },
                onUnlinkSettlement = {},
                onSquareOffPerson = {},
                onNavigateToOriginalTransaction = {},
                amountsHiddenOverride = false,
            )
        }

        val beforeSnapshot = db.snapshot()
        compose.onNodeWithText("Settle").performScrollTo().performClick()
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("40")
        compose.onNodeWithText("Confirm (₹40.00)").assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        // First refusal left DB untouched and kept sheet open with user's edited draft & error message.
        assertEquals(1, commands.size)
        assertSnapshotEquals("f15.refusalNoWrite", beforeSnapshot, db.snapshot())
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertIsDisplayed()
        compose.onNodeWithTag("SettlementErrorBanner").assertIsDisplayed()

        // Retry submits exact same command (including syncId) and succeeds cleanly.
        compose.onNodeWithText("Confirm (₹40.00)").assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(2, commands.size)
        assertEquals(commands[0].syncId, commands[1].syncId)
        compose.onNodeWithTag("SettleBalanceBottomSheet").assertDoesNotExist()
        compose.onNodeWithText("All Settled").assertExists()

        l.money(8_000, 0)
        // Re-submitting identical command is idempotent at Room level.
        val after = db.snapshot()
        runBlocking(Dispatchers.IO) {
            repo.confirmSettlement(commands.last())
        }
        assertSnapshotEquals("f15.retryIdempotent", after, db.snapshot())
    }
}
