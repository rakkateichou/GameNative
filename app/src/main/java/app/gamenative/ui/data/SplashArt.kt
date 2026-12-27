package app.gamenative.ui.data

/** What the booting splash shows of a game. The pictures are tried in order until one loads. */
data class SplashArt(
    val name: String = "",
    val heroes: List<String> = emptyList(),
    val logos: List<String> = emptyList(),
    /** Whether the logo is known to need the light ground; black logos are recognised without it. */
    val lightGround: Boolean = false,
) {
    companion object {
        /**
         * Steam games whose logo is dark letters with a thin white outline. On black only the outline is left, but
         * measured by its pixels such a logo looks like one that reads well there: STEINS;GATE, Catherine Classic.
         */
        val OUTLINED_LOGOS = setOf(412830, 893180)
    }
}
