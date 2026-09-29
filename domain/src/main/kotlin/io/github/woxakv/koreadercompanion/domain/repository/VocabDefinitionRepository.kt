package io.github.woxakv.koreadercompanion.domain.repository

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition

interface VocabDefinitionRepository {
    suspend fun lookupDefinition(word: String): Try<VocabDefinition>

    /**
     * Every installed dictionary of the word's language that has an entry for
     * [word], in the same priority order [lookupDefinition] scans in
     * (monolingual first, then bilingual) - so the UI can page through all of
     * them the way KOReader's own dictionary popup does.
     *
     * This deliberately does *not* replace [lookupDefinition], which stops at
     * the first hit. [lookupDefinition] runs once per word over the whole
     * vocabulary during the bulk deck/word-list build (150+ words on a real
     * library), where stopping early is what keeps that already-slow first
     * load tolerable. This method is only ever called for the single word
     * currently on screen, so it can afford to check every same-language
     * dictionary.
     *
     * An empty list means the word wasn't found in *any* installed dictionary
     * - the same "not found" outcome [lookupDefinition] represents as a single
     * `VocabDefinition(null, null, null)`, just shaped as an empty list here.
     */
    suspend fun lookupAllDefinitions(word: String): Try<List<VocabDefinition>>

    /**
     * The distinct set of languages inferable from the installed StarDict
     * dictionaries - the same signal [lookupDefinition] uses to tag a
     * definition's language, surfaced separately so the vocabulary filter UI
     * can offer a language picker without doing a lookup first.
     */
    suspend fun getAvailableLanguages(): Try<List<String>>
}
