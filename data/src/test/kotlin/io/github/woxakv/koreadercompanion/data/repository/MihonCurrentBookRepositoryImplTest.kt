package io.github.woxakv.koreadercompanion.data.repository

import io.github.woxakv.koreadercompanion.core.result.Try
import io.github.woxakv.koreadercompanion.data.local.mihon.MihonBackupDataSource
import io.github.woxakv.koreadercompanion.data.local.mihon.MihonCbzCoverDataSource
import io.github.woxakv.koreadercompanion.data.local.mihon.MihonCoverDataSource
import io.github.woxakv.koreadercompanion.domain.error.KoreaderError
import io.github.woxakv.koreadercompanion.domain.error.isSetupIssue
import io.github.woxakv.koreadercompanion.domain.repository.StorageAccessRepository
import io.github.woxakv.koreadercompanion.domain.repository.StorageTarget
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonCurrentBookRepositoryImplTest {

    private val treeUriString = "content://tree/mihon"

    private val storageAccessRepository = mockk<StorageAccessRepository> {
        coEvery { grantedTreeUriString(StorageTarget.MIHON) } returns treeUriString
    }
    private val mihonBackupDataSource = mockk<MihonBackupDataSource>()
    private val mihonCoverDataSource = mockk<MihonCoverDataSource>()
    private val mihonCbzCoverDataSource = mockk<MihonCbzCoverDataSource>()

    private val repository = MihonCurrentBookRepositoryImpl(
        storageAccessRepository,
        mihonBackupDataSource,
        mihonCoverDataSource,
        mihonCbzCoverDataSource,
    )

    // Reproduces the on-device bug: readLatestBackup throwing (a transient SAF
    // hiccup, an incomplete GZIP read racing Mihon's own autobackup write, a
    // ProtoBuf decode failure) used to propagate uncaught all the way to the
    // widget's own outer runCatching, which swallowed it to null and fell back
    // to the generic "Open KOReader Companion to set up" text even though the
    // folder was genuinely granted. It must now surface as a proper,
    // non-setup-issue Try.Failure instead.
    @Test
    fun `getCurrentBook returns a non-setup failure when readLatestBackup throws`() = runBlocking {
        coEvery { mihonBackupDataSource.readLatestBackup(treeUriString) } throws
            java.io.IOException("Unexpected end of ZLIB input stream")

        val result = repository.getCurrentBook()

        assertTrue(result is Try.Failure)
        val error = (result as Try.Failure).error
        assertTrue(error is KoreaderError.Unknown)
        assertFalse(error.isSetupIssue())
    }
}
