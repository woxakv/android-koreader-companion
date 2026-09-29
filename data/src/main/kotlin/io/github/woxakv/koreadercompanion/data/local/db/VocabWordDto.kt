package io.github.woxakv.koreadercompanion.data.local.db

data class VocabWordDto(
    val word: String,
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
