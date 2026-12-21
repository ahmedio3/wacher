package com.aria.stream.utils

/**
 * A tiny thread-safe, access-ordered LRU cache.
 *
 * Several network and subtitle caches used to be plain maps that grew for the
 * whole process lifetime. On a low-memory phone that turns a long browsing
 * session into retained search results, signed links and subtitle lists.
 * Keeping the bound in one small type makes every cache's ceiling explicit at
 * its declaration and gives the eviction rule one tested implementation.
 */
class BoundedCache<K, V>(private val maxEntries: Int) {

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val entries = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    operator fun get(key: K): V? = entries[key]

    @Synchronized
    operator fun set(key: K, value: V) {
        entries[key] = value
    }

    @Synchronized
    fun containsKey(key: K): Boolean = entries.containsKey(key)

    @Synchronized
    fun remove(key: K): V? = entries.remove(key)

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @get:Synchronized
    val size: Int
        get() = entries.size

    /** Keys from least to most recently used; mainly for tests and diagnostics. */
    @Synchronized
    fun keysSnapshot(): List<K> = entries.keys.toList()
}

/** The set counterpart of [BoundedCache], for process-lifetime id registries. */
class BoundedSet<T>(maxEntries: Int) {
    private val cache = BoundedCache<T, Boolean>(maxEntries)

    fun add(value: T) {
        cache[value] = true
    }

    fun contains(value: T): Boolean = cache.containsKey(value)

    fun remove(value: T) {
        cache.remove(value)
    }

    val size: Int
        get() = cache.size
}
