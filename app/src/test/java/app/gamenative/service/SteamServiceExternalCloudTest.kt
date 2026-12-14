package app.gamenative.service

import app.gamenative.data.PostSyncInfo
import app.gamenative.enums.SaveLocation
import app.gamenative.enums.SyncResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SteamServiceExternalCloudTest {
    private val factorio = 427520
    private lateinit var data: File
    private lateinit var dir: File

    @Before
    fun setUp() {
        data = Files.createTempDirectory("gamenative-data").toFile()
        dir = File(data, "files/external-cloud/$factorio").apply { mkdirs() }
        mockkObject(SteamService.Companion)
    }

    @After
    fun tearDown() {
        unmockkObject(SteamService.Companion)
        data.deleteRecursively()
    }

    private fun synced(result: SyncResult, downloaded: Int = 0, uploaded: Int = 0) =
        CompletableDeferred(PostSyncInfo(result, filesDownloaded = downloaded, filesUploaded = uploaded))

    @Test
    fun `each cloud root is a folder of the launcher's directory`() = runTest {
        every { SteamService.isLoggedIn } returns true
        val prefixToPath = slot<(String) -> String>()
        coEvery {
            SteamService.forceSyncUserFiles(factorio, capture(prefixToPath), SaveLocation.None, any(), any())
        } returns synced(SyncResult.Success, downloaded = 2)

        val line = SteamService.syncExternalCloud(factorio, dir, SaveLocation.None)

        assertEquals("Success 2 0 0", line)
        val roaming = File(dir, "WinAppDataRoaming").path
        assertEquals(roaming, prefixToPath.captured("WinAppDataRoaming"))
        // the sync downloads to the root as the cloud spells it
        assertEquals(roaming, prefixToPath.captured("%WinAppDataRoaming%"))
        assertEquals(File(dir, "SteamUserData").path, prefixToPath.captured("%SteamUserBaseStorage%"))
    }

    @Test
    fun `a conflict is reported and the preferred side passed on`() = runTest {
        every { SteamService.isLoggedIn } returns true
        coEvery {
            SteamService.forceSyncUserFiles(factorio, any(), SaveLocation.None, any(), any())
        } returns synced(SyncResult.Conflict)
        coEvery {
            SteamService.forceSyncUserFiles(factorio, any(), SaveLocation.Remote, any(), any())
        } returns synced(SyncResult.Success, downloaded = 5)

        assertEquals("Conflict 0 0 0", SteamService.syncExternalCloud(factorio, dir, SaveLocation.None))
        assertEquals("Success 5 0 0", SteamService.syncExternalCloud(factorio, dir, SteamService.externalCloudPrefer("remote")))
    }

    @Test
    fun `without a Steam logon nothing is synced`() = runTest {
        every { SteamService.isLoggedIn } returns false

        val line = SteamService.syncExternalCloud(factorio, dir, SaveLocation.None, logonWaitMs = 1_000L)

        assertEquals("Offline 0 0 0", line)
        coVerify(exactly = 0) { SteamService.forceSyncUserFiles(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `the result is written whole`() {
        SteamService.writeExternalCloudResult(dir, "UpToDate 0 0 0")

        assertEquals("UpToDate 0 0 0\n", File(dir, SteamService.CLOUD_SYNC_RESULT).readText())
        assertEquals(listOf(SteamService.CLOUD_SYNC_RESULT), dir.list()!!.toList())
    }

    @Test
    fun `only a directory of GameNative's own data is synced`() {
        assertEquals(dir.canonicalFile, SteamService.externalCloudDir(data, dir.path))
        assertEquals(dir.canonicalFile, SteamService.externalCloudDir(data, "$data/files/../files/external-cloud/$factorio"))
        assertNull(SteamService.externalCloudDir(data, data.path))
        assertNull(SteamService.externalCloudDir(data, "$data/../elsewhere"))
        assertNull(SteamService.externalCloudDir(data, File(data, "missing").path))
        assertNull(SteamService.externalCloudDir(data, "/data/local/debian/home/factorio/factorio/saves"))
        assertNull(SteamService.externalCloudDir(data, null))
    }

    @Test
    fun `a conflict's winner is local, remote, or neither`() {
        assertEquals(SaveLocation.Local, SteamService.externalCloudPrefer("local"))
        assertEquals(SaveLocation.Remote, SteamService.externalCloudPrefer("Remote"))
        assertEquals(SaveLocation.None, SteamService.externalCloudPrefer(null))
        assertEquals(SaveLocation.None, SteamService.externalCloudPrefer("both"))
    }
}
