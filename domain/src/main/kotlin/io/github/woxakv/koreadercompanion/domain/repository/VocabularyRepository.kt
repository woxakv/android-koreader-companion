package io.github.woxakv.koreadercompanion.domain.repository

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.model.VocabBookOption
import io.github.woxakv.koreadercompanion.domain.model.VocabWord

interface VocabularyRepository {
    suspend fun getAllWords(): Try<List<VocabWord>>
    suspend fun getAvailableBooks(): Try<List<VocabBookOption>>
}
