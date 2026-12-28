package dev.tilemap

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Only alive for a single read and decode. Interceptors may fetch several tiles concurrently.
 * Keep feedback only for the actual bytes handed to the decoder, never for a transformed result.
 */
internal class TileCacheRead : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<TileCacheRead>

    private class Receipt(val bytes: ByteArray, val discard: suspend () -> Unit)
    private val receipts = MutableStateFlow(emptyList<Receipt>())

    fun record(bytes: ByteArray, discard: suspend () -> Unit) {
        val receipt = Receipt(bytes, discard)
        receipts.update { it + receipt }
    }

    fun include(shared: TileCacheRead) {
        val entries = shared.receipts.value
        if (entries.isNotEmpty()) receipts.update { it + entries }
    }

    fun onRejected(bytes: ByteArray): (suspend () -> Unit)? {
        val entries = receipts.value
        if (entries.isEmpty()) return null
        return { for (entry in entries) if (entry.bytes === bytes) entry.discard() }
    }
}
