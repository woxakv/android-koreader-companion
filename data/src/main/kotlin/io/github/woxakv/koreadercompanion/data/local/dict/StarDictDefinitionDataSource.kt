package io.github.woxakv.koreadercompanion.data.local.dict

import android.content.Context
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.woxakv.koreadercompanion.core.coroutines.DispatcherProvider
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "StarDictDefinition"

// sametypesequence=h content is structured HTML - a lead <p> paragraph
// (etymology) followed by an <ol><li>...</li></ol> numbered list of senses,
// sometimes with <br>, <i>, <b>, <span> mixed in. This app has no
// numbered-list rendering and doesn't attempt to preserve italics/bold as
// rich text - that would mean an HTML->AnnotatedString renderer, real added
// scope for a purely cosmetic gain - so structural tags are turned into
// plain line breaks/bullets first and everything else is stripped outright
// with no replacement.
private val LIST_ITEM_OPEN = Regex("<li>", RegexOption.IGNORE_CASE)
private val LIST_ITEM_CLOSE = Regex("</li>", RegexOption.IGNORE_CASE)
private val LINE_BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val PARAGRAPH_CLOSE = Regex("</p>", RegexOption.IGNORE_CASE)
private val HTML_TAG = Regex("<[^>]+>")
private val EXCESS_BLANK_LINES = Regex("\n{3,}")

// StarDict markup carries the usual HTML entities (confirmed on real
// on-device data: "hearthrug" -> "hearth&nbsp;+&nbsp;rug") that the tag
// strip above leaves untouched, since an entity isn't a tag. Decoded last,
// after every tag is gone, so an entity that happened to decode to '<' or
// '>' can never be mistaken for markup.
private val NAMED_ENTITIES = mapOf(
    "nbsp" to " ",
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "hellip" to "…",
    "mdash" to "—",
    "ndash" to "–",
    "lsquo" to "‘",
    "rsquo" to "’",
    "ldquo" to "“",
    "rdquo" to "”",
)
private val NAMED_ENTITY = Regex("&(${NAMED_ENTITIES.keys.joinToString("|")});")
private val DECIMAL_ENTITY = Regex("&#(\\d+);")
private val HEX_ENTITY = Regex("&#x([0-9a-fA-F]+);", RegexOption.IGNORE_CASE)

/**
 * Reads a single word's definition out of one installed StarDict dictionary.
 *
 * Two local caches back this, both built once per dictionary and then reused:
 * an indexed SQLite copy of the `.idx` (see [StarDictIndexCacheDataSource]),
 * and a fully decompressed copy of the `.dict.dz`.
 *
 * The `.dict.dz` is decompressed *in full* rather than read chunk-wise. A
 * dictzip file is a normal gzip stream that additionally carries a chunk
 * table in its gzip FEXTRA field, so true random access would mean
 * hand-parsing that subfield format and inflating chunks individually - real
 * work, for a file that only has to be decompressed once. The trade is app-
 * private cache disk space (tens of MB per dictionary) for a plain
 * `GZIPInputStream` read, and it mirrors the decision already taken in
 * `MihonCbzCoverDataSource.readFirstPageBytes` and the SAF-stream-to-local-
 * file pattern in `StatisticsDatabaseCopier`. Nothing here ever writes to the
 * KOReader tree; every file under it is opened read-only.
 *
 * `@Singleton` is load-bearing, for the same reason it is on
 * `StatisticsDatabaseCopier`: [mutex] only serializes concurrent cache builds
 * against a fixed cache path if every caller shares one instance. A deck
 * build looks up many words at once, so those calls really do race.
 */
@Singleton
class StarDictDefinitionDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcherProvider: DispatcherProvider,
    private val indexCache: StarDictIndexCacheDataSource,
) {
    private val mutex = Mutex()

    /**
     * Returns [word]'s definition text, or `null` if this dictionary simply
     * doesn't contain it - the expected outcome for most words in most
     * dictionaries, not an error. Matching is exact: `.syn` synonym files are
     * out of scope for v1.
     */
    suspend fun lookup(dictionary: InstalledDictionary, word: String): String? =
        withContext(dispatcherProvider.io) {
            val prepared = runCatching { prepare(dictionary) }.getOrElse { error ->
                Log.w(TAG, "Failed to prepare ${dictionary.folderName}", error)
                return@withContext null
            } ?: return@withContext null

            val entry = indexCache.findEntry(prepared.indexDbFile, word) ?: return@withContext null
            if (entry.length <= 0) return@withContext null

            val raw = runCatching { readDefinitionBytes(prepared.dictFile, entry) }.getOrElse { error ->
                Log.w(TAG, "Failed to read definition for '$word' in ${dictionary.folderName}", error)
                return@withContext null
            } ?: return@withContext null

            formatDefinition(raw.toString(Charsets.UTF_8)).takeIf { it.isNotBlank() }
        }

    /**
     * Builds (or reuses) both local caches for [dictionary]. Returns `null`
     * if the folder doesn't hold the `.idx`/`.dict.dz` pair this parser
     * needs, so the caller can move on to the next dictionary.
     */
    internal suspend fun prepare(dictionary: InstalledDictionary): PreparedDictionary? = mutex.withLock {
        val files = dictionary.documentFile.listFiles().filter { it.isFile }
        // `.idx.oft` / `.syn.oft` are KOReader's own offset sidecars and are
        // deliberately ignored, so the match is on the exact extension.
        val idxDocument = files.firstOrNull { it.name?.endsWith(".idx", ignoreCase = true) == true }
        val dictDocument = files.firstOrNull { it.name?.endsWith(".dict.dz", ignoreCase = true) == true }
        if (idxDocument == null || dictDocument == null) {
            Log.w(TAG, "Skipping ${dictionary.folderName}: missing .idx or .dict.dz")
            return@withLock null
        }

        val indexDbFile = indexCache.ensureIndex(dictionary.folderName) {
            // Only paid on a cache miss: the .idx is copied out of SAF to a
            // throwaway temp file purely so it can be parsed as a local file.
            val tempIdx = File.createTempFile("stardict_idx_", ".tmp", context.cacheDir)
            try {
                copyToLocalFile(idxDocument, tempIdx)
                parseStarDictIndex(tempIdx)
            } finally {
                tempIdx.delete()
            }
        }

        PreparedDictionary(
            indexDbFile = indexDbFile,
            dictFile = decompressedDictFile(dictionary, dictDocument),
        )
    }

    internal data class PreparedDictionary(val indexDbFile: File, val dictFile: File)

    /**
     * Decompresses `.dict.dz` into the app cache once and reuses it after
     * that. Written to a temp file and renamed into place so an interrupted
     * decompression can't leave a truncated file that the existence check
     * would treat as complete.
     */
    private fun decompressedDictFile(
        dictionary: InstalledDictionary,
        dictDocument: DocumentFile,
    ): File {
        val outFile = File(context.cacheDir, "stardict_dict_${sanitize(dictionary.folderName)}.dict")
        if (outFile.exists()) return outFile

        val tempFile = File.createTempFile("stardict_dict_", ".tmp", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(dictDocument.uri)
                ?: throw FileNotFoundException(dictDocument.uri.toString())
            // Read front-to-back as plain gzip: dictzip's random-access chunk
            // table lives in the gzip FEXTRA field, which GZIPInputStream
            // skips, so the stream decompresses correctly without it.
            GZIPInputStream(input).use { gzip ->
                tempFile.outputStream().use { output -> gzip.copyTo(output) }
            }
            if (!tempFile.renameTo(outFile)) {
                tempFile.copyTo(outFile, overwrite = true)
            }
            Log.i(TAG, "Decompressed dictionary data for ${dictionary.folderName}")
        } finally {
            tempFile.delete()
        }
        return outFile
    }

    private fun readDefinitionBytes(dictFile: File, entry: StarDictIndexEntry): ByteArray? =
        RandomAccessFile(dictFile, "r").use { file ->
            if (entry.offset + entry.length > file.length()) {
                Log.w(TAG, "Index entry '${entry.word}' points past the end of ${dictFile.name}")
                return null
            }
            file.seek(entry.offset)
            val bytes = ByteArray(entry.length)
            file.readFully(bytes)
            bytes
        }

    private fun copyToLocalFile(source: DocumentFile, destination: File) {
        val input = context.contentResolver.openInputStream(source.uri)
            ?: throw FileNotFoundException(source.uri.toString())
        input.use { stream ->
            destination.outputStream().use { output -> stream.copyTo(output) }
        }
    }

    /**
     * Turns a `sametypesequence=h` entry's structural HTML into plain text
     * that keeps its paragraph/list breaks instead of running everything
     * together. Order matters: the specific structural replacements below
     * run first (each depends on the tag still being present), and the
     * generic catch-all tag strip - which deletes anything left, including
     * `<p>`, `<ol>`/`</ol>`, `<i>`/`</i>`, `<b>`/`</b>`, `<span>`, with no
     * replacement - runs last. Entities (`&nbsp;`, `&#39;`, ...) are decoded
     * after the tag strip, never before, so a decoded `&lt;`/`&gt;` can't be
     * mistaken for a real tag by that same strip.
     */
    internal fun formatDefinition(raw: String): String {
        val withBreaks = raw
            .let { LIST_ITEM_OPEN.replace(it, "\n• ") }
            .let { LIST_ITEM_CLOSE.replace(it, "") }
            .let { LINE_BREAK.replace(it, "\n") }
            .let { PARAGRAPH_CLOSE.replace(it, "\n\n") }
        val stripped = HTML_TAG.replace(withBreaks, "")
        val decoded = decodeEntities(stripped)
        val collapsed = EXCESS_BLANK_LINES.replace(decoded, "\n\n")
        return collapsed
            .split("\n")
            .joinToString("\n") { it.trim() }
            .trim()
    }

    private fun decodeEntities(text: String): String = text
        .let { NAMED_ENTITY.replace(it) { match -> NAMED_ENTITIES.getValue(match.groupValues[1]) } }
        .let {
            DECIMAL_ENTITY.replace(it) { match ->
                match.groupValues[1].toIntOrNull()?.let { code -> runCatching { String(Character.toChars(code)) }.getOrNull() }
                    ?: match.value
            }
        }
        .let {
            HEX_ENTITY.replace(it) { match ->
                match.groupValues[1].toIntOrNull(16)?.let { code -> runCatching { String(Character.toChars(code)) }.getOrNull() }
                    ?: match.value
            }
        }

    // See StarDictIndexCacheDataSource.sanitize: folder names come from a
    // user-writable SAF tree and must not be able to steer a cache path.
    private fun sanitize(folderName: String): String =
        folderName.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
}
