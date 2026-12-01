package com.peek

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.Executors

/**
 * Translations already made (Chinese → English), kept in memory and on disk inside Peek so that
 * text seen again is instant. One shared copy per app, so clearing it from Settings clears it
 * for the screen translator and the camera alike. Never leaves the phone.
 */
class Cache private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "cache.db", null, 1) {

    companion object {
        @Volatile private var shared: Cache? = null
        fun of(ctx: Context): Cache = shared ?: synchronized(this) {
            shared ?: Cache(ctx.applicationContext).also { shared = it }
        }
    }

    private val mem = HashMap<String, String>()
    private val io = Executors.newSingleThreadExecutor()

    init {
        readableDatabase.rawQuery("SELECT zh, en FROM t", null).use {
            while (it.moveToNext()) mem[it.getString(0)] = it.getString(1)
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE t (zh TEXT PRIMARY KEY, en TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}

    @Synchronized fun get(zh: String): String? = mem[zh]

    @Synchronized fun put(zh: String, en: String) {
        mem[zh] = en
        io.execute {
            writableDatabase.execSQL("INSERT OR REPLACE INTO t VALUES (?, ?)", arrayOf(zh, en))
        }
    }

    @Synchronized fun size() = mem.size

    /** Forget every saved translation, in memory and on disk. */
    @Synchronized fun clear() {
        mem.clear()
        io.execute {
            writableDatabase.execSQL("DELETE FROM t")
            writableDatabase.execSQL("VACUUM")
        }
    }
}
