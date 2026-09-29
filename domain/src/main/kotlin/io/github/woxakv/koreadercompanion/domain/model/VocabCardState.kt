package io.github.woxakv.koreadercompanion.domain.model

/**
 * This app's own SRS state for one (word, direction) pair - never written
 * back into KOReader's own files. [isNew] true means never reviewed (no row
 * yet in the local review database) - a card with no state row is always
 * new.
 */
data class VocabCardState(
    val word: String,
    val direction: VocabCardDirection,
    val easeFactor: Double,
    val intervalDays: Double,
    val dueAtEpochSeconds: Long,
    val reviewCount: Int,
    val lapseCount: Int,
    val isNew: Boolean,
    /**
     * When this card was last graded, in unix seconds. `0` for a card that
     * has never been reviewed, so "never studied" always sorts as the oldest
     * possible value.
     */
    val updatedAtEpochSeconds: Long,
)
