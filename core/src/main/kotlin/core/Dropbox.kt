package at.sprout.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Zugang wurde widerrufen: Das Handy muss neu verbunden werden. */
class DropboxAuthException(message: String) : IOException(message)

data class RemoteFile(val bytes: ByteArray, val rev: String)

interface RemoteStore {
    fun download(path: String): RemoteFile?

    /** Schreibt nur, wenn [rev] noch aktuell ist (null = Datei darf nicht existieren). false = Konflikt. */
    fun upload(path: String, bytes: ByteArray, rev: String?): Boolean
}

/** OAuth mit PKCE: kein App-Secret in der App. */
class Pkce(val verifier: String = randomVerifier()) {
    private val challenge: String =
        b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun authorizeUrl(appKey: String): String =
        "https://www.dropbox.com/oauth2/authorize?" + form(
            "client_id" to appKey,
            "response_type" to "code",
            "code_challenge" to challenge,
            "code_challenge_method" to "S256",
            "token_access_type" to "offline",
        )

    companion object {
        private fun b64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
        private fun randomVerifier() = b64(ByteArray(48).also { SecureRandom().nextBytes(it) })
    }
}

/** Inhalt des QR-Codes für das zweite Handy. */
object Pairing {
    private const val PREFIX = "SPROUT1"

    fun encode(appKey: String, refreshToken: String) = "$PREFIX:$appKey:$refreshToken"

    /** Refresh-Token, falls der Code zur selben App-Variante gehört. */
    fun decode(text: String, appKey: String): String? {
        val parts = text.trim().split(":", limit = 3)
        return parts.takeIf { it.size == 3 && it[0] == PREFIX && it[1] == appKey }?.get(2)?.takeIf { it.isNotBlank() }
    }
}

class DropboxClient(
    private val appKey: String,
    private val refreshToken: String,
    private val apiHost: String = "https://api.dropboxapi.com",
    private val contentHost: String = "https://content.dropboxapi.com",
) : RemoteStore {
    private var accessToken: String? = null

    override fun download(path: String): RemoteFile? = authorized { token ->
        val c = open("$contentHost/2/files/download", token)
        c.setRequestProperty("Dropbox-API-Arg", buildJsonObject { put("path", path) }.toString())
        c.setRequestProperty("Content-Type", "application/octet-stream")
        c.outputStream.close()
        val code = c.responseCode
        if (code == 409 && "not_found" in c.errorText()) return@authorized null
        c.check(code)
        val rev = parse(c.getHeaderField("Dropbox-API-Result")).text("rev")
        RemoteFile(c.inputStream.use { it.readBytes() }, rev)
    }

    override fun upload(path: String, bytes: ByteArray, rev: String?): Boolean = authorized { token ->
        val arg = buildJsonObject {
            put("path", path)
            if (rev == null) {
                put("mode", "add")
            } else {
                put("mode", buildJsonObject { put(".tag", "update"); put("update", rev) })
            }
            put("autorename", false)
            put("strict_conflict", true)
            put("mute", true)
        }
        val c = open("$contentHost/2/files/upload", token)
        c.setRequestProperty("Dropbox-API-Arg", arg.toString())
        c.setRequestProperty("Content-Type", "application/octet-stream")
        c.outputStream.use { it.write(bytes) }
        val code = c.responseCode
        if (code == 409) {
            val error = c.errorText()
            if ("conflict" in error) return@authorized false
            throw IOException("Dropbox: $error")
        }
        c.check(code)
        true
    }

    private fun <T> authorized(block: (String) -> T): T {
        val token = accessToken ?: refresh()
        return try {
            block(token)
        } catch (_: ExpiredToken) {
            try {
                block(refresh())
            } catch (_: ExpiredToken) {
                throw DropboxAuthException("Dropbox-Zugang abgelaufen. Bitte neu verbinden.")
            }
        }
    }

    private fun refresh(): String = token(
        apiHost,
        "grant_type" to "refresh_token",
        "refresh_token" to refreshToken,
        "client_id" to appKey,
    ).text("access_token").also { accessToken = it }

    private fun open(url: String, token: String) = connect(url).apply {
        setRequestProperty("Authorization", "Bearer $token")
    }

    companion object {
        /** Tauscht den Code aus dem Browser gegen ein dauerhaftes Refresh-Token. */
        fun exchangeCode(
            appKey: String,
            code: String,
            pkce: Pkce,
            apiHost: String = "https://api.dropboxapi.com",
        ): String = token(
            apiHost,
            "grant_type" to "authorization_code",
            "code" to code.trim(),
            "code_verifier" to pkce.verifier,
            "client_id" to appKey,
        ).text("refresh_token")

        private fun token(apiHost: String, vararg params: Pair<String, String>): JsonObject {
            val c = connect("$apiHost/oauth2/token")
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(form(*params).toByteArray()) }
            val code = c.responseCode
            if (code == 400 || code == 401) {
                throw DropboxAuthException("Dropbox hat den Zugang abgelehnt. Bitte neu verbinden.")
            }
            c.check(code)
            return parse(c.inputStream.use { it.readBytes().decodeToString() })
        }
    }
}

private class ExpiredToken : IOException("Token abgelaufen")

private fun connect(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
    requestMethod = "POST"
    connectTimeout = 15_000
    readTimeout = 30_000
    doOutput = true
}

private fun HttpURLConnection.errorText() = errorStream?.use { it.readBytes().decodeToString() }.orEmpty()

private fun HttpURLConnection.check(code: Int) {
    if (code == 401) throw ExpiredToken()
    if (code !in 200..299) throw IOException("Dropbox antwortet mit Fehler $code: ${errorText().take(200)}")
}

private fun form(vararg p: Pair<String, String>) =
    p.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

private fun parse(s: String) = Json.parseToJsonElement(s).jsonObject
private fun JsonObject.text(key: String) =
    this[key]?.jsonPrimitive?.content ?: throw IOException("Dropbox-Antwort ohne $key")
