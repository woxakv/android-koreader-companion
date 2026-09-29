package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.core.result.getOrNull
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterOptions
import io.github.woxakv.koreadercompanion.domain.repository.VocabularyRepository

/**
 * The choices the vocabulary filter row can offer, derived from what
 * actually exists rather than a fixed list.
 *
 * Deliberately not `Try<T>`-wrapped: filter *options* are advisory UI
 * metadata, not the deck itself, so a failure on either axis degrades to an
 * empty list for that axis instead of blocking the whole filter row - the
 * same graceful-degradation choice [GetVocabDeckUseCase] makes for a single
 * word's definition lookup.
 */
class GetVocabFilterOptionsUseCase(
    private val vocabularyRepository: VocabularyRepository,
    private val getVocabLanguageOptions: GetVocabLanguageOptionsUseCase,
) {
    suspend operator fun invoke(): VocabFilterOptions = VocabFilterOptions(
        books = vocabularyRepository.getAvailableBooks().getOrNull().orEmpty(),
        languages = getVocabLanguageOptions().getOrNull().orEmpty(),
    )
}
