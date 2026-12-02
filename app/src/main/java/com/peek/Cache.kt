package com.peek

import android.content.Context

/**
 * Translations made while Peek is on (Chinese → English), so text seen again is instant.
 *
 * Kept in memory only, never written to storage, and capped in size. It is wiped whenever Peek
 * is paused, turned off or the phone locks, and it's gone if Android stops Peek. Nothing is
 * retained between sessions. One shared copy for the screen translator and the camera.
 */
class Cache private constructor() {

    companion object {
        private const val MAX = 2000
        @Volatile private var shared: Cache? = null
        fun of(ctx: Context): Cache = shared ?: synchronized(this) {
            shared ?: Cache().also {
                shared = it
                // Versions before 1.4 saved translations to disk. Remove that file for good.
                runCatching { ctx.applicationContext.deleteDatabase("cache.db") }
            }
        }
    }

    // Access-ordered: the least recently used entry is dropped first once full.
    private val mem = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>) = size > MAX
    }

    @Synchronized fun get(zh: String): String? = mem[zh]

    @Synchronized fun put(zh: String, en: String) { mem[zh] = en }

    @Synchronized fun size() = mem.size

    @Synchronized fun clear() = mem.clear()
}
