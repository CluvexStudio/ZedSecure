package dev.cluvex.zedsecure.platform

internal expect class Guard() {
    fun <T> locked(block: () -> T): T
}

internal expect class ConcurrentMap<K : Any, V : Any>() {
    operator fun get(key: K): V?
    operator fun set(key: K, value: V)
    fun getOrPut(key: K, make: () -> V): V
    fun clear()
    val values: Collection<V>
}

internal expect class ConcurrentSet<T : Any>() {
    fun add(item: T): Boolean
    fun clear()
}

internal expect class AtomicCounter() {
    fun get(): Int
    fun set(value: Int)
    fun incrementAndGet(): Int
}
