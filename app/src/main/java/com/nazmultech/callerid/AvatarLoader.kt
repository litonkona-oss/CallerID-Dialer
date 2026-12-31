package com.nazmultech.callerid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

object AvatarLoader {
    const val DEFAULT_AVATAR_URL = "https://nazmultech.com/user.jpg"

    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val memoryCache = object : LruCache<String, Bitmap>(128) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun resolveUrl(url: String?): String {
        val clean = url?.trim().orEmpty()
        return if (isValidHttpUrl(clean)) clean else DEFAULT_AVATAR_URL
    }

    fun create3DFrame(
        context: Context,
        sizePx: Int,
        accentHex: String = "#38BDF8"
    ): Pair<FrameLayout, ImageView> {
        val outer = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
            setPadding(8, 8, 8, 8)
            elevation = 14f
            translationZ = 8f

            val shadow = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#090D16"))
            }
            val rim = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#FFFFFF"),
                    Color.parseColor(accentHex),
                    Color.parseColor("#1E293B")
                )
            ).apply {
                shape = GradientDrawable.OVAL
            }
            val innerWell = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1E293B"))
            }

            background = LayerDrawable(arrayOf(shadow, rim, innerWell)).apply {
                setLayerInset(1, 0, 0, 4, 4)
                setLayerInset(2, 6, 6, 10, 10)
            }
        }

        val imageView = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            setImageResource(android.R.drawable.sym_def_app_icon)
        }

        outer.addView(imageView)
        return outer to imageView
    }

    fun loadInto(
        context: Context,
        url: String?,
        imageView: ImageView,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val targetUrl = resolveUrl(url)
        imageView.tag = targetUrl

        memoryCache.get(targetUrl)?.let { cached ->
            imageView.setImageBitmap(cached)
            onResult?.invoke(true, "Memory cache")
            return
        }

        val cacheFile = cacheFileFor(context, targetUrl)
        executor.execute {
            var bmp: Bitmap? = null
            var status = "OK"

            if (cacheFile.exists() && cacheFile.length() > 0) {
                bmp = BitmapFactory.decodeFile(cacheFile.absolutePath)
                if (bmp == null) {
                    cacheFile.delete()
                } else {
                    status = "Disk cache"
                }
            }

            if (bmp == null) {
                val (downloaded, reason) = downloadBitmap(targetUrl, cacheFile)
                bmp = downloaded
                status = reason
            }

            if (bmp == null && targetUrl != DEFAULT_AVATAR_URL) {
                val defaultCache = cacheFileFor(context, DEFAULT_AVATAR_URL)
                bmp = memoryCache.get(DEFAULT_AVATAR_URL)
                    ?: if (defaultCache.exists()) BitmapFactory.decodeFile(defaultCache.absolutePath) else null
                if (bmp == null) {
                    bmp = downloadBitmap(DEFAULT_AVATAR_URL, defaultCache).first
                }
                if (bmp != null) {
                    memoryCache.put(DEFAULT_AVATAR_URL, bmp)
                }
            }

            if (bmp != null) {
                memoryCache.put(targetUrl, bmp)
                mainHandler.post {
                    if (imageView.tag == targetUrl) {
                        imageView.setImageBitmap(bmp)
                    }
                    onResult?.invoke(true, status)
                }
            } else {
                mainHandler.post {
                    onResult?.invoke(false, status)
                }
            }
        }
    }

    fun isValidHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    private fun downloadBitmap(urlStr: String, outFile: File): Pair<Bitmap?, String> {
        return try {
            val encodedUrl = urlStr.replace(" ", "%20")
            val conn = (URL(encodedUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 10; Mobile)")
                setRequestProperty("Accept", "image/*,*/*;q=0.8")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return null to "HTTP $code"
            }

            conn.inputStream.use { input ->
                outFile.parentFile?.mkdirs()
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            conn.disconnect()

            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeFile(outFile.absolutePath, opts)
            if (bmp == null) {
                outFile.delete()
                null to "Decode failed"
            } else {
                bmp to "Downloaded (HTTP $code)"
            }
        } catch (e: Exception) {
            null to (e.message ?: "Network error")
        }
    }

    private fun cacheFileFor(context: Context, url: String): File {
        val digest = MessageDigest.getInstance("MD5").digest(url.toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }
        return File(context.cacheDir, "avatars/$hex.img")
    }
}
