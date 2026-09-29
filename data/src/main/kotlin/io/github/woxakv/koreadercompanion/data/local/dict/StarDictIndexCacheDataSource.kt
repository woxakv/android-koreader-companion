package io.github.woxakv.koreadercompanion.data.local.dict

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.woxakv.koreadercompanion.core.coroutines.DispatcherProvider
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "StarDictIndexCache"

/**
 * Turns a parsed `.idx` file into a small app-private SQLite table so repeat
 * word lookups are an indexed query instead of a full re-parse of a
 * multi-megabyte `.idx` (17MB for the English dictionary confirmed on a real
 * device) on every single card.
 *
 * Built once per dictionary and then reused: KOReader's bundled dictionaries
 * are static files a user drops in and leaves alone, so there's no
 * invalidation story here beyond "delete the app's cache". The build writes
 * to a temp file and renames into place, so a build interrupted halfway
 * never leaves a half-populated database that the existence check would
 * mistake for a finished one - the same temp-then-rename shape
 * `StatisticsDatabaseCopier` uses for its SAF copies.
 *
 * The open [SQLiteDatabase] connections to those index files are cached the
 * same way and for the same reason: a deck build looks up hundreds of words,
 * and opening plus closing a connection per word was the dominant cost on a
 * real low-end device. They live for the life of the process and are never
 * explicitly closed - the OS reclaims them when it dies.
 *
 * `@Singleton` is load-bearing: that shared connection cache is only a cache
 * if every caller shares one instance (the same reason
 * [StarDictDefinitionDataSource] carries it).
 */
@Singleton
class StarDictIndexCacheDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val openDatabases = ConcurrentHashMap<String, SQLiteDatabase>()

    fun indexDbFile(folderName: String): File =
        File(context.cacheDir, "stardict_index_${sanitize(folderName)}.sqlite3")

    /**
     * Returns the cached index database for [folderName], building it from
     * [entries] first if it isn't there yet. [entries] is a lambda so the
     * caller doesn't pay for copying and parsing the `.idx` on the common
     * path where the cache already exists.
     */
    suspend fun ensureIndex(
        folderName: String,
        entries: () -> List<StarDictIndexEntry>,
    ): File = withContext(dispatcherProvider.io) {
        val dbFile = indexDbFile(folderName)
        if (dbFile.exists()) return@withContext dbFile

        val tempFile = File.createTempFile("stardict_index_", ".tmp", context.cacheDir)
        try {
            writeIndexDatabase(tempFile, entries())
            if (!tempFile.renameTo(dbFile)) {
                tempFile.copyTo(dbFile, overwrite = true)
            }
        } finally {
            tempFile.delete()
        }
        Log.i(TAG, "Built StarDict index cache for $folderName")
        dbFile
    }

    /**
     * Exact-word lookup. `.syn` (synonym/alternate-spelling) files are out of
     * scope for v1, so there is deliberately no fuzzy or case-insensitive
     * fallback here: a miss is an ordinary, expected `null`.
     */
    suspend fun findEntry(indexDbFile: File, word: String): StarDictIndexEntry? =
        withContext(dispatcherProvider.io) {
            // computeIfAbsent rather than getOrPut: a deck build looks up many
            // words concurrently, and two first-lookups against the same
            // dictionary must not race into opening two connections.
            val db = openDatabases.computeIfAbsent(indexDbFile.path) {
                SQLiteDatabase.openDatabase(indexDbFile.path, null, SQLiteDatabase.OPEN_READONLY)
            }
            db.rawQuery(
                "SELECT word, dict_offset, dict_length FROM idx WHERE word = ? LIMIT 1",
                arrayOf(word),
            ).use { cursor ->
                if (!cursor.moveToFirst()) return@withContext null
                StarDictIndexEntry(
                    word = cursor.getString(0),
                    offset = cursor.getLong(1),
                    length = cursor.getInt(2),
                )
            }
        }

    private fun writeIndexDatabase(file: File, entries: List<StarDictIndexEntry>) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE idx (word TEXT, dict_offset INTEGER, dict_length INTEGER)")
            db.beginTransaction()
            try {
                val statement = db.compileStatement(
                    "INSERT INTO idx (word, dict_offset, dict_length) VALUES (?, ?, ?)",
                )
                statement.use {
                    for (entry in entries) {
                        it.clearBindings()
                        it.bindString(1, entry.word)
                        it.bindLong(2, entry.offset)
                        it.bindLong(3, entry.length.toLong())
                        it.executeInsert()
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            // Indexed after the bulk insert, not before - building the B-tree
            // once at the end is far cheaper than maintaining it across every
            // one of several hundred thousand inserts.
            db.execSQL("CREATE INDEX idx_word ON idx(word)")
        }
    }

    // Folder names come from a user-writable SAF tree, so they can contain
    // anything a filesystem allows - including path separators on some
    // providers. Keeping only known-safe characters means a dictionary folder
    // name can never steer the cache file outside cacheDir.
    private fun sanitize(folderName: String): String =
        folderName.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
}
