package dev.flacplayer.ui.screen

/** A fold or hinge crossing the window, in dp from the start (or top) of the content area. */
data class Fold(
    val vertical: Boolean,
    val start: Float,
    val end: Float,
    /** Half opened, or a hinge that splits the display. A flat crease does not. */
    val separating: Boolean,
)

/**
 * Where the screen and the wheel go. [split] is the size of the screen's pane and [gap] the space to
 * the wheel's pane, both only when a fold decides them.
 */
data class Placement(val sideBySide: Boolean, val split: Float? = null, val gap: Float = 16f)

/** Screen above the wheel on phones; side by side in landscape, on tablets and on unfolded foldables. */
fun placement(width: Float, height: Float, fold: Fold?): Placement {
    if (fold != null && fold.separating) {
        val length = if (fold.vertical) width else height
        // A fold near an edge leaves no room for one of the two, so ignore it.
        if (fold.start > length * 0.25f && fold.end < length * 0.75f) {
            // Nothing is drawn across the fold itself.
            return Placement(fold.vertical, fold.start, maxOf(fold.end - fold.start, 16f))
        }
    }
    return Placement(sideBySide = width > height || width >= 560f)
}
