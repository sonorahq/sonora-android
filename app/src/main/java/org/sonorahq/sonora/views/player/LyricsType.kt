package org.sonorahq.sonora.views.player

/** How large everything of the lyrics is, in sp for text and in dp for the rest. All of it follows from the size of the sung line. */
object LyricsType {
    /** The size of the sung line. */
    const val SIZE = 33f

    /** The share of it a line has before and after it is sung. */
    const val REST = 0.94f

    /** The space from one line to the next. */
    const val GAP = SIZE * 0.79f

    /** The voices behind a line, and the readings under both. */
    const val BACKING = SIZE * 0.66f
    const val READING = SIZE * 0.55f
    const val BACKING_READING = SIZE * 0.48f

    /** The row of dots in a long wait. */
    const val DOTS_WIDTH = SIZE * 2.76f
    const val DOTS_HEIGHT = SIZE * 1.24f

    /** Lyrics without times, and the space between their lines. */
    const val PLAIN = SIZE * 0.76f
    const val PLAIN_GAP = SIZE * 0.36f

    /** The light of the letters still to come in the line being sung. */
    const val UNSUNG = 0.42f
}
