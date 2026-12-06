package com.spendtrack.app.sync.remote

import android.content.Context
import com.spendtrack.app.sync.SyncTables
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.encodeToJsonElement

class SyncAuthException(message: String, cause: Throwable? = null) : Exception(message, cause)
class SyncUniqueConflictException(message: String, cause: Throwable? = null) : Exception(message, cause)
class SyncTransientException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface SyncRemoteTransport {
    suspend fun pullPage(
        table: String,
        afterServerUpdatedAt: Long,
        afterSyncId: String?,
        limit: Int,
    ): List<SyncRemoteDto>

    suspend fun upsertBatch(
        table: String,
        rows: List<SyncRemoteDto>,
    ): List<UpsertAck>

    suspend fun refreshSession(): Boolean
}

/**
 * Supabase PostgREST implementation of [SyncRemoteTransport].
 * Strictly accesses the lazy client via [SupabaseClientProvider].
 */
class SupabaseSyncRemoteTransport(
    private val context: Context,
) : SyncRemoteTransport {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun pullPage(
        table: String,
        afterServerUpdatedAt: Long,
        afterSyncId: String?,
        limit: Int,
    ): List<SyncRemoteDto> {
        val client = SupabaseClientProvider.getOrNull(context)
            ?: throw SyncAuthException("Cloud Sync is disabled or not configured.")

        return mapExceptions {
            val result = client.from(table).select {
                filter {
                    if (afterSyncId == null) {
                        gt("server_updated_at", afterServerUpdatedAt)
                    } else {
                        or {
                            gt("server_updated_at", afterServerUpdatedAt)
                            and {
                                eq("server_updated_at", afterServerUpdatedAt)
                                gt("sync_id", afterSyncId)
                            }
                        }
                    }
                }
                order("server_updated_at", Order.ASCENDING)
                order("sync_id", Order.ASCENDING)
                limit(limit.toLong())
            }
            decodeList(table, result.data)
        }
    }

    override suspend fun upsertBatch(
        table: String,
        rows: List<SyncRemoteDto>,
    ): List<UpsertAck> {
        if (rows.isEmpty()) return emptyList()
        val client = SupabaseClientProvider.getOrNull(context)
            ?: throw SyncAuthException("Cloud Sync is disabled or not configured.")

        val payload = encodeArray(table, rows)
        return mapExceptions {
            val result = client.from(table).upsert(payload) {
                onConflict = "sync_id"
                select()
            }
            result.decodeList<UpsertAck>()
        }
    }

    override suspend fun refreshSession(): Boolean {
        val client = SupabaseClientProvider.getOrNull(context) ?: return false
        return runCatching {
            client.auth.refreshCurrentSession()
            client.auth.currentUserOrNull() != null
        }.getOrDefault(false)
    }

    private fun decodeList(table: String, rawJson: String): List<SyncRemoteDto> = when (table) {
        SyncTables.CATEGORIES -> json.decodeFromString<List<CategoryRemoteDto>>(rawJson)
        SyncTables.ACCOUNTS -> json.decodeFromString<List<AccountRemoteDto>>(rawJson)
        SyncTables.PEOPLE -> json.decodeFromString<List<PersonRemoteDto>>(rawJson)
        SyncTables.LOANS -> json.decodeFromString<List<LoanRemoteDto>>(rawJson)
        SyncTables.FIXED_DEPOSITS -> json.decodeFromString<List<FixedDepositRemoteDto>>(rawJson)
        SyncTables.RECURRING_TRANSACTIONS -> json.decodeFromString<List<RecurringTransactionRemoteDto>>(rawJson)
        SyncTables.TRANSACTIONS -> json.decodeFromString<List<TransactionRemoteDto>>(rawJson)
        SyncTables.OWED -> json.decodeFromString<List<OwedRemoteDto>>(rawJson)
        SyncTables.SETTLEMENT_ALLOCATIONS -> json.decodeFromString<List<SettlementAllocationRemoteDto>>(rawJson)
        SyncTables.CARD_PAYMENTS -> json.decodeFromString<List<CardPaymentRemoteDto>>(rawJson)
        SyncTables.BUDGETS -> json.decodeFromString<List<BudgetRemoteDto>>(rawJson)
        SyncTables.RECURRING_OCCURRENCES -> json.decodeFromString<List<RecurringOccurrenceRemoteDto>>(rawJson)
        SyncTables.MERCHANT_RULES -> json.decodeFromString<List<MerchantRuleRemoteDto>>(rawJson)
        else -> error("Unsupported sync table: $table")
    }

    @Suppress("UNCHECKED_CAST")
    private fun encodeArray(table: String, rows: List<SyncRemoteDto>): JsonArray = when (table) {
        SyncTables.CATEGORIES -> json.encodeToJsonElement(rows as List<CategoryRemoteDto>) as JsonArray
        SyncTables.ACCOUNTS -> json.encodeToJsonElement(rows as List<AccountRemoteDto>) as JsonArray
        SyncTables.PEOPLE -> json.encodeToJsonElement(rows as List<PersonRemoteDto>) as JsonArray
        SyncTables.LOANS -> json.encodeToJsonElement(rows as List<LoanRemoteDto>) as JsonArray
        SyncTables.FIXED_DEPOSITS -> json.encodeToJsonElement(rows as List<FixedDepositRemoteDto>) as JsonArray
        SyncTables.RECURRING_TRANSACTIONS -> json.encodeToJsonElement(rows as List<RecurringTransactionRemoteDto>) as JsonArray
        SyncTables.TRANSACTIONS -> json.encodeToJsonElement(rows as List<TransactionRemoteDto>) as JsonArray
        SyncTables.OWED -> json.encodeToJsonElement(rows as List<OwedRemoteDto>) as JsonArray
        SyncTables.SETTLEMENT_ALLOCATIONS -> json.encodeToJsonElement(rows as List<SettlementAllocationRemoteDto>) as JsonArray
        SyncTables.CARD_PAYMENTS -> json.encodeToJsonElement(rows as List<CardPaymentRemoteDto>) as JsonArray
        SyncTables.BUDGETS -> json.encodeToJsonElement(rows as List<BudgetRemoteDto>) as JsonArray
        SyncTables.RECURRING_OCCURRENCES -> json.encodeToJsonElement(rows as List<RecurringOccurrenceRemoteDto>) as JsonArray
        SyncTables.MERCHANT_RULES -> json.encodeToJsonElement(rows as List<MerchantRuleRemoteDto>) as JsonArray
        else -> error("Unsupported sync table: $table")
    }

    private suspend inline fun <T> mapExceptions(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: PostgrestRestException) {
            when {
                e.statusCode == 401 || e.statusCode == 403 ->
                    throw SyncAuthException("Session expired or unauthorized (${e.statusCode})", e)
                e.code == "23505" || e.statusCode == 409 ->
                    throw SyncUniqueConflictException(e.message ?: "Unique constraint conflict", e)
                else ->
                    throw SyncTransientException(e.message ?: "Supabase error (${e.statusCode})", e)
            }
        } catch (e: RestException) {
            if (e.statusCode == 401 || e.statusCode == 403) {
                throw SyncAuthException("Session expired (${e.statusCode})", e)
            }
            throw SyncTransientException(e.message ?: "Remote REST error", e)
        } catch (e: SyncAuthException) {
            throw e
        } catch (e: SyncUniqueConflictException) {
            throw e
        } catch (e: Exception) {
            throw SyncTransientException(e.localizedMessage ?: "Network error during sync", e)
        }
    }
}
