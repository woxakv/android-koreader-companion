package io.github.woxakv.koreadercompanion.data.local.db

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.woxakv.koreadercompanion.core.coroutines.DispatcherProvider
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

class VocabularySqliteDataSource @Inject constructor(
    private val dispatcherProvider: DispatcherProvider,
) {
    suspend fun getAllWords(dbFile: File): List<VocabWordDto> = withContext(dispatcherProvider.io) {
        openReadOnly(dbFile).use { db ->
            db.rawQuery(
                "SELECT v.word, t.id AS title_id, t.name AS book_title, v.create_time, v.review_time, " +
                    "v.due_time, v.review_count, v.streak_count, v.prev_context, v.next_context " +
                    "FROM vocabulary v LEFT JOIN title t ON v.title_id = t.id ORDER BY v.due_time",
                null,
            ).use { cursor ->
                val rows = mutableListOf<VocabWordDto>()
                while (cursor.moveToNext()) {
                    rows += VocabWordDto(
                        word = cursor.getString(cursor.getColumnIndexOrThrow("word")),
                        titleId = cursor.getNullableLong("title_id"),
                        bookTitle = cursor.getNullableString("book_title"),
                        createTime = cursor.getLong(cursor.getColumnIndexOrThrow("create_time")),
                        reviewTime = cursor.getNullableLong("review_time"),
                        dueTime = cursor.getLong(cursor.getColumnIndexOrThrow("due_time")),
                        reviewCount = cursor.getInt(cursor.getColumnIndexOrThrow("review_count")),
                        streakCount = cursor.getInt(cursor.getColumnIndexOrThrow("streak_count")),
                        prevContext = cursor.getNullableString("prev_context"),
                        nextContext = cursor.getNullableString("next_context"),
                    )
                }
                rows
            }
        }
    }

    suspend fun getAvailableBooks(dbFile: File): List<VocabBookOptionDto> = withContext(dispatcherProvider.io) {
        openReadOnly(dbFile).use { db ->
            db.rawQuery(
                "SELECT DISTINCT t.id, t.name FROM vocabulary v JOIN title t ON v.title_id = t.id " +
                    "WHERE t.name IS NOT NULL ORDER BY t.name",
                null,
            ).use { cursor ->
                val rows = mutableListOf<VocabBookOptionDto>()
                while (cursor.moveToNext()) {
                    rows += VocabBookOptionDto(
                        titleId = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    )
                }
                rows
            }
        }
    }

    private fun Cursor.getNullableLong(column: String): Long? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getLong(index)
    }

    private fun Cursor.getNullableString(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun openReadOnly(dbFile: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
}
