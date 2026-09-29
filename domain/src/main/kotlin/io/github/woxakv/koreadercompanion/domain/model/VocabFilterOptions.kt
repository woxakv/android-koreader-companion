package io.github.woxakv.koreadercompanion.domain.model

/**
 * The available filter choices, derived from what vocabulary actually
 * exists - not a fixed list.
 */
data class VocabFilterOptions(
    val books: List<VocabBookOption>,
    val languages: List<String>,
)
