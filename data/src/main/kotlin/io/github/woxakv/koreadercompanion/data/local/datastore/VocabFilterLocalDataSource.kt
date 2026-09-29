package io.github.woxakv.koreadercompanion.data.local.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reuses the same DataStore<Preferences> singleton instance as
 * StorageAccessLocalDataSource (see data/local/saf) - just two more keys on
 * it, not a new DataStore.
 */
@Singleton
class VocabFilterLocalDataSource @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private val bookIdsKey = stringSetPreferencesKey("vocab_filter_book_ids")
    private val languagesKey = stringSetPreferencesKey("vocab_filter_languages")

    /**
     * Null means "never configured" - the only state that still means "no
     * filter, show everything". A returned non-null selection is always
     * literal, including an empty one, which means "show nothing".
     */
    suspend fun getSelection(): VocabFilterSelection? {
        val preferences = dataStore.data.first()
        val rawBookIds = preferences[bookIdsKey]
        val rawLanguages = preferences[languagesKey]
        if (rawBookIds == null && rawLanguages == null) return null
        // setSelection always writes both keys in one edit, so reaching here
        // with one key absent is a defensive partial-write case, not normal.
        // Any entry that fails to parse back to a Long is silently dropped,
        // rather than crashing on a corrupt/old value.
        val bookIds = rawBookIds.orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        return VocabFilterSelection(selectedBookIds = bookIds, selectedLanguages = rawLanguages.orEmpty())
    }

    suspend fun setSelection(selection: VocabFilterSelection) {
        dataStore.edit {
            it[bookIdsKey] = selection.selectedBookIds.map { id -> id.toString() }.toSet()
            it[languagesKey] = selection.selectedLanguages
        }
    }
}
