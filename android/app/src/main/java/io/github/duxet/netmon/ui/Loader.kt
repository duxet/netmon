package io.github.duxet.netmon.ui

import java.time.Duration
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn

/**
 * Data a page shows. Data that was loaded before stays while it is loaded
 * again or fails to be, as the web UI's queries do, so that a refresh doesn't
 * blank the page.
 */
data class Load<out T>(
    val data: T? = null,
    val error: Throwable? = null,
    val loading: Boolean = true,
) {
    /** Loading again while showing what was loaded before. */
    val refreshing: Boolean get() = loading && data != null
}

/**
 * Loads data for each of [keys] (such as the time range), again when
 * [refresh] is called, and every [every] while someone collects [state],
 * which stops when the page is no longer visible.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Loader<K, T>(
    scope: CoroutineScope,
    keys: Flow<K>,
    every: Duration? = null,
    private val load: suspend (K) -> T,
) {
    private val manual = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var last = Load<T>()

    val state: StateFlow<Load<T>> = channelFlow {
        keys.collectLatest { key ->
            val ticks = every?.let { period -> flow { while (true) { delay(period.toMillis()); emit(Unit) } } } ?: emptyFlow()
            merge(flowOf(Unit), manual, ticks).collectLatest {
                last = last.copy(loading = true)
                send(last)
                last = try {
                    Load(load(key), null, false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    last.copy(error = e, loading = false)
                }
                send(last)
            }
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), Load())

    fun refresh() {
        manual.tryEmit(Unit)
    }
}
