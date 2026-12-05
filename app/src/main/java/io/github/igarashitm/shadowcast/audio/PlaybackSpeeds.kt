package io.github.igarashitm.shadowcast.audio

/**
 * The player's speeds, slowest first: slower for shadowing, normal to check. The speed button
 * goes to the next one and wraps around; a speed not in the list (set elsewhere, or from an older
 * version) goes to the slowest.
 */
object PlaybackSpeeds {
    val ALL = listOf(0.75f, 0.85f, 1.0f)

    fun next(speed: Float): Float = ALL[(ALL.indexOf(speed) + 1).mod(ALL.size)]
}
