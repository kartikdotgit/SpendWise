package com.spendtrack.app.sync.remote

import android.content.Context
import com.spendtrack.app.BuildConfig
import com.spendtrack.app.sync.SyncPreferences
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * Strictly lazy holder for [SupabaseClient].
 * Never initializes on app startup while Cloud Sync is disabled or keys are blank.
 */
object SupabaseClientProvider {
    @Volatile
    private var cachedClient: SupabaseClient? = null
    private val lock = Any()

    fun isConfigured(
        supabaseUrl: String = BuildConfig.SUPABASE_URL,
        supabaseAnonKey: String = BuildConfig.SUPABASE_ANON_KEY,
    ): Boolean = supabaseUrl.isNotBlank() && supabaseAnonKey.isNotBlank()

    fun getOrNull(
        context: Context,
        allowWhileDisabled: Boolean = false,
        supabaseUrl: String = BuildConfig.SUPABASE_URL,
        supabaseAnonKey: String = BuildConfig.SUPABASE_ANON_KEY,
        isSyncEnabledOverride: Boolean? = null,
    ): SupabaseClient? {
        if (!isConfigured(supabaseUrl, supabaseAnonKey)) return null
        val syncEnabled = isSyncEnabledOverride ?: SyncPreferences.isCloudSyncEnabled(context)
        if (!allowWhileDisabled && !syncEnabled) return null
        return cachedClient ?: synchronized(lock) {
            cachedClient ?: createClient(context.applicationContext, supabaseUrl, supabaseAnonKey).also {
                cachedClient = it
            }
        }
    }

    internal fun isInitializedForTest(): Boolean = cachedClient != null

    suspend fun clear() {
        val toClose = synchronized(lock) {
            cachedClient.also { cachedClient = null }
        }
        if (toClose != null) {
            withContext(Dispatchers.IO) {
                try {
                    toClose.close()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun createClient(
        appContext: Context,
        supabaseUrl: String,
        supabaseAnonKey: String,
    ): SupabaseClient = createSupabaseClient(
        supabaseUrl = supabaseUrl,
        supabaseKey = supabaseAnonKey,
    ) {
        requestTimeout = 30.seconds
        httpEngine = OkHttp.create {
            config {
                connectTimeout(30L, TimeUnit.SECONDS)
                readTimeout(30L, TimeUnit.SECONDS)
                writeTimeout(30L, TimeUnit.SECONDS)
            }
        }
        install(Auth) {
            sessionManager = KeystoreSessionManager(appContext)
        }
        install(Postgrest)
    }
}
