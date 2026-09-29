package io.github.woxakv.koreadercompanion.data.local.dict

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File

/**
 * One `.idx` record: where a word's definition lives inside the
 * *uncompressed* `.dict` data.
 *
 * [offset] is a `Long` because the on-disk field is an unsigned 32-bit
 * integer - a value past 2GB would come back negative if kept as an `Int`.
 */
data class StarDictIndexEntry(
    val word: String,
    val offset: Long,
    val length: Int,
)

private const val INDEX_READ_BUFFER_BYTES = 64 * 1024

/**
 * Parses a StarDict v3 `.idx` file, which has no header and no fixed record
 * size: it's just a run of entries, each a NUL-terminated UTF-8 word followed
 * by a 4-byte big-endian offset and a 4-byte big-endian length (32-bit
 * offsets - the spec's default, and the only shape this parser accepts; a
 * dictionary declaring `idxoffsetbits=64` in its `.ifo` is rejected upstream
 * in [StarDictDictionaryDataSource] rather than silently misparsed here).
 *
 * Read byte-at-a-time over a buffered stream rather than with a `Scanner` or
 * line reader - records are NUL-terminated, and a definition offset's four
 * bytes can contain `\n` or any other byte, so anything that splits on text
 * delimiters corrupts the stream.
 *
 * A truncated tail (a partial record at EOF) ends the parse and keeps
 * whatever was read cleanly - dictionaries are static bundled files, so this
 * should never happen, but returning the good prefix beats failing every
 * lookup for the whole dictionary.
 */
fun parseStarDictIndex(idxFile: File): List<StarDictIndexEntry> {
    val entries = mutableListOf<StarDictIndexEntry>()
    DataInputStream(BufferedInputStream(idxFile.inputStream(), INDEX_READ_BUFFER_BYTES)).use { input ->
        val wordBytes = ByteArrayOutputStream(64)
        while (true) {
            wordBytes.reset()
            var byte = input.read()
            if (byte == -1) break // clean EOF, exactly on a record boundary
            while (byte != 0) {
                if (byte == -1) return entries // truncated mid-word
                wordBytes.write(byte)
                byte = input.read()
            }
            val offset: Long
            val length: Int
            try {
                // readInt() is big-endian, which is what StarDict uses. The
                // mask reinterprets the 32 bits as unsigned.
                offset = input.readInt().toLong() and 0xFFFFFFFFL
                length = input.readInt()
            } catch (error: EOFException) {
                return entries // truncated mid-offset/length
            }
            entries += StarDictIndexEntry(
                word = wordBytes.toString(Charsets.UTF_8.name()),
                offset = offset,
                length = length,
            )
        }
    }
    return entries
}
