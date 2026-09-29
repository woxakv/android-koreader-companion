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
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeVocabularyRepository(
    private val words: Try<List<VocabWord>>,
    private val books: Try<List<VocabBookOption>> = Try.Success(emptyList()),
) : VocabularyRepository {
    override suspend fun getAllWords(): Try<List<VocabWord>> = words
    override suspend fun getAvailableBooks(): Try<List<VocabBookOption>> = books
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
    private var selection: VocabFilterSelection?,
) : VocabFilterRepository {
    override suspend fun getSelection(): VocabFilterSelection? = selection
    override suspend fun setSelection(selection: VocabFilterSelection) {
        this.selection = selection
    }
}

private class FakeVocabDefinitionRepository(
    private val definitions: Map<String, Try<VocabDefinition>> = emptyMap(),
    private val languages: Try<List<String>> = Try.Success(emptyList()),
) : VocabDefinitionRepository {
    override suspend fun lookupDefinition(word: String): Try<VocabDefinition> =
        definitions[word] ?: Try.Success(VocabDefinition(null, null, null))

    // The deck build deliberately uses only the first-hit lookupDefinition.
    override suspend fun lookupAllDefinitions(word: String): Try<List<VocabDefinition>> =
        Try.Success(emptyList())

    override suspend fun getAvailableLanguages(): Try<List<String>> = languages
}

class GetVocabDeckUseCaseTest {

    private val now = 1_700_000_000L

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
        dueAt: Long,
    ) = VocabCardState(
        word = text,
        direction = direction,
        easeFactor = 2.5,
        intervalDays = 3.0,
        dueAtEpochSeconds = dueAt,
        reviewCount = 2,
        lapseCount = 0,
        isNew = false,
        updatedAtEpochSeconds = dueAt,
    )

    // Default null = "filter never configured", which is the only state that
    // means "show everything" now; a non-null selection is always literal.
    private fun useCase(
        words: List<VocabWord>,
        states: Map<Pair<String, VocabCardDirection>, VocabCardState> = emptyMap(),
        selection: VocabFilterSelection? = null,
        definitions: Map<String, Try<VocabDefinition>> = emptyMap(),
    ) = GetVocabDeckUseCase(
        vocabularyRepository = FakeVocabularyRepository(Try.Success(words)),
        vocabReviewRepository = FakeVocabReviewRepository(states),
        vocabFilterRepository = FakeVocabFilterRepository(selection),
        vocabDefinitionRepository = FakeVocabDefinitionRepository(definitions),
    )

    @Test
    fun `includes due and new cards but not cards scheduled for later`() = runTest {
        // "due" is due in both directions, "later" is scheduled ahead in both,
        // "fresh" has never been reviewed in either direction.
        val states = VocabCardDirection.entries.flatMap { direction ->
            listOf(
                ("due" to direction) to state("due", direction, now - 10),
                ("later" to direction) to state("later", direction, now + 10_000),
            )
        }.toMap()
        val useCase = useCase(
            words = listOf(word("due"), word("later"), word("fresh")),
            states = states,
        )

        val deck = (useCase(now) as Try.Success).value

        assertEquals(2, deck.dueCount)
        assertEquals(2, deck.newCount)
        assertEquals(listOf("due", "due", "fresh", "fresh"), deck.queue.map { it.word.word })
        assertTrue(deck.queue.none { it.word.word == "later" })
        // Both directions are tracked as separate cards.
        assertEquals(
            VocabCardDirection.entries.toSet(),
            deck.queue.filter { it.word.word == "fresh" }.map { it.direction }.toSet(),
        )
        assertTrue(deck.queue.filter { it.word.word == "fresh" }.all { it.state.isNew })
    }

    @Test
    fun `a null selection means never configured and shows every word`() = runTest {
        val useCase = useCase(
            words = listOf(word("alpha", titleId = 7L), word("beta", titleId = 8L), word("orphan", titleId = null)),
            selection = null,
        )

        val deck = (useCase(now) as Try.Success).value

        assertEquals(setOf("alpha", "beta", "orphan"), deck.queue.map { it.word.word }.toSet())
    }

    // The counterpart of the test above: a real, non-null, empty selection is
    // a deliberate "Deselect All", so it shows nothing rather than everything.
    @Test
    fun `a real empty selection shows no words at all`() = runTest {
        val useCase = useCase(
            words = listOf(word("alpha", titleId = 7L), word("beta", titleId = 8L)),
            selection = VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = emptySet()),
            definitions = mapOf("alpha" to Try.Success(VocabDefinition("a", "en", "en-en"))),
        )

        val deck = (useCase(now) as Try.Success).value

        assertTrue(deck.queue.isEmpty())
        assertEquals(0, deck.dueCount)
        assertEquals(0, deck.newCount)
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

        val deck = (useCase(now) as Try.Success).value

        assertEquals(setOf("kept"), deck.queue.map { it.word.word }.toSet())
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
                // filtered out too rather than failing the whole deck.
                "unreachable" to Try.Failure(KoreaderError.VocabularyUnavailable),
            ),
        )

        val deck = (useCase(now) as Try.Success).value

        assertEquals(setOf("bonjour"), deck.queue.map { it.word.word }.toSet())
    }

    @Test
    fun `a lookup failure does not fail the deck when the filter was never configured`() = runTest {
        val useCase = useCase(
            words = listOf(word("unreachable")),
            definitions = mapOf("unreachable" to Try.Failure(KoreaderError.VocabularyUnavailable)),
        )

        val deck = (useCase(now) as Try.Success).value

        assertEquals(2, deck.newCount)
        assertTrue(deck.queue.all { it.definition == VocabDefinition(null, null, null) })
    }

    @Test
    fun `queue lists due cards by due date then new cards by create time`() = runTest {
        val direction = VocabCardDirection.WORD_TO_DEFINITION
        val other = VocabCardDirection.DEFINITION_TO_WORD
        // Two due cards with different due dates and two new cards with
        // different createTimes; the other direction of each due word is
        // parked in the future so it stays out of the queue.
        val states = mapOf(
            ("dueLate" to direction) to state("dueLate", direction, now - 100),
            ("dueEarly" to direction) to state("dueEarly", direction, now - 500),
            ("dueLate" to other) to state("dueLate", other, now + 10_000),
            ("dueEarly" to other) to state("dueEarly", other, now + 10_000),
            ("newOld" to other) to state("newOld", other, now + 10_000),
            ("newRecent" to other) to state("newRecent", other, now + 10_000),
        )
        val useCase = useCase(
            words = listOf(
                word("dueLate"),
                word("newRecent", createTime = 9_000L),
                word("dueEarly"),
                word("newOld", createTime = 100L),
            ),
            states = states,
        )

        val deck = (useCase(now) as Try.Success).value

        assertEquals(
            listOf("dueEarly", "dueLate", "newOld", "newRecent"),
            deck.queue.map { it.word.word },
        )
        assertEquals(2, deck.dueCount)
        assertEquals(2, deck.newCount)
    }

    @Test
    fun `propagates a words failure as-is`() = runTest {
        val failure = Try.Failure(KoreaderError.VocabularyUnavailable)
        val useCase = GetVocabDeckUseCase(
            vocabularyRepository = FakeVocabularyRepository(failure),
            vocabReviewRepository = FakeVocabReviewRepository(),
            vocabFilterRepository = FakeVocabFilterRepository(VocabFilterSelection(emptySet(), emptySet())),
            vocabDefinitionRepository = FakeVocabDefinitionRepository(),
        )

        assertEquals(failure, useCase(now))
    }
}
