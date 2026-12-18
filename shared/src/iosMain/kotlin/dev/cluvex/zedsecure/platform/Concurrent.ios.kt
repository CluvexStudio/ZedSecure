package dev.cluvex.zedsecure.platform

import platform.Foundation.NSRecursiveLock

internal actual class Guard actual constructor() {
    private val lock = NSRecursiveLock()

    actual fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}

internal actual class ConcurrentMap<K : Any, V : Any> actual constructor() {
    private val guard = Guard()
    private val map = HashMap<K, V>()

    actual operator fun get(key: K): V? = guard.locked { map[key] }

    actual operator fun set(key: K, value: V) {
        guard.locked { map[key] = value }
    }

    actual fun getOrPut(key: K, make: () -> V): V = guard.locked { map.getOrPut(key, make) }

    actual fun clear() {
        guard.locked { map.clear() }
    }

    actual val values: Collection<V> get() = guard.locked { map.values.toList() }
}

internal actual class ConcurrentSet<T : Any> actual constructor() {
    private val guard = Guard()
    private val set = HashSet<T>()

    actual fun add(item: T): Boolean = guard.locked { set.add(item) }

    actual fun clear() {
        guard.locked { set.clear() }
    }
}

internal actual class AtomicCounter actual constructor() {
    private val guard = Guard()
    private var value = 0

    actual fun get(): Int = guard.locked { value }

    actual fun set(value: Int) {
        guard.locked { this.value = value }
    }

    actual fun incrementAndGet(): Int = guard.locked { ++value }
}
