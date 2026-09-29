package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.model.VocabCard
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabCardState
import io.github.woxakv.koreadercompanion.domain.model.VocabDeck
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabFilterRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabReviewRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabularyRepository

/**
 * Assembles today's flashcard queue: KOReader's logged words, narrowed by
 * the persisted filter, paired with this app's own review state, ordered
 * the way the quiz screen should work through them.
 *
 * Definitions are resolved up front for every book-filtered word rather
 * than lazily per card: no vocabulary row carries a language, so the only
 * way to filter by language is to look each word up and read the language
 * off the dictionary that answered.
 */
class GetVocabDeckUseCase(
    private val vocabularyRepository: VocabularyRepository,
    private val vocabReviewRepository: VocabReviewRepository,
    private val vocabFilterRepository: VocabFilterRepository,
    private val vocabDefinitionRepository: VocabDefinitionRepository,
) {

    suspend operator fun invoke(
        nowEpochSeconds: Long = System.currentTimeMillis() / MILLIS_PER_SECOND,
    ): Try<VocabDeck> {
        val words = when (val result = vocabularyRepository.getAllWords()) {
            is Try.Success -> result.value
            is Try.Failure -> return result
        }
        // Null selection = never configured (fresh install, before the
        // ViewModel seeds a default): show everything. A non-null selection is
        // always literal, so an empty one legitimately shows nothing.
        val selection = vocabFilterRepository.getSelection()

        // Filter on the stable numeric title id, never the display name.
        val bookFiltered = if (selection == null) {
            words
        } else {
            words.filter { word -> word.titleId != null && word.titleId in selection.selectedBookIds }
        }

        // A per-word lookup failure (dictionary folder unreachable, or the
        // KOReader grant vanished mid-operation) degrades that one word to
        // "no definition" instead of failing the whole deck build.
        val definitions: Map<String, VocabDefinition> = bookFiltered.associate { word ->
            val definition = when (val result = vocabDefinitionRepository.lookupDefinition(word.word)) {
                is Try.Success -> result.value
                is Try.Failure -> EMPTY_DEFINITION
            }
            word.word to definition
        }

        // Deliberate: a word whose definition wasn't found in any dictionary
        // has no language to classify it by, so it is EXCLUDED whenever a
        // language filter is configured, and INCLUDED when none ever was. If
        // a word ever "disappears when filtering by language", this is why -
        // it is the documented default, not an oversight.
        val languageFiltered = if (selection == null) {
            bookFiltered
        } else {
            bookFiltered.filter { word -> definitions[word.word]?.language in selection.selectedLanguages }
        }

        val due = mutableListOf<VocabCard>()
        val new = mutableListOf<VocabCard>()
        for (word in languageFiltered) {
            for (direction in VocabCardDirection.entries) {
                val state = vocabReviewRepository.getState(word.word, direction)
                val card = VocabCard(
                    word = word,
                    direction = direction,
                    definition = definitions[word.word],
                    state = state ?: newState(word.word, direction, nowEpochSeconds),
                )
                when {
                    // Never reviewed: always available, no daily new-card cap in v1.
                    state == null -> new += card
                    state.dueAtEpochSeconds <= nowEpochSeconds -> due += card
                    // Scheduled for a later day: not part of today's queue at all.
                    else -> Unit
                }
            }
        }

        due.sortBy { it.state.dueAtEpochSeconds }
        new.sortBy { it.word.createTime }

        return Try.Success(
            VocabDeck(
                dueCount = due.size,
                newCount = new.size,
                queue = due + new,
            ),
        )
    }

    private fun newState(word: String, direction: VocabCardDirection, nowEpochSeconds: Long) =
        VocabCardState(
            word = word,
            direction = direction,
            easeFactor = DEFAULT_EASE_FACTOR,
            intervalDays = 0.0,
            dueAtEpochSeconds = nowEpochSeconds,
            reviewCount = 0,
            lapseCount = 0,
            isNew = true,
            // Never graded, so the oldest possible "last studied" value.
            updatedAtEpochSeconds = 0L,
        )

    private companion object {
        const val MILLIS_PER_SECOND = 1000L

        /** Mirrors the review database's own `ease_factor` column default. */
        const val DEFAULT_EASE_FACTOR = 2.5

        val EMPTY_DEFINITION = VocabDefinition(text = null, language = null, dictionaryName = null)
    }
}
