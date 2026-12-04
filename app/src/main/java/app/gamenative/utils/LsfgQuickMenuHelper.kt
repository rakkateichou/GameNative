package app.gamenative.utils

import app.gamenative.powercontrol.PowerManager
import app.gamenative.powercontrol.metrics.lsfgFrameSampleStride
import com.winlator.container.Container
import java.util.Locale
import java.util.concurrent.Executors

/** Helpers for Quick Menu LSFG state persistence and runtime hot-reload. */
object LsfgQuickMenuHelper {
    data class Settings(
        val multiplier: Int,
        val flowScale: Float,
        val performanceMode: Boolean,
    )

    fun isAvailable(container: Container): Boolean =
        LsfgVkManager.isSupported(container) && LsfgVkManager.isArmed(container)

    fun readSettings(container: Container): Settings = Settings(
        multiplier = LsfgVkManager.multiplier(container),
        flowScale = LsfgVkManager.flowScale(container),
        performanceMode = LsfgVkManager.performanceMode(container),
    )

    private val applyExecutor =
        Executors.newSingleThreadExecutor { r -> Thread(r, "lsfg-apply").apply { isDaemon = true } }

    fun presentMode(container: Container): String = LsfgVkManager.presentMode(container)

    /** Hot-apply an adaptive-cap step without persisting it: the user's saved
     *  limiter target survives interrupted sessions. */
    fun applyLiveFpsCap(container: Container, capFps: Int) {
        applyExecutor.execute {
            val settings = readSettings(container)
            LsfgVkManager.updateConfigAtRuntime(
                container,
                settings.multiplier >= 2,
                if (settings.multiplier >= 2) settings.multiplier else 2,
                settings.flowScale,
                settings.performanceMode,
                fpsLimitOverride = capFps.coerceAtLeast(0),
            )
        }
    }

    /**
     * The half-refresh cap in force in the running X11 session in fps, 0 for none ([LsfgHalfRefreshCap]). Every
     * runtime write of the layer's config carries it as fps_limit instead of the user's limiter, so a settings change
     * from the quick menu (multiplier, backend, present mode) doesn't drop it. The session screen sets it whenever it
     * works out the limit in force, first when the session starts.
     */
    @Volatile
    var halfRefreshCapFps: Int = 0

    /**
     * Hot-apply [halfRefreshCapFps] to the layer's fps_limit (0 = back to the user's limiter). A change of fps_limit
     * alone is applied in place, without recreating the game's swapchain; unlike [applySettings] this leaves the
     * renderer's frame-generation pipeline alone, so it can run whenever the automatic mode decides. Synchronous,
     * like [applySettings]: queued, it could land after a newer write and leave a stale limit.
     */
    fun applyHalfRefreshCap(container: Container) {
        val settings = readSettings(container)
        val multiplier = sanitizeMultiplier(settings.multiplier)
        val enabled = LsfgVkManager.isArmed(container) && multiplier >= 2
        LsfgVkManager.updateConfigAtRuntime(
            container,
            enabled,
            if (enabled) multiplier else 2,
            sanitizeFlowScale(settings.flowScale),
            settings.performanceMode,
            fpsLimitOverride = halfRefreshCapFps.takeIf { it > 0 },
        )
    }

    /** Persist the half-refresh cap mode. */
    fun persistHalfRefreshMode(container: Container, mode: LsfgHalfRefreshMode) {
        container.putExtra(LsfgVkManager.EXTRA_HALF_REFRESH_CAP, mode.extraValue)
        container.saveData()
    }

    /** Persist the backend and hot-apply it. */
    fun applyBackend(container: Container, backend: String, isX11Display: Boolean) {
        applyExecutor.execute {
            container.putExtra(LsfgVkManager.EXTRA_BACKEND, backend)
            container.saveData()
            val settings = readSettings(container)
            // Whether generated frames reach the frame ring depends on the backend (see lsfgFrameSampleStride).
            PowerManager.frameSampleStride = lsfgFrameSampleStride(
                generating = isAvailable(container),
                multiplier = settings.multiplier,
                generatedFramesInRing = !isX11Display || !LsfgVkManager.isNativeBackend(container),
            )
            applySettings(container, settings, isX11Display)
        }
    }

    /** Persist the present mode and hot-apply it. */
    fun applyPresentMode(container: Container, mode: String, isX11Display: Boolean) {
        applyExecutor.execute {
            container.putExtra(LsfgVkManager.EXTRA_PRESENT_MODE, mode)
            container.saveData()
            applySettings(container, readSettings(container), isX11Display)
        }
    }

    fun sanitizeMultiplier(multiplier: Int): Int =
        if (multiplier < 2) 0 else multiplier.coerceIn(2, 4)

    fun sanitizeFlowScale(flowScale: Float): Float =
        flowScale.coerceIn(0.25f, 1.0f)

    fun applySettings(container: Container, settings: Settings, isX11Display: Boolean, fpsLimit: Int? = null) {
        val multiplier = sanitizeMultiplier(settings.multiplier)
        val flowScale = sanitizeFlowScale(settings.flowScale)

        container.putExtra(LsfgVkManager.EXTRA_MULTIPLIER, multiplier.toString())
        container.putExtra(LsfgVkManager.EXTRA_FLOW_SCALE, String.format(Locale.US, "%.2f", flowScale))
        container.putExtra(LsfgVkManager.EXTRA_PERFORMANCE_MODE, settings.performanceMode.toString())
        container.saveData()

        // The container's LSFG switch is the authority, not the multiplier. A
        // container whose switch is off keeps a stored multiplier (it is only
        // zeroed when the QuickMenu's own row turns generation off), so reading
        // the multiplier alone arms a session the user disabled. This path runs
        // at session start from the fps-limiter apply, which is how a title with
        // LSFG off still ended up with generation running in the presenter.
        val effectiveEnabled = LsfgVkManager.isArmed(container) && multiplier >= 2
        val effectiveMultiplier = if (effectiveEnabled) multiplier else 2

        if (isX11Display) {
            LsfgVkManager.updateConfigAtRuntime(
                container,
                effectiveEnabled,
                effectiveMultiplier,
                flowScale,
                settings.performanceMode,
                fpsLimitOverride = halfRefreshCapFps.takeIf { it > 0 },
            )
            LsfgVkManager.refreshNativeRuntime(container)
        } else {
            // A gamescope session has no renderer to push into: the presenter gets
            // the new settings through the daemon. Synchronous, because the session
            // screen sends them right before the daemon starts and the presenter opens
            // its session from whatever the daemon holds at the first present.
            val applied = Settings(effectiveMultiplier, flowScale, settings.performanceMode)
            // `effectiveEnabled` carries "off": the presenter cannot infer it from
            // the multiplier, which is clamped to 2 when disabled.
            LsfgVkManager.applyDrmRuntime(
                container,
                applied,
                effectiveEnabled,
                fpsLimit ?: LsfgVkManager.gamescopeFpsLimit(container),
            )
        }
    }

    /** Push the container's saved settings to the presenter, for a launch. */
    @JvmStatic
    fun applyDrmSettings(container: Container) {
        val settings = readSettings(container)
        // Same authority as `applySettings`: a stored multiplier does not mean
        // the user wants generation, so the switch decides.
        val enabled = LsfgVkManager.isArmed(container) && settings.multiplier >= 2
        LsfgVkManager.applyDrmRuntime(
            container,
            Settings(if (enabled) settings.multiplier else 2, settings.flowScale, settings.performanceMode),
            enabled,
            LsfgVkManager.gamescopeFpsLimit(container),
        )
    }
}
