package io.github.woxakv.koreadercompanion.domain.model

/**
 * How the browsable word list is ordered. Sorting itself happens in the
 * presentation layer, over the already-resolved list, so changing the order
 * never re-triggers a dictionary lookup pass.
 */
enum class VocabWordSortOrder {
    ALPHABETICAL,
    LAST_ADDED,
    LAST_STUDIED,
}
