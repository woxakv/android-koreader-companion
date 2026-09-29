package io.github.woxakv.koreadercompanion.data.local.dict

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Byte-layout coverage for the `.idx` parser: a NUL-terminated UTF-8 word,
 * then a big-endian 4-byte offset, then a big-endian 4-byte length, repeated
 * with no header and no padding. The fixture is built here rather than
 * committed as a binary blob, so the expected offsets/lengths below are
 * hand-written constants the parser has to reproduce exactly - a
 * little-endian read, or a read that treats the stream as text, fails these.
 */
class StarDictIndexTest {

    private fun ByteArrayOutputStream.writeEntry(word: String, offset: Long, length: Int) {
        write(word.toByteArray(Charsets.UTF_8))
        write(0)
        writeIntBE(offset.toInt())
        writeIntBE(length)
    }

    private fun ByteArrayOutputStream.writeIntBE(value: Int) {
        write((value shr 24) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun idxFile(build: ByteArrayOutputStream.() -> Unit): File {
        val bytes = ByteArrayOutputStream().apply(build).toByteArray()
        val file = File.createTempFile("stardict_test_", ".idx")
        file.deleteOnExit()
        file.writeBytes(bytes)
        return file
    }

    @Test
    fun `parses words offsets and lengths from a fixture idx file`() {
        val file = idxFile {
            writeEntry("apple", offset = 0, length = 21)
            // A multi-byte word: "café" is 5 bytes in UTF-8, not 4 - so a
            // parser that counted characters instead of bytes would desync
            // the whole rest of the file here.
            writeEntry("café", offset = 21, length = 13)
            writeEntry("zebra", offset = 34, length = 300)
        }

        val entries = parseStarDictIndex(file)

        assertEquals(
            listOf(
                StarDictIndexEntry("apple", 0L, 21),
                StarDictIndexEntry("café", 21L, 13),
                StarDictIndexEntry("zebra", 34L, 300),
            ),
            entries,
        )
    }

    @Test
    fun `reads offsets above two gigabytes as unsigned`() {
        // 0x80000000 would come back as a negative Int; the offset field is
        // unsigned, so it has to widen to 2147483648.
        val file = idxFile { writeEntry("late", offset = 0x80000000L, length = 7) }

        assertEquals(listOf(StarDictIndexEntry("late", 2_147_483_648L, 7)), parseStarDictIndex(file))
    }

    @Test
    fun `keeps the good prefix when the last record is truncated`() {
        val file = idxFile {
            writeEntry("apple", offset = 0, length = 21)
            write("banana".toByteArray(Charsets.UTF_8))
            write(0)
            write(byteArrayOf(0, 0)) // only half an offset before EOF
        }

        assertEquals(listOf(StarDictIndexEntry("apple", 0L, 21)), parseStarDictIndex(file))
    }

    @Test
    fun `returns an empty list for an empty idx file`() {
        assertEquals(emptyList<StarDictIndexEntry>(), parseStarDictIndex(idxFile { }))
    }
}
