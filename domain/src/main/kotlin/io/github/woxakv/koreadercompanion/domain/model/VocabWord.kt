package io.github.woxakv.koreadercompanion.domain.model

/**
 * One row from KOReader's own `vocabulary_builder.sqlite3`, joined to its
 * `title` table. `dueTime`/`reviewTime`/`createTime` are unix seconds
 * (KOReader's own unit), kept as Long rather than converted here -
 * conversion is a presentation concern.
 */
data class VocabWord(
    val word: String,
    /**
     * Filter by this, not [bookTitle] - the stable numeric id, not the
     * display string, since `title.name` is the only book identity
     * `vocabulary_builder.sqlite3` carries but its stability across
     * KOReader-side renames isn't guaranteed.
     */
    val titleId: Long?,
    val bookTitle: String?,
    val createTime: Long,
    val reviewTime: Long?,
    val dueTime: Long,
    val reviewCount: Int,
    val streakCount: Int,
    val prevContext: String?,
    val nextContext: String?,
)
