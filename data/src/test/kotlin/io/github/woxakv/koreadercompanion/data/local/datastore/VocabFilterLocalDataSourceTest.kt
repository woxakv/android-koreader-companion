package io.github.woxakv.koreadercompanion.data.local.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class VocabFilterLocalDataSourceTest {

    private fun newDataStore(): DataStore<Preferences> {
        val file = File.createTempFile("vocab_filter_test", ".preferences_pb")
        file.deleteOnExit()
        return PreferenceDataStoreFactory.create(produceFile = { file })
    }

    private fun newDataSource(): VocabFilterLocalDataSource = VocabFilterLocalDataSource(newDataStore())

    @Test
    fun `getSelection on a fresh store returns null for never configured`() = runTest {
        val dataSource = newDataSource()

        assertNull(dataSource.getSelection())
    }

    @Test
    fun `setSelection followed by getSelection round-trips both sets`() = runTest {
        val dataSource = newDataSource()
        val selection = VocabFilterSelection(
            selectedBookIds = setOf(1L, 42L),
            selectedLanguages = setOf("en", "fr"),
        )

        dataSource.setSelection(selection)
        val result = dataSource.getSelection()

        assertEquals(selection, result)
    }

    // An explicitly persisted "nothing selected" is a real configured state
    // ("Deselect All"), not the never-configured one - it must not read back
    // as null, or it would silently reopen as "show everything".
    @Test
    fun `an explicitly persisted empty selection reads back as a real empty selection`() = runTest {
        val dataSource = newDataSource()
        val empty = VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = emptySet())

        dataSource.setSelection(empty)

        assertEquals(empty, dataSource.getSelection())
    }

    // setSelection always writes both keys together, so this only happens to
    // a store left half-written by something else; it still counts as
    // configured, with the absent key defaulting to empty.
    @Test
    fun `getSelection returns a real selection when only one key was ever written`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { it[stringSetPreferencesKey("vocab_filter_languages")] = setOf("en") }
        val dataSource = VocabFilterLocalDataSource(dataStore)

        assertEquals(
            VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = setOf("en")),
            dataSource.getSelection(),
        )
    }
}
