package app.remotecontrolforpc.input

import app.remotecontrolforpc.protocol.MouseButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureEngineTest {
    private val events = mutableListOf<PadEvent>()
    private var settings = PadSettings()
    private val density = 2f
    private val engine = GestureEngine(density, { settings }) { events += it }

    private fun moves() = events.filterIsInstance<PadEvent.Move>()
    private fun scrolls() = events.filterIsInstance<PadEvent.Scroll>()

    @Test fun `quick tap is a left click`() {
        engine.onDown(1, 100f, 100f, 0)
        engine.onUp(1, 100)
        assertEquals(listOf<PadEvent>(PadEvent.Click(MouseButton.Left)), events)
    }

    @Test fun `long press without moving does nothing`() {
        engine.onDown(1, 100f, 100f, 0)
        engine.onUp(1, 600)
        assertTrue(events.isEmpty())
    }

    @Test fun `tap to click can be turned off`() {
        settings = settings.copy(tapToClick = false)
        engine.onDown(1, 100f, 100f, 0)
        engine.onUp(1, 80)
        assertTrue(events.isEmpty())
    }

    @Test fun `jitter inside the slop neither moves nor cancels the tap`() {
        engine.onDown(1, 100f, 100f, 0)
        engine.onMove(1, 103f, 102f, 20)           // 3.6 px = 1.8 dp, well under 8 dp
        engine.onUp(1, 90)
        assertTrue(moves().isEmpty())
        assertEquals(PadEvent.Click(MouseButton.Left), events.single())
    }

    @Test fun `dragging a finger moves the pointer in that direction`() {
        engine.onDown(1, 100f, 100f, 0)
        var x = 100f
        for (i in 1..10) { x += 20f; engine.onMove(1, x, 100f, i * 16L) }
        engine.onUp(1, 200)
        assertTrue(moves().isNotEmpty())
        assertTrue(moves().all { it.dxPx > 0f && it.dyPx == 0f })
        assertTrue(events.none { it is PadEvent.Click })        // it was a swipe, not a tap
    }

    @Test fun `faster movement travels further than slow movement for the same finger distance`() {
        val slowEngine = mutableListOf<PadEvent>()
        val fastEngine = mutableListOf<PadEvent>()
        val a = GestureEngine(density, { settings }) { slowEngine += it }
        val b = GestureEngine(density, { settings }) { fastEngine += it }
        a.onDown(1, 0f, 0f, 0); a.onMove(1, 100f, 0f, 1000); a.onMove(1, 140f, 0f, 2000)     // 40 px over 1000 ms
        b.onDown(1, 0f, 0f, 0); b.onMove(1, 100f, 0f, 1000); b.onMove(1, 140f, 0f, 1010)     // 40 px over 10 ms
        val slow = slowEngine.filterIsInstance<PadEvent.Move>().last().dxPx
        val fast = fastEngine.filterIsInstance<PadEvent.Move>().last().dxPx
        assertTrue("fast=$fast slow=$slow", fast > slow * 1.5f)
    }

    @Test fun `acceleration zero means constant gain`() {
        val s = PadSettings(acceleration = 0f, sensitivity = 2f)
        assertEquals(Pointer.gain(0.01f, s), Pointer.gain(3f, s), 0.0001f)
        assertEquals(2f, Pointer.gain(1f, s), 0.0001f)
    }

    @Test fun `two finger tap is a right click and three finger tap is a middle click`() {
        engine.onDown(1, 100f, 100f, 0); engine.onDown(2, 200f, 100f, 10)
        engine.onUp(1, 100); engine.onUp(2, 110)
        engine.onDown(1, 100f, 100f, 1000); engine.onDown(2, 200f, 100f, 1005); engine.onDown(3, 300f, 100f, 1010)
        engine.onUp(1, 1100); engine.onUp(2, 1105); engine.onUp(3, 1110)
        assertEquals(listOf<PadEvent>(PadEvent.Click(MouseButton.Right), PadEvent.Click(MouseButton.Middle)), events)
    }

    @Test fun `two finger drag scrolls and natural scrolling follows the fingers`() {
        engine.onDown(1, 100f, 100f, 0); engine.onDown(2, 200f, 100f, 0)
        var y = 100f
        for (i in 1..10) { y += 20f; engine.onMove(1, 100f, y, i * 16L); engine.onMove(2, 200f, y, i * 16L) }
        engine.onUp(1, 300); engine.onUp(2, 300)
        assertTrue(scrolls().isNotEmpty())
        assertTrue("natural: fingers down scroll up", scrolls().sumOf { it.vertical.toDouble() } > 0)
        assertTrue(events.none { it is PadEvent.Click || it is PadEvent.Move })
    }

    @Test fun `traditional scrolling reverses the direction`() {
        settings = settings.copy(naturalScroll = false)
        engine.onDown(1, 100f, 100f, 0); engine.onDown(2, 200f, 100f, 0)
        var y = 100f
        for (i in 1..10) { y += 20f; engine.onMove(1, 100f, y, i * 16L); engine.onMove(2, 200f, y, i * 16L) }
        assertTrue(scrolls().sumOf { it.vertical.toDouble() } < 0)
    }

    @Test fun `about one notch of scroll per 40 dp of two-finger travel`() {
        engine.onDown(1, 0f, 0f, 0); engine.onDown(2, 100f, 0f, 0)
        var y = 0f
        for (i in 1..16) { y += 5f; engine.onMove(1, 0f, y, i * 16L); engine.onMove(2, 100f, y, i * 16L) }   // 80 px = 40 dp
        val total = scrolls().sumOf { it.vertical.toDouble() }
        // The first 8 dp are the slop and are not scrolled, so slightly under a full notch (120 units).
        assertTrue("total=$total", total in 70.0..120.0)
    }

    @Test fun `tap then touch and drag holds the left button`() {
        engine.onDown(1, 100f, 100f, 0); engine.onUp(1, 80)                  // click
        engine.onDown(1, 100f, 100f, 200)                                     // within 300 ms
        engine.onMove(1, 110f, 100f, 216)
        engine.onUp(1, 400)
        assertEquals(PadEvent.Click(MouseButton.Left), events[0])
        assertEquals(PadEvent.Down(MouseButton.Left), events[1])
        assertTrue(events[2] is PadEvent.Move)                                // drag moves immediately, no slop
        assertEquals(PadEvent.Up(MouseButton.Left), events.last())
    }

    @Test fun `tap then a late touch is not a drag`() {
        engine.onDown(1, 100f, 100f, 0); engine.onUp(1, 80)
        engine.onDown(1, 100f, 100f, 600)
        assertTrue(events.none { it is PadEvent.Down })
    }

    @Test fun `tap then quick tap makes two clicks worth of events a double click`() {
        engine.onDown(1, 100f, 100f, 0); engine.onUp(1, 80)
        engine.onDown(1, 100f, 100f, 200); engine.onUp(1, 260)
        assertEquals(
            listOf(PadEvent.Click(MouseButton.Left), PadEvent.Down(MouseButton.Left), PadEvent.Up(MouseButton.Left)),
            events,
        )
    }

    @Test fun `cancel while dragging releases the button`() {
        engine.onDown(1, 100f, 100f, 0); engine.onUp(1, 80)
        engine.onDown(1, 100f, 100f, 200)
        engine.cancel()
        assertEquals(PadEvent.Up(MouseButton.Left), events.last())
        assertEquals(0, engine.activePointerCount)
    }

    @Test fun `lifting one finger after a scroll does not start moving the pointer`() {
        engine.onDown(1, 100f, 100f, 0); engine.onDown(2, 200f, 100f, 0)
        var y = 100f
        for (i in 1..5) { y += 20f; engine.onMove(1, 100f, y, i * 16L); engine.onMove(2, 200f, y, i * 16L) }
        engine.onUp(2, 200)
        engine.onMove(1, 100f, y + 40f, 216)
        assertTrue(moves().isEmpty())
    }
}
