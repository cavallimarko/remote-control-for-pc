package app.remotecontrolforpc.input

import kotlin.math.roundToInt

/** Whole units ready to send: moves in 1/16 px, scrolls in wheel units (120 = one notch). */
data class Drained(val moveX: Int, val moveY: Int, val scrollH: Int, val scrollV: Int)

/**
 * Collects motion from the touch thread and hands it out in batches, keeping the fractional remainder
 * so slow movement is not lost to rounding. Thread-safe.
 */
class MotionAccumulator {
    private var mx = 0.0
    private var my = 0.0
    private var sh = 0.0
    private var sv = 0.0

    @Synchronized fun addMove(dxPx: Float, dyPx: Float) {
        mx += dxPx * SUBPIXEL
        my += dyPx * SUBPIXEL
    }

    @Synchronized fun addScroll(horizontal: Float, vertical: Float) {
        sh += horizontal
        sv += vertical
    }

    @Synchronized fun clear() {
        mx = 0.0; my = 0.0; sh = 0.0; sv = 0.0
    }

    @Synchronized fun drain(): Drained? {
        val ix = take(mx); mx -= ix
        val iy = take(my); my -= iy
        val ih = take(sh); sh -= ih
        val iv = take(sv); sv -= iv
        return if (ix == 0 && iy == 0 && ih == 0 && iv == 0) null else Drained(ix, iy, ih, iv)
    }

    /** Whole part that fits a signed 16-bit field; the rest stays in the accumulator. */
    private fun take(v: Double): Int = v.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

    private companion object {
        const val SUBPIXEL = 16.0
    }
}
