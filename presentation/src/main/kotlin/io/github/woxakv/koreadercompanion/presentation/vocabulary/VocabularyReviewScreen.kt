package io.github.woxakv.koreadercompanion.presentation.vocabulary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.woxakv.koreadercompanion.designsystem.theme.EinkColors
import io.github.woxakv.koreadercompanion.domain.model.VocabCard
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabDefinition
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade

/** Shared with [VocabularyWordDetailScreen]: one wording for "nothing found". */
internal const val NO_DEFINITION = "No definition found"

/**
 * One flashcard, front-only until revealed. A null [card] means the queue
 * has been worked through (or was empty to begin with) - the same "nothing
 * more to review" state either way, so no separate session-complete screen.
 *
 * Nothing here uses color to signal anything: the four grade buttons are
 * told apart by their labels alone, per `EinkTheme`'s black/white rule.
 */
@Composable
fun VocabularyReviewScreen(
    card: VocabCard?,
    showAnswer: Boolean,
    dictionaryOptions: List<VocabDefinition>,
    dictionaryIndex: Int,
    onReveal: () -> Unit,
    onGrade: (VocabGrade) -> Unit,
    onPreviousDictionary: () -> Unit,
    onNextDictionary: () -> Unit,
    onWordShown: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val revealRequester = remember { BringIntoViewRequester() }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LaunchedEffect(showAnswer) {
            if (showAnswer) revealRequester.bringIntoView()
        }

        // What actually triggers the dictionary load: the very first card,
        // and every card reached by grading the one before it.
        LaunchedEffect(card?.word?.word) { card?.word?.word?.let(onWordShown) }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to deck",
                )
            }
            Spacer(Modifier.weight(1f))
        }

        if (card == null) {
            Text(
                text = "No cards due right now",
                style = MaterialTheme.typography.bodyMedium,
                color = EinkColors.Outline,
            )
            return@Column
        }

        val wordSide = card.word.word
        // Read from the cycling state, not from the card's own single
        // definition: this is what makes paging through dictionaries show a
        // different entry rather than just move a counter. Falls back to the
        // "not found" wording both before the lookup lands and when it finds
        // nothing.
        val definitionSide = dictionaryOptions.getOrNull(dictionaryIndex)?.text ?: NO_DEFINITION
        val isWordFirst = card.direction == VocabCardDirection.WORD_TO_DEFINITION

        Spacer(Modifier.height(24.dp))
        CardFace(text = if (isWordFirst) wordSide else definitionSide, isWord = isWordFirst, card = card)

        if (!showAnswer) {
            Spacer(Modifier.height(32.dp))
            Button(onClick = onReveal, modifier = Modifier.fillMaxWidth()) {
                Text("Show Answer")
            }
            return@Column
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider(
            modifier = Modifier.bringIntoViewRequester(revealRequester),
            color = EinkColors.Outline,
            thickness = 1.dp,
        )
        Spacer(Modifier.height(24.dp))

        DictionaryCycler(
            options = dictionaryOptions,
            index = dictionaryIndex,
            onPrevious = onPreviousDictionary,
            onNext = onNextDictionary,
        )
        Spacer(Modifier.height(8.dp))
        CardFace(text = if (isWordFirst) definitionSide else wordSide, isWord = !isWordFirst, card = card)

        // The sentence the word was looked up in, shown on the answer side
        // regardless of direction - useful context either way. KOReader's
        // prev_context/next_context are exactly the text before and after
        // the word, never including the word itself, so it has to be
        // spliced back in here - joining the two halves alone (as this used
        // to do) silently drops the one word the excerpt is supposed to be
        // about. Neither half is trimmed before concatenation: their own
        // leading/trailing whitespace is what puts the right spacing around
        // the word - only the final combined string's outer edges are
        // trimmed.
        val context = buildString {
            card.word.prevContext?.let { append(it) }
            append(card.word.word)
            card.word.nextContext?.let { append(it) }
        }.trim()
        if (context.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            card.word.bookTitle?.let { bookTitle ->
                Text(
                    text = bookTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = EinkColors.Outline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = context,
                style = MaterialTheme.typography.bodyMedium,
                color = EinkColors.Outline,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(32.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GradeButton("Again", VocabGrade.AGAIN, onGrade, Modifier.weight(1f))
            GradeButton("Hard", VocabGrade.HARD, onGrade, Modifier.weight(1f))
            GradeButton("Good", VocabGrade.GOOD, onGrade, Modifier.weight(1f))
            GradeButton("Easy", VocabGrade.EASY, onGrade, Modifier.weight(1f))
        }
    }
}

/**
 * The word side gets `headlineMedium` (one short token, meant to be read at
 * a glance across a room); the definition side gets `bodyLarge`, since a
 * StarDict entry can run to several lines and would wrap badly at headline
 * size on a Palma-width screen.
 *
 * The definition side is also the only one truncated - see [TruncatableText],
 * which owns that clamp-and-toggle behaviour and is shared with
 * [VocabularyWordDetailScreen]; [card] is passed to it purely as a remember
 * key, so a new card starts collapsed again.
 */
@Composable
private fun CardFace(text: String, isWord: Boolean, card: VocabCard, modifier: Modifier = Modifier) {
    // The language is a property of the word itself (inferred from whichever
    // installed dictionary answered), not of which side happens to be
    // showing - so it's shown as a "[en] " prefix on both the word and the
    // definition face, not just one. Omitted entirely (no "[?]" placeholder)
    // when no definition was found anywhere, matching this app's usual
    // graceful-degradation convention rather than inventing a value.
    val displayText = card.definition?.language?.let { "[$it] $text" } ?: text

    if (isWord) {
        Text(
            text = displayText,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }

    TruncatableText(
        text = displayText,
        resetKey = card,
        style = MaterialTheme.typography.bodyLarge,
        modifier = modifier,
    )
}

@Composable
private fun GradeButton(
    label: String,
    grade: VocabGrade,
    onGrade: (VocabGrade) -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = { onGrade(grade) },
        modifier = modifier,
        // Four buttons share one row on a narrow e-ink screen, so the
        // default Material horizontal padding is trimmed right back to keep
        // "Again" from wrapping.
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall)
    }
}
