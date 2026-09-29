package io.github.woxakv.koreadercompanion.domain.repository

import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabCardState
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade

/**
 * This app's own spaced-repetition review state, stored locally and never
 * written back into KOReader's files. Deliberately not `Try<T>`-wrapped,
 * unlike the KOReader-reading repositories: there is no "permission not
 * granted" failure mode for our own private database, so a failure here is
 * a genuine bug and should surface as an exception.
 */
interface VocabReviewRepository {

    /** `null` when this card has never been reviewed - i.e. it is new. */
    suspend fun getState(word: String, direction: VocabCardDirection): VocabCardState?

    /** Previously-reviewed cards whose next review is due at or before [nowEpochSeconds]. */
    suspend fun getDueCardStates(nowEpochSeconds: Long): List<VocabCardState>

    /** Applies [grade] to a card and returns its freshly scheduled state. */
    suspend fun grade(word: String, direction: VocabCardDirection, grade: VocabGrade): VocabCardState
}
