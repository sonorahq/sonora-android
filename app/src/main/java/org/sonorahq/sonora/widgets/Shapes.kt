package org.sonorahq.sonora.widgets

/** The least room a layout of a widget needs, in dp. */
interface Shape {
    val width: Int
    val height: Int
}

/** The layouts of the playing widget. Several of them are one layout for more or less room. */
enum class PlayingShape(override val width: Int, override val height: Int, val rows: Int = 0) : Shape {
    /** The name and the play button, without the explicit mark. */
    Chip(100, 50),

    /** A low row with the cover and the play button. */
    Strip(190, 50),

    /** The same with the buttons for the songs beside this one. */
    Bar(290, 50),

    /** The cover with the play button beside it, over the name. */
    Square(110, 120),

    /** A larger cover over the name, which has the play button beside it. */
    Poster(140, 150),

    /** A large cover over the name and all three buttons. */
    Tower(152, 230),

    /** The cover beside the name and all three buttons. */
    Wide(270, 124),

    /** The same with a larger cover. */
    Broad(330, 150),

    /** The cover, the name and the buttons over the songs played before. */
    Page1(270, page(1), 1),
    Page2(270, page(2), 2),
    Page3(270, page(3), 3),
    Page4(270, page(4), 4),
    Page5(270, page(5), 5),
    Page6(270, page(6), 6),
}

/**
 * The layouts of the widget with the quick picks. All of them scroll up and down through the same picks. The grids put as
 * many covers beside each other as fit, and one row of them always fits whole.
 */
enum class PicksShape(
    override val width: Int,
    override val height: Int,
    /** The least width of a cover with a name under it. Its layout has the same one. */
    val column: Int = 0,
) : Shape {
    /** Small covers alone. */
    Low(110, 50),

    /** Covers alone. */
    Tall(148, 72),

    /** Covers over their names, under the heading. */
    Shelf(200, 140, 48),

    /** The same with larger covers. */
    Broad(270, 168, 64),

    /** A list without the explicit marks and the play buttons. */
    Narrow(136, 156),
    List(250, 232),
}

/** The height of a page with so many rows. */
private fun page(rows: Int) = 152 + 52 * rows

/**
 * The shape for a widget of that size in dp: the nearest of those that fit, and the smallest where none does. Android 12
 * and later choose by the same rule from the size the widget has on screen. Older ones only have what the launcher says,
 * which may be nothing at all or a size no widget can have.
 */
fun <T : Shape> Collection<T>.fitting(width: Int, height: Int): T =
    filter { it.width <= width && it.height <= height }.minByOrNull { square(width - it.width) + square(height - it.height) }
        ?: minBy { it.width * it.height }

private fun square(side: Int): Long = side.toLong() * side
