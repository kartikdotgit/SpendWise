package com.spendtrack.app.notifications

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendtrack.app.ui.security.BiometricPreferences
import java.util.concurrent.FutureTask
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DraftActionReceiverTest {
    @Test
    fun appLockRejectsSaveAndDismissBeforeBackgroundWorkStarts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferenceFile = "phase6_draft_receiver"
        val preferences = context.getSharedPreferences(preferenceFile, Context.MODE_PRIVATE)
        val protectedContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences

            override fun getApplicationContext(): Context {
                throw AssertionError("Locked receiver attempted to start background work")
            }
        }
        BiometricPreferences.setEnabled(protectedContext, true)
        try {
            val deliverActions = FutureTask<Unit> {
                val receiver = DraftActionReceiver()
                val actions = listOf(DraftActionReceiver.ACTION_SAVE_DRAFT, DraftActionReceiver.ACTION_DISMISS_DRAFT)
                for (action in actions) {
                    receiver.onReceive(
                        protectedContext,
                        Intent(action).putExtra(DraftActionReceiver.EXTRA_DRAFT_ID, 1L),
                    )
                }
            }
            instrumentation.runOnMainSync(deliverActions)
            deliverActions.get()
        } finally {
            context.deleteSharedPreferences(preferenceFile)
        }
    }
}
