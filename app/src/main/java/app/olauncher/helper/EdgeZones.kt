package app.olauncher.helper

/**
 * Splits the home screen width into three zones for horizontal swipes:
 * a strip on each side (opens the swipe left/right app) and the centre (changes page).
 *
 * The strips start where the system back gesture area ends, so they follow the
 * phone's back gesture sensitivity setting.
 */
object EdgeZones {

    enum class Zone { LEFT_EDGE, CENTER, RIGHT_EDGE }

    fun classify(x: Float, width: Int, gestureInsetLeft: Int, gestureInsetRight: Int, stripPx: Int): Zone {
        if (width <= 0 || stripPx <= 0) return Zone.CENTER
        val leftLimit = gestureInsetLeft + stripPx
        val rightLimit = width - gestureInsetRight - stripPx
        // Strips wider than the screen: no centre left, split in half
        if (leftLimit >= rightLimit)
            return if (x < width / 2f) Zone.LEFT_EDGE else Zone.RIGHT_EDGE
        return when {
            x < leftLimit -> Zone.LEFT_EDGE
            x > rightLimit -> Zone.RIGHT_EDGE
            else -> Zone.CENTER
        }
    }

    /** Page to settle on after a drag ends. [velocityX] is in px/s, negative when moving left. */
    fun targetPage(
        currentPage: Int,
        scrollX: Int,
        pageWidth: Int,
        pageCount: Int,
        velocityX: Float,
        flingThreshold: Float,
    ): Int {
        if (pageCount <= 1 || pageWidth <= 0) return 0
        val target = when {
            velocityX <= -flingThreshold -> currentPage + 1
            velocityX >= flingThreshold -> currentPage - 1
            else -> Math.round(scrollX.toFloat() / pageWidth)
        }
        return target.coerceIn(0, pageCount - 1)
    }
}
