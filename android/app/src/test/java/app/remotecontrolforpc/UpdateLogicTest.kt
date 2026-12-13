package app.remotecontrolforpc

import app.remotecontrolforpc.update.UpdateLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {
    @Test fun newerVersions() {
        assertTrue(UpdateLogic.isNewer("0.1.0", "v0.2.0"))
        assertTrue(UpdateLogic.isNewer("0.9.0", "v0.10.0"))
        assertTrue(UpdateLogic.isNewer("1.0", "1.0.1"))
        assertFalse(UpdateLogic.isNewer("0.1.0", "v0.1.0"))
        assertFalse(UpdateLogic.isNewer("1.2.3", "v1.2.2"))
        assertFalse(UpdateLogic.isNewer("0.1.0", "latest"))
        assertFalse(UpdateLogic.isNewer("junk", "v1.0.0"))
    }

    private val json = """
        {"tag_name":"v0.3.0","draft":false,"prerelease":false,"body":"notes","assets":[
          {"name":"RemoteControlForPc.apk","browser_download_url":"https://github.com/o/r/releases/download/v0.3.0/RemoteControlForPc.apk","digest":"sha256:ABCD"}]}
    """.trimIndent()

    @Test fun parsesRelease() {
        val r = UpdateLogic.parseRelease(json)!!
        assertEquals("v0.3.0", r.tag)
        assertEquals("abcd", r.sha256)
    }

    @Test fun rejectsBadReleases() {
        assertNull(UpdateLogic.parseRelease("""{"tag_name":"v1.0.0","prerelease":true,"assets":[]}"""))
        assertNull(UpdateLogic.parseRelease("""{"tag_name":"v1.0.0","assets":[{"name":"a.apk","browser_download_url":"https://evil.example/a.apk"}]}"""))
        assertNull(UpdateLogic.parseRelease("""{"tag_name":"v1.0.0","assets":[{"name":"a.msi","browser_download_url":"https://github.com/a.msi"}]}"""))
        assertNull(UpdateLogic.parseRelease("not json"))
    }
}
