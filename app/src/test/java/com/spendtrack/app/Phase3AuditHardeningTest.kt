package com.spendtrack.app

import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.notifications.SpendWiseNotificationListenerService
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import org.junit.Assert.*
import org.junit.Test

class Phase3AuditHardeningTest {

    @Test
    fun extractNotificationPayload_returnsNullForNullExtras() {
        assertNull(SpendWiseNotificationListenerService.extractNotificationPayload(null))
    }

    @Test
    fun consolidateByPerson_handlesLegacySettlementsConsistently() {
        val owed = listOf(
            OwedEntity(
                id = 1L,
                personName = "Sam",
                amountPaise = 50_000L,
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = 20000L,
                isSettlement = false
            ),
            OwedEntity(
                id = 2L,
                personName = "Sam",
                amountPaise = 20_000L,
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = 20001L,
                isSettlement = true
            )
        )
        val summaries = PersonalLedgerCalculator.consolidateByPerson(owed)
        val net = summaries.sumOf {
            if (it.netDirection == OwedDirection.OWED_TO_ME) it.netAmountPaise else -it.netAmountPaise
        }
        assertEquals(30_000L, net)
    }
}
