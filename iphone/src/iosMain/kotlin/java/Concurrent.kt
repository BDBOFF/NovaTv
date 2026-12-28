package java.util.concurrent

import platform.Foundation.NSRecursiveLock

enum class TimeUnit { MILLISECONDS, SECONDS }

/** Table protégée par un verrou ; les parcours se font sur une copie. */
class ConcurrentHashMap<K, V> : MutableMap<K, V> {
    private val m = HashMap<K, V>()
    private val lock = NSRecursiveLock()
    private inline fun <R> sync(block: () -> R): R {
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }
    override val size: Int get() = sync { m.size }
    override fun isEmpty() = sync { m.isEmpty() }
    override fun containsKey(key: K) = sync { m.containsKey(key) }
    override fun containsValue(value: V) = sync { m.containsValue(value) }
    override fun get(key: K): V? = sync { m[key] }
    override fun put(key: K, value: V): V? = sync { m.put(key, value) }
    override fun remove(key: K): V? = sync { m.remove(key) }
    override fun putAll(from: Map<out K, V>) = sync { m.putAll(from) }
    override fun clear() = sync { m.clear() }
    override val keys: MutableSet<K> get() = sync { HashSet(m.keys) }
    override val values: MutableCollection<V> get() = sync { ArrayList(m.values) }
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = sync { HashMap(m).entries }
}
