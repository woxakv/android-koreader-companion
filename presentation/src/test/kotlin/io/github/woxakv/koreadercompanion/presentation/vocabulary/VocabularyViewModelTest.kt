package io.github.woxakv.koreadercompanion.presentation.vocabulary

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.domain.model.VocabBookOption
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabCardState
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade
import io.github.woxakv.koreadercompanion.domain.model.VocabWord
import io.github.woxakv.koreadercompanion.domain.model.VocabWordSortOrder
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabFilterRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabReviewRepository
import io.github.woxakv.koreadercompanion.domain.repository.VocabularyRepository
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabDeckUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabFilterOptionsUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabFilterSelectionUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabLanguageOptionsUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabWordListUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GradeVocabCardUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.SetVocabFilterSelectionUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VocabularyViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun word(text: String, createTime: Long = 0L) = VocabWord(
        word = text,
        titleId = 1L,
        bookTitle = "A Book",
        createTime = createTime,
        reviewTime = null,
        dueTime = 0L,
        reviewCount = 0,
        streakCount = 0,
        prevContext = "before",
        nextContext = "after",
    )

    private class FakeVocabularyRepository(private val words: List<VocabWord>) : VocabularyRepository {
        /** Every use case that reads words starts here, so this doubles as a "was it re-run?" counter. */
        var getAllWordsCount = 0

        override suspend fun getAllWords(): Try<List<VocabWord>> {
            getAllWordsCount++
            return Try.Success(words)
        }

        override suspend fun getAvailableBooks(): Try<List<VocabBookOption>> =
            Try.Success(listOf(VocabBookOption(titleId = 1L, name = "A Book")))
    }

    /**
     * Mutable words plus a settable delay, so a test can start a slow read,
     * change what the next read will return, and start a second, faster one.
     * [words] and [delayMillis] are snapshotted on entry, so each in-flight
     * call keeps the inputs it started with.
     */
    private class DelayingVocabularyRepository(
        var words: List<VocabWord>,
        var delayMillis: Long = 0L,
    ) : VocabularyRepository {
        override suspend fun getAllWords(): Try<List<VocabWord>> {
            val snapshot = words
            delay(delayMillis)
            return Try.Success(snapshot)
        }

        override suspend fun getAvailableBooks(): Try<List<VocabBookOption>> =
            Try.Success(listOf(VocabBookOption(titleId = 1L, name = "A Book")))
    }

    private class FakeVocabDefinitionRepository : VocabDefinitionRepository {
        /** Stands in for the real StarDict lookup pass, which re-sorting must never repeat. */
        var lookupCount = 0

        /**
         * Which dictionaries [lookupAllDefinitions] reports, by name, and how
         * slow it is - both settable so a test can start a slow lookup, change
         * what the next one will return, and start a second, faster one. Both
         * are snapshotted on entry, so each in-flight call keeps the inputs it
         * started with.
         */
        var dictionaryNames: List<String> = listOf("Test Dict")
        var lookupAllDelayMillis: Long = 0L

        override suspend fun lookupDefinition(word: String): Try<VocabDefinition> {
            lookupCount++
            return Try.Success(
                VocabDefinition(text = "definition of $word", language = "en", dictionaryName = "Test Dict"),
            )
        }

        override suspend fun lookupAllDefinitions(word: String): Try<List<VocabDefinition>> {
            val names = dictionaryNames
            delay(lookupAllDelayMillis)
            return Try.Success(
                names.map { name ->
                    VocabDefinition(text = "$name's definition of $word", language = "en", dictionaryName = name)
                },
            )
        }

        override suspend fun getAvailableLanguages(): Try<List<String>> = Try.Success(listOf("en"))
    }

    /** Starts null - "never configured" - the way a fresh install does. */
    private class FakeVocabFilterRepository : VocabFilterRepository {
        var selection: VocabFilterSelection? = null
        override suspend fun getSelection(): VocabFilterSelection? = selection
        override suspend fun setSelection(selection: VocabFilterSelection) {
            this.selection = selection
        }
    }

    /**
     * Records every grade so tests can assert which card was graded, not
     * just that grading happened - the same fake-over-mock style
     * `StatsViewModelTest` uses.
     */
    private class RecordingVocabReviewRepository : VocabReviewRepository {
        val graded = mutableListOf<Triple<String, VocabCardDirection, VocabGrade>>()

        /** Words with a review history, as unix seconds; anything absent has never been studied. */
        var lastStudiedByWord: Map<String, Long> = emptyMap()

        override suspend fun getState(word: String, direction: VocabCardDirection): VocabCardState? =
            lastStudiedByWord[word]?.let { updatedAt ->
                VocabCardState(
                    word = word,
                    direction = direction,
                    easeFactor = 2.5,
                    intervalDays = 1.0,
                    dueAtEpochSeconds = 0L,
                    reviewCount = 1,
                    lapseCount = 0,
                    isNew = false,
                    updatedAtEpochSeconds = updatedAt,
                )
            }

        override suspend fun getDueCardStates(nowEpochSeconds: Long): List<VocabCardState> = emptyList()

        override suspend fun grade(
            word: String,
            direction: VocabCardDirection,
            grade: VocabGrade,
        ): VocabCardState {
            graded += Triple(word, direction, grade)
            return VocabCardState(
                word = word,
                direction = direction,
                easeFactor = 2.5,
                intervalDays = 1.0,
                dueAtEpochSeconds = 0L,
                reviewCount = 1,
                lapseCount = 0,
                isNew = false,
                updatedAtEpochSeconds = 0L,
            )
        }
    }

    private fun buildViewModel(
        words: List<VocabWord> = listOf(word("alpha"), word("beta")),
        reviewRepository: RecordingVocabReviewRepository = RecordingVocabReviewRepository(),
        filterRepository: FakeVocabFilterRepository = FakeVocabFilterRepository(),
        vocabularyRepository: VocabularyRepository = FakeVocabularyRepository(words),
        definitionRepository: FakeVocabDefinitionRepository = FakeVocabDefinitionRepository(),
    ): Triple<VocabularyViewModel, RecordingVocabReviewRepository, FakeVocabFilterRepository> {
        val viewModel = VocabularyViewModel(
            getVocabDeck = GetVocabDeckUseCase(
                vocabularyRepository = vocabularyRepository,
                vocabReviewRepository = reviewRepository,
                vocabFilterRepository = filterRepository,
                vocabDefinitionRepository = definitionRepository,
            ),
            getVocabWordList = GetVocabWordListUseCase(
                vocabularyRepository = vocabularyRepository,
                vocabReviewRepository = reviewRepository,
                vocabFilterRepository = filterRepository,
                vocabDefinitionRepository = definitionRepository,
            ),
            getVocabFilterOptions = GetVocabFilterOptionsUseCase(
                vocabularyRepository,
                GetVocabLanguageOptionsUseCase(definitionRepository),
            ),
            getVocabFilterSelection = GetVocabFilterSelectionUseCase(filterRepository),
            setVocabFilterSelection = SetVocabFilterSelectionUseCase(filterRepository),
            gradeVocabCard = GradeVocabCardUseCase(reviewRepository),
            vocabDefinitionRepository = definitionRepository,
        )
        return Triple(viewModel, reviewRepository, filterRepository)
    }

    @Test
    fun `onGrade advances the current card index and hides the answer again`() = runTest(testDispatcher) {
        val (viewModel, reviewRepository, _) = buildViewModel()
        advanceUntilIdle()

        val firstCard = viewModel.deck.value?.queue?.first()
        assertTrue(firstCard != null)
        assertEquals(0, viewModel.currentCardIndex.value)

        viewModel.onRevealAnswer()
        assertTrue(viewModel.showAnswer.value)

        viewModel.onGrade(VocabGrade.GOOD)
        advanceUntilIdle()

        assertEquals(1, viewModel.currentCardIndex.value)
        assertFalse(viewModel.showAnswer.value)
        assertEquals(
            listOf(Triple(firstCard!!.word.word, firstCard.direction, VocabGrade.GOOD)),
            reviewRepository.graded,
        )
    }

    @Test
    fun `onGrade past the end of the queue is a no-op`() = runTest(testDispatcher) {
        val (viewModel, reviewRepository, _) = buildViewModel(words = listOf(word("alpha")))
        advanceUntilIdle()

        val queueSize = viewModel.deck.value?.queue?.size ?: 0
        repeat(queueSize) {
            viewModel.onGrade(VocabGrade.GOOD)
            advanceUntilIdle()
        }
        assertEquals(queueSize, viewModel.currentCardIndex.value)

        viewModel.onGrade(VocabGrade.GOOD)
        advanceUntilIdle()

        assertEquals(queueSize, viewModel.currentCardIndex.value)
        assertEquals(queueSize, reviewRepository.graded.size)
    }

    // A never-configured filter is seeded to "everything selected" and really
    // persisted, so GetVocabDeckUseCase's own independent read agrees with
    // what the chips show, and the default survives the next launch.
    @Test
    fun `a null persisted selection is seeded and persisted as every book and language`() =
        runTest(testDispatcher) {
            val (viewModel, _, filterRepository) = buildViewModel()
            advanceUntilIdle()

            assertEquals(setOf(1L), viewModel.filterSelection.value.selectedBookIds)
            assertEquals(setOf("en"), viewModel.filterSelection.value.selectedLanguages)
            assertEquals(setOf(1L), filterRepository.selection?.selectedBookIds)
            assertEquals(setOf("en"), filterRepository.selection?.selectedLanguages)
            assertEquals(setOf("alpha", "beta"), viewModel.deck.value?.queue?.map { it.word.word }?.toSet())
        }

    // A previously persisted "Deselect All" is a real choice, not a fresh
    // install - it must be respected, never re-seeded back to select-all.
    @Test
    fun `an explicitly empty persisted selection is not re-seeded`() = runTest(testDispatcher) {
        val filterRepository = FakeVocabFilterRepository().apply {
            selection = VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = emptySet())
        }
        val (viewModel, _, _) = buildViewModel(filterRepository = filterRepository)
        advanceUntilIdle()

        assertEquals(emptySet<Long>(), viewModel.filterSelection.value.selectedBookIds)
        assertEquals(emptySet<String>(), viewModel.filterSelection.value.selectedLanguages)
        assertEquals(emptyList<String>(), viewModel.deck.value?.queue?.map { it.word.word })
    }

    @Test
    fun `onBookFilterToggled persists the selection and rebuilds the deck from index zero`() =
        runTest(testDispatcher) {
            val (viewModel, _, filterRepository) = buildViewModel()
            advanceUntilIdle()
            // Seeded default: the only book is already selected.
            assertEquals(setOf(1L), viewModel.filterSelection.value.selectedBookIds)

            viewModel.onGrade(VocabGrade.GOOD)
            advanceUntilIdle()
            assertEquals(1, viewModel.currentCardIndex.value)

            viewModel.onBookFilterToggled(1L)
            advanceUntilIdle()

            assertEquals(emptySet<Long>(), filterRepository.selection?.selectedBookIds)
            assertEquals(emptySet<Long>(), viewModel.filterSelection.value.selectedBookIds)
            assertEquals(0, viewModel.currentCardIndex.value)

            viewModel.onBookFilterToggled(1L)
            advanceUntilIdle()

            assertEquals(setOf(1L), filterRepository.selection?.selectedBookIds)
        }

    // "Select All" now writes the full current option set rather than an
    // empty one, which is what makes every chip actually highlight.
    @Test
    fun `onSelectAllBooks populates every available book id`() = runTest(testDispatcher) {
        val filterRepository = FakeVocabFilterRepository().apply {
            selection = VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = setOf("en"))
        }
        val (viewModel, _, _) = buildViewModel(filterRepository = filterRepository)
        advanceUntilIdle()
        assertEquals(emptySet<Long>(), viewModel.filterSelection.value.selectedBookIds)
        assertEquals(listOf(1L), viewModel.filterOptions.value.books.map { it.titleId })

        viewModel.onSelectAllBooks()
        advanceUntilIdle()

        assertEquals(setOf(1L), viewModel.filterSelection.value.selectedBookIds)
        assertEquals(setOf(1L), filterRepository.selection?.selectedBookIds)
        // Not a no-op on the deck either: the cards are back.
        assertEquals(setOf("alpha", "beta"), viewModel.deck.value?.queue?.map { it.word.word }?.toSet())
    }

    @Test
    fun `onDeselectAllBooks clears a non-empty book selection`() = runTest(testDispatcher) {
        val filterRepository = FakeVocabFilterRepository().apply {
            selection = VocabFilterSelection(selectedBookIds = setOf(1L), selectedLanguages = emptySet())
        }
        val (viewModel, _, _) = buildViewModel(filterRepository = filterRepository)
        advanceUntilIdle()
        assertEquals(setOf(1L), viewModel.filterSelection.value.selectedBookIds)

        viewModel.onDeselectAllBooks()
        advanceUntilIdle()

        assertEquals(emptySet<Long>(), viewModel.filterSelection.value.selectedBookIds)
        assertEquals(emptySet<Long>(), filterRepository.selection?.selectedBookIds)
    }

    @Test
    fun `onSelectAllLanguages populates every available language`() = runTest(testDispatcher) {
        val filterRepository = FakeVocabFilterRepository().apply {
            selection = VocabFilterSelection(selectedBookIds = setOf(1L), selectedLanguages = emptySet())
        }
        val (viewModel, _, _) = buildViewModel(filterRepository = filterRepository)
        advanceUntilIdle()
        assertEquals(emptySet<String>(), viewModel.filterSelection.value.selectedLanguages)
        assertEquals(listOf("en"), viewModel.filterOptions.value.languages)

        viewModel.onSelectAllLanguages()
        advanceUntilIdle()

        assertEquals(setOf("en"), viewModel.filterSelection.value.selectedLanguages)
        assertEquals(setOf("en"), filterRepository.selection?.selectedLanguages)
        assertEquals(setOf("alpha", "beta"), viewModel.deck.value?.queue?.map { it.word.word }?.toSet())
    }

    @Test
    fun `onDeselectAllLanguages clears a non-empty language selection`() = runTest(testDispatcher) {
        val filterRepository = FakeVocabFilterRepository().apply {
            selection = VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = setOf("en"))
        }
        val (viewModel, _, _) = buildViewModel(filterRepository = filterRepository)
        advanceUntilIdle()
        assertEquals(setOf("en"), viewModel.filterSelection.value.selectedLanguages)

        viewModel.onDeselectAllLanguages()
        advanceUntilIdle()

        assertEquals(emptySet<String>(), viewModel.filterSelection.value.selectedLanguages)
        assertEquals(emptySet<String>(), filterRepository.selection?.selectedLanguages)
    }

    // Bulk-clearing one dimension must not disturb the other - copy() on
    // VocabFilterSelection, not a wholesale reset.
    @Test
    fun `onDeselectAllBooks leaves the language selection untouched`() = runTest(testDispatcher) {
        val filterRepository = FakeVocabFilterRepository().apply {
            selection = VocabFilterSelection(selectedBookIds = setOf(1L), selectedLanguages = setOf("en"))
        }
        val (viewModel, _, _) = buildViewModel(filterRepository = filterRepository)
        advanceUntilIdle()

        viewModel.onDeselectAllBooks()
        advanceUntilIdle()

        assertEquals(emptySet<Long>(), viewModel.filterSelection.value.selectedBookIds)
        assertEquals(setOf("en"), viewModel.filterSelection.value.selectedLanguages)
    }

    /**
     * The on-device bug: a deck build takes seconds, so two filter changes in
     * quick succession used to race, and the slower earlier one finished last
     * and overwrote the newer, correct result. Each refresh now cancels the
     * one still in flight, so the second call's inputs are what survive.
     */
    @Test
    fun `a second refresh supersedes a slower one still in flight`() = runTest(testDispatcher) {
        val vocabularyRepository = DelayingVocabularyRepository(words = listOf(word("alpha")))
        val filterRepository = FakeVocabFilterRepository()
        val (viewModel, _, _) = buildViewModel(
            filterRepository = filterRepository,
            vocabularyRepository = vocabularyRepository,
        )
        advanceUntilIdle()

        // First refresh: slow, and reading inputs that are about to go stale.
        vocabularyRepository.words = listOf(word("stale"))
        vocabularyRepository.delayMillis = 1_000L
        filterRepository.selection = VocabFilterSelection(selectedBookIds = setOf(1L), selectedLanguages = setOf("en"))
        viewModel.refresh()
        // Let it start and park in its delay, mid-build.
        runCurrent()

        // Second refresh: newer inputs, and fast enough to finish first.
        vocabularyRepository.words = listOf(word("fresh"))
        vocabularyRepository.delayMillis = 0L
        filterRepository.selection =
            VocabFilterSelection(selectedBookIds = setOf(1L, 99L), selectedLanguages = setOf("en"))
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(setOf("fresh"), viewModel.deck.value?.queue?.map { it.word.word }?.toSet())
        assertEquals(setOf(1L, 99L), viewModel.filterSelection.value.selectedBookIds)
    }

    /**
     * Mirrors the slow-fake-repository race test's approach above: isLoading
     * must be true only while refresh()'s own coroutine is actually in
     * flight (parked mid-build in its delay), and false again once that
     * coroutine reaches its own last line.
     */
    @Test
    fun `isLoading is true while refresh is in flight and false once it completes`() = runTest(testDispatcher) {
        val vocabularyRepository = DelayingVocabularyRepository(words = listOf(word("alpha")), delayMillis = 1_000L)
        val (viewModel, _, _) = buildViewModel(vocabularyRepository = vocabularyRepository)

        // init{} already kicked off the first refresh; let it start and park
        // in its delay, mid-build.
        runCurrent()
        assertTrue(viewModel.isLoading.value)

        advanceUntilIdle()
        assertFalse(viewModel.isLoading.value)
    }

    /**
     * `wordList` is a `WhileSubscribed` StateFlow, so it only re-derives
     * while something is collecting it - exactly like the screen does.
     */
    private fun TestScope.subscribeToWordList(viewModel: VocabularyViewModel) {
        backgroundScope.launch { viewModel.wordList.collect {} }
    }

    private fun VocabularyViewModel.words(): List<String> = wordList.value.map { it.word.word }

    @Test
    fun `ALPHABETICAL sorts A to Z, and reversed sorts Z to A`() = runTest(testDispatcher) {
        val (viewModel, _, _) = buildViewModel(
            words = listOf(word("gamma"), word("alpha"), word("beta")),
        )
        subscribeToWordList(viewModel)
        advanceUntilIdle()

        viewModel.onSortOrderChanged(VocabWordSortOrder.ALPHABETICAL)
        advanceUntilIdle()
        assertEquals(listOf("alpha", "beta", "gamma"), viewModel.words())

        viewModel.onSortReversed()
        advanceUntilIdle()
        assertTrue(viewModel.sortReversed.value)
        assertEquals(listOf("gamma", "beta", "alpha"), viewModel.words())
    }

    // The default order: most recently logged first, oldest first when reversed.
    @Test
    fun `LAST_ADDED sorts newest first, and reversed sorts oldest first`() = runTest(testDispatcher) {
        val (viewModel, _, _) = buildViewModel(
            words = listOf(
                word("oldest", createTime = 100L),
                word("newest", createTime = 300L),
                word("middle", createTime = 200L),
            ),
        )
        subscribeToWordList(viewModel)
        advanceUntilIdle()

        assertEquals(VocabWordSortOrder.LAST_ADDED, viewModel.sortOrder.value)
        assertEquals(listOf("newest", "middle", "oldest"), viewModel.words())

        viewModel.onSortReversed()
        advanceUntilIdle()
        assertEquals(listOf("oldest", "middle", "newest"), viewModel.words())
    }

    // A never-studied word has no timestamp at all, so it counts as the
    // oldest possible one and lands last unreversed - first when reversed.
    @Test
    fun `LAST_STUDIED sorts most recently studied first, with never-studied words last`() =
        runTest(testDispatcher) {
            val reviewRepository = RecordingVocabReviewRepository().apply {
                lastStudiedByWord = mapOf("studiedToday" to 900L, "studiedLastWeek" to 100L)
            }
            val (viewModel, _, _) = buildViewModel(
                words = listOf(word("neverStudied"), word("studiedLastWeek"), word("studiedToday")),
                reviewRepository = reviewRepository,
            )
            subscribeToWordList(viewModel)
            advanceUntilIdle()

            viewModel.onSortOrderChanged(VocabWordSortOrder.LAST_STUDIED)
            advanceUntilIdle()
            assertEquals(listOf("studiedToday", "studiedLastWeek", "neverStudied"), viewModel.words())

            viewModel.onSortReversed()
            advanceUntilIdle()
            assertEquals(listOf("neverStudied", "studiedLastWeek", "studiedToday"), viewModel.words())
        }

    /**
     * The whole point of sorting client-side: a sort tap is pure in-memory
     * list work, never another word read or another dictionary lookup pass
     * (seconds of work on a real library).
     */
    @Test
    fun `changing the sort order does not rebuild the word list`() = runTest(testDispatcher) {
        val vocabularyRepository = FakeVocabularyRepository(listOf(word("alpha"), word("beta")))
        val definitionRepository = FakeVocabDefinitionRepository()
        val (viewModel, _, _) = buildViewModel(
            vocabularyRepository = vocabularyRepository,
            definitionRepository = definitionRepository,
        )
        subscribeToWordList(viewModel)
        advanceUntilIdle()

        val readsAfterLoad = vocabularyRepository.getAllWordsCount
        val lookupsAfterLoad = definitionRepository.lookupCount
        assertTrue(readsAfterLoad > 0)
        assertTrue(lookupsAfterLoad > 0)

        viewModel.onSortOrderChanged(VocabWordSortOrder.ALPHABETICAL)
        viewModel.onSortReversed()
        advanceUntilIdle()

        assertEquals(readsAfterLoad, vocabularyRepository.getAllWordsCount)
        assertEquals(lookupsAfterLoad, definitionRepository.lookupCount)
        assertEquals(listOf("beta", "alpha"), viewModel.words())
    }

    @Test
    fun `onWordSelected opens the detail view and onCloseBrowse closes it`() = runTest(testDispatcher) {
        val (viewModel, _, _) = buildViewModel()
        subscribeToWordList(viewModel)
        advanceUntilIdle()
        assertEquals(null, viewModel.browsingWordIndex.value)

        viewModel.onWordSelected(1)
        assertEquals(1, viewModel.browsingWordIndex.value)

        viewModel.onCloseBrowse()
        assertEquals(null, viewModel.browsingWordIndex.value)
    }

    // Clamped, never wrapped: stepping past either end is a plain no-op (the
    // detail screen disables the button there rather than hiding it).
    @Test
    fun `browsing steps are clamped at both ends of the list`() = runTest(testDispatcher) {
        val (viewModel, _, _) = buildViewModel(words = listOf(word("alpha"), word("beta")))
        subscribeToWordList(viewModel)
        advanceUntilIdle()
        assertEquals(2, viewModel.wordList.value.size)

        viewModel.onWordSelected(0)
        viewModel.onBrowsePrevious()
        assertEquals(0, viewModel.browsingWordIndex.value)

        viewModel.onBrowseNext()
        assertEquals(1, viewModel.browsingWordIndex.value)

        viewModel.onBrowseNext()
        assertEquals(1, viewModel.browsingWordIndex.value)

        viewModel.onBrowsePrevious()
        assertEquals(0, viewModel.browsingWordIndex.value)
    }

    @Test
    fun `onWordShown loads every same-language dictionary for the word`() = runTest(testDispatcher) {
        val definitionRepository = FakeVocabDefinitionRepository().apply {
            dictionaryNames = listOf("Mono", "Bi A", "Bi B")
        }
        val (viewModel, _, _) = buildViewModel(definitionRepository = definitionRepository)
        advanceUntilIdle()

        viewModel.onWordShown("alpha")
        advanceUntilIdle()

        assertEquals(
            listOf("Mono", "Bi A", "Bi B"),
            viewModel.dictionaryOptions.value.map { it.dictionaryName },
        )
        assertEquals(0, viewModel.dictionaryIndex.value)
    }

    /**
     * The same race [refresh] has, on the other axis: a run of "next
     * card"/"next word" taps must not let a slow, now-stale lookup land after
     * a newer one and overwrite it. Each call cancels the one in flight, so
     * the second call's result is what survives.
     */
    @Test
    fun `a second onWordShown supersedes a slower one still in flight`() = runTest(testDispatcher) {
        val definitionRepository = FakeVocabDefinitionRepository()
        val (viewModel, _, _) = buildViewModel(definitionRepository = definitionRepository)
        advanceUntilIdle()

        // First lookup: slow, and about to be superseded.
        definitionRepository.dictionaryNames = listOf("Stale Dict")
        definitionRepository.lookupAllDelayMillis = 1_000L
        viewModel.onWordShown("stale")
        // Let it start and park in its delay, mid-lookup.
        runCurrent()

        // Second lookup: newer word, and fast enough to finish first.
        definitionRepository.dictionaryNames = listOf("Fresh Dict")
        definitionRepository.lookupAllDelayMillis = 0L
        viewModel.onWordShown("fresh")
        advanceUntilIdle()

        assertEquals(listOf("Fresh Dict"), viewModel.dictionaryOptions.value.map { it.dictionaryName })
        assertEquals(
            listOf("Fresh Dict's definition of fresh"),
            viewModel.dictionaryOptions.value.map { it.text },
        )
    }

    // Never carries a cycling choice across words: a new word always starts
    // back on its primary dictionary.
    @Test
    fun `onWordShown resets the dictionary index to zero`() = runTest(testDispatcher) {
        val definitionRepository = FakeVocabDefinitionRepository().apply {
            dictionaryNames = listOf("One", "Two", "Three")
        }
        val (viewModel, _, _) = buildViewModel(definitionRepository = definitionRepository)
        advanceUntilIdle()

        viewModel.onWordShown("alpha")
        advanceUntilIdle()
        viewModel.onNextDictionary()
        viewModel.onNextDictionary()
        assertEquals(2, viewModel.dictionaryIndex.value)

        viewModel.onWordShown("beta")
        advanceUntilIdle()

        assertEquals(0, viewModel.dictionaryIndex.value)
    }

    // Rotates, like KOReader's own dictionary popup: past either end wraps
    // round rather than stopping.
    @Test
    fun `dictionary cycling wraps around at both ends`() = runTest(testDispatcher) {
        val definitionRepository = FakeVocabDefinitionRepository().apply {
            dictionaryNames = listOf("One", "Two", "Three")
        }
        val (viewModel, _, _) = buildViewModel(definitionRepository = definitionRepository)
        advanceUntilIdle()
        viewModel.onWordShown("alpha")
        advanceUntilIdle()
        assertEquals(3, viewModel.dictionaryOptions.value.size)

        viewModel.onNextDictionary()
        assertEquals(1, viewModel.dictionaryIndex.value)
        viewModel.onNextDictionary()
        assertEquals(2, viewModel.dictionaryIndex.value)
        // Past the last option: back to the first.
        viewModel.onNextDictionary()
        assertEquals(0, viewModel.dictionaryIndex.value)

        // And the other way: before the first option is the last.
        viewModel.onPreviousDictionary()
        assertEquals(2, viewModel.dictionaryIndex.value)
        viewModel.onPreviousDictionary()
        assertEquals(1, viewModel.dictionaryIndex.value)
    }

    @Test
    fun `dictionary cycling is a no-op when nothing was found`() = runTest(testDispatcher) {
        val definitionRepository = FakeVocabDefinitionRepository().apply { dictionaryNames = emptyList() }
        val (viewModel, _, _) = buildViewModel(definitionRepository = definitionRepository)
        advanceUntilIdle()
        viewModel.onWordShown("alpha")
        advanceUntilIdle()
        assertEquals(emptyList<VocabDefinition>(), viewModel.dictionaryOptions.value)

        viewModel.onNextDictionary()
        assertEquals(0, viewModel.dictionaryIndex.value)

        viewModel.onPreviousDictionary()
        assertEquals(0, viewModel.dictionaryIndex.value)
    }
}
