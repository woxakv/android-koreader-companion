package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository

class GetVocabLanguageOptionsUseCase(
    private val repository: VocabDefinitionRepository,
) {
    suspend operator fun invoke(): Try<List<String>> = repository.getAvailableLanguages()
}
