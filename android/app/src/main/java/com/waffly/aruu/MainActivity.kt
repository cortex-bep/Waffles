package com.waffly.aruu

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.database.Cursor
import android.provider.OpenableColumns
import java.util.concurrent.ConcurrentHashMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.Executor

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val directExecutor = Executor { it.run() }
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    // WebView JavaScript interfaces run off the UI thread; use a concurrent map.
    private val localUrisByKey = ConcurrentHashMap<String, Uri>()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView?, callback: ValueCallback<Array<Uri>>?, params: FileChooserParams?
                ): Boolean {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = callback
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "audio/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    startActivityForResult(intent, FILE_PICK_REQUEST)
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return true
                    // The JavaScript bridge is privileged. Keep top-level navigation inside
                    // the bundled app so a remote page cannot inherit that bridge.
                    val isBundledPlayer = uri.scheme == "file" &&
                        uri.host.isNullOrEmpty() &&
                        uri.path == "/android_asset/index.html"
                    return !isBundledPlayer
                }
            }
            addJavascriptInterface(NativePlaybackBridge(), "WafflyAndroid")
        }
        setContentView(webView)
        connectPlaybackSession()
    }

    @Deprecated("Activity result API retained for compatibility with the WebView file chooser")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != FILE_PICK_REQUEST) return
        val callback = filePathCallback ?: return
        filePathCallback = null
        if (resultCode != RESULT_OK || data == null) { callback.onReceiveValue(null); return }
        val uris = ArrayList<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } ?: data.data?.let { uris.add(it) }
        for ((index, uri) in uris.withIndex()) {
            val persisted = try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: Exception) { false }
            if (persisted) rememberPersistedLocalUri(uri)
            val (name, size) = queryLocalFile(uri)
            if (name.isNotBlank()) {
                localUrisByKey[localUriKey(name, size, index)] = uri
                // Some document providers do not expose a size column.
                localUrisByKey[localUriKey(name, -1L, index)] = uri
            }
        }
        callback.onReceiveValue(uris.toTypedArray())
    }

    private fun queryLocalFile(uri: Uri): Pair<String, Long> {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                val name = cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)).orEmpty()
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else -1L
                name to size
            } else "" to -1L
        } catch (_: Exception) { "" to -1L } finally { cursor?.close() }
    }

    private fun localUriKey(name: String, size: Long, index: Int): String = "$name|$size|$index"

    private fun rememberPersistedLocalUri(uri: Uri) {
        val prefs = getSharedPreferences(LOCAL_FILE_PREFS, MODE_PRIVATE)
        val saved = (prefs.getStringSet(KEY_LOCAL_URIS, emptySet()) ?: emptySet()).toMutableSet()
        saved.add(uri.toString())
        prefs.edit().putStringSet(KEY_LOCAL_URIS, saved).apply()
    }

    private fun isKnownLocalUri(uri: Uri): Boolean {
        if (localUrisByKey.values.any { it == uri }) return true
        val saved = getSharedPreferences(LOCAL_FILE_PREFS, MODE_PRIVATE)
            .getStringSet(KEY_LOCAL_URIS, emptySet()) ?: emptySet()
        return saved.contains(uri.toString())
    }

    private fun isAllowedMediaUri(raw: String): Boolean {
        if (raw.isBlank() || raw.length > 4096) return false
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return false
        return when (uri.scheme?.lowercase()) {
            "https" -> !uri.host.isNullOrBlank()
            "content" -> isKnownLocalUri(uri)
            else -> false
        }
    }

    private fun connectPlaybackSession() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            // A direct executor may invoke this listener on Media3's completion thread.
            // All WebView operations must remain on the Android main thread.
            mainHandler.post {
                if (isFinishing || isDestroyed || !::webView.isInitialized) return@post
                try {
                    controller = future.get()
                    controller?.addListener(playerListener)
                    webView.loadUrl("file:///android_asset/index.html")
                    mainHandler.post(stateTicker)
                } catch (_: Exception) {
                    webView.loadUrl("file:///android_asset/index.html")
                }
            }
        }, directExecutor)
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) { publishState() }
        override fun onIsPlayingChanged(isPlaying: Boolean) { publishState() }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { publishState() }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) { publishError(error.message ?: "Playback error") }
    }

    private val stateTicker = object : Runnable {
        override fun run() {
            publishState()
            mainHandler.postDelayed(this, if (controller?.isPlaying == true) 120L else 500L)
        }
    }

    private fun publishState() {
        val c = controller ?: return
        if (!::webView.isInitialized) return
        val item = c.currentMediaItem
        val metadata = item?.mediaMetadata
        val ready = c.playbackState == Player.STATE_READY
        val playing = c.isPlaying
        val ended = c.playbackState == Player.STATE_ENDED
        val payload = JSONObject().apply {
            put("src", item?.localConfiguration?.uri?.toString().orEmpty())
            put("mediaId", item?.mediaId.orEmpty())
            put("title", metadata?.title?.toString().orEmpty())
            put("artist", metadata?.artist?.toString().orEmpty())
            put("art", metadata?.artworkUri?.toString().orEmpty())
            put("position", c.currentPosition.coerceAtLeast(0L))
            put("duration", c.duration.takeIf { it > 0L } ?: 0L)
            put("paused", !playing)
            put("ready", ready)
            put("ended", ended)
            put("buffering", c.playbackState == Player.STATE_BUFFERING)
            put("audioLevel", if (playing && ready && PlaybackAudioTap.available) PlaybackAudioTap.rms else 0f)
            put("audioLevelAvailable", PlaybackAudioTap.available)
        }
        val js = "window.WafflyNative&&window.WafflyNative.onState(${JSONObject.quote(payload.toString())});"
        webView.post { webView.evaluateJavascript(js, null) }
    }

    private fun publishError(message: String) {
        if (!::webView.isInitialized) return
        webView.post {
            webView.evaluateJavascript("window.WafflyNative&&window.WafflyNative.onError(${JSONObject.quote(message)});", null)
        }
    }

    inner class NativePlaybackBridge {
        @JavascriptInterface fun prepare(url: String, title: String, artist: String, artwork: String, positionMs: Long) {
            if (!isAllowedMediaUri(url)) { publishError("This media source is not allowed."); return }
            runOnUiThread {
                val c = controller ?: return@runOnUiThread
                c.pause()
                val safeArtwork = runCatching { Uri.parse(artwork) }.getOrNull()
                    ?.takeIf { it.scheme == "https" && !it.host.isNullOrBlank() }
                val metadata = MediaMetadata.Builder()
                    .setTitle(title.take(512))
                    .setArtist(artist.take(512))
                    .apply { if (safeArtwork != null) setArtworkUri(safeArtwork) }
                    .build()
                val item = MediaItem.Builder().setUri(url).setMediaId(url).setMediaMetadata(metadata).build()
                c.setMediaItem(item, positionMs.coerceAtLeast(0L))
                c.prepare()
                publishState()
            }
        }
        @JavascriptInterface fun setAmbientMeterEnabled(enabled: Boolean) { PlaybackAudioTap.enabled = enabled }
        @JavascriptInterface fun play() { runOnUiThread { controller?.play() } }
        @JavascriptInterface fun pause() { runOnUiThread { controller?.pause() } }
        @JavascriptInterface fun stop() { runOnUiThread { controller?.stop(); publishState() } }
        @JavascriptInterface fun resolveLocalUri(displayName: String, sizeBytes: Long, index: Int): String =
            (localUrisByKey[localUriKey(displayName, sizeBytes, index)]
                ?: localUrisByKey[localUriKey(displayName, -1L, index)])?.toString().orEmpty()
        @JavascriptInterface fun seekTo(positionMs: Long) { runOnUiThread { controller?.seekTo(positionMs.coerceAtLeast(0L)); publishState() } }
        @JavascriptInterface fun seekNext() { runOnUiThread { controller?.seekToNextMediaItem() } }
        @JavascriptInterface fun seekPrevious() { runOnUiThread { controller?.seekToPreviousMediaItem() } }
        @JavascriptInterface fun setUpcoming(json: String) {
            runOnUiThread {
                val c = controller ?: return@runOnUiThread
                if (json.length > 256_000) return@runOnUiThread
                val items = try {
                    val rows = JSONArray(json)
                    val parsed = ArrayList<MediaItem>(rows.length().coerceAtMost(500))
                    for (i in 0 until minOf(rows.length(), 500)) {
                        val row = rows.getJSONObject(i)
                        val url = row.optString("url")
                        if (!isAllowedMediaUri(url)) continue
                        val metadata = MediaMetadata.Builder()
                            .setTitle(row.optString("title").take(512))
                            .setArtist(row.optString("artist").take(512))
                            .apply {
                                val art = row.optString("art")
                                val safeArt = runCatching { Uri.parse(art) }.getOrNull()
                                    ?.takeIf { it.scheme == "https" && !it.host.isNullOrBlank() }
                                if (safeArt != null) setArtworkUri(safeArt)
                            }.build()
                        parsed.add(MediaItem.Builder().setUri(url).setMediaId(url).setMediaMetadata(metadata).build())
                    }
                    parsed
                } catch (_: Exception) {
                    return@runOnUiThread // Preserve the existing queue if the update is malformed.
                }
                val start = (c.currentMediaItemIndex + 1).coerceAtLeast(0)
                if (start < c.mediaItemCount) c.removeMediaItems(start, c.mediaItemCount)
                if (items.isNotEmpty()) c.addMediaItems(items)
            }
        }

    }

    override fun onDestroy() {
        PlaybackAudioTap.enabled = false
        mainHandler.removeCallbacksAndMessages(null)
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        if (::webView.isInitialized) webView.destroy()
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        super.onDestroy()
    }

    companion object {
        private const val FILE_PICK_REQUEST = 4107
        private const val LOCAL_FILE_PREFS = "waffly_local_files"
        private const val KEY_LOCAL_URIS = "persisted_content_uris"
    }
}
