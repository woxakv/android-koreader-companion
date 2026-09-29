package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.model.VocabWordListItem
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabFilterRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabReviewRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabularyRepository

/**
 * Every logged word the filter lets through - the browsable list, not the
 * study queue [GetVocabDeckUseCase] builds. Both apply the same book and
 * language filtering; this one keeps every word regardless of when it is
 * next due, and pairs it with when it was last studied.
 *
 * Deliberately takes no sort parameter: the result carries a stable
 * alphabetical baseline order and the presentation layer re-sorts it in
 * memory, so switching sort order never repeats the dictionary lookup pass.
 */
class GetVocabWordListUseCase(
    private val vocabularyRepository: VocabularyRepository,
    private val vocabReviewRepository: VocabReviewRepository,
    private val vocabFilterRepository: VocabFilterRepository,
    private val vocabDefinitionRepository: VocabDefinitionRepository,
) {

    suspend operator fun invoke(): Try<List<VocabWordListItem>> {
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
        // "no definition" instead of failing the whole list build.
        val definitions: Map<String, VocabDefinition> = bookFiltered.associate { word ->
            val definition = when (val result = vocabDefinitionRepository.lookupDefinition(word.word)) {
                is Try.Success -> result.value
                is Try.Failure -> EMPTY_DEFINITION
            }
            word.word to definition
        }

        // Deliberate, and identical to the deck: a word whose definition
        // wasn't found in any dictionary has no language to classify it by,
        // so it is EXCLUDED whenever a language filter is configured, and
        // INCLUDED when none ever was.
        val languageFiltered = if (selection == null) {
            bookFiltered
        } else {
            bookFiltered.filter { word -> definitions[word.word]?.language in selection.selectedLanguages }
        }

        val items = languageFiltered.map { word ->
            VocabWordListItem(
                word = word,
                definition = definitions[word.word],
                lastStudiedEpochSeconds = lastStudied(word.word),
            )
        }

        // A stable baseline order only - the user-facing sort and reverse
        // toggle are applied in the presentation layer over this list.
        return Try.Success(items.sortedBy { it.word.word.lowercase() })
    }

    /**
     * The more recent of the two directions' last gradings, or `null` when
     * neither direction has ever been reviewed.
     */
    private suspend fun lastStudied(word: String): Long? =
        VocabCardDirection.entries
            .mapNotNull { direction -> vocabReviewRepository.getState(word, direction)?.updatedAtEpochSeconds }
            .maxOrNull()

    private companion object {
        val EMPTY_DEFINITION = VocabDefinition(text = null, language = null, dictionaryName = null)
    }
}
