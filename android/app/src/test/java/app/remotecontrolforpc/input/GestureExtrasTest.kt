package app.remotecontrolforpc.input

import app.remotecontrolforpc.protocol.MouseButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureExtrasTest {
    private val events = mutableListOf<PadEvent>()
    private var settings = PadSettings()
    private val density = 2f
    private val engine = GestureEngine(density, { settings }) { events += it }.also { it.widthPx = 1000f }   // edge strip: x >= 1000 - 36*2 = 928

    private fun swipeThreeFingers(dx: Float, dy: Float) {
        for (id in 1L..3L) engine.onDown(id, 300f + id * 80f, 500f, 0)
        for (step in 1..6) for (id in 1L..3L) engine.onMove(id, 300f + id * 80f + dx * step / 6, 500f + dy * step / 6, step * 16L)
        for (id in 1L..3L) engine.onUp(id, 150)
    }

    @Test fun `one finger dragged along the right edge scrolls and does not move the pointer`() {
        engine.onDown(1, 970f, 300f, 0)
        var y = 300f
        for (i in 1..10) { y += 20f; engine.onMove(1, 970f, y, i * 16L) }
        engine.onUp(1, 200)
        assertTrue(events.none { it is PadEvent.Move })
        val scrolls = events.filterIsInstance<PadEvent.Scroll>()
        assertTrue(scrolls.isNotEmpty())
        assertTrue(scrolls.all { it.horizontal == 0f && it.vertical > 0f })     // natural scrolling: fingers down, content follows
        assertTrue(events.none { it is PadEvent.Click })
    }

    @Test fun `edge scrolling respects the natural scrolling setting`() {
        settings = settings.copy(naturalScroll = false)
        engine.onDown(1, 970f, 300f, 0)
        for (i in 1..5) engine.onMove(1, 970f, 300f + i * 20f, i * 16L)
        assertTrue(events.filterIsInstance<PadEvent.Scroll>().all { it.vertical < 0f })
    }

    @Test fun `a tap on the edge strip is still a click`() {
        engine.onDown(1, 970f, 300f, 0)
        engine.onUp(1, 80)
        assertEquals(listOf<PadEvent>(PadEvent.Click(MouseButton.Left)), events)
    }

    @Test fun `edge scrolling can be turned off`() {
        settings = settings.copy(edgeScroll = false)
        engine.onDown(1, 970f, 300f, 0)
        for (i in 1..5) engine.onMove(1, 970f, 300f + i * 20f, i * 16L)
        assertTrue(events.none { it is PadEvent.Scroll })
        assertTrue(events.any { it is PadEvent.Move })
    }

    @Test fun `a finger starting outside the strip moves the pointer even if it drifts into it`() {
        engine.onDown(1, 500f, 300f, 0)
        for (i in 1..30) engine.onMove(1, 500f + i * 20f, 300f, i * 16L)       // ends at x = 1100, inside the strip
        assertTrue(events.none { it is PadEvent.Scroll })
        assertTrue(events.any { it is PadEvent.Move })
    }

    @Test fun `without a known width the edge strip is off`() {
        val e = mutableListOf<PadEvent>()
        val bare = GestureEngine(density, { settings }) { e += it }
        bare.onDown(1, 970f, 300f, 0)
        for (i in 1..5) bare.onMove(1, 970f, 300f + i * 20f, i * 16L)
        assertTrue(e.none { it is PadEvent.Scroll })
    }

    @Test fun `three finger swipes are reported once with the right direction`() {
        swipeThreeFingers(0f, -200f)
        assertEquals(listOf<PadEvent>(PadEvent.Swipe(SwipeDirection.Up)), events)
        events.clear(); swipeThreeFingers(0f, 200f)
        assertEquals(listOf<PadEvent>(PadEvent.Swipe(SwipeDirection.Down)), events)
        events.clear(); swipeThreeFingers(-200f, 20f)
        assertEquals(listOf<PadEvent>(PadEvent.Swipe(SwipeDirection.Left)), events)
        events.clear(); swipeThreeFingers(200f, -20f)
        assertEquals(listOf<PadEvent>(PadEvent.Swipe(SwipeDirection.Right)), events)
    }

    @Test fun `a short three finger movement is still a middle click and a swipe is not`() {
        for (id in 1L..3L) engine.onDown(id, 300f + id * 80f, 500f, 0)
        for (id in 1L..3L) engine.onUp(id, 90)
        assertEquals(listOf<PadEvent>(PadEvent.Click(MouseButton.Middle)), events)
        events.clear()
        swipeThreeFingers(0f, -200f)
        assertTrue(events.none { it is PadEvent.Click })
    }

    @Test fun `swipe directions map to the Windows shortcuts`() {
        assertEquals(listOf(Keys.Win, Keys.Tab), SwipeActions.keysFor(SwipeDirection.Up))
        assertEquals(listOf(Keys.Win, Keys.letter('d')!!), SwipeActions.keysFor(SwipeDirection.Down))
        assertEquals(listOf(Keys.Ctrl, Keys.Win, Keys.Left), SwipeActions.keysFor(SwipeDirection.Left))
        assertEquals(listOf(Keys.Ctrl, Keys.Win, Keys.Right), SwipeActions.keysFor(SwipeDirection.Right))
    }
}
