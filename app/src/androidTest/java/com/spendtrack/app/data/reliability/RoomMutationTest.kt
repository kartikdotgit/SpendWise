package com.spendtrack.app.data.reliability

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.data.repository.MutationLedger
import com.spendtrack.app.data.repository.MutationSequences
import org.junit.runner.RunWith

internal fun RoomLab.ledger() = MutationLedger({ db }, { db.snapshot().also(::reopen) }, ::report)

@RunWith(AndroidJUnit4::class)
internal class RoomMutationTest : MutationSequences() {
    override fun scenario(block: suspend MutationLedger.() -> Unit) = roomTest { ledger().block() }
}
