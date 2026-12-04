package app.gamenative.utils

import com.winlator.container.Container
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner

/** The fps_limit the lsfg-vk config gets at launch, which the game's first frame is paced by. */
@RunWith(RobolectricTestRunner::class)
class LsfgLaunchFpsLimitTest {

    private fun container(vararg extras: Pair<String, String>): Container {
        val map = mapOf(*extras)
        val container = mock<Container>()
        whenever(container.getExtra(any(), any())).thenAnswer { invocation ->
            map[invocation.getArgument(0)] ?: invocation.getArgument(1)
        }
        return container
    }

    @Test
    fun `always launches a frame-generating game capped at half the refresh rate`() {
        val c = container(LsfgVkManager.EXTRA_HALF_REFRESH_CAP to "always")
        assertEquals(30, LsfgVkManager.launchFpsLimit(c, generating = true, refreshHz = 60))
        // The session's unsaved "on at 60" never reached the layer, so a 120 Hz panel gets its half too.
        assertEquals(60, LsfgVkManager.launchFpsLimit(c, generating = true, refreshHz = 120))
        // A limiter left at the refresh rate limits nothing LSFG shows.
        val atRefresh = container(
            LsfgVkManager.EXTRA_HALF_REFRESH_CAP to "always",
            "fpsLimiterEnabled" to "true",
            "fpsLimiterTarget" to "60",
        )
        assertEquals(30, LsfgVkManager.launchFpsLimit(atRefresh, generating = true, refreshHz = 60))
    }

    @Test
    fun `without frame generation or a known refresh rate the user's limiter stays`() {
        val c = container(LsfgVkManager.EXTRA_HALF_REFRESH_CAP to "always")
        assertEquals(0, LsfgVkManager.launchFpsLimit(c, generating = false, refreshHz = 60))
        assertEquals(0, LsfgVkManager.launchFpsLimit(c, generating = true, refreshHz = 0))
    }

    @Test
    fun `a user limiter below the refresh rate wins`() {
        val c = container(
            LsfgVkManager.EXTRA_HALF_REFRESH_CAP to "always",
            "fpsLimiterEnabled" to "true",
            "fpsLimiterTarget" to "45",
        )
        assertEquals(45, LsfgVkManager.launchFpsLimit(c, generating = true, refreshHz = 60))
        // Off is not a limit: the cap stands in.
        val off = container(
            LsfgVkManager.EXTRA_HALF_REFRESH_CAP to "always",
            "fpsLimiterEnabled" to "false",
            "fpsLimiterTarget" to "45",
        )
        assertEquals(30, LsfgVkManager.launchFpsLimit(off, generating = true, refreshHz = 60))
    }

    @Test
    fun `auto and off launch with the user's limiter as before`() {
        for (mode in listOf("auto", "off", "")) {
            val uncapped = container(LsfgVkManager.EXTRA_HALF_REFRESH_CAP to mode)
            assertEquals(mode, 0, LsfgVkManager.launchFpsLimit(uncapped, generating = true, refreshHz = 60))
            val manual = container(
                LsfgVkManager.EXTRA_HALF_REFRESH_CAP to mode,
                "fpsLimiterEnabled" to "true",
                "fpsLimiterTarget" to "30",
            )
            assertEquals(mode, 30, LsfgVkManager.launchFpsLimit(manual, generating = true, refreshHz = 60))
        }
    }
}
