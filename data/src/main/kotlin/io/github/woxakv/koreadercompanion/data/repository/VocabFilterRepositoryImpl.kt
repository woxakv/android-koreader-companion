package io.github.woxakv.koreadercompanion.data.repository

import io.github.woxakv.koreadercompanion.data.local.datastore.VocabFilterLocalDataSource
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import io.github.woxakv.koreadercompanion.domain.repository.VocabFilterRepository
import javax.inject.Inject

class VocabFilterRepositoryImpl @Inject constructor(
    private val localDataSource: VocabFilterLocalDataSource,
) : VocabFilterRepository {

    override suspend fun getSelection(): VocabFilterSelection? = localDataSource.getSelection()

    override suspend fun setSelection(selection: VocabFilterSelection) = localDataSource.setSelection(selection)
}
