package com.spendtrack.app.sync.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.sync.engine.SyncEngine
import com.spendtrack.app.sync.engine.SyncEnvironment
import com.spendtrack.app.sync.engine.SyncOutcome
import com.spendtrack.app.sync.remote.SupabaseClientProvider
import com.spendtrack.app.sync.remote.SupabaseSyncRemoteTransport
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CancellationException

private class AndroidSyncEnvironment(
    private val appContext: Context,
) : SyncEnvironment {
    override fun isCloudSyncEnabled(): Boolean =
        SyncPreferences.isCloudSyncEnabled(appContext)

    override fun isSupabaseConfigured(): Boolean =
        SupabaseClientProvider.isConfigured()

    override fun getLastSyncedUserId(): String? =
        SyncPreferences.getLastSyncedUserId(appContext)

    override suspend fun getActiveUserId(): String? {
        val client = SupabaseClientProvider.getOrNull(appContext) ?: return null
        try {
            client.auth.awaitInitialization()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
        return client.auth.currentUserOrNull()?.id
    }

    override fun isInitialPullCompleted(): Boolean =
        SyncPreferences.isInitialPullCompleted(appContext)

    override fun markInitialPullCompleted() {
        SyncPreferences.setInitialPullCompleted(appContext, true)
    }
}

internal object SyncEngineProvider {
    @Volatile
    private var instance: SyncEngine? = null

    fun get(context: Context): SyncEngine =
        instance ?: synchronized(this) {
            instance ?: SyncEngine(
                database = DatabaseProvider.get(context.applicationContext),
                transport = SupabaseSyncRemoteTransport(context.applicationContext),
                environment = AndroidSyncEnvironment(context.applicationContext),
            ).also { instance = it }
        }
}

/**
 * WorkManager worker running one local-first Pull -> Reconcile -> Push sync pass.
 * Exits cleanly with zero work when Cloud Sync is disabled or unconfigured.
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = executeSyncWork(
        isEnabled = { SyncPreferences.isCloudSyncEnabled(applicationContext) && SupabaseClientProvider.isConfigured() },
        runSync = { SyncEngineProvider.get(applicationContext).syncNow() },
        onWidgetUpdate = { SpendTrackWidgetUpdater.updateAll(applicationContext) },
    )

    companion object {
        internal suspend fun executeSyncWork(
            isEnabled: () -> Boolean,
            runSync: suspend () -> SyncOutcome,
            onWidgetUpdate: suspend () -> Unit,
        ): Result {
            if (!isEnabled()) {
                return Result.success()
            }

            return when (val outcome = runSync()) {
                SyncOutcome.Skipped -> Result.success()
                is SyncOutcome.Success -> {
                    if (outcome.widgetTablesMutated) {
                        onWidgetUpdate()
                    }
                    Result.success()
                }
                is SyncOutcome.RetryableFailure -> {
                    runCatching { Log.e("SpendWiseSync", "SyncWorker retrying after failure: ${outcome.message}") }
                    Result.retry()
                }
                is SyncOutcome.PermanentFailure -> {
                    runCatching { Log.e("SpendWiseSync", "SyncWorker permanent failure: ${outcome.message}") }
                    Result.failure()
                }
            }
        }
    }
}
