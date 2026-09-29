package io.github.woxakv.koreadercompanion.domain.model

/**
 * [text] null means the word wasn't found in any installed StarDict
 * dictionary - a real, expected state, not an error.
 */
data class VocabDefinition(
    val text: String?,
    val language: String?,
    val dictionaryName: String?,
)
