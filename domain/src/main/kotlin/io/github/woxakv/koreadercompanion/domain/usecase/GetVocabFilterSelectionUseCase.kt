package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import io.github.woxakv.koreadercompanion.domain.repository.VocabFilterRepository

class GetVocabFilterSelectionUseCase(
    private val repository: VocabFilterRepository,
) {
    suspend operator fun invoke(): VocabFilterSelection? = repository.getSelection()
}
