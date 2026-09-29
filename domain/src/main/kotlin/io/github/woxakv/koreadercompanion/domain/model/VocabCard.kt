package io.github.woxakv.koreadercompanion.domain.model

data class VocabCard(
    val word: VocabWord,
    val direction: VocabCardDirection,
    val definition: VocabDefinition?,
    val state: VocabCardState,
)
