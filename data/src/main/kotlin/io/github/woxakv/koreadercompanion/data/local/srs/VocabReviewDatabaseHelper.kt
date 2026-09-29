package io.github.woxakv.koreadercompanion.data.local.srs

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The only SQLite database this app *writes*. Everything else under
 * `data/local/db` reads a throwaway copy of a KOReader file; this one is
 * ours, holds our own spaced-repetition review state, and is never written
 * back into KOReader's `vocabulary_builder.sqlite3`.
 *
 * Passing a bare file name to [SQLiteOpenHelper] puts the file at
 * `context.getDatabasePath(DATABASE_NAME)` - a real private app database
 * under `/data/data/<pkg>/databases`, deliberately *not* `cacheDir`: review
 * progress has to survive a cache clear, unlike the KOReader-file copies.
 */
@Singleton
class VocabReviewDatabaseHelper @Inject constructor(
    @ApplicationContext context: Context,
) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE vocab_review_state (
                word TEXT NOT NULL,
                direction TEXT NOT NULL,
                ease_factor REAL NOT NULL DEFAULT 2.5,
                interval_days REAL NOT NULL DEFAULT 0,
                due_at INTEGER NOT NULL,
                review_count INTEGER NOT NULL DEFAULT 0,
                lapse_count INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (word, direction)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_vocab_review_due ON vocab_review_state(due_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the only schema that has ever shipped, so there is
        // nothing to migrate from yet. A future schema change adds its
        // migration here rather than dropping the table - this data is the
        // user's review history and cannot be rebuilt from KOReader.
    }

    companion object {
        const val DATABASE_NAME = "vocab_review.sqlite3"
        const val TABLE_NAME = "vocab_review_state"
        private const val DATABASE_VERSION = 1
    }
}
