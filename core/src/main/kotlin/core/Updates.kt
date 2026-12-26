package at.sprout.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class AppUpdate(val versionCode: Long, val versionName: String, val url: String, val notes: String)

/** Sucht in der Antwort der GitHub-Releases-API die neueste APK der eigenen Variante. */
object Updates {
    private val name = Regex("sprout-(release|debug)-(.+)-(\\d+)\\.apk")

    fun newest(releasesJson: String, variant: String, installed: Long, repo: String): AppUpdate? {
        val releases = Json.parseToJsonElement(releasesJson) as? JsonArray ?: return null
        return releases.map { it.jsonObject }
            .filter { it["draft"]?.jsonPrimitive?.booleanOrNull != true }
            .flatMap { r -> r["assets"]?.jsonArray.orEmpty().mapNotNull { asset(it.jsonObject, r, variant) } }
            .filter { it.versionCode > installed && it.url.startsWith("https://github.com/$repo/releases/download/", true) }
            .maxByOrNull { it.versionCode }
    }

    private fun asset(a: JsonObject, release: JsonObject, variant: String): AppUpdate? {
        val m = name.matchEntire(a.str("name")) ?: return null
        if (m.groupValues[1] != variant) return null
        return AppUpdate(m.groupValues[3].toLong(), m.groupValues[2], a.str("browser_download_url"), release.str("body"))
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content.orEmpty()
}
