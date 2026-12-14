package io.github.insanesupersand9.wriststore

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * App icons from f-droid.org: memory cache, then disk cache (cacheDir/icons), then download.
 * Icons are decoded down to ~[TARGET_PX] so a long list stays light on watch memory.
 */
object IconCache {
    private const val TARGET_PX = 96

    private val memory = LruCache<String, ImageBitmap>(64)
    private val downloads = Semaphore(3)

    /** URLs that failed this session (404, bad file); not retried until the app restarts. */
    private val failed: MutableSet<String> = Collections.synchronizedSet(HashSet())

    fun cached(url: String?): ImageBitmap? = url?.let { memory.get(it) }

    suspend fun load(context: Context, url: String, sha256: String?): ImageBitmap? {
        memory.get(url)?.let { return it }
        if (url in failed) return null

        return withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "icons").apply { mkdirs() }
            val file = File(dir, url.hashCode().toUInt().toString(16) + ".png")
            try {
                if (!file.exists()) {
                    downloads.withPermit { Http.download(url, file, null, sha256) {} }
                }
                val bitmap = decode(file)
                if (bitmap == null) {
                    file.delete()
                    failed += url
                    null
                } else {
                    bitmap.asImageBitmap().also { memory.put(url, it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += url
                null
            }
        }
    }

    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_PX && bounds.outHeight / (sample * 2) >= TARGET_PX) {
            sample *= 2
        }
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
