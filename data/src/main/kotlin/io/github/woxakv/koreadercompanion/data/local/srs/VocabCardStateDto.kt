package io.github.woxakv.koreadercompanion.data.local.srs

import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection

/**
 * One row of `vocab_review_state`, this app's own private SRS store. A row
 * only ever exists for a card that has been reviewed at least once - an
 * absent row means "new card", which is why there's no "isNew" flag here.
 */
data class VocabCardStateDto(
    val word: String,
    val direction: VocabCardDirection,
    val easeFactor: Double,
    val intervalDays: Double,
    val dueAtEpochSeconds: Long,
    val reviewCount: Int,
    val lapseCount: Int,
    val updatedAtEpochSeconds: Long,
)
