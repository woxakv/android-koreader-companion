package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import io.github.woxakv.koreadercompanion.domain.repository.VocabFilterRepository

class SetVocabFilterSelectionUseCase(
    private val repository: VocabFilterRepository,
) {
    suspend operator fun invoke(selection: VocabFilterSelection) = repository.setSelection(selection)
}
