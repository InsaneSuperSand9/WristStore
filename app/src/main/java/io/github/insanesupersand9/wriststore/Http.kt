package io.github.insanesupersand9.wriststore

import android.net.Network
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object Http {
    private fun open(url: String, network: Network?): HttpURLConnection {
        val u = URL(url)
        // If we got a Wi-Fi network, go through it explicitly. Otherwise default route
        // (Bluetooth proxy via the phone, or LTE).
        val conn = (network?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "WristStore/0.2")
        return conn
    }

    fun getText(url: String, network: Network?): String {
        val conn = open(url, network)
        try {
            val code = conn.responseCode
            check(code == HttpURLConnection.HTTP_OK) { "HTTP $code: $url" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Downloads to [dest] via a .part file and checks its SHA-256 against [expectedSha256]
     * (hex, from the index; null = no check). [onProgress] gets 0..1, or is not called if size is unknown.
     */
    fun download(
        url: String,
        dest: File,
        network: Network?,
        expectedSha256: String?,
        onProgress: (Float) -> Unit,
    ) {
        val conn = open(url, network)
        val tmp = File(dest.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val code = conn.responseCode
            check(code == HttpURLConnection.HTTP_OK) { "HTTP $code: $url" }
            val total = conn.contentLengthLong

            conn.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(done.toFloat() / total)
                            }
                        }
                    }
                }
            }

            if (total > 0 && tmp.length() != total) error("Incomplete download (${tmp.length()}/$total B)")

            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256 != null && !actual.equals(expectedSha256, ignoreCase = true)) {
                error("SHA-256 mismatch, file rejected")
            }

            dest.delete()
            if (!tmp.renameTo(dest)) error("Cannot save ${dest.name}")
        } finally {
            conn.disconnect()
            tmp.delete()
        }
    }
}
