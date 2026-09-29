package io.github.woxakv.koreadercompanion.data.local.dict

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.woxakv.koreadercompanion.core.coroutines.StandardDispatcherProvider
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

/**
 * End-to-end coverage for a single dictionary lookup: a synthetic StarDict
 * folder (`.idx` + a genuinely gzip-compressed `.dict.dz`, plus an `.idx.oft`
 * sidecar that must be ignored) is served through mocked SAF
 * `DocumentFile`s, and the data source has to build both local caches from it
 * and come back with the right definition text.
 *
 * The `.dict.dz` fixture is compressed for real with [GZIPOutputStream]
 * rather than mocked or pre-decompressed: the decompress step is the one
 * piece of genuinely novel binary work here, and a mock would assert nothing
 * about whether a dictzip file actually reads back as plain gzip.
 *
 * Runs under Robolectric for a real native [android.database.sqlite.SQLiteDatabase]
 * to back the index cache - Context/ContentResolver/DocumentFile are all
 * mocked, matching StatisticsDatabaseCopierTest.
 */
@RunWith(RobolectricTestRunner::class)
class StarDictDefinitionDataSourceTest {

    private lateinit var cacheDir: File
    private val context = mockk<Context>()
    private val contentResolver = mockk<ContentResolver>()
    private val dispatcherProvider = StandardDispatcherProvider()

    private lateinit var dataSource: StarDictDefinitionDataSource

    private val appleDefinition = "<b>apple</b> a round fruit"
    private val bananaDefinition = "<i>banana</i>, a yellow fruit"

    /** The uncompressed `.dict` payload: definitions back to back, no separators. */
    private val dictBytes: ByteArray =
        appleDefinition.toByteArray(Charsets.UTF_8) + bananaDefinition.toByteArray(Charsets.UTF_8)

    @Before
    fun setUp() {
        cacheDir = Files.createTempDirectory("stardict_test").toFile()
        every { context.cacheDir } returns cacheDir
        every { context.contentResolver } returns contentResolver
        dataSource = StarDictDefinitionDataSource(
            context = context,
            dispatcherProvider = dispatcherProvider,
            indexCache = StarDictIndexCacheDataSource(context, dispatcherProvider),
        )
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    @Test
    fun `decompressing a real gzipped dict dz reproduces the original bytes exactly`() = runBlocking {
        val prepared = dataSource.prepare(dictionary())

        assertTrue("dictionary should have been prepared", prepared != null)
        assertArrayEquals(dictBytes, prepared!!.dictFile.readBytes())
    }

    @Test
    fun `lookup returns the indexed definition with html tags stripped`() = runBlocking {
        val dictionary = dictionary()

        assertEquals("apple a round fruit", dataSource.lookup(dictionary, "apple"))
        assertEquals("banana, a yellow fruit", dataSource.lookup(dictionary, "banana"))
    }

    @Test
    fun `lookup returns null for a word this dictionary does not contain`() = runBlocking {
        assertNull(dataSource.lookup(dictionary(), "missingword"))
    }

    @Test
    fun `second lookup reuses the cached index and decompressed dict`() = runBlocking {
        val dictionary = dictionary()
        dataSource.lookup(dictionary, "apple")

        val cacheFiles = cacheDir.list().orEmpty().toList()
        assertTrue(
            "index cache should be reused, not rebuilt: $cacheFiles",
            cacheFiles.contains("stardict_index_dict-en-en.sqlite3"),
        )
        assertTrue(
            "decompressed dict cache should be reused, not rebuilt: $cacheFiles",
            cacheFiles.contains("stardict_dict_dict-en-en.dict"),
        )
        assertTrue("no temp files should be left behind: $cacheFiles", cacheFiles.none { it.endsWith(".tmp") })

        assertEquals("apple a round fruit", dataSource.lookup(dictionary, "apple"))
    }

    @Test
    fun `formatDefinition preserves paragraph and list breaks from real StarDict markup`() {
        // Pulled off-device, verbatim: word "stale", Wiktionary EN-EN. A lead
        // etymology <p> followed by an <ol><li> sense list - the exact shape
        // that used to collapse into one run-on line under a plain tag-strip.
        val raw = "<p>From Middle English <i>stale</i>...</p>" +
            "<ol>" +
            "<li><i>(alcoholic beverages, obsolete)</i> Clear, free of dregs and lees; old and strong.</li>" +
            "<li>No longer fresh, in reference to food, urine, straw, wounds, etc.</li>" +
            "</ol>"

        val formatted = dataSource.formatDefinition(raw)

        val lines = formatted.split("\n")
        assertEquals(
            "expected: etymology line, blank line, then one line per sense: $lines",
            listOf(
                "From Middle English stale...",
                "",
                "• (alcoholic beverages, obsolete) Clear, free of dregs and lees; old and strong.",
                "• No longer fresh, in reference to food, urine, straw, wounds, etc.",
            ),
            lines,
        )
    }

    @Test
    fun `formatDefinition decodes named, decimal, and hex html entities`() {
        // Pulled off-device, verbatim: word "hearthrug", Wiktionary EN-EN -
        // the syllable-break notation renders as a raw "&nbsp;" entity if
        // left undecoded.
        val raw = "hearth&nbsp;+&nbsp;rug &amp; &#39;quoted&#39; &#x2014; caf&#233;"

        val formatted = dataSource.formatDefinition(raw)

        assertEquals("hearth + rug & 'quoted' — café", formatted)
    }

    @Test
    fun `returns null when the folder has no dict dz`() = runBlocking {
        val folder = mockk<DocumentFile>(relaxed = true)
        every { folder.name } returns "dict-en-en"
        every { folder.listFiles() } returns arrayOf(mockFile("dict-data.idx", idxBytes()))

        assertNull(dataSource.lookup(installedDictionary(folder), "apple"))
    }

    private fun dictionary(): InstalledDictionary {
        val folder = mockk<DocumentFile>(relaxed = true)
        every { folder.name } returns "dict-en-en"
        every { folder.listFiles() } returns arrayOf(
            // The .oft sidecar is KOReader's own offset cache and must not be
            // mistaken for the .idx file.
            mockFile("dict-data.idx.oft", byteArrayOf(9, 9, 9)),
            mockFile("dict-data.idx", idxBytes()),
            mockFile("dict-data.dict.dz", gzip(dictBytes)),
        )
        return installedDictionary(folder)
    }

    private fun installedDictionary(folder: DocumentFile) = InstalledDictionary(
        folderName = "dict-en-en",
        language = "en",
        bookName = "Test English Dictionary",
        documentFile = folder,
    )

    private fun mockFile(name: String, bytes: ByteArray): DocumentFile {
        val uri = mockk<Uri>(relaxed = true)
        val file = mockk<DocumentFile>(relaxed = true)
        every { file.name } returns name
        every { file.isFile } returns true
        every { file.isDirectory } returns false
        every { file.uri } returns uri
        // answers{}, not returns{}: the same document can be opened more than
        // once across a test, and a consumed stream would read back empty.
        every { contentResolver.openInputStream(uri) } answers { ByteArrayInputStream(bytes) }
        return file
    }

    private fun idxBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        // Entries are sorted alphabetically in a real .idx; offsets/lengths
        // are the exact byte positions of each definition in dictBytes.
        out.writeEntry("apple", offset = 0, length = appleDefinition.toByteArray(Charsets.UTF_8).size)
        out.writeEntry(
            "banana",
            offset = appleDefinition.toByteArray(Charsets.UTF_8).size,
            length = bananaDefinition.toByteArray(Charsets.UTF_8).size,
        )
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeEntry(word: String, offset: Int, length: Int) {
        write(word.toByteArray(Charsets.UTF_8))
        write(0)
        writeIntBE(offset)
        writeIntBE(length)
    }

    private fun ByteArrayOutputStream.writeIntBE(value: Int) {
        write((value shr 24) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }
}
