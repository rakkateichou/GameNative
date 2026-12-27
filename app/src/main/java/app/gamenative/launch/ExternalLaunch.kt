package app.gamenative.launch

/**
 * One launch asked for by another app, from its request to the start of the boot. Its steps (the Steam sign-in, the
 * cloud save sync) can't be stopped half-way, so a launch the user backs out of runs its current step to the end and
 * then doesn't start the game.
 */
class ExternalLaunch(val appId: String) {
    @Volatile
    var abandoned = false
        private set

    fun abandon() {
        abandoned = true
    }
}
