package io.github.woxakv.koreadercompanion.domain.model

/**
 * One review session's worth of cards: [queue] is already ordered the way
 * the quiz screen should work through it (due cards first, then new ones).
 * [dueCount] and [newCount] describe that same queue, for the "12 due, 5
 * new" header.
 */
data class VocabDeck(
    val dueCount: Int,
    val newCount: Int,
    val queue: List<VocabCard>,
)
