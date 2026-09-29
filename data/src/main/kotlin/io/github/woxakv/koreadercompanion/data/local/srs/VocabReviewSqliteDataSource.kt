package io.github.woxakv.koreadercompanion.data.local.srs

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.woxakv.koreadercompanion.core.coroutines.DispatcherProvider
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade
import javax.inject.Inject
import kotlin.math.max
import kotlinx.coroutines.withContext

/**
 * Reads and writes this app's own review state, and owns the SM-2
 * scheduling arithmetic. A simplified, interval-based SM-2: no minute-level
 * learning steps, no interval ceiling and no fuzz - all deliberate v1
 * simplifications.
 */
class VocabReviewSqliteDataSource @Inject constructor(
    private val databaseHelper: VocabReviewDatabaseHelper,
    private val dispatcherProvider: DispatcherProvider,
) {

    /**
     * `null` means this card has never been reviewed - i.e. it is new. The
     * caller decides what "new" means for a session; this just reports the
     * absence honestly.
     */
    suspend fun getState(word: String, direction: VocabCardDirection): VocabCardStateDto? =
        withContext(dispatcherProvider.io) {
            databaseHelper.readableDatabase.readState(word, direction)
        }

    /**
     * Only ever returns cards reviewed at least once and now due again;
     * new cards have no row here at all.
     */
    suspend fun getDueStates(nowEpochSeconds: Long): List<VocabCardStateDto> =
        withContext(dispatcherProvider.io) {
            databaseHelper.readableDatabase.rawQuery(
                "SELECT word, direction, ease_factor, interval_days, due_at, review_count, lapse_count, " +
                    "updated_at FROM ${VocabReviewDatabaseHelper.TABLE_NAME} WHERE due_at <= ? ORDER BY due_at",
                arrayOf(nowEpochSeconds.toString()),
            ).use { cursor ->
                val rows = mutableListOf<VocabCardStateDto>()
                while (cursor.moveToNext()) {
                    rows += cursor.toDto()
                }
                rows
            }
        }

    suspend fun applyGrade(
        word: String,
        direction: VocabCardDirection,
        grade: VocabGrade,
        nowEpochSeconds: Long,
    ): VocabCardStateDto = withContext(dispatcherProvider.io) {
        val db = databaseHelper.writableDatabase
        val existing = db.readState(word, direction)
        val updated = schedule(word, direction, grade, nowEpochSeconds, existing)

        db.insertWithOnConflict(
            VocabReviewDatabaseHelper.TABLE_NAME,
            null,
            ContentValues().apply {
                put("word", updated.word)
                put("direction", updated.direction.name)
                put("ease_factor", updated.easeFactor)
                put("interval_days", updated.intervalDays)
                put("due_at", updated.dueAtEpochSeconds)
                put("review_count", updated.reviewCount)
                put("lapse_count", updated.lapseCount)
                put("updated_at", updated.updatedAtEpochSeconds)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )

        updated
    }

    /**
     * A card with no row, or one whose interval was reset to 0, is scheduled
     * by the "new card" branch; anything with a positive previous interval
     * grows from that interval instead.
     */
    private fun schedule(
        word: String,
        direction: VocabCardDirection,
        grade: VocabGrade,
        nowEpochSeconds: Long,
        existing: VocabCardStateDto?,
    ): VocabCardStateDto {
        val oldEase = existing?.easeFactor ?: DEFAULT_EASE_FACTOR
        val oldInterval = existing?.intervalDays ?: 0.0
        val wasReviewed = oldInterval > 0.0

        var newEase = oldEase
        var newLapseCount = existing?.lapseCount ?: 0

        val newInterval = when (grade) {
            VocabGrade.AGAIN -> {
                newEase = max(MINIMUM_EASE_FACTOR, oldEase - AGAIN_EASE_PENALTY)
                newLapseCount += 1
                MINIMUM_INTERVAL_DAYS
            }

            VocabGrade.HARD -> if (wasReviewed) {
                newEase = max(MINIMUM_EASE_FACTOR, oldEase - HARD_EASE_PENALTY)
                oldInterval * HARD_INTERVAL_MULTIPLIER
            } else {
                MINIMUM_INTERVAL_DAYS
            }

            VocabGrade.GOOD -> if (wasReviewed) oldInterval * oldEase else MINIMUM_INTERVAL_DAYS

            VocabGrade.EASY -> if (wasReviewed) {
                newEase = oldEase + EASY_EASE_BONUS
                oldInterval * oldEase * EASY_INTERVAL_BONUS
            } else {
                FIRST_EASY_INTERVAL_DAYS
            }
        }.coerceAtLeast(MINIMUM_INTERVAL_DAYS)

        return VocabCardStateDto(
            word = word,
            direction = direction,
            easeFactor = newEase,
            intervalDays = newInterval,
            dueAtEpochSeconds = nowEpochSeconds + (newInterval * SECONDS_PER_DAY).toLong(),
            reviewCount = (existing?.reviewCount ?: 0) + 1,
            lapseCount = newLapseCount,
            updatedAtEpochSeconds = nowEpochSeconds,
        )
    }

    private fun SQLiteDatabase.readState(word: String, direction: VocabCardDirection): VocabCardStateDto? =
        rawQuery(
            "SELECT word, direction, ease_factor, interval_days, due_at, review_count, lapse_count, " +
                "updated_at FROM ${VocabReviewDatabaseHelper.TABLE_NAME} WHERE word = ? AND direction = ?",
            arrayOf(word, direction.name),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toDto() else null
        }

    private fun Cursor.toDto() = VocabCardStateDto(
        word = getString(getColumnIndexOrThrow("word")),
        direction = VocabCardDirection.valueOf(getString(getColumnIndexOrThrow("direction"))),
        easeFactor = getDouble(getColumnIndexOrThrow("ease_factor")),
        intervalDays = getDouble(getColumnIndexOrThrow("interval_days")),
        dueAtEpochSeconds = getLong(getColumnIndexOrThrow("due_at")),
        reviewCount = getInt(getColumnIndexOrThrow("review_count")),
        lapseCount = getInt(getColumnIndexOrThrow("lapse_count")),
        updatedAtEpochSeconds = getLong(getColumnIndexOrThrow("updated_at")),
    )

    private companion object {
        const val DEFAULT_EASE_FACTOR = 2.5
        const val MINIMUM_EASE_FACTOR = 1.3
        const val MINIMUM_INTERVAL_DAYS = 1.0
        const val FIRST_EASY_INTERVAL_DAYS = 4.0
        const val AGAIN_EASE_PENALTY = 0.2
        const val HARD_EASE_PENALTY = 0.15
        const val HARD_INTERVAL_MULTIPLIER = 1.2
        const val EASY_EASE_BONUS = 0.15
        const val EASY_INTERVAL_BONUS = 1.3
        const val SECONDS_PER_DAY = 86_400
    }
}
