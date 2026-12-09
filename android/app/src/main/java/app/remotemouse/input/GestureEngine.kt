package app.remotemouse.input

import app.remotemouse.protocol.MouseButton
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class PadSettings(
    val sensitivity: Float = 1.4f,
    val acceleration: Float = 0.5f,
    val scrollSpeed: Float = 1.0f,
    val naturalScroll: Boolean = true,
    val tapToClick: Boolean = true,
    val showButtons: Boolean = false,
    val haptics: Boolean = true,
)

sealed interface PadEvent {
    /** Pointer movement in PC pixels. */
    data class Move(val dxPx: Float, val dyPx: Float) : PadEvent

    /** Scroll in wheel units (120 = one notch). Positive vertical scrolls up, positive horizontal scrolls right. */
    data class Scroll(val horizontal: Float, val vertical: Float) : PadEvent

    data class Click(val button: MouseButton) : PadEvent
    data class Down(val button: MouseButton) : PadEvent
    data class Up(val button: MouseButton) : PadEvent
}

object Pointer {
    /** How many PC pixels one dp of finger travel is worth before sensitivity and acceleration. */
    const val PX_PER_DP = 2.2f

    /** Wheel units per dp of two-finger travel (120 units, one notch, is about 40 dp). */
    const val WHEEL_PER_DP = 3f

    /** Speed in dp per millisecond. Slow movement stays close to 1:1 for precision; fast flicks cross the screen. */
    fun gain(speedDpPerMs: Float, s: PadSettings): Float =
        s.sensitivity * (1f + s.acceleration * 1.5f * min(speedDpPerMs, 4f))
}

/**
 * Turns raw touches into laptop-trackpad gestures:
 * one finger moves, a tap clicks, two fingers scroll, a two-finger tap right-clicks, a three-finger tap middle-clicks,
 * and a tap followed quickly by touch-and-drag holds the left button.
 *
 * Feed it pointer events with timestamps in milliseconds; it calls [emit] with results. Not thread-safe: use one thread.
 */
class GestureEngine(
    private val density: Float,
    private val settings: () -> PadSettings,
    private val emit: (PadEvent) -> Unit,
) {
    private class P(var x: Float, var y: Float, val startX: Float, val startY: Float, var lastT: Long)

    private val pointers = LinkedHashMap<Long, P>()
    private var gestureStart = 0L
    private var maxPointers = 0
    private var moved = false
    private var scrolled = false
    private var dragging = false
    private var lastTapUp = Long.MIN_VALUE / 2
    private var lastWasTap = false

    val activePointerCount: Int get() = pointers.size

    fun onDown(id: Long, x: Float, y: Float, t: Long) {
        if (pointers.isEmpty()) {
            gestureStart = t
            maxPointers = 0
            moved = false
            scrolled = false
            if (settings().tapToClick && lastWasTap && t - lastTapUp <= DOUBLE_TAP_MS) {
                dragging = true
                emit(PadEvent.Down(MouseButton.Left))
            }
        }
        pointers[id] = P(x, y, x, y, t)
        maxPointers = max(maxPointers, pointers.size)
    }

    fun onMove(id: Long, x: Float, y: Float, t: Long) {
        val p = pointers[id] ?: return
        val dx = x - p.x
        val dy = y - p.y
        val dt = max(1L, t - p.lastT)
        p.x = x; p.y = y; p.lastT = t
        val s = settings()

        when (pointers.size) {
            1 -> {
                if (maxPointers > 1) return                                   // a scroll just ended: wait for all fingers to lift
                if (!moved && !dragging) {
                    if (hypot(x - p.startX, y - p.startY) < SLOP_DP * density) return
                    moved = true
                }
                val speed = hypot(dx, dy) / density / dt
                val k = Pointer.gain(speed, s) * Pointer.PX_PER_DP / density
                emit(PadEvent.Move(dx * k, dy * k))
            }
            2 -> {
                if (!scrolled) {
                    val avgX = pointers.values.sumOf { (it.x - it.startX).toDouble() } / 2
                    val avgY = pointers.values.sumOf { (it.y - it.startY).toDouble() } / 2
                    if (hypot(avgX, avgY) < SLOP_DP * density) return
                    scrolled = true
                }
                // Each of the two pointers reports its own movement, so each contributes half of the average.
                val k = Pointer.WHEEL_PER_DP * s.scrollSpeed / density / 2f
                val vertical = if (s.naturalScroll) dy * k else -dy * k
                val horizontal = if (s.naturalScroll) -dx * k else dx * k
                emit(PadEvent.Scroll(horizontal, vertical))
            }
            else -> Unit                                                       // three-finger swipes are not used yet
        }
    }

    fun onUp(id: Long, t: Long) {
        if (pointers.remove(id) == null) return
        if (pointers.isNotEmpty()) return

        if (dragging) {
            dragging = false
            lastWasTap = false
            emit(PadEvent.Up(MouseButton.Left))
            return
        }

        val isTap = !moved && !scrolled && t - gestureStart <= TAP_MS && settings().tapToClick
        lastWasTap = false
        if (!isTap) return
        when (maxPointers) {
            1 -> { emit(PadEvent.Click(MouseButton.Left)); lastTapUp = t; lastWasTap = true }
            2 -> emit(PadEvent.Click(MouseButton.Right))
            else -> emit(PadEvent.Click(MouseButton.Middle))
        }
    }

    /** The system took the touches away (for example a notification pulled down): never leave the button held. */
    fun cancel() {
        if (dragging) emit(PadEvent.Up(MouseButton.Left))
        dragging = false
        lastWasTap = false
        pointers.clear()
    }

    companion object {
        const val TAP_MS = 220L
        const val DOUBLE_TAP_MS = 300L
        const val SLOP_DP = 8f
    }
}
