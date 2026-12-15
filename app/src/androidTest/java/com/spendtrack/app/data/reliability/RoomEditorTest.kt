package com.spendtrack.app.data.reliability

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.testutil.Paise
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun ir18_unlinkThenBackLeavesTheSavedGraphUntouched() = roomTest {
        val ledger = ledger()
        val owed = ledger.dinner()
        val id = ledger.collect(owed, 1_000)
        val accounts = db.accounts().getAll()
        val categories = db.categories().getAll()
        val people = listOf(db.people().getByNormalizedName("ava")!!)
        val obligations = db.owed().getAll()
        val links = db.settlementAllocations().getAll()
        val initial = ledger.tx(id)
        val before = db.snapshot()
        val editing = mutableStateOf(true)
        var saved = false
        // Use the real editor and wait for its dispatched repository command before Back.
        // No MainActivity, app database, worker or live ViewModel.
        compose.setContent {
            if (editing.value) AddTransactionScreen(
                accounts = accounts, categories = categories, initial = initial,
                people = people, owedEntries = obligations, linkedSettlementAllocations = links,
                onSaved = { saved = true }, onCancel = { editing.value = false },
                onUnlinkSettlement = { target ->
                    assertEquals(id, target)
                    runBlocking(Dispatchers.IO) { assertTrue(repo.unlinkTransactionFromSettlement(target)) }
                },
            )
        }
        compose.onNodeWithText("Unlink").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performScrollTo().performClick()
        compose.waitForIdle()
        assertFalse(editing.value)
        assertFalse(saved)
        val after = ledger.mark("Unlink then Back")
        assertEquals("Canceled editor changed the saved settlement", before.digest(), (after as Snapshot).digest())
        assertEquals(before, after)
    }

    @Test fun ir04_staleEditorResolvesRenamedCounterpartyWithoutTouchingReusedOldName() = roomTest {
        val ledger = ledger()
        val beaOwedId = ledger.dinner()
        val receiptId = ledger.collect(beaOwedId, 1_000)
        oracle.post("collect", Paise.settlement(1_000))
        val avaId = db.people().getByNormalizedName("ava")!!.id
        val staleInitial = ledger.tx(receiptId)

        val accounts = db.accounts().getAll()
        val categories = db.categories().getAll()
        val initialState = mutableStateOf(staleInitial)
        val peopleState = mutableStateOf(runBlocking { db.people().observeAll().first() })
        val obligationsState = mutableStateOf(runBlocking { db.owed().getAll() })
        val linksState = mutableStateOf(runBlocking { db.settlementAllocations().getAll() })
        val linkedOwedState = mutableStateOf(runBlocking { db.owed().getById(beaOwedId) })
        var saved = false

        compose.setContent {
            AddTransactionScreen(
                accounts = accounts,
                categories = categories,
                initial = initialState.value,
                people = peopleState.value,
                owedEntries = obligationsState.value,
                linkedSettlement = linkedOwedState.value,
                linkedSettlementAllocations = linksState.value,
                onSaved = { error("Expected onSavedWithSettlementLink") },
                onSavedWithSettlementLink = { updated, _ ->
                    runBlocking(Dispatchers.IO) {
                        repo.updateTransaction(updated)
                    }
                    saved = true
                },
                onCancel = {},
            )
        }

        compose.onNodeWithText("Linked to Ava").assertExists()

        // External rename Ava -> Bea followed by creating a separate new "Ava" with her own obligation.
        val newAvaOwedId = runBlocking(Dispatchers.IO) {
            repo.renamePerson(avaId, "Bea")
            val avaTxId = repo.addTransaction(
                expense(3_000).copy(description = "Coffee", isShared = true, mySharePaise = 1_000, sharedWith = "Ava")
            )
            oracle.post("ava2", Paise.sharedExpense(3_000, 1_000, 2_000))
            val newAvaOwed = db.owed().getBySourceTransactionId(avaTxId).single().id
            peopleState.value = db.people().observeAll().first()
            obligationsState.value = db.owed().getAll()
            linkedOwedState.value = db.owed().getById(beaOwedId)
            // Keep stale copied allocation personName ("Ava") in UI snapshot to prove owedId resolution wins.
            linksState.value = db.settlementAllocations().getByTransactionId(receiptId).map { it.copy(personName = "Ava") }
            newAvaOwed
        }

        compose.waitForIdle()
        compose.onNodeWithText("Linked to Bea").assertExists()

        compose.onNodeWithText("10.00").performScrollTo().performTextReplacement("15.00")
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(saved)

        oracle.post("editReceipt", Paise.settlement(500))
        checkMoney()
        ledger.allocations(receiptId, beaOwedId to 1_500L)
        val beaOwed = db.owed().getById(beaOwedId)!!
        val newAvaOwed = db.owed().getById(newAvaOwedId)!!
        assertEquals("Bea", beaOwed.personName)
        assertEquals(2_500L, beaOwed.amountPaise)
        assertEquals(1_500L, beaOwed.repaidAmountPaise)
        assertEquals("Ava", newAvaOwed.personName)
        assertEquals(2_000L, newAvaOwed.amountPaise)
        assertEquals(0L, newAvaOwed.repaidAmountPaise)
        assertEquals("Bea", db.settlementAllocations().getByTransactionId(receiptId).single().personName)
        reopen(db.snapshot())
    }

    @Test fun ir04_openSharedExpenseEditorSyncsParticipantsOnExternalRename() = roomTest {
        val ledger = ledger()
        val dinnerOwedId = ledger.dinner()
        val dinnerTxId = db.owed().getById(dinnerOwedId)!!.sourceTransactionId!!
        val avaId = db.people().getByNormalizedName("ava")!!.id
        val staleDinner = ledger.tx(dinnerTxId)

        val accounts = db.accounts().getAll()
        val categories = db.categories().getAll()
        val initialState = mutableStateOf(staleDinner)
        val peopleState = mutableStateOf(runBlocking { db.people().observeAll().first() })
        val participantsState = mutableStateOf(listOf("Ava"))
        val obligationsState = mutableStateOf(runBlocking { db.owed().getAll() })
        var saved = false

        compose.setContent {
            AddTransactionScreen(
                accounts = accounts,
                categories = categories,
                initial = initialState.value,
                owedParticipants = participantsState.value,
                people = peopleState.value,
                owedEntries = obligationsState.value,
                onSaved = { updated ->
                    runBlocking(Dispatchers.IO) { repo.updateTransaction(updated) }
                    saved = true
                },
                onSavedWithSettlementLink = { updated, _ ->
                    runBlocking(Dispatchers.IO) { repo.updateTransaction(updated) }
                    saved = true
                },
                onCancel = {},
            )
        }

        assertTrue(compose.onAllNodesWithText("Ava").fetchSemanticsNodes().isNotEmpty())

        runBlocking(Dispatchers.IO) {
            repo.renamePerson(avaId, "Bea")
            // Verify stale shared-expense snapshot save cannot revert renamed counterparty.
            try {
                repo.updateTransaction(staleDinner.copy(description = "Stale Overwrite"))
                fail("Expected stale shared expense update to be rejected")
            } catch (_: IllegalArgumentException) {
            }
            initialState.value = db.transactions().getById(dinnerTxId)!!
            peopleState.value = db.people().observeAll().first()
            participantsState.value = peopleState.value.map { it.name }
            obligationsState.value = db.owed().getAll()
        }

        compose.waitForIdle()
        compose.onAllNodesWithText("Ava").assertCountEquals(0)
        assertTrue(compose.onAllNodesWithText("Bea").fetchSemanticsNodes().isNotEmpty())

        compose.onNodeWithText("Dinner").performScrollTo().performTextReplacement("Team Dinner")
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(saved)

        checkMoney()
        val updatedTx = db.transactions().getById(dinnerTxId)!!
        val updatedOwed = db.owed().getById(dinnerOwedId)!!
        assertEquals("Team Dinner", updatedTx.description)
        assertEquals("Bea", updatedTx.sharedWith)
        assertEquals("Bea", updatedOwed.personName)
        assertEquals(4_000L, updatedOwed.amountPaise)
        assertNull(db.people().getByNormalizedName("ava"))
        reopen(db.snapshot())
    }
}
