package io.github.woxakv.koreadercompanion.domain.model

/**
 * One row of the browsable word list - every filtered word, as opposed to
 * [VocabCard], which is one side of one word in today's study queue.
 *
 * [definition] is resolved once here so the language filter and the detail
 * screen can both read it without a second dictionary lookup, even though
 * the list row itself shows only the word and its book.
 */
data class VocabWordListItem(
    val word: VocabWord,
    val definition: VocabDefinition?,
    /**
     * The most recent grading across *both* card directions, in unix
     * seconds, or `null` when neither direction has ever been reviewed.
     */
    val lastStudiedEpochSeconds: Long?,
)
