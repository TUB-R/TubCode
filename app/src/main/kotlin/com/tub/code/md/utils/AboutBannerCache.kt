package com.tub.code.md.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 关于卡片横幅图缓存：
 * 启动拉弹窗时一并拉取仓库里的 about_banner.txt（先 gh-proxy 一次，失败再 GitHub raw 一次），
 * 和本地缓存里记录的链接对比：
 *  - 链接没变：直接用本地图片，不重新下载；
 *  - 链接变了：提前下载新图写进缓存。
 */
object AboutBannerCache {
    private const val PROXY_PREFIX = "https://gh-proxy.org/"
    private const val URL_FILE_RAW = "https://raw.githubusercontent.com/TUB-R/TubCode/main/about_banner.txt"
    private const val URL_FILE_PROXY = PROXY_PREFIX + URL_FILE_RAW
    private const val CACHE_IMAGE_NAME = "about_banner_cache.img"
    private const val CACHE_URL_NAME = "about_banner_cache.url"
    private const val OLD_DATE_NAME = "about_banner_cache.date"

    private val mutex = Mutex()

    suspend fun refresh(context: Context): ImageBitmap? = mutex.withLock {
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val cacheFile = File(appCtx.cacheDir, CACHE_IMAGE_NAME)
            val urlFile = File(appCtx.cacheDir, CACHE_URL_NAME)
            // 旧版按日期缓存的残留文件，顺手清掉
            runCatching { File(appCtx.cacheDir, OLD_DATE_NAME).delete() }

            val remoteUrl = fetchBannerUrl(URL_FILE_PROXY) ?: fetchBannerUrl(URL_FILE_RAW)
            if (remoteUrl == null) {
                // 两个源都拉不到链接：有旧缓存就用旧缓存，没有就返回 null（界面显示占位文字）
                return@withContext readBitmap(cacheFile)
            }

            val cachedUrl = runCatching { urlFile.readText().trim() }.getOrNull().orEmpty()
            if (cacheFile.exists() && cacheFile.length() > 0 && cachedUrl == remoteUrl) {
                val cached = readBitmap(cacheFile)
                if (cached != null) return@withContext cached
            }

            val bytes = httpGetOnce(remoteUrl)
            val bmp = bytes?.let { decode(it) }
            if (bmp != null) {
                runCatching {
                    cacheFile.writeBytes(bytes)
                    urlFile.writeText(remoteUrl)
                }
                return@withContext bmp
            }
            // 下载/解码失败，用旧缓存兜底
            readBitmap(cacheFile)
        }
    }

    // 关于卡片读取：本地有缓存直接用；没有才主动刷新一次
    suspend fun load(context: Context): ImageBitmap? {
        val cacheFile = File(context.applicationContext.cacheDir, CACHE_IMAGE_NAME)
        val cached = withContext(Dispatchers.IO) { readBitmap(cacheFile) }
        if (cached != null) return cached
        return refresh(context)
    }

    // 导入配置时清理横幅的链接与图片缓存记录
    fun clear(context: Context) {
        val appCtx = context.applicationContext
        runCatching { File(appCtx.cacheDir, CACHE_IMAGE_NAME).delete() }
        runCatching { File(appCtx.cacheDir, CACHE_URL_NAME).delete() }
        runCatching { File(appCtx.cacheDir, OLD_DATE_NAME).delete() }
    }

    private fun readBitmap(file: File): ImageBitmap? {
        if (!file.exists() || file.length() <= 0) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        return decode(bytes)
    }

    private fun decode(bytes: ByteArray): ImageBitmap? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        // 按 EXIF 方向旋转，避免相机拍的图片被横竖放错
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
        }
        val fixed = if (orientation == ExifInterface.ORIENTATION_NORMAL) bmp
            else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        return fixed.asImageBitmap()
    }

    // 只请求一次，不重试
    private fun httpGetOnce(url: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
            }
            if (conn.responseCode != 200) null else conn.inputStream.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun fetchBannerUrl(url: String): String? {
        val bytes = httpGetOnce(url) ?: return null
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        return text.takeIf {
            (it.startsWith("https://") || it.startsWith("http://")) && it.length < 500 && !it.contains('\n')
        }
    }
}
