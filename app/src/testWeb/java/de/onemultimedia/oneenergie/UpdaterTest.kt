package de.onemultimedia.oneenergie

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** Läuft nur mit -PupdateApi=http://…, weil die App sonst ausschließlich https zulässt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "de-w400dp-h860dp-xhdpi")
class UpdaterTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val server = MockWebServer()
    @After fun stop() { server.shutdown(); Updater.available.value = null; Db.reset() }
    private fun release(tag: String) = MockResponse().setBody("""{"tag_name":"$tag","assets":[{"name":"x.txt"},{"name":"Zaehlerheld.apk","browser_download_url":"https://e/a.apk","digest":"sha256:ab"}]}""")

    @Test fun suche() {
        Assume.assumeTrue(BuildConfig.UPDATE_API.startsWith("http://"))
        val u = server.url("/latest").toString()
        server.enqueue(release("v1.10.0")); assertEquals(Update("1.10.0", "https://e/a.apk", "ab"), Updater.find(u, "1.9.0"))
        server.enqueue(release("v1.1.0")); assertNull(Updater.find(u, "1.1.0"))
        server.enqueue(MockResponse().setResponseCode(404)); assertNull(Updater.find(u, "1.0.0"))
        server.enqueue(MockResponse().setResponseCode(403)); assertThrows(IOException::class.java) { Updater.find(u, "1.0.0") }
        server.enqueue(MockResponse().setBody("<html>")); assertThrows(IOException::class.java) { Updater.find(u, "1.0.0") }
    }

    @Test fun beschaedigterDownloadWirdVerworfen() {
        Assume.assumeTrue(BuildConfig.UPDATE_API.startsWith("http://"))
        val f = File.createTempFile("update", ".apk"); val url = server.url("/a").toString()
        server.enqueue(MockResponse().setBody("hallo")); Updater.download(Update("2", url, "d3751d33f9cd5049c4af2b462735457e4d3baf130bcbb87f389e349fbaeb20b9"), f) {}
        assertEquals("hallo", f.readText())
        server.enqueue(MockResponse().setBody("böse")); assertThrows(IOException::class.java) { Updater.download(Update("2", url, "d375"), f) {} }
        assertFalse(f.exists())
    }

    @Test fun nurHttps() {
        Assume.assumeTrue(BuildConfig.UPDATE_API.startsWith("https://"))
        assertThrows(IOException::class.java) { Updater.find(server.url("/").toString(), "1.0.0") }
    }

    /** Prüft die echte Veröffentlichung, nur mit gesetzter Umgebungsvariable LIVE_UPDATE. */
    @Test fun veroeffentlichteVersion() {
        Assume.assumeTrue(System.getenv("LIVE_UPDATE") != null)
        val u = Updater.find(BuildConfig.UPDATE_API, "1.0.0")!!
        assertEquals(BuildConfig.VERSION_NAME, u.version); assertNotNull(u.sha256)
        val f = File.createTempFile("update", ".apk"); Updater.download(u, f) {}
        assertTrue(f.length() > 20_000_000); assertNull(Updater.find(BuildConfig.UPDATE_API, BuildConfig.VERSION_NAME))
    }

    @Test fun hinweisInDerUebersicht() {
        Updater.available.value = Update("9.0.0", "https://e/a.apk", null)
        rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Version 9.0.0 ist da").assertExists(); rule.onNodeWithText("Aktualisieren").assertIsEnabled()
    }
}
