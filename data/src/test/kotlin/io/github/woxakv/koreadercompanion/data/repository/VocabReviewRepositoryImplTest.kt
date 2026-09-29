package io.github.woxakv.koreadercompanion.data.repository

import io.github.woxakv.koreadercompanion.data.local.srs.VocabCardStateDto
import io.github.woxakv.koreadercompanion.data.local.srs.VocabReviewSqliteDataSource
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class VocabReviewRepositoryImplTest {

    private val dataSource = mockk<VocabReviewSqliteDataSource>()
    private val repository = VocabReviewRepositoryImpl(dataSource)

    private val dto = VocabCardStateDto(
        word = WORD,
        direction = DIRECTION,
        easeFactor = 2.35,
        intervalDays = 3.0,
        dueAtEpochSeconds = UPDATED_AT + 259_200L,
        reviewCount = 4,
        lapseCount = 1,
        updatedAtEpochSeconds = UPDATED_AT,
    )

    @Test
    fun `carries every stored field including the last-graded timestamp into the domain state`() = runBlocking {
        coEvery { dataSource.getState(WORD, DIRECTION) } returns dto

        val state = repository.getState(WORD, DIRECTION)!!

        assertEquals(WORD, state.word)
        assertEquals(DIRECTION, state.direction)
        assertEquals(2.35, state.easeFactor, EPSILON)
        assertEquals(3.0, state.intervalDays, EPSILON)
        assertEquals(dto.dueAtEpochSeconds, state.dueAtEpochSeconds)
        assertEquals(4, state.reviewCount)
        assertEquals(1, state.lapseCount)
        // A stored row always means "reviewed at least once".
        assertFalse(state.isNew)
        assertEquals(UPDATED_AT, state.updatedAtEpochSeconds)
    }

    @Test
    fun `reports a card with no stored row as never reviewed`() = runBlocking {
        coEvery { dataSource.getState(WORD, DIRECTION) } returns null

        assertNull(repository.getState(WORD, DIRECTION))
    }

    @Test
    fun `propagates the last-graded timestamp for due card states too`() = runBlocking {
        coEvery { dataSource.getDueStates(NOW) } returns listOf(dto)

        val states = repository.getDueCardStates(NOW)

        assertEquals(listOf(UPDATED_AT), states.map { it.updatedAtEpochSeconds })
    }

    private companion object {
        const val WORD = "Selbstverständlich"
        val DIRECTION = VocabCardDirection.WORD_TO_DEFINITION
        const val UPDATED_AT = 1_700_000_000L
        const val NOW = 1_700_050_000L
        const val EPSILON = 1e-9
    }
}
