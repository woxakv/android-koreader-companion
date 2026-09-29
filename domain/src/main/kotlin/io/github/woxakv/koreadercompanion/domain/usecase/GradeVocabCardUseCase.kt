package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabCardState
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade
import io.github.woxakv.koreadercompanion.domain.repository.VocabReviewRepository

class GradeVocabCardUseCase(
    private val repository: VocabReviewRepository,
) {
    suspend operator fun invoke(
        word: String,
        direction: VocabCardDirection,
        grade: VocabGrade,
    ): VocabCardState = repository.grade(word, direction, grade)
}
