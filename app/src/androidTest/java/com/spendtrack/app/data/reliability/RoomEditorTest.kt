package com.spendtrack.app.data.reliability

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import kotlinx.coroutines.Dispatchers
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
}
