package com.spendtrack.app.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

internal enum class ReadHealthState {
    LOADING,
    READY,
    ERROR,
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class ResilientReadStream<T>(
    private val label: String,
    initialValue: T,
    scope: CoroutineScope,
    started: SharingStarted = SharingStarted.WhileSubscribed(5_000),
    private val sourceFactory: () -> Flow<T>,
) {
    private val retryTrigger = MutableStateFlow(0L)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _hasLoaded = MutableStateFlow(false)
    private val _isRetrying = MutableStateFlow(false)

    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()
    val hasLoaded: StateFlow<Boolean> = _hasLoaded.asStateFlow()
    val isRetrying: StateFlow<Boolean> = _isRetrying.asStateFlow()

    val state: StateFlow<T> = retryTrigger
        .flatMapLatest {
            flow { emitAll(sourceFactory()) }
                .onEach {
                    _errorMessage.value = null
                    _hasLoaded.value = true
                    _isRetrying.value = false
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    _isRetrying.value = false
                    _errorMessage.value = sanitizeReadErrorMessage(
                        label = label,
                        hadPriorData = _hasLoaded.value,
                    )
                }
        }
        .stateIn(scope = scope, started = started, initialValue = initialValue)

    fun currentHealth(): ReadHealthState = when {
        _errorMessage.value != null -> ReadHealthState.ERROR
        _hasLoaded.value -> ReadHealthState.READY
        else -> ReadHealthState.LOADING
    }

    /**
     * Triggers an idempotent resubscription when a read failure has occurred.
     * Coalesces duplicate calls while a retry attempt is already in flight.
     */
    fun retry(): Boolean {
        if (_errorMessage.value == null) return false
        if (!_isRetrying.compareAndSet(expect = false, update = true)) return false
        // Keep _errorMessage non-null until a fresh emission succeeds so stale data never reports READY during retry.
        retryTrigger.value += 1L
        return true
    }
}

internal fun sanitizeReadErrorMessage(
    label: String,
    hadPriorData: Boolean,
): String = if (hadPriorData) {
    "Unable to refresh $label. Showing last loaded items — tap Retry to try again."
} else {
    "Unable to load $label. Tap Retry to try again."
}
