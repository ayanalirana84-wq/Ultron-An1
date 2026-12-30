package com.example.tools

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ConfirmationRequest(
    val id: Long,
    val title: String,
    val subtitle: String,
    val previewText: String,
    val confirmButtonLabel: String,
    val isDestructive: Boolean = false
)

class ConfirmationManager {

    private val mutex = Mutex()
    private val _pendingRequest = MutableStateFlow<ConfirmationRequest?>(null)
    val pendingRequest: StateFlow<ConfirmationRequest?> = _pendingRequest.asStateFlow()

    private var activeDeferred: CompletableDeferred<Boolean>? = null
    private var nextId = 1L

    suspend fun requestConfirmation(
        title: String,
        subtitle: String,
        previewText: String,
        confirmButtonLabel: String,
        isDestructive: Boolean = false
    ): Boolean {
        return mutex.withLock {
            val deferred = CompletableDeferred<Boolean>()
            activeDeferred = deferred
            _pendingRequest.value = ConfirmationRequest(
                id = nextId++,
                title = title,
                subtitle = subtitle,
                previewText = previewText,
                confirmButtonLabel = confirmButtonLabel,
                isDestructive = isDestructive
            )
            try {
                deferred.await()
            } finally {
                _pendingRequest.value = null
                activeDeferred = null
            }
        }
    }

    fun resolve(approved: Boolean) {
        activeDeferred?.complete(approved)
    }
}
