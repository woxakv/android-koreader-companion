package io.github.woxakv.koreadercompanion.domain.repository

import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection

/**
 * Persists the book/language vocabulary filter so it survives process death
 * and stays consistent across the flashcards screen and its filter UI.
 */
interface VocabFilterRepository {
    /** Null means the filter was never configured; see [VocabFilterSelection]. */
    suspend fun getSelection(): VocabFilterSelection?
    suspend fun setSelection(selection: VocabFilterSelection)
}
