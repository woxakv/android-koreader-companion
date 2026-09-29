package io.github.woxakv.koreadercompanion.presentation.vocabulary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.woxakv.koreadercompanion.designsystem.components.FilterChipRow
import io.github.woxakv.koreadercompanion.designsystem.components.MultiSelectFilterChipRow
import io.github.woxakv.koreadercompanion.designsystem.theme.EinkColors
import io.github.woxakv.koreadercompanion.domain.model.VocabDeck
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterOptions
import io.github.woxakv.koreadercompanion.domain.model.VocabFilterSelection
import io.github.woxakv.koreadercompanion.domain.model.VocabWordListItem
import io.github.woxakv.koreadercompanion.domain.model.VocabWordSortOrder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabularyDeckScreen(
    deck: VocabDeck?,
    filterOptions: VocabFilterOptions,
    filterSelection: VocabFilterSelection,
    wordList: List<VocabWordListItem>,
    sortOrder: VocabWordSortOrder,
    sortReversed: Boolean,
    onBookFilterToggled: (Long) -> Unit,
    onLanguageFilterToggled: (String) -> Unit,
    onSelectAllBooks: () -> Unit,
    onDeselectAllBooks: () -> Unit,
    onSelectAllLanguages: () -> Unit,
    onDeselectAllLanguages: () -> Unit,
    onSortOrderChanged: (VocabWordSortOrder) -> Unit,
    onSortReversed: () -> Unit,
    onWordSelected: (Int) -> Unit,
    onStudy: () -> Unit,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The chip rows live in a sheet that is closed by default: with a real
    // library (16+ books) they used to push the Study button off-screen.
    var showFilters by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState()

    // A LazyColumn, not a scrolling Column: the word list below the header
    // is one row per logged word (100+ on a real library), and a plain
    // Column would compose every one of them eagerly.
    LazyColumn(modifier = modifier.fillMaxSize().padding(16.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Vocabulary",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Refresh",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable(onClick = onRefresh),
                )
            }
            Spacer(Modifier.height(16.dp))

            if (isLoading) {
                Text(
                    text = "Loading…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EinkColors.Outline,
                )
                Spacer(Modifier.height(8.dp))
            }

            Text(
                text = "${deck?.dueCount ?: 0} due · ${deck?.newCount ?: 0} new",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(16.dp))

            // Since the default state is now every book/language selected (not
            // empty - see VocabFilterSelection's doc), a raw selection-size count
            // would always show a badge, even when nothing is actually filtered
            // out. Only count an axis as "filtering" when it's a strict subset
            // of what's available.
            val isBooksFiltered = filterSelection.selectedBookIds.size < filterOptions.books.size
            val isLanguagesFiltered = filterSelection.selectedLanguages.size < filterOptions.languages.size
            val activeFilterCount = (if (isBooksFiltered) 1 else 0) + (if (isLanguagesFiltered) 1 else 0)
            OutlinedButton(onClick = { showFilters = true }, modifier = Modifier.fillMaxWidth()) {
                Text(if (activeFilterCount > 0) "Filters ($activeFilterCount)" else "Filters")
            }
            Spacer(Modifier.height(24.dp))

            val queueSize = deck?.queue?.size ?: 0
            if (queueSize > 0) {
                Button(onClick = onStudy, modifier = Modifier.fillMaxWidth()) {
                    Text("Study")
                }
            } else {
                // Two distinct nothing-to-do states: no vocabulary at all (also
                // what a failed read degrades to, per this screen's Stats-style
                // error convention) versus everything already scheduled ahead.
                Text(
                    text = if (filterOptions.books.isEmpty()) {
                        "No vocabulary logged yet"
                    } else {
                        "No cards due right now"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = EinkColors.Outline,
                )
            }
        }

        // The browsable list, which is deliberately not the study queue: every
        // word the filter lets through, whether or not it's due.
        if (wordList.isNotEmpty()) {
            item {
                Spacer(Modifier.height(24.dp))
                SortRow(
                    sortOrder = sortOrder,
                    sortReversed = sortReversed,
                    onSortOrderChanged = onSortOrderChanged,
                    onSortReversed = onSortReversed,
                )
                Spacer(Modifier.height(8.dp))
            }

            itemsIndexed(wordList) { index, item ->
                WordRow(item = item, onClick = { onWordSelected(index) })
            }
        }
    }

    if (showFilters) {
        ModalBottomSheet(onDismissRequest = { showFilters = false }, sheetState = sheetState) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (filterOptions.books.isNotEmpty()) {
                    Text("Books", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SelectAllRow(
                        onSelectAll = onSelectAllBooks,
                        onDeselectAll = onDeselectAllBooks,
                    )
                    Spacer(Modifier.height(8.dp))
                    MultiSelectFilterChipRow(
                        // The chip's identity is the stable numeric title id; the
                        // book's name is only ever its label.
                        options = filterOptions.books.map { it.titleId to it.name },
                        selected = filterSelection.selectedBookIds,
                        onToggle = onBookFilterToggled,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(24.dp))
                }

                if (filterOptions.languages.isNotEmpty()) {
                    if (filterOptions.books.isNotEmpty()) {
                        HorizontalDivider(color = EinkColors.Outline)
                        Spacer(Modifier.height(24.dp))
                    }
                    Text("Languages", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SelectAllRow(
                        onSelectAll = onSelectAllLanguages,
                        onDeselectAll = onDeselectAllLanguages,
                    )
                    Spacer(Modifier.height(8.dp))
                    MultiSelectFilterChipRow(
                        options = filterOptions.languages.map { it to it },
                        selected = filterSelection.selectedLanguages,
                        onToggle = onLanguageFilterToggled,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/**
 * A single-choice picker (exactly one order at a time, so the single-select
 * [FilterChipRow], not the multi-select one used for books/languages) plus a
 * reverse toggle - the toggle flips whichever order is chosen rather than
 * doubling the number of chips.
 */
@Composable
private fun SortRow(
    sortOrder: VocabWordSortOrder,
    sortReversed: Boolean,
    onSortOrderChanged: (VocabWordSortOrder) -> Unit,
    onSortReversed: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChipRow(
            options = listOf(
                VocabWordSortOrder.ALPHABETICAL to "A–Z",
                VocabWordSortOrder.LAST_ADDED to "Recent",
                VocabWordSortOrder.LAST_STUDIED to "Studied",
            ),
            selected = sortOrder,
            onSelected = onSortOrderChanged,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onSortReversed) {
            Icon(
                imageVector = Icons.Default.SwapVert,
                contentDescription = if (sortReversed) "Sort ascending" else "Sort descending",
            )
        }
    }
}

/**
 * One browsable word. The book is a subtitle rather than a second column:
 * titles are long and the Palma's screen is narrow, so a two-column row
 * would truncate both halves.
 */
@Composable
private fun WordRow(item: VocabWordListItem, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Text(
            // Same "[en] " convention as the study/detail screens, but shown
            // in a lighter color than the word itself here - this is a dense
            // list, and a full-weight bracketed prefix on every row would
            // compete with the word for attention more than it should.
            text = buildAnnotatedString {
                item.definition?.language?.let { language ->
                    withStyle(SpanStyle(color = EinkColors.Outline)) {
                        append("[$language] ")
                    }
                }
                append(item.word.word)
            },
            style = MaterialTheme.typography.titleMedium,
        )
        item.word.bookTitle?.let { bookTitle ->
            Text(
                text = bookTitle,
                style = MaterialTheme.typography.bodySmall,
                color = EinkColors.Outline,
            )
        }
    }
}

/**
 * Two distinct bulk actions: "Select All" writes the full current set of
 * available options (every chip highlights), "Deselect All" writes an empty
 * set (every chip un-highlights, and - correctly - zero cards show). See
 * VocabFilterSelection's doc: there's no more "empty means show everything"
 * special case, so these two are genuinely different states now, not two
 * labels for the same one.
 */
@Composable
private fun SelectAllRow(
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        OutlinedButton(onClick = onSelectAll) {
            Text("Select All")
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onDeselectAll) {
            Text("Deselect All")
        }
    }
}
