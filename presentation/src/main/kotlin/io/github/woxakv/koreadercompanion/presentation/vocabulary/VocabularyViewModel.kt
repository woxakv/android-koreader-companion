package io.github.woxakv.koreadercompanion.presentation.vocabulary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.woxakv.koreadercompanion.core.result.getOrNull
import io.github.woxakv.koreadercompanion.domain.model.VocabDeck
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterOptions
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade
import io.github.woxakv.koreadercompanion.domain.model.VocabWordListItem
import io.github.woxakv.koreadercompanion.domain.model.VocabWordSortOrder
import io.github.woxakv.koreadercompanion.domain.repository.VocabDefinitionRepository
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabDeckUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabFilterOptionsUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabFilterSelectionUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GetVocabWordListUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.GradeVocabCardUseCase
import io.github.woxakv.koreadercompanion.domain.usecase.SetVocabFilterSelectionUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VocabularyViewModel @Inject constructor(
    private val getVocabDeck: GetVocabDeckUseCase,
    private val getVocabWordList: GetVocabWordListUseCase,
    private val getVocabFilterOptions: GetVocabFilterOptionsUseCase,
    private val getVocabFilterSelection: GetVocabFilterSelectionUseCase,
    private val setVocabFilterSelection: SetVocabFilterSelectionUseCase,
    private val gradeVocabCard: GradeVocabCardUseCase,
    // Injected directly rather than behind a use case: this is one narrowly
    // scoped repository call with no filtering or business logic wrapped
    // around it, unlike every other dependency here - a use case would add a
    // file and nothing else.
    private val vocabDefinitionRepository: VocabDefinitionRepository,
) : ViewModel() {

    // Null until the first load completes, and null again if that load
    // fails - this screen follows StatsScreen's lighter error convention
    // (an empty/zero state, no dedicated grant prompt), so a failure is
    // indistinguishable from "nothing logged yet" by design.
    private val _deck = MutableStateFlow<VocabDeck?>(null)
    val deck: StateFlow<VocabDeck?> = _deck.asStateFlow()

    private val _filterOptions = MutableStateFlow(VocabFilterOptions(books = emptyList(), languages = emptyList()))
    val filterOptions: StateFlow<VocabFilterOptions> = _filterOptions.asStateFlow()

    private val _filterSelection = MutableStateFlow(
        VocabFilterSelection(selectedBookIds = emptySet(), selectedLanguages = emptySet()),
    )
    val filterSelection: StateFlow<VocabFilterSelection> = _filterSelection.asStateFlow()

    /** Position within [deck]'s `queue`; past its last index means the session is finished. */
    private val _currentCardIndex = MutableStateFlow(0)
    val currentCardIndex: StateFlow<Int> = _currentCardIndex.asStateFlow()

    private val _showAnswer = MutableStateFlow(false)
    val showAnswer: StateFlow<Boolean> = _showAnswer.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /**
     * Every filtered word, in the use case's stable alphabetical baseline
     * order. Re-read only by [refresh]; the user-facing ordering is derived
     * from it in [wordList].
     */
    private val _rawWordList = MutableStateFlow<List<VocabWordListItem>>(emptyList())

    // Deliberately not persisted: the sort order is a per-visit view choice,
    // unlike the book/language filter, which is a real setting.
    private val _sortOrder = MutableStateFlow(VocabWordSortOrder.LAST_ADDED)
    val sortOrder: StateFlow<VocabWordSortOrder> = _sortOrder.asStateFlow()

    private val _sortReversed = MutableStateFlow(false)
    val sortReversed: StateFlow<Boolean> = _sortReversed.asStateFlow()

    /**
     * The browsable list as the screen shows it. Purely in-memory sorting
     * over the already-resolved [_rawWordList]: changing the order must never
     * re-run [GetVocabWordListUseCase], which would repeat its whole
     * dictionary lookup pass.
     */
    val wordList: StateFlow<List<VocabWordListItem>> =
        combine(_rawWordList, _sortOrder, _sortReversed) { items, order, reversed ->
            sortWordList(items, order, reversed)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    /** Index into [wordList] of the word being browsed; null = not browsing. */
    private val _browsingWordIndex = MutableStateFlow<Int?>(null)
    val browsingWordIndex: StateFlow<Int?> = _browsingWordIndex.asStateFlow()

    /**
     * Every same-language dictionary that has an entry for the word currently
     * on screen, in priority order - the set the user pages through, mirroring
     * KOReader's own "◁◁ 2/3 ▷▷" dictionary popup. Empty means the word was
     * found nowhere (or nothing is on screen yet).
     */
    private val _dictionaryOptions = MutableStateFlow<List<VocabDefinition>>(emptyList())
    val dictionaryOptions: StateFlow<List<VocabDefinition>> = _dictionaryOptions.asStateFlow()

    /** Position within [dictionaryOptions]; reset to 0 on every new word. */
    private val _dictionaryIndex = MutableStateFlow(0)
    val dictionaryIndex: StateFlow<Int> = _dictionaryIndex.asStateFlow()

    /** The in-flight [refresh]; a newer refresh cancels it. See [refresh]. */
    private var refreshJob: Job? = null

    /** The in-flight [onWordShown] lookup; a newer one cancels it. */
    private var dictionaryOptionsJob: Job? = null

    init {
        refresh()
    }

    /**
     * Re-reads the persisted filter, the available filter options and the
     * deck itself, and restarts the session at the front of the new queue.
     * Called from the nav composable's `LaunchedEffect(Unit)` the same way
     * `StatsViewModel.refresh()` is, since this ViewModel's back stack entry
     * survives navigating away and back.
     */
    fun refresh() {
        // A filter change can arrive while an earlier refresh is still
        // building its deck (the build takes seconds on a real library).
        // Without this cancel, the slower earlier call finishes last and
        // overwrites the newer, correct result with stale data.
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _isLoading.value = true
            val options = getVocabFilterOptions()
            _filterOptions.value = options
            // Null = the filter was never configured. Seed and persist an
            // explicit "everything selected" default so it is the real,
            // permanent starting state - and so GetVocabDeckUseCase's own
            // independent read below sees exactly the same selection.
            val selection = getVocabFilterSelection() ?: VocabFilterSelection(
                selectedBookIds = options.books.map { it.titleId }.toSet(),
                selectedLanguages = options.languages.toSet(),
            ).also { setVocabFilterSelection(it) }
            _filterSelection.value = selection
            // A failed deck build degrades to null (the empty state) rather
            // than surfacing an error screen - same convention as Stats.
            _deck.value = getVocabDeck().getOrNull()
            // Same graceful degrade-to-empty convention as the deck: a failed
            // build shows an empty list rather than an error screen.
            _rawWordList.value = getVocabWordList().getOrNull().orEmpty()
            _currentCardIndex.value = 0
            _showAnswer.value = false
            // Deliberately no try/finally: refresh() above already cancels any
            // in-flight refreshJob before launching a new one, so a cancelled
            // job's coroutine simply never reaches its own remaining lines
            // (same as how _deck/_rawWordList are updated unconditionally in
            // this exact function). Only the winning, uncancelled job's own
            // final line ever clears the flag - a try/finally here would risk
            // the *cancelled* job's finally block clearing the flag after the
            // *new* job has already set it back to true.
            _isLoading.value = false
        }
    }

    fun onBookFilterToggled(titleId: Long) {
        val current = _filterSelection.value
        val updated = current.copy(
            selectedBookIds = current.selectedBookIds.toggled(titleId),
        )
        persistAndRefresh(updated)
    }

    fun onLanguageFilterToggled(language: String) {
        val current = _filterSelection.value
        val updated = current.copy(
            selectedLanguages = current.selectedLanguages.toggled(language),
        )
        persistAndRefresh(updated)
    }

    // "Select All" writes the full current option set, so every chip really
    // highlights; "Deselect All" writes an empty set, which now genuinely
    // means "show nothing". They are no longer the same operation.
    fun onSelectAllBooks() {
        persistAndRefresh(
            _filterSelection.value.copy(selectedBookIds = _filterOptions.value.books.map { it.titleId }.toSet()),
        )
    }

    fun onDeselectAllBooks() {
        persistAndRefresh(_filterSelection.value.copy(selectedBookIds = emptySet()))
    }

    fun onSelectAllLanguages() {
        persistAndRefresh(_filterSelection.value.copy(selectedLanguages = _filterOptions.value.languages.toSet()))
    }

    fun onDeselectAllLanguages() {
        persistAndRefresh(_filterSelection.value.copy(selectedLanguages = emptySet()))
    }

    fun onRevealAnswer() {
        _showAnswer.value = true
    }

    /** Re-sorts in memory only - no reload, no new dictionary lookups. */
    fun onSortOrderChanged(order: VocabWordSortOrder) {
        _sortOrder.value = order
    }

    fun onSortReversed() {
        _sortReversed.value = !_sortReversed.value
    }

    fun onWordSelected(index: Int) {
        _browsingWordIndex.value = index
    }

    /**
     * Steps to the neighbouring word, clamped rather than wrapped: past
     * either end is simply a no-op (the detail screen disables the button
     * there). Bounds come from [_rawWordList], whose size is by definition
     * the same as the sorted [wordList]'s - and, unlike a `WhileSubscribed`
     * StateFlow's `value`, is correct even with no collector attached.
     */
    fun onBrowseNext() {
        val current = _browsingWordIndex.value ?: return
        if (current < _rawWordList.value.lastIndex) {
            _browsingWordIndex.value = current + 1
        }
    }

    fun onBrowsePrevious() {
        val current = _browsingWordIndex.value ?: return
        if (current > 0) {
            _browsingWordIndex.value = current - 1
        }
    }

    fun onCloseBrowse() {
        _browsingWordIndex.value = null
    }

    /**
     * Loads every same-language dictionary's entry for [word] and rewinds the
     * cycler to the first (primary) one. Called by whichever screen is showing
     * a word, every time that word changes - the composables only say *when*
     * it changed; this is the single place that knows how to load the data.
     *
     * A rapid run of "next card"/"next word" taps would otherwise let a slow,
     * now-stale lookup land after a newer one and overwrite it, so each call
     * cancels the one still in flight - the same race, and the same fix, as
     * [refresh]'s own `refreshJob`.
     */
    fun onWordShown(word: String) {
        dictionaryOptionsJob?.cancel()
        dictionaryOptionsJob = viewModelScope.launch {
            // Never carries a cycling choice across words: a new word always
            // starts on its primary dictionary (decided with the user).
            _dictionaryIndex.value = 0
            _dictionaryOptions.value = vocabDefinitionRepository.lookupAllDefinitions(word).getOrNull().orEmpty()
        }
    }

    /**
     * Rotates to the next/previous dictionary, wrapping at both ends the way
     * KOReader's own dictionary popup does. A no-op when there is nothing to
     * cycle through.
     */
    fun onNextDictionary() {
        val size = _dictionaryOptions.value.size
        if (size == 0) return
        _dictionaryIndex.value = (_dictionaryIndex.value + 1).mod(size)
    }

    fun onPreviousDictionary() {
        val size = _dictionaryOptions.value.size
        if (size == 0) return
        _dictionaryIndex.value = (_dictionaryIndex.value - 1).mod(size)
    }

    /**
     * Grades the card the user is currently looking at and moves on. No
     * "session complete" event: running past the end of the queue is what
     * the screen renders its "nothing more to review" state from.
     */
    fun onGrade(grade: VocabGrade) {
        val card = _deck.value?.queue?.getOrNull(_currentCardIndex.value) ?: return
        _currentCardIndex.value += 1
        _showAnswer.value = false
        viewModelScope.launch {
            gradeVocabCard(card.word.word, card.direction, grade)
        }
    }

    /**
     * A filter change takes effect immediately - persist it, then rebuild
     * the deck from scratch. The optimistic local update keeps the tapped
     * chip from flickering while the reload runs.
     */
    private fun persistAndRefresh(selection: VocabFilterSelection) {
        _filterSelection.value = selection
        viewModelScope.launch {
            setVocabFilterSelection(selection)
            refresh()
        }
    }
}

private fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value

/**
 * The browse list's ordering. Each mode defines its *unreversed* direction -
 * A-Z for alphabetical, newest-first for both timestamps - and [reversed]
 * simply flips whichever of the three was computed.
 *
 * A never-studied word has no timestamp at all; it sorts as the oldest
 * possible value, so under LAST_STUDIED those words land last unreversed,
 * matching how the data layer treats "never reviewed".
 */
private fun sortWordList(
    items: List<VocabWordListItem>,
    order: VocabWordSortOrder,
    reversed: Boolean,
): List<VocabWordListItem> {
    val sorted = when (order) {
        VocabWordSortOrder.ALPHABETICAL -> items.sortedBy { it.word.word.lowercase() }
        VocabWordSortOrder.LAST_ADDED -> items.sortedByDescending { it.word.createTime }
        VocabWordSortOrder.LAST_STUDIED ->
            items.sortedByDescending { it.lastStudiedEpochSeconds ?: Long.MIN_VALUE }
    }
    return if (reversed) sorted.reversed() else sorted
}
