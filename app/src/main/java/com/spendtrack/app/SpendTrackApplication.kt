package com.spendtrack.app

import android.app.Application
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator

/**
 * Application entry point ensuring [SyncCoordinatorProvider] is initialized for every process
 * wakeup (including background broadcast receivers, listeners, and WorkManager workers).
 */
class SpendTrackApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val syncCoordinator = WorkManagerSyncCoordinator(applicationContext)
        SyncCoordinatorProvider.set(syncCoordinator)
        if (syncCoordinator.isEnabled()) {
            syncCoordinator.ensurePeriodicScheduled()
        }
    }
}
