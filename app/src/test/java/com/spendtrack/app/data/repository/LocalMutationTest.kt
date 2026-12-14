package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.testutil.FakeSpendTrackDatabase
import com.spendtrack.app.testutil.TestFixtures
import kotlinx.coroutines.test.runTest

internal class LocalMutationTest : MutationSequences() {
    override fun scenario(block: suspend MutationLedger.() -> Unit) = runTest {
        SyncCoordinatorProvider.reset()
        val db = FakeSpendTrackDatabase()
        TestFixtures.seedStandardCategories(db)
        db.accounts().insert(AccountEntity(id = 1, name = "Bank", balancePaise = 10_000))
        db.accounts().insert(AccountEntity(id = 2, name = "Card", balancePaise = 10_000,
            isCreditCard = true, statementCycleDay = 1))
        MutationLedger({ db }, db::captureSnapshot, ::println).block()
    }
}
