package io.github.woxakv.koreadercompanion.data.local.db

import android.database.sqlite.SQLiteDatabase
import io.github.woxakv.koreadercompanion.core.coroutines.StandardDispatcherProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * A tiny synthetic database is built programmatically here rather than
 * committing a binary fixture, so no real personal reading data ever ends
 * up in the repo.
 */
@RunWith(RobolectricTestRunner::class)
class VocabularySqliteDataSourceTest {

    private lateinit var dbFile: File
    private val dataSource = VocabularySqliteDataSource(StandardDispatcherProvider())

    @Before
    fun setUp() {
        dbFile = File.createTempFile("vocabulary_test", ".sqlite3")
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        db.execSQL(
            """
            CREATE TABLE vocabulary (
                word TEXT NOT NULL UNIQUE, title_id INTEGER, create_time INTEGER NOT NULL,
                review_time INTEGER, due_time INTEGER NOT NULL, review_count INTEGER NOT NULL DEFAULT 0,
                prev_context TEXT, next_context TEXT, streak_count INTEGER NOT NULL DEFAULT 0,
                highlight TEXT, PRIMARY KEY(word)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE TABLE title (id INTEGER NOT NULL UNIQUE, name TEXT UNIQUE, " +
                "filter INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(id))",
        )

        // Book 1 has a logged word; book 2 has zero vocabulary rows and must
        // never appear from getAvailableBooks(), since that method's JOIN
        // (not LEFT JOIN) is what structurally enforces "only books with
        // vocab show up".
        db.execSQL("INSERT INTO title (id, name) VALUES (1, 'L''Attentat')")
        db.execSQL("INSERT INTO title (id, name) VALUES (2, 'Some Other Book')")

        db.execSQL(
            "INSERT INTO vocabulary (word, title_id, create_time, review_time, due_time, " +
                "review_count, streak_count, prev_context, next_context) " +
                "VALUES ('petrichor', 1, 1000, 1500, 2000, 3, 1, 'the smell of', 'after rain')",
        )
        // A word with no title_id at all - the LEFT JOIN in getAllWords must
        // still surface it, with null titleId/bookTitle, rather than drop it.
        db.execSQL(
            "INSERT INTO vocabulary (word, title_id, create_time, review_time, due_time, " +
                "review_count, streak_count, prev_context, next_context) " +
                "VALUES ('orphan', NULL, 900, NULL, 1900, 0, 0, NULL, NULL)",
        )

        db.close()
    }

    @After
    fun tearDown() {
        dbFile.delete()
    }

    @Test
    fun `getAllWords returns every word ordered by due_time, including one with no title`() = runBlocking {
        val words = dataSource.getAllWords(dbFile)

        assertEquals(2, words.size)
        // due_time ascending: 'orphan' (1900) before 'petrichor' (2000).
        assertEquals("orphan", words[0].word)
        assertNull(words[0].titleId)
        assertNull(words[0].bookTitle)
        assertNull(words[0].reviewTime)
        assertNull(words[0].prevContext)
        assertNull(words[0].nextContext)

        assertEquals("petrichor", words[1].word)
        assertEquals(1L, words[1].titleId)
        assertEquals("L'Attentat", words[1].bookTitle)
        assertEquals(1500L, words[1].reviewTime)
        assertEquals(3, words[1].reviewCount)
        assertEquals(1, words[1].streakCount)
        assertEquals("the smell of", words[1].prevContext)
        assertEquals("after rain", words[1].nextContext)
    }

    @Test
    fun `getAvailableBooks returns only titles with at least one vocabulary row`() = runBlocking {
        val books = dataSource.getAvailableBooks(dbFile)

        assertEquals(1, books.size)
        assertEquals(1L, books.single().titleId)
        assertEquals("L'Attentat", books.single().name)
        assertTrue(books.none { it.name == "Some Other Book" })
    }
}
