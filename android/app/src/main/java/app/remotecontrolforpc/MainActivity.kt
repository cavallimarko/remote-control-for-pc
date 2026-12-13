package app.remotecontrolforpc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import app.remotecontrolforpc.ui.RemoteControlForPcTheme
import app.remotecontrolforpc.ui.Root

class MainActivity : ComponentActivity() {
    private val graph get() = (application as RemoteControlForPcApp).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the system bars need light icons whatever the phone's own theme is.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            RemoteControlForPcTheme { Root(graph) }
        }
    }

    override fun onStart() {
        super.onStart()
        graph.retryIfFailed()
    }

    override fun onStop() {
        super.onStop()
        graph.client.releaseAll()          // never leave a key or button held on the PC when the app goes away
        graph.bluetooth.releaseAll()
    }
}
