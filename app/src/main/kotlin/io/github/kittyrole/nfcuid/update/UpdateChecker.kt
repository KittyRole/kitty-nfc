/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfcuid.update

import android.content.Context
import androidx.core.content.edit
import io.github.kittyrole.nfcuid.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/** A newer release found on GitHub. [downloadUrl] is the APK asset, or the release page. */
data class UpdateInfo(val version: String, val downloadUrl: String)

sealed interface UpdateResult {
    data class Available(val info: UpdateInfo) : UpdateResult
    data object UpToDate : UpdateResult
    data object Failed : UpdateResult
}

/** Checks GitHub Releases for a newer version than the installed one. */
object UpdateChecker {
    private const val LATEST_URL =
        "https://api.github.com/repos/KittyRole/kitty-nfc/releases/latest"
    private const val PREFS = "update"
    private const val KEY_AUTO = "auto_check"
    private const val KEY_LAST = "last_check"
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Release(
        @SerialName("tag_name") val tag: String,
        @SerialName("html_url") val htmlUrl: String,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<Asset> = emptyList(),
    )

    @Serializable
    private data class Asset(
        val name: String,
        @SerialName("browser_download_url") val url: String,
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAutoEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO, true)

    fun setAutoEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_AUTO, enabled) }

    /** Auto check: respects the user toggle and runs at most once a day. Returns null if skipped. */
    suspend fun autoCheck(context: Context): UpdateResult? {
        val p = prefs(context)
        if (!isAutoEnabled(context)) return null
        val now = System.currentTimeMillis()
        if (now - p.getLong(KEY_LAST, 0) < DAY_MS) return null
        val result = check()
        if (result !is UpdateResult.Failed) p.edit { putLong(KEY_LAST, now) }
        return result
    }

    suspend fun check(): UpdateResult = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                if (conn.responseCode != 200) return@runCatching UpdateResult.Failed
                val release = json.decodeFromString<Release>(conn.inputStream.bufferedReader().readText())
                val latest = release.tag.removePrefix("v")
                if (release.draft || release.prerelease || !isNewer(latest, BuildConfig.VERSION_NAME)) {
                    UpdateResult.UpToDate
                } else {
                    val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }?.url
                    UpdateResult.Available(UpdateInfo(latest, apk ?: release.htmlUrl))
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(UpdateResult.Failed)
    }

    /** Numeric dotted-version comparison: "1.10" > "1.9", "1.0.1" > "1.0". */
    internal fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
