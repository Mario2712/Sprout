package at.sprout.core

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.*

class FakeRemote : RemoteStore {
    var bytes: ByteArray? = null
    var rev = 0
    var uploads = 0
    var beforeUpload: (() -> Unit)? = null

    @Synchronized override fun download(path: String) = bytes?.let { RemoteFile(it, "$rev") }
    override fun upload(path: String, bytes: ByteArray, rev: String?): Boolean {
        beforeUpload?.also { beforeUpload = null }?.invoke()
        return synchronized(this) {
            if (rev != this.bytes?.let { "${this.rev}" }) return false
            this.bytes = bytes; this.rev++; uploads++
            true
        }
    }
}

class SyncTest {
    private fun edit(s: Store, id: String, by: String, now: Long = 5) =
        Merge.edit(s, id, Types.NOTE, mapOf(K.TITLE to id), now, by)

    @Test fun `zwei Handys gleichen sich an`() {
        val r = FakeRemote(); val sync = Sync(r) { 10 }
        val a = sync.run(edit(Store(), "a", "A"))
        val b = sync.run(edit(Store(), "b", "B"))
        assertEquals(setOf("a", "b"), b.records.keys)
        assertEquals(b, sync.run(a))
        assertEquals(2, r.uploads)
    }

    @Test fun `gleichzeitiges Schreiben verliert nichts`() {
        val r = FakeRemote(); val sync = Sync(r) { 10 }
        r.beforeUpload = { sync.run(edit(Store(), "b", "B")) }
        assertEquals(setOf("a", "b"), sync.run(edit(Store(), "a", "A")).records.keys)
        assertEquals(setOf("a", "b"), StoreCodec.decode(r.bytes!!.decodeToString()).records.keys)
    }

    @Test fun `viele parallele Aenderungen kommen alle an`() {
        val r = FakeRemote(); val pool = Executors.newFixedThreadPool(2)
        repeat(2) { p ->
            pool.submit {
                var s = Store()
                repeat(50) { i ->
                    s = edit(s, "$p-$i", "$p")
                    s = runCatching { Sync(r) { 10 }.run(s) }.getOrDefault(s)
                }
                while (runCatching { Sync(r) { 10 }.run(s) }.isFailure) Thread.yield()
            }
        }
        pool.shutdown(); assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals(100, StoreCodec.decode(r.bytes!!.decodeToString()).records.size)
    }

    @Test fun `neueres Datenformat wird nicht ueberschrieben`() {
        val r = FakeRemote().apply { bytes = """{"version":99}""".toByteArray() }
        assertFailsWith<NewerDataException> { Sync(r).run(edit(Store(), "a", "A")) }
        assertEquals(0, r.uploads)
    }

    @Test fun `QR-Code nur fuer dieselbe Variante`() {
        val c = Pairing.encode("key", "tok:en")
        assertEquals("tok:en", Pairing.decode(c, "key"))
        assertNull(Pairing.decode(c, "andere"))
        assertNull(Pairing.decode("https://example.com", "key"))
    }

    @Test fun `PKCE nach RFC 7636`() {
        val url = Pkce("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk").authorizeUrl("k")
        assertTrue("code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&" in url)
        assertTrue("token_access_type=offline" in url)
    }

    @Test fun `Dropbox-Client erneuert Token, erkennt Konflikt und Widerruf`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var valid = 0; var revoked = false; var stored: ByteArray? = null; var tokenBody = ""
        server.createContext("/") { x ->
            val body = x.requestBody.readBytes()
            fun reply(code: Int, text: ByteArray) { x.sendResponseHeaders(code, text.size.toLong()); x.responseBody.use { it.write(text) } }
            val auth = x.requestHeaders.getFirst("Authorization")
            val arg = x.requestHeaders.getFirst("Dropbox-API-Arg").orEmpty()
            when {
                x.requestURI.path == "/oauth2/token" -> {
                    tokenBody = body.decodeToString()
                    if (revoked) reply(400, """{"error":"invalid_grant"}""".toByteArray())
                    else reply(200, """{"access_token":"t${++valid}"}""".toByteArray())
                }
                auth != "Bearer t$valid" -> reply(401, "{}".toByteArray())
                x.requestURI.path.endsWith("download") -> stored?.let {
                    x.responseHeaders.add("Dropbox-API-Result", """{"rev":"r1"}"""); reply(200, it)
                } ?: reply(409, """{"error_summary":"path/not_found/."}""".toByteArray())
                "\"add\"" in arg && stored != null || "\"add\"" !in arg && "\"r1\"" !in arg ->
                    reply(409, """{"error_summary":"path/conflict/file/."}""".toByteArray())
                else -> { stored = body; reply(200, "{}".toByteArray()) }
            }
        }
        server.start()
        try {
            val h = "http://127.0.0.1:${server.address.port}"
            val c = DropboxClient("key", "ref+resh", h, h)
            assertNull(c.download("/x"))
            assertTrue("refresh_token=ref%2Bresh" in tokenBody && "client_id=key" in tokenBody && "secret" !in tokenBody)
            assertTrue(c.upload("/x", "hallo".toByteArray(), null))
            assertFalse(c.upload("/x", "neu".toByteArray(), null))
            assertFalse(c.upload("/x", "neu".toByteArray(), "alt"))
            valid++ // Zugriffstoken abgelaufen
            assertEquals("r1", c.download("/x")!!.rev)
            valid++; revoked = true
            assertFailsWith<DropboxAuthException> { c.download("/x") }
        } finally {
            server.stop(0)
        }
    }
}
