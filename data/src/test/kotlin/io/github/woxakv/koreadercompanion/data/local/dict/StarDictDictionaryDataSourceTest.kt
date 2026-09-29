package io.github.woxakv.koreadercompanion.data.local.dict

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.woxakv.koreadercompanion.core.coroutines.StandardDispatcherProvider
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream

/**
 * Covers the dictionary scan: which folders under `koreader/data/dict/` count
 * as usable dictionaries, and what gets read off each one's `.ifo`. The
 * installed set is never hardcoded - a device can hold any combination - so
 * every case here is about deciding from the folder's own contents.
 *
 * Runs under Robolectric only so `android.util.Log` calls in the skip paths
 * resolve; Context/ContentResolver/DocumentFile are mocked.
 */
@RunWith(RobolectricTestRunner::class)
class StarDictDictionaryDataSourceTest {

    private val context = mockk<Context>()
    private val contentResolver = mockk<ContentResolver>()
    private lateinit var dataSource: StarDictDictionaryDataSource

    @Before
    fun setUp() {
        every { context.contentResolver } returns contentResolver
        dataSource = StarDictDictionaryDataSource(context, StandardDispatcherProvider())
    }

    @Test
    fun `reads bookname and source language for monolingual and bilingual folders`() = runBlocking {
        val root = mockRoot(
            mockDictionaryFolder("dict-en-en", ifo("English Dictionary")),
            mockDictionaryFolder("wikdict-en-fr", ifo("Wiktionary English-French")),
        )

        val result = dataSource.listInstalledDictionaries(root)

        assertEquals(listOf("dict-en-en", "wikdict-en-fr"), result.map { it.folderName })
        assertEquals(listOf("English Dictionary", "Wiktionary English-French"), result.map { it.bookName })
        // Second folder-name segment is the source language in both shapes.
        assertEquals(listOf("en", "en"), result.map { it.language })
    }

    @Test
    fun `finds the ifo by extension rather than an assumed basename`() = runBlocking {
        // Confirmed on a real device as "dict-data.ifo", but the basename
        // varies between dictionaries and must never be assumed.
        val root = mockRoot(mockDictionaryFolder("dict-fr-fr", ifo("Littré"), ifoName = "whatever-name.ifo"))

        assertEquals(listOf("Littré"), dataSource.listInstalledDictionaries(root).map { it.bookName })
    }

    @Test
    fun `skips a folder whose name does not carry a language pair`() = runBlocking {
        val root = mockRoot(
            mockDictionaryFolder("random-folder-name-here", ifo("Something")),
            mockDictionaryFolder("dict-en-en", ifo("English Dictionary")),
        )

        assertEquals(listOf("dict-en-en"), dataSource.listInstalledDictionaries(root).map { it.folderName })
    }

    @Test
    fun `skips a folder with no ifo file`() = runBlocking {
        val folder = mockk<DocumentFile>(relaxed = true)
        every { folder.name } returns "dict-es-es"
        every { folder.isDirectory } returns true
        every { folder.listFiles() } returns arrayOf(mockIfoFile("dict-data.idx", byteArrayOf(1, 2, 3)))

        assertEquals(emptyList<InstalledDictionary>(), dataSource.listInstalledDictionaries(mockRoot(folder)))
    }

    @Test
    fun `skips a dictionary that does not declare sametypesequence h`() = runBlocking {
        val root = mockRoot(
            mockDictionaryFolder("dict-en-en", ifo("Typed Dictionary", sameTypeSequence = "m")),
        )

        assertEquals(emptyList<InstalledDictionary>(), dataSource.listInstalledDictionaries(root))
    }

    @Test
    fun `skips a dictionary declaring 64-bit index offsets but keeps one that omits the field`() = runBlocking {
        // Absence means 32-bit per the spec's default, so only an explicit 64
        // is a skip - a 64-bit dictionary would otherwise misparse silently.
        val root = mockRoot(
            mockDictionaryFolder("dict-en-en", ifo("Wide Dictionary", idxOffsetBits = "64")),
            mockDictionaryFolder("dict-fr-fr", ifo("Narrow Dictionary", idxOffsetBits = "32")),
            mockDictionaryFolder("dict-es-es", ifo("Default Dictionary")),
        )

        assertEquals(
            listOf("dict-fr-fr", "dict-es-es"),
            dataSource.listInstalledDictionaries(root).map { it.folderName },
        )
    }

    @Test
    fun `ignores non-directory children of the dict root`() = runBlocking {
        val strayFile = mockk<DocumentFile>(relaxed = true)
        every { strayFile.isDirectory } returns false
        every { strayFile.name } returns "README.txt"

        val root = mockRoot(strayFile, mockDictionaryFolder("dict-en-en", ifo("English Dictionary")))

        assertEquals(listOf("dict-en-en"), dataSource.listInstalledDictionaries(root).map { it.folderName })
    }

    private fun ifo(
        bookName: String,
        sameTypeSequence: String? = "h",
        idxOffsetBits: String? = null,
    ): String = buildString {
        appendLine("StarDict's dict ifo file")
        appendLine("version=3.0.0")
        appendLine("bookname=$bookName")
        appendLine("wordcount=42")
        appendLine("idxfilesize=1234")
        if (sameTypeSequence != null) appendLine("sametypesequence=$sameTypeSequence")
        if (idxOffsetBits != null) appendLine("idxoffsetbits=$idxOffsetBits")
    }

    private fun mockRoot(vararg children: DocumentFile): DocumentFile {
        val root = mockk<DocumentFile>(relaxed = true)
        every { root.listFiles() } returns arrayOf(*children)
        return root
    }

    private fun mockDictionaryFolder(
        folderName: String,
        ifoContent: String,
        ifoName: String = "dict-data.ifo",
    ): DocumentFile {
        val folder = mockk<DocumentFile>(relaxed = true)
        every { folder.name } returns folderName
        every { folder.isDirectory } returns true
        every { folder.listFiles() } returns arrayOf(
            mockIfoFile("dict-data.idx", byteArrayOf(1, 2, 3)),
            mockIfoFile(ifoName, ifoContent.toByteArray(Charsets.UTF_8)),
        )
        return folder
    }

    private fun mockIfoFile(name: String, bytes: ByteArray): DocumentFile {
        val uri = mockk<Uri>(relaxed = true)
        val file = mockk<DocumentFile>(relaxed = true)
        every { file.name } returns name
        every { file.isFile } returns true
        every { file.isDirectory } returns false
        every { file.uri } returns uri
        every { contentResolver.openInputStream(uri) } answers { ByteArrayInputStream(bytes) }
        return file
    }
}
