package com.spendtrack.app.sync.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.sync.SyncCoordinator
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.sync.engine.SyncRuntimeStatus
import com.spendtrack.app.sync.remote.SupabaseClientProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.concurrent.TimeUnit

data class SyncUiState(
    val isSyncing: Boolean = false,
    val pendingCount: Int = 0,
    val lastSyncedAtEpochMs: Long? = null,
    val lastError: String? = null,
    val deferredCount: Int = 0,
    val deferredSummary: String? = null,
)

internal interface SyncWorkScheduler {
    fun enqueueDebouncedSync()
    fun enqueueImmediateSync()
    fun cancelDebouncedSync() {}
    fun ensurePeriodicSync()
    fun cancelAll()
}

private class WorkManagerSyncScheduler(
    private val appContext: Context,
) : SyncWorkScheduler {
    private fun connectedConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    override fun enqueueDebouncedSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInitialDelay(DEBOUNCE_SECONDS, TimeUnit.SECONDS)
            .setConstraints(connectedConstraints())
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            WorkManagerSyncCoordinator.UNIQUE_WORK_DEBOUNCED,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun enqueueImmediateSync() {
        cancelDebouncedSync()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(connectedConstraints())
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            WorkManagerSyncCoordinator.UNIQUE_WORK_IMMEDIATE,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    override fun cancelDebouncedSync() {
        WorkManager.getInstance(appContext).cancelUniqueWork(WorkManagerSyncCoordinator.UNIQUE_WORK_DEBOUNCED)
    }

    override fun ensurePeriodicSync() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIODIC_INTERVAL_HOURS, TimeUnit.HOURS)
            .setConstraints(connectedConstraints())
            .build()
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            WorkManagerSyncCoordinator.UNIQUE_WORK_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    override fun cancelAll() {
        val wm = WorkManager.getInstance(appContext)
        wm.cancelUniqueWork(WorkManagerSyncCoordinator.UNIQUE_WORK_DEBOUNCED)
        wm.cancelUniqueWork(WorkManagerSyncCoordinator.UNIQUE_WORK_IMMEDIATE)
        wm.cancelUniqueWork(WorkManagerSyncCoordinator.UNIQUE_WORK_PERIODIC)
    }

    private companion object {
        const val DEBOUNCE_SECONDS = 4L
        const val PERIODIC_INTERVAL_HOURS = 6L
    }
}

/**
 * WorkManager-backed [SyncCoordinator] enforcing strict opt-in isolation:
 * when [isEnabled] returns `false`, every mutation trigger and sync request is an immediate no-op
 * and zero WorkManager jobs are scheduled.
 */
class WorkManagerSyncCoordinator internal constructor(
    private val isEnabledCheck: () -> Boolean,
    private val scheduler: SyncWorkScheduler,
) : SyncCoordinator {

    constructor(context: Context) : this(
        isEnabledCheck = {
            SyncPreferences.isCloudSyncEnabled(context.applicationContext) &&
                SupabaseClientProvider.isConfigured()
        },
        scheduler = WorkManagerSyncScheduler(context.applicationContext),
    )

    override fun isEnabled(): Boolean = isEnabledCheck()

    override fun onLocalMutation(table: String) {
        if (!isEnabled()) return
        scheduler.enqueueDebouncedSync()
    }

    override fun requestImmediateSync() {
        if (!isEnabled()) return
        scheduler.cancelDebouncedSync()
        scheduler.enqueueImmediateSync()
    }

    override fun ensurePeriodicScheduled() {
        if (!isEnabled()) return
        scheduler.ensurePeriodicSync()
    }

    override fun cancelAll() {
        scheduler.cancelAll()
    }

    companion object {
        const val UNIQUE_WORK_DEBOUNCED = "spendtrack_cloud_sync_debounced"
        const val UNIQUE_WORK_IMMEDIATE = "spendtrack_cloud_sync_immediate"
        const val UNIQUE_WORK_PERIODIC = "spendtrack_cloud_sync_periodic"

        suspend fun cancelAndAwaitSync(context: Context) {
            val wm = WorkManager.getInstance(context.applicationContext)
            val cancellations = listOf(
                wm.cancelUniqueWork(UNIQUE_WORK_DEBOUNCED),
                wm.cancelUniqueWork(UNIQUE_WORK_IMMEDIATE),
                wm.cancelUniqueWork(UNIQUE_WORK_PERIODIC),
            )
            for (cancellation in cancellations) {
                cancellation.await()
            }
        }

        fun observeUiState(
            context: Context,
            database: SpendTrackDatabase,
        ): Flow<SyncUiState> {
            val wm = WorkManager.getInstance(context.applicationContext)
            val workRunningFlow = combine(
                wm.getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_IMMEDIATE),
                wm.getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_DEBOUNCED),
                wm.getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_PERIODIC),
            ) { imm, deb, per ->
                (imm + deb + per).any { it.state == WorkInfo.State.RUNNING }
            }

            return combine(
                workRunningFlow,
                SyncRuntimeStatus.state,
                database.syncQueries().observePendingCount(),
                database.syncMetadata().observeAll(),
            ) { workerRunning, runtime, pendingCount, metadata ->
                val isSyncing = workerRunning || runtime.isSyncing
                val lastSyncedAt = metadata.mapNotNull { it.lastSyncedAtEpochMs }.maxOrNull()
                val persistedError = metadata.firstOrNull { !it.lastError.isNullOrBlank() }?.lastError
                SyncUiState(
                    isSyncing = isSyncing,
                    pendingCount = pendingCount,
                    lastSyncedAtEpochMs = lastSyncedAt,
                    lastError = if (isSyncing) null else (runtime.lastError ?: persistedError),
                    deferredCount = if (isSyncing) 0 else runtime.deferredCount,
                    deferredSummary = if (isSyncing) null else runtime.deferredSummary,
                )
            }
        }
    }
}
