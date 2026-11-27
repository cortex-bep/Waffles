package com.waffly.aruu

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer

/** Latest decoded PCM energy sample shared with the WebView Ambient Mode renderer. */
internal object PlaybackAudioTap {
    @Volatile var rms: Float = 0f
    @Volatile var available: Boolean = false
    @Volatile var enabled: Boolean = false
}

/** Pass-through PCM tap: measures level, then copies every sample unchanged to output. */
@OptIn(UnstableApi::class)
private class AmbientAudioLevelProcessor : BaseAudioProcessor() {
    private var sampleEncoding: PcmSampleEncoding? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleEncoding = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_8BIT -> PcmSampleEncoding.U8
            C.ENCODING_PCM_16BIT -> PcmSampleEncoding.S16_LE
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> PcmSampleEncoding.S16_BE
            C.ENCODING_PCM_24BIT -> PcmSampleEncoding.S24_LE
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> PcmSampleEncoding.S24_BE
            C.ENCODING_PCM_32BIT -> PcmSampleEncoding.S32_LE
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> PcmSampleEncoding.S32_BE
            C.ENCODING_PCM_FLOAT -> PcmSampleEncoding.F32_LE
            C.ENCODING_PCM_FLOAT_BIG_ENDIAN -> PcmSampleEncoding.F32_BE
            C.ENCODING_PCM_DOUBLE -> PcmSampleEncoding.F64_LE
            C.ENCODING_PCM_DOUBLE_BIG_ENDIAN -> PcmSampleEncoding.F64_BE
            else -> null
        }
        PlaybackAudioTap.available = sampleEncoding != null
        return if (sampleEncoding != null) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size <= 0) return
        if (PlaybackAudioTap.enabled) {
            sampleEncoding?.let { PlaybackAudioTap.rms = PcmRms.measure(inputBuffer, it) }
        }
        val output = replaceOutputBuffer(size)
        output.put(inputBuffer)
        output.flip()
    }
}

/** Owns the single app-wide playback engine and Android media session. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var mediaSession: MediaSession? = null
    private lateinit var prefs: SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private val persistTask = object : Runnable {
        override fun run() {
            persistPlaybackState()
            if (::player.isInitialized && player.isPlaying) handler.postDelayed(this, 10_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Waffly-aruu/0.1 Android Media3")
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(25_000)
            .setAllowCrossProtocolRedirects(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // retain a useful forward buffer for mobile networks
                60_000, // maximum buffer
                1_000,  // start promptly when enough data is available
                3_000   // require a little more data after rebuffering
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val audioLevelProcessor = AmbientAudioLevelProcessor()
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParameters: Boolean
            ): AudioSink {
                // Audio processing is PCM-only. This processor is transparent to the samples;
                // it observes decoded audio for Ambient Mode and copies it unchanged.
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                    .setAudioProcessors(arrayOf(audioLevelProcessor))
                    .build()
            }
        }

        player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, httpFactory)))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true) // Android audio focus is handled by Media3
            .setHandleAudioBecomingNoisy(true)          // pause if headphones are unplugged
            .build()

        // Preserve the best supported source track. The PCM tap requires the decoded
        // processing path, so hardware audio offload is not requested for this build.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setForceHighestSupportedBitrate(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    handler.removeCallbacks(persistTask)
                    handler.postDelayed(persistTask, 10_000L)
                } else {
                    handler.removeCallbacks(persistTask)
                    persistPlaybackState()
                }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = persistPlaybackState()
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) = persistPlaybackState()
        })

        restorePausedTrack()
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    private fun restorePausedTrack() {
        val url = prefs.getString(KEY_URL, null) ?: return
        if (url.isBlank()) return
        val metadata = MediaMetadata.Builder()
            .setTitle(prefs.getString(KEY_TITLE, "Waffly-aruu"))
            .setArtist(prefs.getString(KEY_ARTIST, ""))
            .build()
        val item = MediaItem.Builder().setUri(url).setMediaId(url).setMediaMetadata(metadata).build()
        player.setMediaItem(item, prefs.getLong(KEY_POSITION, 0L).coerceAtLeast(0L))
        player.prepare() // restore position, but never resume audio without a user action
        player.pause()
    }

    private fun persistPlaybackState() {
        if (!::player.isInitialized) return
        val item = player.currentMediaItem ?: return
        val metadata = item.mediaMetadata
        prefs.edit()
            .putString(KEY_URL, item.localConfiguration?.uri?.toString())
            .putString(KEY_TITLE, metadata.title?.toString().orEmpty())
            .putString(KEY_ARTIST, metadata.artist?.toString().orEmpty())
            .putLong(KEY_POSITION, player.currentPosition.coerceAtLeast(0L))
            .apply()
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        persistPlaybackState()
        // Do not stop while audio is active: the media session owns background playback.
        if (!player.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        persistPlaybackState()
        mediaSession?.run { release() }
        mediaSession = null
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    companion object {
        private const val PREFS = "waffly_playback"
        private const val KEY_URL = "last_url"
        private const val KEY_TITLE = "last_title"
        private const val KEY_ARTIST = "last_artist"
        private const val KEY_POSITION = "last_position"
    }
}
