package app.gamenative.service

import app.gamenative.statsgen.StatType
import app.gamenative.statsgen.VdfParser
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.handlers.steamuserstats.callback.UserStatsCallback
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * Steam achievements of a game GameNative doesn't run, such as a native port on the device.
 *
 * The port's launcher keeps the unlocks in [UNLOCKS] in the directory it also uses for
 * [SteamService.ACTION_EXTERNAL_CLOUD_SYNC], one per line: the achievement's name on Steam, a space, and the unix
 * time it was unlocked. [ACTION] (with [SteamService.EXTRA_APP_ID] and [SteamService.EXTRA_CLOUD_DIR]) unlocks on
 * Steam those it doesn't have yet. Without the file, or with an empty one, nothing is changed and Steam is only asked.
 * The outcome goes to [RESULT]. Root only, as SteamService isn't exported.
 */
object ExternalAchievements {
    const val ACTION = "app.gamenative.action.EXTERNAL_ACHIEVEMENTS"

    const val UNLOCKS = ".achievements"

    /**
     * First line: OK, Offline (no Steam logon in time) or Failed, then how many were unlocked now and how many names
     * Steam doesn't know. After OK the names of all achievements unlocked on Steam follow, one per line.
     */
    const val RESULT = ".achievements-result"

    const val OFFLINE = "Offline 0 0"
    const val FAILED = "Failed 0 0"

    /** Name to unlock time; a line without a time counts as unlocked before any reset on Steam. */
    internal fun readUnlocks(file: File): Map<String, Long> {
        if (!file.isFile) return emptyMap()
        val unlocks = linkedMapOf<String, Long>()
        for (line in file.readLines()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts[0].isEmpty()) continue
            unlocks[parts[0]] = maxOf(parts.getOrNull(1)?.toLongOrNull() ?: 0L, unlocks[parts[0]] ?: 0L)
        }
        return unlocks
    }

    /** Where Steam keeps each achievement of the [schema]: the stat with its block of bits, and the bit. */
    @Suppress("UNCHECKED_CAST")
    internal fun blockBits(schema: ByteArray): Map<String, Pair<Int, Int>> {
        val result = mutableMapOf<String, Pair<Int, Int>>()
        for (app in VdfParser().binaryLoads(schema).values) {
            val stats = (app as? Map<String, Any>)?.get("stats") as? Map<String, Any> ?: continue
            for ((statId, data) in stats) {
                val stat = data as? Map<String, Any> ?: continue
                val type = stat["type"]?.toString()
                if (type != StatType.STAT_TYPE_BITS && type != StatType.ACHIEVEMENTS) continue
                for ((bit, entry) in stat["bits"] as? Map<String, Any> ?: continue) {
                    val name = (entry as? Map<String, Any>)?.get("name")?.toString()
                    if (name.isNullOrEmpty()) continue
                    result[name] = Pair(statId.toIntOrNull() ?: continue, bit.toIntOrNull() ?: continue)
                }
            }
        }
        return result
    }

    /** The names whose bit is set now. Not the unlock times: those survive a reset. */
    internal fun unlockedOnSteam(userStats: UserStatsCallback, blockBits: Map<String, Pair<Int, Int>>): Set<String> {
        val live = userStats.stats.associate { it.statId to it.statValue }
        return blockBits.filterValues { (block, bit) -> ((live[block] ?: 0) and (1 shl bit)) != 0 }.keys
    }

    /** Unlocks on Steam what [dir] lists and Steam lacks, and returns the lines of [RESULT]. */
    suspend fun sync(appId: Int, dir: File, logonWaitMs: Long = SteamService.EXTERNAL_LOGON_WAIT_MS): List<String> {
        if (!SteamService.awaitLogon(logonWaitMs)) {
            Timber.w("Achievements of external game %d: no Steam logon in %d ms", appId, logonWaitMs)
            return listOf(OFFLINE)
        }
        val before = userStats(appId) ?: return listOf(FAILED)
        val blockBits = blockBits(before.schema.toByteArray())
        val had = unlockedOnSteam(before, blockBits)
        val resets = SteamService.achievementResetTimes(before, blockBits)

        val wanted = readUnlocks(File(dir, UNLOCKS))
        val unknown = wanted.keys - blockBits.keys
        val new = wanted.filter { (name, time) ->
            name in blockBits && name !in had && !SteamService.isPreResetUnlock(time, resets[name])
        }
        var now = had
        if (new.isNotEmpty()) {
            Timber.i("Achievements of external game %d: unlocking %s", appId, new.keys)
            if (!store(appId, dir, new, blockBits)) return listOf(FAILED)
            // Steam's answer, not ours: what it didn't take stays in the launcher's list
            now = userStats(appId)?.let { unlockedOnSteam(it, blockBits) } ?: return listOf(FAILED)
        }
        val sent = (now - had).count { it in new }
        Timber.i("Achievements of external game %d: %d unlocked, %d of %d on Steam", appId, sent, now.size, blockBits.size)
        return listOf("${if (sent == new.size) "OK" else "Failed"} $sent ${unknown.size}") + now.sorted()
    }

    private suspend fun userStats(appId: Int): UserStatsCallback? =
        SteamService.fetchUserStatsForApp(appId)?.takeIf { it.result == EResult.OK }

    /** Through the way the achievements of GameNative's own games take, which reads where they are kept from a file. */
    private suspend fun store(appId: Int, dir: File, new: Map<String, Long>, blockBits: Map<String, Pair<Int, Int>>): Boolean {
        val work = File(dir, ".achievements-work").apply { mkdirs() }
        try {
            val mapping = JSONObject()
            for ((name, place) in blockBits) mapping.put(name, JSONArray(listOf(place.first, place.second)))
            File(work, "achievement_name_to_block.json").writeText(mapping.toString())
            return SteamService.storeAchievementUnlocks(appId, work.path, new, File(work, "no-stats"))
                .onFailure { Timber.e(it, "Achievements of external game %d could not be stored", appId) }
                .isSuccess
        } finally {
            work.deleteRecursively()
        }
    }
}
