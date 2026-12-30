package io.github.zopulus.coogle

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

data class AppUpdateInfo(
    val versionTag: String,
    val changelog: String,
    val downloadUrl: String,
)

internal sealed interface UpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object NoReleaseYet : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

internal object AppUpdateChecker {
    const val GITHUB_REPO_URL = "https://github.com/zopulus/coogle"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/zopulus/coogle/releases/latest"
    private val SEMVER_REGEX = Regex("""(\d+)(?:\.(\d+))?(?:\.(\d+))?""")

    fun checkLatestRelease(): UpdateCheckResult {
        return runCatching {
            val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Coogle-Android")
            }
            try {
                val code = connection.responseCode
                if (code == 404) return UpdateCheckResult.NoReleaseYet
                if (code !in 200..299) return UpdateCheckResult.Failed("HTTP $code")
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                if (json.optBoolean("draft", false)) return UpdateCheckResult.NoReleaseYet
                val tagName = json.optCleanString("tag_name").trim()
                if (tagName.isEmpty()) return UpdateCheckResult.NoReleaseYet
                val isPrerelease = json.optBoolean("prerelease", false)
                if (!isRemoteVersionNewer(BuildConfig.VERSION_NAME, tagName, isPrerelease)) {
                    return UpdateCheckResult.UpToDate
                }
                val htmlUrl = json.optCleanString("html_url", GITHUB_REPO_URL).ifBlank { GITHUB_REPO_URL }
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optCleanString("name").lowercase()
                        val dl = asset.optCleanString("browser_download_url").trim()
                        if (dl.isNotEmpty() && name.endsWith(".apk")) {
                            apkUrl = dl
                            if (name.startsWith("coogle-")) break
                        }
                    }
                }
                val notes = json.optCleanString("body").trim()
                UpdateCheckResult.UpdateAvailable(
                    AppUpdateInfo(
                        versionTag = tagName,
                        changelog = notes,
                        downloadUrl = apkUrl ?: htmlUrl,
                    ),
                )
            } finally {
                connection.disconnect()
            }
        }.getOrElse { error ->
            UpdateCheckResult.Failed(error.message?.takeIf(String::isNotBlank) ?: error.javaClass.simpleName)
        }
    }

    private fun isRemoteVersionNewer(
        currentVersion: String,
        remoteTag: String,
        remoteIsPrerelease: Boolean,
    ): Boolean {
        if (remoteIsPrerelease || '-' in remoteTag.substringBefore('+')) return false
        val curSemver = parseSemver(currentVersion.trim()) ?: return false
        val remSemver = parseSemver(remoteTag.trim()) ?: return false
        for (i in 0..2) {
            if (remSemver[i] != curSemver[i]) return remSemver[i] > curSemver[i]
        }
        return '-' in currentVersion.substringBefore('+')
    }

    private fun JSONObject.optCleanString(key: String, fallback: String = ""): String =
        if (isNull(key)) fallback else optString(key, fallback)

    private fun parseSemver(raw: String): IntArray? {
        val match = SEMVER_REGEX.find(raw) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        val patch = match.groupValues[3].toIntOrNull() ?: 0
        return intArrayOf(major, minor, patch)
    }
}
