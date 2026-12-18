package com.spendtrack.app.ui.haptics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendTrackHapticsTest {

    @Test
    fun spendTrackHaptics_dispatchesAllEventTypesWhenEnabled() {
        val recorded = mutableListOf<SpendTrackHapticEvent>()
        val haptics = SpendTrackHaptics(
            enabled = true,
            onDispatch = { recorded += it },
        )

        haptics.click()
        haptics.selection()
        haptics.confirm()
        haptics.reject()

        assertEquals(
            listOf(
                SpendTrackHapticEvent.CLICK,
                SpendTrackHapticEvent.SELECTION,
                SpendTrackHapticEvent.CONFIRM,
                SpendTrackHapticEvent.REJECT,
            ),
            recorded,
        )
    }

    @Test
    fun spendTrackHaptics_suppressesAllEventsWhenPreferenceDisabled() {
        val recorded = mutableListOf<SpendTrackHapticEvent>()
        val disabledHaptics = SpendTrackHaptics(
            enabled = false,
            onDispatch = { recorded += it },
        )

        disabledHaptics.click()
        disabledHaptics.selection()
        disabledHaptics.confirm()
        disabledHaptics.reject()

        assertTrue(recorded.isEmpty())
    }
}
