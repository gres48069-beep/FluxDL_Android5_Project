package com.fluxdl.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newCachedThreadPool()
    private val engineLock = ReentrantReadWriteLock()

    @Volatile
    private var engineReady = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestStoragePermissionIfNeeded()

        webView = WebView(this).apply {
            setBackgroundColor(0xFF07080D.toInt())
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                useWideViewPort = true
                loadWithOverviewMode = true
                cacheMode = WebSettings.LOAD_DEFAULT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
            }
            addJavascriptInterface(AndroidBridge(), "AndroidDL")
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            loadUrl("file:///android_asset/index.html")
        }

        setContentView(webView)
        initDownloadEngine()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun requestStoragePermissionIfNeeded() {
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.M..Build.VERSION_CODES.P) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    1001
                )
            }
        }
    }

    private fun getDownloadDir(): File {
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(base, "FluxDL")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun initDownloadEngine() {
        executor.execute {
            try {
                emitJs("onEngineStatus", JSONObject().put("state", "init").put("msg", "Initializing yt-dlp..."))
                val updateError = engineLock.write {
                    YoutubeDL.getInstance().init(applicationContext)
                    try {
                        FFmpeg.getInstance().init(applicationContext)
                    } catch (e: Exception) {
                        Log.w("FluxDL", "FFmpeg init warning: ${e.message}")
                    }

                    try {
                        YoutubeDL.getInstance().updateYoutubeDL(
                            applicationContext,
                            YoutubeDL.UpdateChannel.STABLE
                        )
                        null
                    } catch (e: Exception) {
                        Log.w("FluxDL", "Automatic yt-dlp update failed", e)
                        e.message ?: "Update failed"
                    }
                }
                engineReady = true
                val status = JSONObject()
                    .put("state", "ready")
                    .put("msg", updateError?.let { "yt-dlp ready; update failed: $it" } ?: "yt-dlp updated")
                emitJs("onEngineStatus", status)
            } catch (e: Exception) {
                Log.e("FluxDL", "Engine init failed", e)
                emitJs(
                    "onEngineStatus",
                    JSONObject().put("state", "error").put("msg", e.message ?: "Init failed")
                )
            }
        }
    }

    private fun emitJs(fnName: String, payload: JSONObject) {
        val safeJson = JSONObject.quote(payload.toString())
        mainHandler.post {
            try {
                webView.evaluateJavascript(
                    "if (window.$fnName) { window.$fnName(JSON.parse($safeJson)); }",
                    null
                )
            } catch (_: Exception) {}
        }
    }

    private fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "00:00"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%02d:%02d", m, s)
    }

    private fun detectPlatform(url: String, extractor: String): String {
        val hay = "$url $extractor".lowercase()
        return when {
            "youtu" in hay -> "youtube"
            "insta" in hay -> "instagram"
            "tiktok" in hay -> "tiktok"
            "facebook" in hay || "fb.watch" in hay -> "facebook"
            "twitter" in hay || "x.com" in hay -> "x"
            "reddit" in hay || "redd.it" in hay -> "reddit"
            "pinterest" in hay || "pin.it" in hay -> "pinterest"
            else -> "youtube"
        }
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun isEngineReady(): Boolean = engineReady

        @JavascriptInterface
        fun updateEngine() {
            executor.execute {
                if (!engineReady) {
                    emitJs("onEngineStatus", JSONObject().put("state", "init").put("msg", "Engine is still initializing"))
                    return@execute
                }
                try {
                    emitJs("onEngineStatus", JSONObject().put("state", "updating").put("msg", "Updating yt-dlp..."))
                    engineLock.write {
                        YoutubeDL.getInstance().updateYoutubeDL(
                            applicationContext,
                            YoutubeDL.UpdateChannel.STABLE
                        )
                    }
                    emitJs("onEngineStatus", JSONObject().put("state", "ready").put("msg", "yt-dlp updated"))
                } catch (e: Exception) {
                    Log.e("FluxDL", "yt-dlp update failed", e)
                    emitJs("onEngineStatus", JSONObject().put("state", "ready").put("msg", "Update failed: ${e.message ?: "Unknown error"}"))
                }
            }
        }

        @JavascriptInterface
        fun openDownloadsFolder() {
            try {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(
                        android.net.Uri.fromFile(getDownloadDir()),
                        "*/*"
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(intent, "FluxDL Downloads"))
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun analyzeUrl(url: String) {
            executor.execute {
                if (!engineReady) {
                    emitJs("onAnalyzeError", JSONObject().put("error", "المحرك لا يزال قيد التهيئة، انتظر ثوانٍ / Engine initializing..."))
                    return@execute
                }
                try {
                    val req = YoutubeDLRequest(url.trim()).apply {
                        addOption("--dump-single-json")
                        addOption("--no-playlist")
                        addOption("--no-warnings")
                        addOption("--socket-timeout", "30")
                        addOption("--retries", "10")
                        addOption("--fragment-retries", "10")
                        addOption("--extractor-retries", "3")
                    }
                    val resp = engineLock.read { YoutubeDL.getInstance().execute(req) }
                    val json = JSONObject(resp.out.trim())

                    val title = json.optString("title", "Video")
                    val uploader = json.optString("uploader", json.optString("channel", ""))
                    val durationSec = json.optLong("duration", 0L)
                    val thumbnail = json.optString("thumbnail", "")
                    val extractor = json.optString("extractor", "")
                    val viewCount = json.optLong("view_count", 0L)
                    val webpageUrl = json.optString("webpage_url", url.trim())

                    val heightsSet = mutableSetOf<Int>()
                    val audioLangSet = mutableSetOf<String>()
                    val formats = json.optJSONArray("formats") ?: JSONArray()
                    val sizeMap = mutableMapOf<Int, Double>()

                    for (i in 0 until formats.length()) {
                        val f = formats.optJSONObject(i) ?: continue
                        val h = f.optInt("height", 0)
                        val vcodec = f.optString("vcodec", "none")
                        val acodec = f.optString("acodec", "none")
                        val lang = f.optString("language", "")
                        val fs = f.optLong("filesize", f.optLong("filesize_approx", 0L))

                        if (h > 0 && vcodec != "none") {
                            heightsSet.add(h)
                            if (fs > 0L) {
                                val mb = fs / (1024.0 * 1024.0)
                                val prev = sizeMap[h] ?: 0.0
                                if (mb > prev) sizeMap[h] = mb
                            }
                        }
                        if (acodec != "none" && lang.isNotEmpty() && lang != "null") {
                            audioLangSet.add(lang)
                        }
                    }

                    val sortedHeights = heightsSet.sortedDescending()
                    val resArr = JSONArray()
                    if (sortedHeights.isEmpty()) {
                        resArr.put(JSONObject().put("height", 720).put("label", "720p").put("mb", 0))
                        resArr.put(JSONObject().put("height", 480).put("label", "480p").put("mb", 0))
                    } else {
                        for (h in sortedHeights.take(8)) {
                            val mb = Math.round((sizeMap[h] ?: 0.0) * 10.0) / 10.0
                            resArr.put(JSONObject().put("height", h).put("label", "${h}p").put("mb", mb))
                        }
                    }

                    val audioLangArr = JSONArray()
                    audioLangArr.put("orig")
                    for (code in audioLangSet) {
                        if (code != "orig") audioLangArr.put(code)
                    }

                    val subLangArr = JSONArray()
                    subLangArr.put("none")
                    val subsObj = json.optJSONObject("subtitles")
                    if (subsObj != null) {
                        val keys = subsObj.keys()
                        var count = 0
                        while (keys.hasNext() && count < 10) {
                            subLangArr.put(keys.next())
                            count++
                        }
                    }
                    val autoObj = json.optJSONObject("automatic_captions")
                    if (autoObj != null) {
                        for (pref in listOf("ar", "en", "fr", "es")) {
                            if (autoObj.has(pref) && !(subsObj?.has(pref) ?: false)) {
                                subLangArr.put(pref)
                            }
                        }
                    }

                    val result = JSONObject().apply {
                        put("url", webpageUrl)
                        put("platform", detectPlatform(webpageUrl, extractor))
                        put("title", title)
                        put("author", uploader)
                        put("duration", formatDuration(durationSec))
                        put("views", if (viewCount > 0) String.format("%,d", viewCount) else "")
                        put("thumbnail", thumbnail)
                        put("resolutions", resArr)
                        put("audioLangs", audioLangArr)
                        put("subLangs", subLangArr)
                    }
                    emitJs("onAnalyzeResult", result)
                } catch (e: Exception) {
                    Log.e("FluxDL", "analyzeUrl failed", e)
                    emitJs("onAnalyzeError", JSONObject().put("error", e.message ?: "Failed to fetch video info"))
                }
            }
        }

        @JavascriptInterface
        fun searchVideos(query: String, platform: String) {
            executor.execute {
                if (!engineReady) {
                    emitJs("onSearchError", JSONObject().put("error", "المحرك لا يزال قيد التهيئة / Engine initializing..."))
                    return@execute
                }
                val q = query.trim()
                if (q.isEmpty()) {
                    emitJs("onSearchResults", JSONObject().put("items", JSONArray()))
                    return@execute
                }
                try {
                    val searchPrefix = when (platform.lowercase()) {
                        "soundcloud" -> "scsearch10:$q"
                        else -> "ytsearch12:$q"
                    }
                    val req = YoutubeDLRequest(searchPrefix).apply {
                        addOption("--dump-json")
                        addOption("--flat-playlist")
                        addOption("--no-warnings")
                        addOption("--socket-timeout", "30")
                        addOption("--retries", "10")
                        addOption("--extractor-retries", "3")
                    }
                    val resp = engineLock.read { YoutubeDL.getInstance().execute(req) }
                    val items = JSONArray()
                    val lines = resp.out.split("\n")
                    for (line in lines) {
                        val trimmed = line.trim()
                        if (!trimmed.startsWith("{")) continue
                        try {
                            val obj = JSONObject(trimmed)
                            val id = obj.optString("id", "")
                            var vUrl = obj.optString("url", obj.optString("webpage_url", ""))
                            if (vUrl.isNotEmpty() && !vUrl.startsWith("http") && id.isNotEmpty()) {
                                vUrl = "https://www.youtube.com/watch?v=$id"
                            }
                            if (vUrl.isEmpty() && id.isNotEmpty()) {
                                vUrl = "https://www.youtube.com/watch?v=$id"
                            }
                            val title = obj.optString("title", "Video")
                            val author = obj.optString("channel", obj.optString("uploader", ""))
                            val dur = formatDuration(obj.optLong("duration", 0L))
                            val views = obj.optLong("view_count", 0L)
                            var thumb = obj.optString("thumbnail", "")
                            if (thumb.isEmpty()) {
                                val thumbs = obj.optJSONArray("thumbnails")
                                if (thumbs != null && thumbs.length() > 0) {
                                    thumb = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "") ?: ""
                                }
                            }
                            if (thumb.isEmpty() && id.isNotEmpty() && "youtu" in vUrl) {
                                thumb = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
                            }
                            items.put(JSONObject().apply {
                                put("id", id.ifEmpty { vUrl })
                                put("url", vUrl)
                                put("platform", detectPlatform(vUrl, platform))
                                put("title", title)
                                put("author", author)
                                put("duration", dur)
                                put("views", if (views > 0) String.format("%,d", views) else "")
                                put("thumbnail", thumb)
                            })
                        } catch (_: Exception) {}
                    }
                    emitJs("onSearchResults", JSONObject().put("items", items))
                } catch (e: Exception) {
                    Log.e("FluxDL", "searchVideos failed", e)
                    emitJs("onSearchError", JSONObject().put("error", e.message ?: "Search failed"))
                }
            }
        }

        @JavascriptInterface
        fun startDownload(
            jobId: String,
            url: String,
            title: String,
            mode: String,
            qualityHeight: Int,
            audioLang: String,
            subLang: String
        ) {
            executor.execute {
                if (!engineReady) {
                    emitJs(
                        "onDownloadError",
                        JSONObject().put("jobId", jobId).put("error", "Engine not ready yet")
                    )
                    return@execute
                }
                try {
                    val outDir = getDownloadDir()
                    val safeTemplate = File(outDir, "%(title).120s.%(ext)s").absolutePath
                    val req = YoutubeDLRequest(url.trim()).apply {
                        addOption("--no-playlist")
                        addOption("--no-warnings")
                        addOption("--no-mtime")
                        addOption("--socket-timeout", "30")
                        addOption("--retries", "10")
                        addOption("--fragment-retries", "10")
                        addOption("--extractor-retries", "3")
                        addOption("-o", safeTemplate)

                        if (mode == "audio") {
                            addOption("-x")
                            addOption("--audio-format", "mp3")
                            addOption("--audio-quality", "0")
                        } else {
                            val h = if (qualityHeight > 0) qualityHeight else 720
                            val fmt = if (audioLang.isNotEmpty() && audioLang != "orig") {
                                "bestvideo[height<=$h]+bestaudio[language^=$audioLang]/bestvideo[height<=$h]+bestaudio/best[height<=$h]/best"
                            } else {
                                "bestvideo[height<=$h]+bestaudio/best[height<=$h]/best"
                            }
                            addOption("-f", fmt)
                            addOption("--merge-output-format", "mp4")

                            if (subLang.isNotEmpty() && subLang != "none") {
                                addOption("--write-subs")
                                addOption("--write-auto-subs")
                                addOption("--sub-langs", subLang)
                                addOption("--embed-subs")
                            }
                        }
                    }

                    engineLock.read {
                        YoutubeDL.getInstance().execute(req, jobId) { progress, etaInSeconds, line ->
                            emitJs(
                                "onDownloadProgress",
                                JSONObject().apply {
                                    put("jobId", jobId)
                                    put("progress", if (progress < 0f) 0f else progress.toDouble())
                                    put("eta", etaInSeconds)
                                    put("line", line ?: "")
                                }
                            )
                        }
                    }

                    // Scan Downloads/FluxDL so the video shows up in Android Gallery immediately
                    val files = outDir.listFiles()?.map { it.absolutePath }?.toTypedArray()
                    if (!files.isNullOrEmpty()) {
                        MediaScannerConnection.scanFile(applicationContext, files, null, null)
                    }

                    emitJs(
                        "onDownloadComplete",
                        JSONObject().apply {
                            put("jobId", jobId)
                            put("title", title)
                            put("folder", outDir.absolutePath)
                        }
                    )
                } catch (e: Exception) {
                    Log.e("FluxDL", "Download failed for $jobId", e)
                    emitJs(
                        "onDownloadError",
                        JSONObject().apply {
                            put("jobId", jobId)
                            put("error", e.message ?: "Download failed")
                        }
                    )
                }
            }
        }

        @JavascriptInterface
        fun cancelDownload(jobId: String) {
            try {
                YoutubeDL.getInstance().destroyProcessById(jobId)
            } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        webView.destroy()
        super.onDestroy()
    }
}
