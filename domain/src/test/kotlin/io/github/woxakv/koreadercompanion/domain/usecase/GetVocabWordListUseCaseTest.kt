package io.github.woxakv.koreadercompanion.domain.usecase

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.error.KoreaderError
import io.github.woxakv.koreadercompanion.domain.model.VocabBookOption
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabCardState
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade
import io.github.woxakv.koreadercompanion.domain.model.VocabWord
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabFilterRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabReviewRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabularyRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GetVocabWordListUseCaseTest {

    // Fakes are nested rather than top-level so they don't clash with the
    // same-named ones in GetVocabDeckUseCaseTest, which shares this package.
    private class FakeVocabularyRepository(
        private val words: Try<List<VocabWord>>,
    ) : VocabularyRepository {
        override suspend fun getAllWords(): Try<List<VocabWord>> = words
        override suspend fun getAvailableBooks(): Try<List<VocabBookOption>> = Try.Success(emptyList())
    }

    private class FakeVocabReviewRepository(
        private val states: Map<Pair<String, VocabCardDirection>, VocabCardState> = emptyMap(),
    ) : VocabReviewRepository {
        override suspend fun getState(word: String, direction: VocabCardDirection): VocabCardState? =
            states[word to direction]

        override suspend fun getDueCardStates(nowEpochSeconds: Long): List<VocabCardState> =
            states.values.filter { it.dueAtEpochSeconds <= nowEpochSeconds }

        override suspend fun grade(
            word: String,
            direction: VocabCardDirection,
            grade: VocabGrade,
        ): VocabCardState = error("not used in these tests")
    }

    private class FakeVocabFilterRepository(
        private val selection: VocabFilterSelection?,
    ) : VocabFilterRepository {
        override suspend fun getSelection(): VocabFilterSelection? = selection
        override suspend fun setSelection(selection: VocabFilterSelection) = Unit
    }

    private class FakeVocabDefinitionRepository(
        private val definitions: Map<String, Try<VocabDefinition>> = emptyMap(),
    ) : VocabDefinitionRepository {
        override suspend fun lookupDefinition(word: String): Try<VocabDefinition> =
            definitions[word] ?: Try.Success(VocabDefinition(null, null, null))

        // The word-list build deliberately uses only the first-hit lookupDefinition.
        override suspend fun lookupAllDefinitions(word: String): Try<List<VocabDefinition>> =
            Try.Success(emptyList())

        override suspend fun getAvailableLanguages(): Try<List<String>> = Try.Success(emptyList())
    }

    private fun word(
        text: String,
        titleId: Long? = 1L,
        createTime: Long = 1_000L,
    ) = VocabWord(
        word = text,
        titleId = titleId,
        bookTitle = "Book $titleId",
        createTime = createTime,
        reviewTime = null,
        dueTime = 0L,
        reviewCount = 0,
        streakCount = 0,
        prevContext = null,
        nextContext = null,
    )

    private fun state(
        text: String,
        direction: VocabCardDirection,
        updatedAt: Long,
    ) = VocabCardState(
        word = text,
        direction = direction,
        easeFactor = 2.5,
        intervalDays = 3.0,
        dueAtEpochSeconds = updatedAt + 1_000L,
        reviewCount = 2,
        lapseCount = 0,
        isNew = false,
        updatedAtEpochSeconds = updatedAt,
    )

    private fun useCase(
        words: List<VocabWord>,
        states: Map<Pair<String, VocabCardDirection>, VocabCardState> = emptyMap(),
        selection: VocabFilterSelection? = null,
        definitions: Map<String, Try<VocabDefinition>> = emptyMap(),
    ) = GetVocabWordListUseCase(
        vocabularyRepository = FakeVocabularyRepository(Try.Success(words)),
        vocabReviewRepository = FakeVocabReviewRepository(states),
        vocabFilterRepository = FakeVocabFilterRepository(selection),
        vocabDefinitionRepository = FakeVocabDefinitionRepository(definitions),
    )

    // Mirrors GetVocabDeckUseCaseTest: null = "filter never configured", the
    // only state that means "show everything".
    @Test
    fun `a null selection means never configured and lists every word`() = runTest {
        val useCase = useCase(
            words = listOf(word("alpha", titleId = 7L), word("beta", titleId = 8L), word("orphan", titleId = null)),
            selection = null,
        )

        val items = (useCase() as Try.Success).value

        assertEquals(listOf("alpha", "beta", "orphan"), items.map { it.word.word })
    }

    @Test
    fun `a real empty selection lists no words at all`() = runTest {
        val useCase = useCase(
            words = listOf(word("alpha", titleId = 7L), word("beta", titleId = 8L)),
            selection = VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = emptySet()),
            definitions = mapOf("alpha" to Try.Success(VocabDefinition("a", "en", "en-en"))),
        )

        assertTrue((useCase() as Try.Success).value.isEmpty())
    }

    @Test
    fun `an active book filter excludes words from other books`() = runTest {
        val useCase = useCase(
            words = listOf(word("kept", titleId = 7L), word("dropped", titleId = 8L), word("orphan", titleId = null)),
            selection = VocabFilterSelection(selectedBookIds = setOf(7L), selectedLanguages = setOf("en")),
            definitions = listOf("kept", "dropped", "orphan").associateWith {
                Try.Success(VocabDefinition(it, "en", "en-en"))
            },
        )

        val items = (useCase() as Try.Success).value

        assertEquals(listOf("kept"), items.map { it.word.word })
    }

    @Test
    fun `an active language filter excludes a word with no definition anywhere`() = runTest {
        val useCase = useCase(
            words = listOf(word("bonjour"), word("unknown"), word("unreachable")),
            selection = VocabFilterSelection(selectedBookIds = setOf(1L), selectedLanguages = setOf("fr")),
            definitions = mapOf(
                "bonjour" to Try.Success(VocabDefinition("hello", "fr", "fr-en")),
                "unknown" to Try.Success(VocabDefinition(null, null, null)),
                // A lookup failure degrades to "no definition", so it is
                // filtered out too rather than failing the whole list.
                "unreachable" to Try.Failure(KoreaderError.VocabularyUnavailable),
            ),
        )

        val items = (useCase() as Try.Success).value

        assertEquals(listOf("bonjour"), items.map { it.word.word })
    }

    @Test
    fun `a lookup failure does not fail the list when the filter was never configured`() = runTest {
        val useCase = useCase(
            words = listOf(word("unreachable")),
            definitions = mapOf("unreachable" to Try.Failure(KoreaderError.VocabularyUnavailable)),
        )

        val items = (useCase() as Try.Success).value

        assertEquals(1, items.size)
        assertEquals(VocabDefinition(null, null, null), items.single().definition)
    }

    @Test
    fun `attaches the resolved definition to each item`() = runTest {
        val useCase = useCase(
            words = listOf(word("bonjour")),
            definitions = mapOf("bonjour" to Try.Success(VocabDefinition("hello", "fr", "fr-en"))),
        )

        val items = (useCase() as Try.Success).value

        assertEquals(VocabDefinition("hello", "fr", "fr-en"), items.single().definition)
    }

    @Test
    fun `reports a word reviewed in neither direction as never studied`() = runTest {
        val useCase = useCase(words = listOf(word("fresh")))

        assertNull((useCase() as Try.Success).value.single().lastStudiedEpochSeconds)
    }

    @Test
    fun `uses the only reviewed direction when just one has been studied`() = runTest {
        val useCase = useCase(
            words = listOf(word("half")),
            states = mapOf(
                ("half" to VocabCardDirection.DEFINITION_TO_WORD) to
                    state("half", VocabCardDirection.DEFINITION_TO_WORD, 1_700_000_000L),
            ),
        )

        assertEquals(1_700_000_000L, (useCase() as Try.Success).value.single().lastStudiedEpochSeconds)
    }

    @Test
    fun `uses the more recent direction when both have been studied`() = runTest {
        val useCase = useCase(
            words = listOf(word("both")),
            states = mapOf(
                ("both" to VocabCardDirection.WORD_TO_DEFINITION) to
                    state("both", VocabCardDirection.WORD_TO_DEFINITION, 1_700_000_000L),
                ("both" to VocabCardDirection.DEFINITION_TO_WORD) to
                    state("both", VocabCardDirection.DEFINITION_TO_WORD, 1_800_000_000L),
            ),
        )

        assertEquals(1_800_000_000L, (useCase() as Try.Success).value.single().lastStudiedEpochSeconds)
    }

    // The list's own order is a stable baseline only; the user-facing sort
    // lives in the presentation layer.
    @Test
    fun `returns a case-insensitive alphabetical baseline order`() = runTest {
        val useCase = useCase(words = listOf(word("Zebra"), word("apple"), word("Banana")))

        val items = (useCase() as Try.Success).value

        assertEquals(listOf("apple", "Banana", "Zebra"), items.map { it.word.word })
    }

    @Test
    fun `propagates a words failure as-is`() = runTest {
        val failure = Try.Failure(KoreaderError.VocabularyUnavailable)
        val useCase = GetVocabWordListUseCase(
            vocabularyRepository = FakeVocabularyRepository(failure),
            vocabReviewRepository = FakeVocabReviewRepository(),
            vocabFilterRepository = FakeVocabFilterRepository(VocabFilterSelection(emptySet(), emptySet())),
            vocabDefinitionRepository = FakeVocabDefinitionRepository(),
        )

        assertEquals(failure, useCase())
    }
}
