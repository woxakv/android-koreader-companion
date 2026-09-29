package io.github.woxakv.koreadercompanion.data.local.dict

import android.content.Context
import io.github.woxakv.koreadercompanion.core.coroutines.StandardDispatcherProvider
import io.mockk.every
import io.mockk.mockk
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
import java.nio.file.Files

/**
 * Runs under Robolectric for a real native [android.database.sqlite.SQLiteDatabase],
 * with only [Context] mocked - the same shape as [StarDictDefinitionDataSourceTest].
 */
@RunWith(RobolectricTestRunner::class)
class StarDictIndexCacheDataSourceTest {

    private lateinit var cacheDir: File
    private val context = mockk<Context>()
    private val dispatcherProvider = StandardDispatcherProvider()

    private lateinit var dataSource: StarDictIndexCacheDataSource

    private val entries = listOf(
        StarDictIndexEntry(word = "apple", offset = 0L, length = 25),
        StarDictIndexEntry(word = "banana", offset = 25L, length = 30),
    )

    @Before
    fun setUp() {
        cacheDir = Files.createTempDirectory("stardict_index_test").toFile()
        every { context.cacheDir } returns cacheDir
        dataSource = StarDictIndexCacheDataSource(context, dispatcherProvider)
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    @Test
    fun `findEntry returns the indexed offset and length`() = runBlocking {
        val dbFile = dataSource.ensureIndex("dict-en-en") { entries }

        assertEquals(entries[1], dataSource.findEntry(dbFile, "banana"))
        assertNull(dataSource.findEntry(dbFile, "missingword"))
    }

    @Test
    fun `repeat lookups against one dictionary open only one database connection`() = runBlocking {
        val dbFile = dataSource.ensureIndex("dict-en-en") { entries }
        assertEquals(entries[0], dataSource.findEntry(dbFile, "apple"))

        // Deleting the index file is the observable proxy for "was a new
        // connection opened?": an already-open SQLite connection keeps
        // reading through its file descriptor, while opening a fresh one
        // against a path that no longer exists fails outright. So a second
        // findEntry that still succeeds can only have reused the first
        // connection.
        assertTrue("index cache file should exist before deletion", dbFile.delete())

        assertEquals(entries[1], dataSource.findEntry(dbFile, "banana"))

        // Control for that proxy: a data source that never opened this file
        // has nothing cached, so it really does have to open it - and cannot.
        val freshDataSource = StarDictIndexCacheDataSource(context, dispatcherProvider)
        val opened = runCatching { freshDataSource.findEntry(dbFile, "apple") }
        assertTrue(
            "opening a deleted index file should fail, otherwise the proxy above proves nothing",
            opened.isFailure,
        )
    }
}
