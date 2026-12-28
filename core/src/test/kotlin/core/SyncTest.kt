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

    @Test fun `neues Handy uebernimmt alles und legt in leeren Ordnern nichts an`() {
        val r = FakeRemote(); val sync = Sync(r) { 10 }
        assertEquals(Store(), sync.run(Store()))
        assertEquals(0, r.uploads)
        val a = sync.run(edit(Store(), "a", "A"))
        assertEquals(a, sync.run(Store()))
        assertEquals(1, r.uploads)
    }

    @Test fun `alte Datei wird einmal uebernommen und nie veraendert`() {
        val files = mutableMapOf<String, ByteArray>()
        val remote = object : RemoteStore {
            override fun download(path: String) = files[path]?.let { RemoteFile(it, "${it.contentHashCode()}") }
            override fun upload(path: String, bytes: ByteArray, rev: String?) =
                (rev == files[path]?.let { "${it.contentHashCode()}" }).also { if (it) files[path] = bytes }
        }
        val old = StoreCodec.encode(edit(Store(), "alt", "A")).toByteArray()
        files["/alt.json"] = old
        val sync = Sync(remote, "/Debug/neu.json", "/alt.json") { 10 }
        // Auch ein neues Handy ohne eigene Daten zieht um
        assertEquals(setOf("alt"), sync.run(Store()).records.keys)
        assertContentEquals(old, files["/alt.json"])
        // Danach zählt nur noch die neue Datei
        files["/alt.json"] = StoreCodec.encode(edit(Store(), "zu spät", "B")).toByteArray()
        assertEquals(setOf("alt", "b"), sync.run(edit(Store(), "b", "B")).records.keys)
        assertEquals(setOf("alt", "b"), Sync(remote, "/Debug/neu.json") { 10 }.run(Store()).records.keys)
        // Release liest keine Testdaten
        assertEquals(Store(), Sync(remote, "/Release/neu.json") { 10 }.run(Store()))
    }

    @Test fun `Ordnereingaben werden vereinheitlicht`() {
        for (s in listOf("Eltern/Größe", "/Eltern/Größe/", " Eltern / Größe ", "Eltern\\Größe")) assertEquals("/Eltern/Größe", dropboxFolder(s))
        assertEquals("", dropboxFolder(" / "))
    }

    @Test fun `eigener Ordner mit Umlaut wird benutzt, aber nie angelegt`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var exists = false; val args = mutableListOf<String>(); var checked = ""
        server.createContext("/") { x ->
            val body = x.requestBody.readBytes().decodeToString()
            fun reply(code: Int, t: String) { x.sendResponseHeaders(code, t.length.toLong()); x.responseBody.use { it.write(t.toByteArray()) } }
            x.requestHeaders.getFirst("Dropbox-API-Arg")?.let { args += it }
            when (x.requestURI.path) {
                "/oauth2/token" -> reply(200, """{"access_token":"t"}""")
                "/2/files/get_metadata" -> { checked = body; if (exists) reply(200, """{".tag":"folder"}""") else reply(409, """{"error_summary":"path/not_found/"}""") }
                "/2/files/upload" -> reply(200, "{}")
                else -> reply(409, """{"error_summary":"path/not_found/"}""")
            }
        }
        server.start()
        try {
            val h = "http://127.0.0.1:${server.address.port}"
            val sync = Sync(DropboxClient("k", "r", "/Eltern/Größe", h, h), "/Debug/x.json") { 10 }
            assertFailsWith<FolderMissingException> { sync.run(edit(Store(), "a", "A")) }
            assertEquals("""{"path":"/Eltern/Größe"}""", checked, "geprüft wird der eingestellte Ordner, nicht der Unterordner")
            exists = true
            sync.run(edit(Store(), "a", "A"))
            assertTrue(args.last().contains("/Eltern/Gr\\u00f6\\u00dfe/Debug/x.json") && args.all { a -> a.all { it.code < 127 } }, args.last())
        } finally {
            server.stop(0)
        }
    }

    @Test fun `Code wird unveraendert gesendet, Ablehnung und fehlende Rechte werden erklaert`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var sent = ""
        server.createContext("/") { x ->
            sent = x.requestBody.readBytes().decodeToString()
            val (code, text) = when {
                x.requestURI.path != "/oauth2/token" -> 401 to """{"error_summary":"missing_scope/."}"""
                "code=gut&" in sent -> 200 to """{"refresh_token":"dauerhaft"}"""
                "refresh_token" in sent -> 200 to """{"access_token":"t"}"""
                else -> 400 to """{"error":"invalid_grant","error_description":"code expired"}"""
            }
            x.sendResponseHeaders(code, text.length.toLong()); x.responseBody.use { it.write(text.toByteArray()) }
        }
        server.start()
        try {
            val h = "http://127.0.0.1:${server.address.port}"
            assertEquals("dauerhaft", DropboxClient.exchangeCode("k", " gut\n", Pkce("geheim"), h))
            assertTrue("code_verifier=geheim" in sent && "client_id=k" in sent, sent)
            val e = assertFailsWith<DropboxAuthException> { DropboxClient.exchangeCode("k", "alt", Pkce("geheim"), h) }
            assertTrue("code expired" in e.message!!)
            val scope = assertFailsWith<DropboxAuthException> { DropboxClient("k", "r", "", h, h).download("/x") }
            assertTrue("files.content.read" in scope.message!!)
        } finally {
            server.stop(0)
        }
    }

    @Test fun `PKCE nach RFC 7636`() {
        val url = Pkce("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk").authorizeUrl("k")
        assertTrue("code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&" in url)
        assertTrue("token_access_type=offline" in url)
    }

    @Test fun `Dropbox-Client erneuert Token, erkennt Konflikt und Widerruf`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var valid = 0; var revoked = false; var stored: ByteArray? = null; var tokenBody = ""; var revokeCall = ""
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
                x.requestURI.path == "/2/auth/token/revoke" -> {
                    revokeCall = body.decodeToString() + " " + x.requestHeaders.getFirst("Content-Type"); reply(200, "null".toByteArray())
                }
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
            val c = DropboxClient("key", "ref+resh", "", h, h)
            assertNull(c.download("/x"))
            assertTrue("refresh_token=ref%2Bresh" in tokenBody && "client_id=key" in tokenBody && "secret" !in tokenBody)
            assertTrue(c.upload("/x", "hallo".toByteArray(), null))
            assertFalse(c.upload("/x", "neu".toByteArray(), null))
            assertFalse(c.upload("/x", "neu".toByteArray(), "alt"))
            valid++ // Zugriffstoken abgelaufen
            assertEquals("r1", c.download("/x")!!.rev)
            c.revoke()
            assertEquals("null application/json", revokeCall)
            valid++; revoked = true
            assertFailsWith<DropboxAuthException> { c.download("/x") }
        } finally {
            server.stop(0)
        }
    }
}
