package com.wpbkj.mixflipbackscreen

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

internal data class UpdateInfo(
    val tagName: String,
    val versionName: String,
    val notes: String,
    val releaseUrl: String,
    val downloadUrl: String
)

internal sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

internal object UpdateChecker {
    private const val RELEASES_API = "https://api.github.com/repos/wpbkj/mixflipbackscreen/releases/latest"
    private const val TIMEOUT_MS = 8_000

    /**
     * Blocking network call. Call from a background thread.
     */
    fun checkLatest(currentVersion: String): UpdateCheckResult {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "MIXFLIP-OuterCast-$currentVersion")
            }
            val code = connection.responseCode
            if (code == 404) return UpdateCheckResult.Failed("GitHub 上尚未发布 Release")
            if (code == 403) return UpdateCheckResult.Failed("请求过于频繁，请稍后再试")
            if (code != 200) return UpdateCheckResult.Failed("HTTP $code")

            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                return UpdateCheckResult.UpToDate
            }
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) return UpdateCheckResult.Failed("Release 缺少版本号")

            val version = displayVersion(tag)
            if (!isNewerVersion(version, currentVersion)) return UpdateCheckResult.UpToDate

            val releaseUrl = json.optString("html_url").trim()
            val assets = json.optJSONArray("assets")
            var firstApkUrl: String? = null
            var preferredApkUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val url = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                        if (firstApkUrl == null) firstApkUrl = url
                        val lower = name.lowercase()
                        if (preferredApkUrl == null && "debug" !in lower && "test" !in lower) {
                            preferredApkUrl = url
                        }
                    }
                }
            }
            val downloadUrl = preferredApkUrl ?: firstApkUrl ?: releaseUrl
            if (!downloadUrl.startsWith("https://")) {
                return UpdateCheckResult.Failed("Release 下载地址无效")
            }
            val rawNotes = json.optString("body").replace("\r\n", "\n").trim()
            val notes = if (rawNotes.length > 220) rawNotes.take(220).trimEnd() + "…" else rawNotes
            UpdateCheckResult.Available(
                UpdateInfo(
                    tagName = tag,
                    versionName = version,
                    notes = notes,
                    releaseUrl = releaseUrl,
                    downloadUrl = downloadUrl
                )
            )
        } catch (t: Throwable) {
            UpdateCheckResult.Failed(t.message ?: "网络错误")
        } finally {
            connection?.disconnect()
        }
    }

    private fun displayVersion(tag: String): String =
        tag.trim().removePrefix("v").removePrefix("V")

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val remoteParts = parseVersion(remote)
        val currentParts = parseVersion(current)
        if (remoteParts.isEmpty()) return false
        val size = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until size) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersion(version: String): List<Int> {
        val match = Regex("^[vV]?(\\d+(?:\\.\\d+)*)").find(version.trim()) ?: return emptyList()
        return match.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }
    }
}
