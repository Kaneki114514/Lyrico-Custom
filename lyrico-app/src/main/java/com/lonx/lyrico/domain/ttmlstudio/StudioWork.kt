package com.lonx.lyrico.domain.ttmlstudio

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Bound CPU-heavy document work independently of plugin and network concurrency.
 * Only synchronous leaf operations acquire permits, never a parent awaiting child work. */
internal object StudioWork {
    private val permits = Semaphore(Runtime.getRuntime().availableProcessors().coerceIn(1, 3))

    // Synchronous parsers can observe cancellation without retaining their caller.
    private val active = ThreadLocal<Job>()
    fun checkpoint() { active.get()?.ensureActive() }

    private val network = Semaphore(4)
    suspend fun <T> request(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        network.withPermit {
            ensureActive()
            val result = withContext(active.asContextElement(coroutineContext.job)) { block() }
            ensureActive()
            result
        }
    }

    suspend fun <T> compute(block: () -> T): T = withContext(Dispatchers.Default) {
        permits.withPermit {
            ensureActive()
            active.set(coroutineContext[Job])
            try {
                val value = block()
                ensureActive()
                value
            } finally {
                active.remove()
            }
        }
    }
}

/** Owner-scoped LRU. Requests for the same key queue behind the active caller.
 * Cancellation releases the key without leaving a failed Deferred or an orphan job. */
internal class StudioCache<K : Any, V : Any>(private val capacity: Int) {
    private class Gate(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val values = LinkedHashMap<K, V>(capacity, 0.75f, true)
    private val pending = mutableMapOf<K, Gate>()

    suspend fun get(key: K, accept: (V) -> Boolean, refresh: Boolean = false, load: suspend () -> V): V {
        currentCoroutineContext().ensureActive()
        val gate = synchronized(values) {
            if (refresh) values.remove(key) else values[key]?.let { return it }
            pending.getOrPut(key) { Gate() }.also { it.users++ }
        }
        try {
            gate.mutex.lock()
            try {
                synchronized(values) { values[key]?.let { return it } }
                val value = load()
                currentCoroutineContext().ensureActive()
                if (accept(value)) synchronized(values) {
                    values[key] = value
                    if (values.size > capacity) values.remove(values.keys.first())
                }
                return value
            } finally {
                gate.mutex.unlock()
            }
        } finally {
            synchronized(values) {
                gate.users--
                if (gate.users == 0) pending.remove(key)
            }
        }
    }
}
