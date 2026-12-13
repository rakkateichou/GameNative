package app.gamenative.sync

import android.app.Application
import app.gamenative.PrefManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Retro Store's query can be what starts GameNative. Android publishes the provider before
 * PluviaApp.onCreate has initialised the preferences, so the provider has to do that itself: the first
 * query of a cold process used to fail with "lateinit property dataStore has not been initialized".
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SteamLibraryProviderTest {
    @Test
    fun `a query in a process whose app has not initialised preferences is answered`() {
        // Another test in this JVM may have initialised them: put them back to a cold process's state.
        PrefManager::class.java.getDeclaredField("dataStore").apply { isAccessible = true }.set(PrefManager, null)

        val provider = Robolectric.buildContentProvider(SteamLibraryProvider::class.java).create().get()

        provider.query(RetroStore.library, null, null, null, null).use { games ->
            // Nobody is signed in here, so the library is empty; the columns are still the contract's.
            assertEquals(listOf("appId", "name", "installed", "releaseYear"), games.columnNames.toList())
            assertEquals(0, games.count)
        }
    }
}
