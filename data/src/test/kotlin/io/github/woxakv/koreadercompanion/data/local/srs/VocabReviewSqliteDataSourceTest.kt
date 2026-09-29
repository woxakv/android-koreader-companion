package io.github.woxakv.koreadercompanion.data.local.srs

import io.github.woxakv.koreadercompanion.core.coroutines.StandardDispatcherProvider
import io.github.woxakv.koreadercompanion.domain.model.VocabCardDirection
import io.github.woxakv.koreadercompanion.domain.model.VocabGrade
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Drives the real [VocabReviewDatabaseHelper] against Robolectric's
 * per-test app data directory, so the schema itself is exercised rather
 * than mocked. [RuntimeEnvironment.getApplication] is used instead of
 * `ApplicationProvider` so this module needs no extra test dependency.
 */
@RunWith(RobolectricTestRunner::class)
class VocabReviewSqliteDataSourceTest {

    private lateinit var helper: VocabReviewDatabaseHelper
    private lateinit var dataSource: VocabReviewSqliteDataSource

    @Before
    fun setUp() {
        helper = VocabReviewDatabaseHelper(RuntimeEnvironment.getApplication())
        dataSource = VocabReviewSqliteDataSource(helper, StandardDispatcherProvider())
    }

    @After
    fun tearDown() {
        helper.close()
        RuntimeEnvironment.getApplication().deleteDatabase(VocabReviewDatabaseHelper.DATABASE_NAME)
    }

    @Test
    fun `reports an unreviewed card as absent`() = runBlocking {
        assertNull(dataSource.getState(WORD, VocabCardDirection.WORD_TO_DEFINITION))
    }

    @Test
    fun `schedules a new card through GOOD, GOOD then AGAIN`() = runBlocking {
        val first = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.GOOD, NOW)
        assertEquals(1.0, first.intervalDays, EPSILON)
        assertEquals(2.5, first.easeFactor, EPSILON)
        assertEquals(1, first.reviewCount)
        assertEquals(0, first.lapseCount)
        assertEquals(NOW + 86_400L, first.dueAtEpochSeconds)

        // Previous interval 1.0 * ease 2.5 = 2.5 days.
        val second = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.GOOD, NOW)
        assertEquals(2.5, second.intervalDays, EPSILON)
        assertEquals(2.5, second.easeFactor, EPSILON)
        assertEquals(2, second.reviewCount)
        assertEquals(0, second.lapseCount)
        assertEquals(NOW + 216_000L, second.dueAtEpochSeconds)

        // A lapse resets the interval to the 1.0-day floor and docks 0.2 ease.
        val third = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.AGAIN, NOW)
        assertEquals(1.0, third.intervalDays, EPSILON)
        assertEquals(2.3, third.easeFactor, EPSILON)
        assertEquals(3, third.reviewCount)
        assertEquals(1, third.lapseCount)
        assertEquals(NOW + 86_400L, third.dueAtEpochSeconds)
    }

    @Test
    fun `persists the graded state so it reads back identically`() = runBlocking {
        val graded = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.GOOD, NOW)

        assertEquals(graded, dataSource.getState(WORD, DIRECTION))
    }

    @Test
    fun `gives a new card graded EASY a four day interval and unchanged ease`() = runBlocking {
        val state = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.EASY, NOW)

        assertEquals(4.0, state.intervalDays, EPSILON)
        assertEquals(2.5, state.easeFactor, EPSILON)
        assertEquals(NOW + 4 * 86_400L, state.dueAtEpochSeconds)
    }

    @Test
    fun `gives a new card graded HARD a one day interval and unchanged ease`() = runBlocking {
        val state = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.HARD, NOW)

        assertEquals(1.0, state.intervalDays, EPSILON)
        assertEquals(2.5, state.easeFactor, EPSILON)
    }

    @Test
    fun `grows a reviewed card by 1_2 and docks 0_15 ease on HARD`() = runBlocking {
        dataSource.applyGrade(WORD, DIRECTION, VocabGrade.GOOD, NOW)
        dataSource.applyGrade(WORD, DIRECTION, VocabGrade.GOOD, NOW) // interval 2.5

        val state = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.HARD, NOW)

        assertEquals(3.0, state.intervalDays, EPSILON)
        assertEquals(2.35, state.easeFactor, EPSILON)
    }

    @Test
    fun `grows a reviewed card by ease times 1_3 and adds 0_15 ease on EASY`() = runBlocking {
        dataSource.applyGrade(WORD, DIRECTION, VocabGrade.GOOD, NOW)
        dataSource.applyGrade(WORD, DIRECTION, VocabGrade.GOOD, NOW) // interval 2.5

        val state = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.EASY, NOW)

        // 2.5 * 2.5 * 1.3
        assertEquals(8.125, state.intervalDays, EPSILON)
        assertEquals(2.65, state.easeFactor, EPSILON)
    }

    @Test
    fun `never lets the ease factor fall below the 1_3 floor`() = runBlocking {
        var state = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.AGAIN, NOW)
        repeat(20) {
            state = dataSource.applyGrade(WORD, DIRECTION, VocabGrade.AGAIN, NOW)
        }

        assertEquals(1.3, state.easeFactor, EPSILON)
        assertEquals(21, state.lapseCount)
    }

    @Test
    fun `tracks the two directions of a word as independent cards`() = runBlocking {
        dataSource.applyGrade(WORD, VocabCardDirection.WORD_TO_DEFINITION, VocabGrade.GOOD, NOW)
        dataSource.applyGrade(WORD, VocabCardDirection.WORD_TO_DEFINITION, VocabGrade.GOOD, NOW)

        val reverse = dataSource.getState(WORD, VocabCardDirection.DEFINITION_TO_WORD)
        assertNull(reverse)

        val forward = dataSource.getState(WORD, VocabCardDirection.WORD_TO_DEFINITION)
        assertEquals(2.5, forward!!.intervalDays, EPSILON)
        assertEquals(VocabCardDirection.WORD_TO_DEFINITION, forward.direction)
    }

    @Test
    fun `returns only cards whose due date has arrived`() = runBlocking {
        // Due in 1 day.
        dataSource.applyGrade("due", DIRECTION, VocabGrade.GOOD, NOW)
        // Due in 4 days.
        dataSource.applyGrade("later", DIRECTION, VocabGrade.EASY, NOW)

        val due = dataSource.getDueStates(NOW + 2 * 86_400L)

        assertEquals(listOf("due"), due.map { it.word })
    }

    @Test
    fun `returns no due cards when nothing has been reviewed`() = runBlocking {
        assertTrue(dataSource.getDueStates(NOW).isEmpty())
    }

    private companion object {
        const val WORD = "Selbstverständlich"
        val DIRECTION = VocabCardDirection.WORD_TO_DEFINITION
        const val NOW = 1_700_000_000L
        const val EPSILON = 1e-9
    }
}
