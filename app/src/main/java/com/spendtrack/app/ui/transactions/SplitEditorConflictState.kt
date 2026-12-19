package com.spendtrack.app.ui.transactions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SplitDetails
import com.spendtrack.app.data.local.SplitMethod
import com.spendtrack.app.data.local.TransactionEntity
import java.util.Locale

private val WHITESPACE_COLLAPSE_REGEX = Regex("\\s+")

internal fun normalizeSplitPersonKey(name: String): String =
    name.trim().replace(WHITESPACE_COLLAPSE_REGEX, " ").lowercase(Locale.ROOT)

internal fun formatSplitShareRupees(paise: Long): String =
    "%.2f".format(Locale.US, paise / 100.0)

internal fun mapSplitSharesToRupeeStrings(split: SplitDetails?): Map<String, String> {
    if (split == null || split.shares.isEmpty()) return emptyMap()
    return split.shares.mapValues { (_, paise) -> formatSplitShareRupees(paise) }
}

/**
 * Resolves initial split details for a shared expense, inferring exact CUSTOM shares
 * when legacy/repository rows store an asymmetric `mySharePaise` with blank `splitDetails`.
 */
internal fun inferInitialSplitDetails(
    tx: TransactionEntity?,
    owedEntries: List<OwedEntity> = emptyList(),
): SplitDetails? {
    if (tx == null) return null
    if (tx.splitDetails.isNotBlank()) return SharedExpenseHelper.deserialize(tx.splitDetails)
    if (!tx.isShared) return null
    val myShare = tx.mySharePaise ?: return null
    if (tx.amountPaise < 0L || myShare < 0L || myShare > tx.amountPaise) return null

    val activeLinked = if (tx.id > 0L) {
        owedEntries.filter { it.sourceTransactionId == tx.id && it.deletedAt == null }
    } else {
        emptyList()
    }
    val others = ArrayList<String>()
    val seenKeys = HashSet<String>()
    val rawOthers = if (tx.sharedWith.isNotBlank()) {
        tx.sharedWith.split(",")
    } else {
        activeLinked.map { it.personName }
    }
    rawOthers.forEach { raw ->
        val name = raw.trim()
        val key = normalizeSplitPersonKey(name)
        if (name.isNotBlank() && key != "you" && key != "me" && seenKeys.add(key)) {
            others.add(name)
        }
    }
    if (others.isEmpty()) return null

    val participants = listOf("You") + others
    val inferredShares: Map<String, Long> = if (others.size == 1) {
        mapOf("You" to myShare, others.single() to (tx.amountPaise - myShare))
    } else {
        val owedByKey = activeLinked.groupBy { normalizeSplitPersonKey(it.personName) }
        val map = LinkedHashMap<String, Long>(participants.size)
        map["You"] = myShare
        var sum = myShare
        for (person in others) {
            val rows = owedByKey[normalizeSplitPersonKey(person)].orEmpty()
            if (rows.size != 1) return null
            val row = rows.single()
            val rowShare = if (row.originalAmountPaise > 0L) {
                row.originalAmountPaise
            } else if (row.amountPaise >= 0L && row.repaidAmountPaise >= 0L && row.amountPaise <= Long.MAX_VALUE - row.repaidAmountPaise) {
                row.amountPaise + row.repaidAmountPaise
            } else {
                return null
            }
            if (rowShare < 0L || rowShare > Long.MAX_VALUE - sum) return null
            sum += rowShare
            map[person] = rowShare
        }
        if (sum != tx.amountPaise) return null
        map
    }
    val equalShares = SharedExpenseHelper.calculateEqualSplit(tx.amountPaise, participants)
    val method = if (inferredShares == equalShares) SplitMethod.EQUAL else SplitMethod.CUSTOM
    return SplitDetails(
        payer = "You",
        splitMethod = method,
        participants = participants,
        shares = inferredShares,
    )
}

internal fun captureTrackedPersonIds(
    participantNames: Set<String>,
    people: List<PersonEntity>,
    existing: Map<String, Long> = emptyMap(),
): Map<String, Long> {
    val byKey = people.associateBy { it.normalizedName }
    val updated = existing.toMutableMap()
    participantNames.forEach { rawName ->
        val key = normalizeSplitPersonKey(rawName)
        byKey[key]?.let { updated[key] = it.id }
    }
    return updated
}

internal enum class SplitExternalConflictKind {
    PARTICIPANT_REPLACED,
    EXTERNAL_SHARES_CHANGED,
}

internal data class SplitExternalConflict(
    val kind: SplitExternalConflictKind,
    val message: String,
    val latestParticipants: Set<String>,
    val latestShares: Map<String, String>,
)

internal data class SplitExternalSyncResult(
    val nextSelectedParticipants: Set<String>,
    val nextCustomShares: Map<String, String>,
    val nextLastSyncedParticipants: Set<String>,
    val nextLastSyncedShares: Map<String, String>,
    val nextTrackedPersonIds: Map<String, Long>,
    val nextBaselineAmountPaise: Long?,
    val conflict: SplitExternalConflict? = null,
)

/**
 * Reconciles external updates (`people`, `initial.splitDetails`, `initial.sharedWith`,
 * `initial.amountPaise`) while preserving unsaved dirty custom shares and rejecting
 * unproven 1-out / 1-in participant substitutions.
 */
internal fun reconcileExternalParticipantUpdate(
    lastSyncedParticipants: Set<String>,
    lastSyncedShares: Map<String, String>,
    trackedPersonIds: Map<String, Long>,
    baselineAmountPaise: Long?,
    latestParticipants: Set<String>,
    latestShares: Map<String, String>,
    latestAmountPaise: Long?,
    latestPeople: List<PersonEntity>,
    currentSelectedParticipants: Set<String>,
    currentCustomShares: Map<String, String>,
    isCustomSharesDirty: Boolean,
): SplitExternalSyncResult {
    val membershipChanged = latestParticipants != lastSyncedParticipants
    val sharesChangedExternally = latestShares != lastSyncedShares
    val amountChangedExternally =
        baselineAmountPaise != null && latestAmountPaise != null && baselineAmountPaise != latestAmountPaise

    if (!membershipChanged && !sharesChangedExternally && !amountChangedExternally) {
        return SplitExternalSyncResult(
            nextSelectedParticipants = currentSelectedParticipants,
            nextCustomShares = currentCustomShares,
            nextLastSyncedParticipants = lastSyncedParticipants,
            nextLastSyncedShares = lastSyncedShares,
            nextTrackedPersonIds = captureTrackedPersonIds(latestParticipants, latestPeople, trackedPersonIds),
            nextBaselineAmountPaise = latestAmountPaise ?: baselineAmountPaise,
            conflict = null,
        )
    }

    if (membershipChanged) {
        val removed = lastSyncedParticipants - latestParticipants
        val added = latestParticipants - lastSyncedParticipants
        if (removed.size == 1 && added.size == 1) {
            val oldName = removed.single()
            val newName = added.single()
            val oldKey = normalizeSplitPersonKey(oldName)
            val newKey = normalizeSplitPersonKey(newName)
            val oldId = trackedPersonIds[oldKey]
            val renamedPerson = if (oldId != null && latestPeople.isNotEmpty()) {
                latestPeople.firstOrNull { it.id == oldId && it.normalizedName == newKey }
            } else {
                null
            }
            val oldStillExists = latestPeople.any { it.normalizedName == oldKey }
            if (renamedPerson != null && !oldStillExists) {
                val updatedSelected = if (oldName in currentSelectedParticipants) {
                    (currentSelectedParticipants - oldName) + newName
                } else if (currentSelectedParticipants == lastSyncedParticipants) {
                    latestParticipants
                } else {
                    currentSelectedParticipants
                }
                val updatedShares = currentCustomShares.toMutableMap()
                if (isCustomSharesDirty) {
                    // Validated rename preserves all dirty custom share values across keys.
                    updatedShares.remove(oldName)?.let { dirtyValue ->
                        updatedShares[newName] = dirtyValue
                    }
                } else if (latestShares.isNotEmpty()) {
                    updatedShares.clear()
                    updatedShares.putAll(latestShares)
                } else {
                    updatedShares.remove(oldName)?.let { savedValue ->
                        updatedShares[newName] = savedValue
                    }
                }
                val nextTracked = trackedPersonIds.toMutableMap().apply {
                    remove(oldKey)
                    put(newKey, renamedPerson.id)
                }
                val renamedLastSyncedShares = lastSyncedShares.entries.associate { (k, v) ->
                    (if (k == oldName) newName else k) to v
                }
                val externalSharesChangedAfterRename = latestShares != renamedLastSyncedShares
                val hasExternalConflictAfterRename =
                    isCustomSharesDirty && (amountChangedExternally || externalSharesChangedAfterRename)
                val conflictAfterRename = when {
                    hasExternalConflictAfterRename && amountChangedExternally -> SplitExternalConflict(
                        kind = SplitExternalConflictKind.EXTERNAL_SHARES_CHANGED,
                        message = "This shared expense's total amount changed while your custom shares were edited. Review shares before saving.",
                        latestParticipants = latestParticipants,
                        latestShares = latestShares,
                    )
                    hasExternalConflictAfterRename -> SplitExternalConflict(
                        kind = SplitExternalConflictKind.EXTERNAL_SHARES_CHANGED,
                        message = "Saved split shares changed externally during a counterparty rename while your custom shares had unsaved edits. Keep your edits or load the updated split.",
                        latestParticipants = latestParticipants,
                        latestShares = latestShares,
                    )
                    else -> null
                }
                if (hasExternalConflictAfterRename) {
                    return SplitExternalSyncResult(
                        nextSelectedParticipants = updatedSelected,
                        nextCustomShares = updatedShares,
                        nextLastSyncedParticipants = lastSyncedParticipants,
                        nextLastSyncedShares = lastSyncedShares,
                        nextTrackedPersonIds = trackedPersonIds,
                        nextBaselineAmountPaise = baselineAmountPaise,
                        conflict = conflictAfterRename,
                    )
                }
                return SplitExternalSyncResult(
                    nextSelectedParticipants = updatedSelected,
                    nextCustomShares = updatedShares,
                    nextLastSyncedParticipants = latestParticipants,
                    nextLastSyncedShares = latestShares,
                    nextTrackedPersonIds = captureTrackedPersonIds(latestParticipants, latestPeople, nextTracked),
                    nextBaselineAmountPaise = latestAmountPaise ?: baselineAmountPaise,
                    conflict = null,
                )
            }
        }

        // Unproven rename or participant replacement: never migrate/clear user's custom shares automatically.
        val hasCustomDraft = isCustomSharesDirty || currentSelectedParticipants != lastSyncedParticipants
        if (hasCustomDraft) {
            return SplitExternalSyncResult(
                nextSelectedParticipants = currentSelectedParticipants,
                nextCustomShares = currentCustomShares,
                nextLastSyncedParticipants = lastSyncedParticipants,
                nextLastSyncedShares = lastSyncedShares,
                nextTrackedPersonIds = trackedPersonIds,
                nextBaselineAmountPaise = baselineAmountPaise,
                conflict = SplitExternalConflict(
                    kind = SplitExternalConflictKind.PARTICIPANT_REPLACED,
                    message = "Participants changed externally (${removed.joinToString()} -> ${added.joinToString()}). Review your split before saving.",
                    latestParticipants = latestParticipants,
                    latestShares = latestShares,
                ),
            )
        }

        return SplitExternalSyncResult(
            nextSelectedParticipants = latestParticipants,
            nextCustomShares = if (latestShares.isNotEmpty()) latestShares else currentCustomShares,
            nextLastSyncedParticipants = latestParticipants,
            nextLastSyncedShares = latestShares,
            nextTrackedPersonIds = captureTrackedPersonIds(latestParticipants, latestPeople, trackedPersonIds),
            nextBaselineAmountPaise = latestAmountPaise ?: baselineAmountPaise,
            conflict = null,
        )
    }

    // Membership did not change, only shares and/or amount changed externally.
    if (isCustomSharesDirty) {
        return SplitExternalSyncResult(
            nextSelectedParticipants = currentSelectedParticipants,
            nextCustomShares = currentCustomShares,
            nextLastSyncedParticipants = lastSyncedParticipants,
            nextLastSyncedShares = lastSyncedShares,
            nextTrackedPersonIds = captureTrackedPersonIds(latestParticipants, latestPeople, trackedPersonIds),
            nextBaselineAmountPaise = baselineAmountPaise,
            conflict = SplitExternalConflict(
                kind = SplitExternalConflictKind.EXTERNAL_SHARES_CHANGED,
                message = "Saved split details changed externally while your custom shares had unsaved edits. Keep your edits or load the updated split.",
                latestParticipants = latestParticipants,
                latestShares = latestShares,
            ),
        )
    }

    return SplitExternalSyncResult(
        nextSelectedParticipants = currentSelectedParticipants,
        nextCustomShares = if (latestShares.isNotEmpty()) latestShares else currentCustomShares,
        nextLastSyncedParticipants = latestParticipants,
        nextLastSyncedShares = latestShares,
        nextTrackedPersonIds = captureTrackedPersonIds(latestParticipants, latestPeople, trackedPersonIds),
        nextBaselineAmountPaise = latestAmountPaise ?: baselineAmountPaise,
        conflict = null,
    )
}

@Stable
internal class SplitSyncController(
    lastSyncedSharesState: MutableState<Map<String, String>>,
    hasDirtyCustomSharesState: MutableState<Boolean>,
    trackedPersonIdsState: MutableState<Map<String, Long>>,
    baselineInitialAmountPaiseState: MutableState<Long?>,
    activeSplitConflictState: MutableState<SplitExternalConflict?>,
    saveErrorMessageState: MutableState<String?>,
) {
    var lastSyncedShares by lastSyncedSharesState
    var hasDirtyCustomShares by hasDirtyCustomSharesState
    var trackedPersonIds by trackedPersonIdsState
    var baselineInitialAmountPaise by baselineInitialAmountPaiseState
    var activeSplitConflict by activeSplitConflictState
    var saveErrorMessage by saveErrorMessageState
}

private val stringMapStateSaver = listSaver<Map<String, String>, String>(
    save = { map -> map.entries.flatMap { listOf(it.key, it.value) } },
    restore = { flat ->
        buildMap {
            flat.chunked(2).forEach { pair -> if (pair.size == 2) put(pair[0], pair[1]) }
        }
    },
)

private val personIdMapStateSaver = listSaver<Map<String, Long>, String>(
    save = { map -> map.entries.flatMap { listOf(it.key, it.value.toString()) } },
    restore = { flat ->
        buildMap {
            flat.chunked(2).forEach { pair ->
                if (pair.size == 2) {
                    pair[1].toLongOrNull()?.let { id -> put(pair[0], id) }
                }
            }
        }
    },
)

private val splitConflictStateSaver = listSaver<SplitExternalConflict?, String>(
    save = { conflict ->
        if (conflict == null) {
            emptyList()
        } else {
            buildList {
                add(conflict.kind.name)
                add(conflict.message)
                add(conflict.latestParticipants.size.toString())
                addAll(conflict.latestParticipants)
                addAll(conflict.latestShares.entries.flatMap { listOf(it.key, it.value) })
            }
        }
    },
    restore = { flat ->
        if (flat.size < 3) {
            null
        } else {
            val kind = SplitExternalConflictKind.entries.firstOrNull { it.name == flat[0] }
            val pCount = flat[2].toIntOrNull()
            if (kind == null || pCount == null || flat.size < 3 + pCount) {
                null
            } else {
                val participants = flat.subList(3, 3 + pCount).toSet()
                val shares = buildMap {
                    flat.subList(3 + pCount, flat.size).chunked(2).forEach { pair ->
                        if (pair.size == 2) put(pair[0], pair[1])
                    }
                }
                SplitExternalConflict(
                    kind = kind,
                    message = flat[1],
                    latestParticipants = participants,
                    latestShares = shares,
                )
            }
        }
    },
)

@Composable
internal fun rememberSplitSyncController(
    txKey: Long?,
    draftId: Long?,
    initialSplit: SplitDetails?,
    initialParticipants: Set<String>,
    people: List<PersonEntity>,
    initialAmountPaise: Long?,
): SplitSyncController {
    val lastSyncedSharesState = rememberSaveable(txKey, draftId, stateSaver = stringMapStateSaver) {
        mutableStateOf(mapSplitSharesToRupeeStrings(initialSplit))
    }
    val hasDirtyCustomSharesState = rememberSaveable(txKey, draftId) { mutableStateOf(false) }
    val trackedPersonIdsState = rememberSaveable(txKey, draftId, stateSaver = personIdMapStateSaver) {
        mutableStateOf(captureTrackedPersonIds(initialParticipants, people))
    }
    val baselineAmountState = rememberSaveable(txKey, draftId) { mutableStateOf(initialAmountPaise) }
    val conflictState = rememberSaveable(txKey, draftId, stateSaver = splitConflictStateSaver) {
        mutableStateOf(null)
    }
    val saveErrorState = rememberSaveable(txKey, draftId) { mutableStateOf<String?>(null) }
    return remember(txKey, draftId) {
        SplitSyncController(
            lastSyncedSharesState = lastSyncedSharesState,
            hasDirtyCustomSharesState = hasDirtyCustomSharesState,
            trackedPersonIdsState = trackedPersonIdsState,
            baselineInitialAmountPaiseState = baselineAmountState,
            activeSplitConflictState = conflictState,
            saveErrorMessageState = saveErrorState,
        )
    }
}
