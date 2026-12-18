package dev.cluvex.zedsecure.platform

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal actual class Guard actual constructor() {
    actual fun <T> locked(block: () -> T): T = synchronized(this) { block() }
}

internal actual class ConcurrentMap<K : Any, V : Any> actual constructor() {
    private val map = ConcurrentHashMap<K, V>()

    actual operator fun get(key: K): V? = map[key]

    actual operator fun set(key: K, value: V) {
        map[key] = value
    }

    actual fun getOrPut(key: K, make: () -> V): V = map.getOrPut(key, make)

    actual fun clear() = map.clear()

    actual val values: Collection<V> get() = map.values
}

internal actual class ConcurrentSet<T : Any> actual constructor() {
    private val set = ConcurrentHashMap.newKeySet<T>()

    actual fun add(item: T): Boolean = set.add(item)

    actual fun clear() = set.clear()
}

internal actual class AtomicCounter actual constructor() {
    private val value = AtomicInteger()

    actual fun get(): Int = value.get()

    actual fun set(value: Int) = this.value.set(value)

    actual fun incrementAndGet(): Int = value.incrementAndGet()
}
