package io.github.woxakv.koreadercompanion.domain.model

/**
 * A literal, explicit filter: only the listed books/languages are shown, and
 * an empty set on either field means "show nothing on that axis" - ordinary
 * checkbox semantics, not "show all". "Never configured" is a null
 * `VocabFilterSelection`, and is the only state meaning "show everything".
 */
data class VocabFilterSelection(
    val selectedBookIds: Set<Long>,
    val selectedLanguages: Set<String>,
)
