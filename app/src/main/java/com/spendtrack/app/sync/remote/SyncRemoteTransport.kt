package com.spendtrack.app.sync.remote

import android.content.Context
import android.util.Log
import com.spendtrack.app.sync.SyncTables
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.encodeToJsonElement

class SyncAuthException(message: String, cause: Throwable? = null) : Exception(message, cause)
class SyncUniqueConflictException(message: String, cause: Throwable? = null) : Exception(message, cause)
class SyncTransientException(message: String, cause: Throwable? = null) : Exception(message, cause)

object SyncErrorSanitizer {
    private val failedWithMessageRegex = Regex(
        """failed with message:\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val restTableRegex = Regex("""/rest/v\d+/([a-z0-9_]+)""", RegexOption.IGNORE_CASE)
    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val authorizationRegex = Regex(
        """Authorization\s*[:=]\s*(?:\[[^\]\r\n]*\]|(?:(?:Bearer|Basic)\s+)?\S+)""",
        RegexOption.IGNORE_CASE,
    )
    private val apikeyRegex = Regex(
        """apikey\s*[:=]\s*(?:\[[^\]\r\n]*\]|\S+)""",
        RegexOption.IGNORE_CASE,
    )
    private val bearerRegex = Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE)

    /**
     * Strips HTTP request URLs, query parameters, and headers (which may carry JWTs/apikeys)
     * from Supabase/Ktor errors before persisting to `sync_metadata` or rendering in the UI.
     */
    fun sanitize(
        raw: String?,
        throwable: Throwable? = null,
        table: String? = null,
    ): String {
        val rawText = raw?.trim().orEmpty()
        val inferredTable = table ?: restTableRegex.find(rawText)?.groupValues?.getOrNull(1)

        val rootCauseMsg = generateSequence(throwable) { it.cause }
            .drop(1)
            .mapNotNull { it.localizedMessage ?: it.message }
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("HTTP request to ", ignoreCase = true) }

        val lastFailedMatch = failedWithMessageRegex.findAll(rawText).lastOrNull()
        val afterFailedMarker = lastFailedMatch?.let { match ->
            rawText.substring(match.range.last + 1).trim()
        }

        val extractedRaw = when {
            rawText.startsWith("HTTP request to ", ignoreCase = true) ||
                throwable is HttpRequestException -> {
                afterFailedMarker?.takeIf { it.isNotBlank() }
                    ?: rootCauseMsg
                    ?: "Network request failed"
            }
            !afterFailedMarker.isNullOrBlank() -> afterFailedMarker
            rawText.isNotEmpty() -> rawText
            !rootCauseMsg.isNullOrBlank() -> rootCauseMsg
            else -> "Sync failed. Please try again."
        }

        val summaryLines = extractedRaw.lineSequence()
            .map { it.trim() }
            .takeWhile { line ->
                !line.startsWith("URL:", ignoreCase = true) &&
                    !line.startsWith("Headers:", ignoreCase = true)
            }
            .map { line ->
                line
                    .replace(urlRegex, "")
                    .replace(authorizationRegex, "")
                    .replace(apikeyRegex, "")
                    .replace(bearerRegex, "")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
            }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.contains("Authorization", ignoreCase = true) &&
                    !line.contains("apikey", ignoreCase = true)
            }
            .toList()

        var summary = summaryLines.joinToString(" ").trim()
        if (summary.isBlank()) {
            summary = "Sync failed. Please try again."
        }
        if (!inferredTable.isNullOrBlank() && !summary.startsWith("$inferredTable:", ignoreCase = true)) {
            summary = "$inferredTable: $summary"
        }
        return summary.take(220)
    }

    internal fun summarizePostgrest(e: PostgrestRestException, table: String? = null): String {
        val base = sanitize(e.error.ifBlank { e.description ?: e.message }, throwable = e)
        val codeSuffix = e.code?.takeIf { it.isNotBlank() && !base.contains(it) }?.let { " (Code: $it)" }.orEmpty()
        return sanitize("$base$codeSuffix", throwable = e, table = table)
    }

    internal fun summarizeRest(e: RestException, table: String? = null): String =
        sanitize(e.error.ifBlank { e.description ?: e.message }, throwable = e, table = table)
}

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

        return mapExceptions(table) {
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
        return mapExceptions(table) {
            val result = client.from(table).upsert(payload) {
                onConflict = "sync_id"
                select()
            }
            result.decodeList<UpsertAck>()
        }
    }

    override suspend fun refreshSession(): Boolean {
        val client = SupabaseClientProvider.getOrNull(context) ?: return false
        return try {
            client.auth.refreshCurrentSession()
            client.auth.currentUserOrNull() != null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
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

    internal suspend inline fun <T> mapExceptions(table: String, block: suspend () -> T): T {
        return try {
            block()
        } catch (e: PostgrestRestException) {
            val summary = SyncErrorSanitizer.summarizePostgrest(e, table = table)
            runCatching { Log.e("SpendWiseSync", "PostgREST error on $table (${e::class.java.simpleName}): $summary") }
            val isUniqueViolation = e.code == "23505" ||
                e.statusCode == 409 ||
                e.error.contains("23505") ||
                (e.message?.contains("23505") == true)
            when {
                e.statusCode == 401 || e.statusCode == 403 ->
                    throw SyncAuthException("$table: Session expired or unauthorized (${e.statusCode})", e)
                isUniqueViolation ->
                    throw SyncUniqueConflictException(summary.ifBlank { "$table: Duplicate record conflict (23505)" }, e)
                else ->
                    throw SyncTransientException(summary, e)
            }
        } catch (e: HttpRequestException) {
            val summary = SyncErrorSanitizer.sanitize(e.message, throwable = e, table = table)
            runCatching { Log.e("SpendWiseSync", "HTTP request error on $table (${e::class.java.simpleName}): $summary") }
            throw SyncTransientException(summary, e)
        } catch (e: RestException) {
            val summary = SyncErrorSanitizer.summarizeRest(e, table = table)
            runCatching { Log.e("SpendWiseSync", "REST error on $table (${e::class.java.simpleName}): $summary") }
            if (e.statusCode == 401 || e.statusCode == 403) {
                throw SyncAuthException("$table: Session expired (${e.statusCode})", e)
            }
            throw SyncTransientException(summary, e)
        } catch (e: SyncAuthException) {
            throw e
        } catch (e: SyncUniqueConflictException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val summary = SyncErrorSanitizer.sanitize(e.localizedMessage ?: e.message, throwable = e, table = table)
            runCatching { Log.e("SpendWiseSync", "Unexpected transport error on $table (${e::class.java.simpleName}): $summary") }
            throw SyncTransientException(summary, e)
        }
    }
}
