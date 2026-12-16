package io.github.insanesupersand9.wriststore

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class IndexVersion(
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val maxSdk: Int?,
    val nativecode: List<String>,
    val apkUrl: String,
    val sha256: String,
    val size: Long,
    val antiFeatures: List<String>,
) {
    /** Can this watch run it? (Android version + CPU architecture) */
    fun isCompatible(): Boolean {
        val sdk = Build.VERSION.SDK_INT
        if (sdk < minSdk) return false
        if (maxSdk != null && sdk > maxSdk) return false
        return nativecode.isEmpty() || nativecode.any { it in Build.SUPPORTED_ABIS }
    }
}

data class IndexApp(
    val packageName: String,
    val name: String,
    val summary: String,
    /** Icon URL on f-droid.org, or null if F-Droid has none for this app. */
    val iconUrl: String?,
    val iconSha256: String?,
    /** SPDX id, e.g. "GPL-3.0-or-later". */
    val license: String?,
    /** Where the APK comes from: "F-Droid", "IzzyOnDroid" or "GitHub". */
    val repo: String?,
    /** Newest first. */
    val versions: List<IndexVersion>,
) {
    /** Newest version this watch can install, or null. */
    fun bestVersion(): IndexVersion? = versions.firstOrNull { it.isCompatible() }
}

data class Installed(val versionName: String, val versionCode: Long)

fun IndexApp.hasUpdate(installed: Installed?): Boolean {
    val best = bestVersion() ?: return false
    return installed != null && installed.versionCode < best.versionCode
}

/**
 * Small list of Wear OS apps built daily by tools/build_wear_index.py (GitHub Action)
 * from F-Droid's full index. Cached on the watch so the list works offline.
 */
object WearIndex {
    private const val CACHE_FILE = "wear-index.json"
    private const val FORMAT_VERSION = 1

    fun fetch(context: Context): List<IndexApp> {
        val text = Http.getText(Config.INDEX_URL, null)
        val apps = parse(text) // parse first, so a broken file never replaces a good cache
        File(context.filesDir, CACHE_FILE).writeText(text)
        return apps
    }

    fun cached(context: Context): List<IndexApp>? {
        val f = File(context.filesDir, CACHE_FILE)
        if (!f.exists()) return null
        return runCatching { parse(f.readText()) }.getOrNull()
    }

    fun parse(json: String): List<IndexApp> {
        val root = JSONObject(json)
        val format = root.optInt("formatVersion", 0)
        check(format == FORMAT_VERSION) { "Unknown list format: $format" }

        val arr = root.getJSONArray("apps")
        val out = ArrayList<IndexApp>(arr.length())
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val pkg = a.getString("packageName")
            val vs = a.getJSONArray("versions")
            val versions = (0 until vs.length()).map { j ->
                val v = vs.getJSONObject(j)
                IndexVersion(
                    versionName = v.getString("versionName"),
                    versionCode = v.getLong("versionCode"),
                    minSdk = v.optInt("minSdk", 1),
                    maxSdk = if (v.has("maxSdk")) v.getInt("maxSdk") else null,
                    nativecode = stringList(v.optJSONArray("nativecode")),
                    apkUrl = v.getString("apk"),
                    sha256 = v.getString("sha256").lowercase(Locale.ROOT),
                    size = v.optLong("size", 0L),
                    antiFeatures = stringList(v.optJSONArray("antiFeatures")),
                )
            }
            out += IndexApp(
                packageName = pkg,
                name = localized(a.optJSONObject("name")).ifEmpty { pkg },
                summary = localized(a.optJSONObject("summary")),
                iconUrl = if (a.isNull("icon")) null else a.getString("icon"),
                iconSha256 = if (a.isNull("iconSha256")) null else a.getString("iconSha256").lowercase(Locale.ROOT),
                license = if (a.isNull("license")) null else a.getString("license"),
                repo = if (a.isNull("repo")) null else a.getString("repo"),
                versions = versions,
            )
        }
        return out
    }

    private fun stringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { arr.getString(it) }
    }

    /** Picks the watch's language, then English, then anything. */
    private fun localized(map: JSONObject?): String {
        if (map == null || map.length() == 0) return ""
        val loc = Locale.getDefault()
        for (key in listOf(loc.toLanguageTag(), loc.language, "en-US", "en")) {
            if (map.has(key)) return map.optString(key)
        }
        val keys = map.keys().asSequence().toList()
        keys.firstOrNull { it.startsWith(loc.language + "-") }?.let { return map.optString(it) }
        return map.optString(keys.first())
    }
}
