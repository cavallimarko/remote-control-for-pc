package app.remotecontrolforpc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import android.view.HapticFeedbackConstants
import app.remotecontrolforpc.input.GestureEngine
import app.remotecontrolforpc.input.PadEvent
import app.remotecontrolforpc.input.PadSettings
import app.remotecontrolforpc.input.SwipeActions
import app.remotecontrolforpc.input.PcInput
import app.remotecontrolforpc.protocol.MouseButton

/** The touch surface. All gesture logic lives in [GestureEngine]; this only feeds it touches and forwards its results. */
@Composable
fun TouchPad(client: PcInput, settings: PadSettings, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val view = LocalView.current
    val current by rememberUpdatedState(settings)
    var touches by remember { mutableStateOf(emptyList<Offset>()) }

    val engine = remember(client, density) {
        GestureEngine(density, { current }) { event ->
            when (event) {
                is PadEvent.Move -> client.addMove(event.dxPx, event.dyPx)
                is PadEvent.Scroll -> client.addScroll(event.horizontal, event.vertical)
                is PadEvent.Click -> { client.click(event.button); tick(view, current) }
                is PadEvent.Down -> { client.button(event.button, true); tick(view, current) }
                is PadEvent.Up -> client.button(event.button, false)
                is PadEvent.Swipe -> { client.combo(SwipeActions.keysFor(event.direction)); tick(view, current) }
            }
        }
    }
    DisposableEffect(engine) { onDispose { engine.cancel() } }

    Column(modifier) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { engine.widthPx = it.width.toFloat() }
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2A1D33), Color(0xFF1C1323))))
                .pointerInput(engine) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            for (c in event.changes) {
                                val id = c.id.value
                                when {
                                    c.changedToDown() -> engine.onDown(id, c.position.x, c.position.y, c.uptimeMillis)
                                    c.changedToUp() -> engine.onUp(id, c.uptimeMillis)
                                    c.positionChanged() -> {
                                        // Android batches several samples per event; using them all keeps slow movement smooth.
                                        for (h in c.historical) engine.onMove(id, h.position.x, h.position.y, h.uptimeMillis)
                                        engine.onMove(id, c.position.x, c.position.y, c.uptimeMillis)
                                    }
                                }
                                c.consume()
                            }
                            touches = event.changes.filter { it.pressed }.map { it.position }
                        }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (settings.edgeScroll) {
                    val w = GestureEngine.EDGE_DP.dp.toPx()
                    drawRect(Color(0x14FFFFFF), topLeft = Offset(size.width - w, 0f), size = androidx.compose.ui.geometry.Size(w, size.height))
                }
                touches.forEach {
                    drawCircle(Color(0x33FF8FA3), radius = 42.dp.toPx(), center = it)
                    drawCircle(Color(0x99FF8FA3), radius = 42.dp.toPx(), center = it, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
            }
            Text(
                "Tap to click · two fingers or the right edge to scroll · three-finger swipes",
                Modifier.align(Alignment.BottomStart).padding(14.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (settings.showButtons) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                MouseButtonKey("Left", MouseButton.Left, client, Modifier.weight(1f))
                Box(Modifier.padding(4.dp))
                MouseButtonKey("Right", MouseButton.Right, client, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MouseButtonKey(label: String, button: MouseButton, client: PcInput, modifier: Modifier) {
    val view = LocalView.current
    Box(
        modifier
            .height(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(button) {
                detectTapGestures(onPress = {
                    client.button(button, true)
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    try { tryAwaitRelease() } finally { client.button(button, false) }
                })
            },
        contentAlignment = Alignment.Center,
    ) { Text(label) }
}

private fun tick(view: android.view.View, settings: PadSettings) {
    if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}
