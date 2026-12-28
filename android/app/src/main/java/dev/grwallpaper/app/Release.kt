package dev.grwallpaper.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

class Release(val version: String, val date: String, val notes: String, val apk: Apk?) {
    class Apk(val url: String, val size: Long, val sha256: String?)

    companion object {
        private const val APK_HOST = "https://github.com/"
        private const val SHA256 = "sha256:"

        fun parse(json: String): List<Release> = Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }
            .filter { !it.flag("draft") && !it.flag("prerelease") }
            .map { release ->
                Release(
                    version = release.text("tag_name").removePrefix("v"),
                    date = release.text("published_at").substringBefore('T'),
                    notes = release.text("body").trim(),
                    apk = release["assets"]?.jsonArray.orEmpty().map { it.jsonObject }.firstNotNullOfOrNull(::apk),
                )
            }

        fun isNewer(candidate: String, current: String): Boolean {
            val offered = numbers(candidate)
            val installed = numbers(current)
            for (index in 0 until maxOf(offered.size, installed.size)) {
                val difference = offered.getOrElse(index) { 0 } - installed.getOrElse(index) { 0 }
                if (difference != 0) return difference > 0
            }
            return false
        }

        private fun numbers(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        private fun apk(asset: JsonObject): Apk? {
            val url = asset.text("browser_download_url")
            if (!asset.text("name").endsWith(".apk") || !url.startsWith(APK_HOST)) return null
            val digest = asset.text("digest").takeIf { it.startsWith(SHA256) }?.removePrefix(SHA256)
            return Apk(url, asset["size"]?.jsonPrimitive?.longOrNull ?: 0L, digest)
        }

        private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull.orEmpty()

        private fun JsonObject.flag(name: String) = this[name]?.jsonPrimitive?.booleanOrNull ?: false
    }
}

private val LINK = Regex("""\[([^]]+)]\([^)]+\)""")

sealed interface NoteLine {
    val text: String

    data class Heading(override val text: String) : NoteLine
    data class Bullet(override val text: String) : NoteLine
    data class Plain(override val text: String) : NoteLine
}

fun noteLines(notes: String): List<NoteLine> = notes.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
    val text = line.replace(LINK, "$1").replace("**", "").replace("`", "")
    when {
        text.startsWith("#") -> NoteLine.Heading(text.trimStart('#').trim())
        text.startsWith("- ") || text.startsWith("* ") -> NoteLine.Bullet(text.drop(2).trim())
        else -> NoteLine.Plain(text)
    }
}
