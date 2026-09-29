package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.error.KoreaderError
import io.github.woxakv.koreadercompanion.domain.model.VocabBookOption
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterOptions
import io.github.woxakv.koreadercompanion.domain.model.VocabWord
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabularyRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private class OptionsVocabularyRepository(
    private val books: Try<List<VocabBookOption>>,
) : VocabularyRepository {
    override suspend fun getAllWords(): Try<List<VocabWord>> = Try.Success(emptyList())
    override suspend fun getAvailableBooks(): Try<List<VocabBookOption>> = books
}

private class OptionsDefinitionRepository(
    private val languages: Try<List<String>>,
) : VocabDefinitionRepository {
    override suspend fun lookupDefinition(word: String): Try<VocabDefinition> =
        Try.Success(VocabDefinition(null, null, null))

    override suspend fun lookupAllDefinitions(word: String): Try<List<VocabDefinition>> =
        Try.Success(emptyList())

    override suspend fun getAvailableLanguages(): Try<List<String>> = languages
}

class GetVocabFilterOptionsUseCaseTest {

    private val book = VocabBookOption(titleId = 3L, name = "L'Attentat")

    private fun useCase(books: Try<List<VocabBookOption>>, languages: Try<List<String>>) =
        GetVocabFilterOptionsUseCase(
            OptionsVocabularyRepository(books),
            GetVocabLanguageOptionsUseCase(OptionsDefinitionRepository(languages)),
        )

    @Test
    fun `assembles both axes`() = runTest {
        val options = useCase(Try.Success(listOf(book)), Try.Success(listOf("fr", "en")))()

        assertEquals(VocabFilterOptions(listOf(book), listOf("fr", "en")), options)
    }

    @Test
    fun `a failure on one axis empties only that axis`() = runTest {
        val noBooks = useCase(Try.Failure(KoreaderError.VocabularyUnavailable), Try.Success(listOf("fr")))()
        val noLanguages = useCase(Try.Success(listOf(book)), Try.Failure(KoreaderError.PermissionNotGranted))()

        assertEquals(VocabFilterOptions(emptyList(), listOf("fr")), noBooks)
        assertEquals(VocabFilterOptions(listOf(book), emptyList()), noLanguages)
    }
}
