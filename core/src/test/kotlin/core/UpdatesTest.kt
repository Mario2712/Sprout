package at.sprout.core

import kotlin.test.*

class UpdatesTest {
    private val repo = "Mario2712/Sprout"
    private fun rel(name: String, draft: Boolean = false, host: String = "https://github.com/$repo/releases/download/x/") =
        """{"draft":$draft,"body":"Neu","assets":[{"name":"$name","browser_download_url":"$host$name"}]}"""
    private fun find(variant: String, installed: Long, vararg r: String) =
        Updates.newest(r.joinToString(",", "[", "]"), variant, installed, repo)

    @Test fun `neueste Version der eigenen Variante`() {
        val all = arrayOf(rel("sprout-debug-1.0.0-99.apk"), rel("sprout-release-1.1.0-9.apk"), rel("sprout-release-1.2.0-12.apk"))
        assertEquals("1.2.0", find("release", 5, *all)!!.versionName)
        assertEquals(99, find("debug", 5, *all)!!.versionCode)
        assertNull(find("release", 12, *all))
    }

    @Test fun `Entwuerfe, fremde Adressen und andere Dateien zaehlen nicht`() {
        assertNull(find("release", 1, rel("sprout-release-1.0.0-9.apk", draft = true)))
        assertNull(find("release", 1, rel("sprout-release-1.0.0-9.apk", host = "https://example.com/")))
        assertNull(find("release", 1, rel("mapping.txt")))
        assertNull(Updates.newest("""{"message":"rate limit"}""", "release", 1, repo))
    }
}
