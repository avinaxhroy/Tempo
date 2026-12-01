package me.avinas.tempo.ui.spotlight

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Controller for handling audio playback in Spotlight Stories.
 * Manages 30-second song previews with specific volume ramps and global mute state.
 */
class SpotlightAudioController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private var player: ExoPlayer? = null
    private var preloadPlayer: ExoPlayer? = null
    private var volumeRampJob: Job? = null
    
    // Global mute state
    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()
    
    // Current track being played
    private var currentUrl: String? = null
    private var preloadedUrl: String? = null
    
    // Last URL that successfully played (fallback for expired URLs)
    private var lastWorkingUrl: String? = null
    
    // State to track if we should be playing (independent of mute)
    private var isPlayingState = false
    private var currentTargetVolume: Float = 0.7f
    private var pausedByAudioFocus = false

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (isPlayingState) {
                    pausedByAudioFocus = true
                    volumeRampJob?.cancel()
                    player?.pause()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (!_isMuted.value && isPlayingState) {
                    rampVolume(player?.volume ?: currentTargetVolume, currentTargetVolume * 0.25f, 250)
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByAudioFocus && isPlayingState) {
                    pausedByAudioFocus = false
                    resume()
                } else if (!_isMuted.value && isPlayingState) {
                    rampVolume(player?.volume ?: 0f, currentTargetVolume, 350)
                }
            }
        }
    }
    
    // Error callback for notifying UI of playback failures
    var onPlaybackError: ((Exception) -> Unit)? = null

    init {
        initializePlayer()
    }

    private fun initializePlayer() {
        if (player == null) {
            player = createPlayer()
        }
    }

    private fun createPlayer(): ExoPlayer {
        lateinit var instance: ExoPlayer
        instance = ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            volume = if (_isMuted.value) 0f else 0.3f // Start low for fade-in
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (instance !== player) return
                    when (playbackState) {
                        Player.STATE_BUFFERING -> android.util.Log.d("SpotlightAudio", "Player: BUFFERING")
                        Player.STATE_READY -> {
                            android.util.Log.d("SpotlightAudio", "Player: READY (PlayWhenReady=${instance.playWhenReady})")
                            // Mark this URL as working
                            currentUrl?.let { lastWorkingUrl = it }
                        }
                        Player.STATE_ENDED -> {
                            android.util.Log.d("SpotlightAudio", "Player: ENDED")
                            isPlayingState = false
                        }
                        Player.STATE_IDLE -> android.util.Log.d("SpotlightAudio", "Player: IDLE")
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (instance === preloadPlayer) {
                        android.util.Log.w("SpotlightAudio", "Preload Error: ${error.message}")
                        preloadedUrl = null
                        return
                    }
                    if (instance !== player) return
                    android.util.Log.e("SpotlightAudio", "Player Error: ${error.message}", error)
                    isPlayingState = false
                    onPlaybackError?.invoke(error)
                    // If this URL failed, try falling back to last working URL
                    val failedUrl = currentUrl
                    if (failedUrl != null && lastWorkingUrl != null && lastWorkingUrl != failedUrl) {
                        android.util.Log.d("SpotlightAudio", "Falling back to last working URL")
                        playUrl(lastWorkingUrl!!, startVolume = 0.1f, targetVolume = currentTargetVolume, fadeDurationMs = 500)
                    }
                }
            })
        }
        return instance
    }

    /**
     * Start playing a preview URL with a gentle fade-in (Slide 1 behavior).
     * Used for the "Setup" slide; ducks smoothly back down when swiping back from highlight.
     */
    fun playSetup(url: String) {
        currentTargetVolume = 0.3f
        if (currentUrl == url && isPlayingState) {
            if (!_isMuted.value) {
                rampVolume(currentVolume = player?.volume ?: 0.3f, targetVolume = 0.3f, durationMs = 500)
            }
            return
        }
        playUrl(url, startVolume = 0.1f, targetVolume = 0.3f, fadeDurationMs = 500)
    }

    /**
     * Ramp up volume for the "Highlight" slide (Slide 2 behavior).
     * Continues playing existing track but increases volume.
     */
    fun playHighlight(url: String) {
        currentTargetVolume = 0.7f
        if (currentUrl != url || !isPlayingState) {
            // New track OR preloaded but not playing -> Start from scratch
            playUrl(url, startVolume = 0.1f, targetVolume = 0.7f, fadeDurationMs = 500)
        } else {
            // Check if user is muted
            if (_isMuted.value) return 
            
            // Already playing, just ramp up volume
            rampVolume(currentVolume = player?.volume ?: 0f, targetVolume = 0.7f, durationMs = 1000)
        }
    }

    /**
     * Stop playback immediately (on slide exit).
     */
    fun stop() {
        isPlayingState = false
        pausedByAudioFocus = false
        volumeRampJob?.cancel()
        player?.stop()
        currentUrl = null
        abandonAudioFocus()
    }

    /**
     * Temporarily pause playback (e.g. when the Activity is backgrounded or story paused) while
     * preserving [isPlayingState] so [resume] can continue if audio was active.
     */
    fun pause() {
        pausedByAudioFocus = false
        volumeRampJob?.cancel()
        player?.pause()
    }

    /**
     * Resume playback after [pause] if a track was actively playing.
     */
    fun resume() {
        if (!isPlayingState || currentUrl == null) return
        val activePlayer = player ?: return
        pausedByAudioFocus = false
        if (!_isMuted.value) {
            requestAudioFocus()
            val curVol = activePlayer.volume
            if (curVol < currentTargetVolume * 0.8f) {
                rampVolume(curVol, currentTargetVolume, 350)
            }
        } else {
            activePlayer.volume = 0f
        }
        activePlayer.play()
    }

    /**
     * Fade out and stop (gentler exit).
     */
    fun fadeOutAndStop() {
        isPlayingState = false
        pausedByAudioFocus = false
        volumeRampJob?.cancel()
        
        if (_isMuted.value || player == null) {
            stop()
            return
        }
        
        volumeRampJob = scope.launch {
            val startVol = player?.volume ?: 0f
            val steps = 10
            for (i in 1..steps) {
                val progress = i.toFloat() / steps
                player?.volume = max(0f, startVol * (1 - progress))
                delay(50)
            }
            stop()
        }
    }

    /**
     * Toggle mute state.
     */
    fun toggleMute() {
        _isMuted.value = !_isMuted.value
        if (_isMuted.value) {
            volumeRampJob?.cancel()
            player?.volume = 0f
            abandonAudioFocus()
        } else {
            // Unmute - ramp smoothly from silence up to currentTargetVolume
            if (isPlayingState) {
                requestAudioFocus()
                rampVolume(player?.volume ?: 0f, currentTargetVolume, 450)
            }
        }
    }

    /**
     * Preload a track so it's ready to play immediately.
     */
    fun prepare(url: String) {
        if (currentUrl == url) return // Already prepared/playing this one
        
        currentUrl = url
        val mediaItem = MediaItem.fromUri(url)
        player?.setMediaItem(mediaItem)
        player?.prepare() // Starts buffering
        // playWhenReady is false by default, so it won't start playing yet
    }

    /**
     * Preload the next upcoming track on a standby player so slide transitions start without
     * waiting for initial buffering.
     */
    fun preloadNext(url: String) {
        if (url.isBlank() || url == currentUrl || url == preloadedUrl) return

        val standby = preloadPlayer ?: createPlayer().also { preloadPlayer = it }
        standby.stop()
        standby.playWhenReady = false
        standby.volume = 0f
        standby.setMediaItem(MediaItem.fromUri(url))
        standby.prepare()
        preloadedUrl = url
    }

    private fun playUrl(url: String, startVolume: Float, targetVolume: Float, fadeDurationMs: Long) {
        volumeRampJob?.cancel()
        val activePlayer = player ?: createPlayer().also { player = it }
        val wasPreloaded = url == preloadedUrl && preloadPlayer != null
        val needsPrepare = currentUrl != url

        currentUrl = url
        currentTargetVolume = targetVolume
        isPlayingState = true
        pausedByAudioFocus = false

        if (wasPreloaded) {
            val readyPlayer = preloadPlayer!!
            activePlayer.playWhenReady = false
            activePlayer.stop()
            preloadPlayer = activePlayer
            player = readyPlayer
            preloadedUrl = null
            readyPlayer.seekTo(0)
        } else if (needsPrepare) {
            val mediaItem = MediaItem.fromUri(url)
            activePlayer.setMediaItem(mediaItem)
            activePlayer.prepare()
        } else {
            // Same URL but player may have ended or stopped — restart from beginning
            activePlayer.seekTo(0)
        }

        val currentPlayer = player
        if (_isMuted.value) {
            currentPlayer?.volume = 0f
            android.util.Log.d("SpotlightAudio", "Play requested but MUTED")
        } else {
            requestAudioFocus()
            currentPlayer?.volume = startVolume
            android.util.Log.d("SpotlightAudio", "Starting playback: $url (Vol: $startVolume -> $targetVolume)")
            rampVolume(startVolume, targetVolume, fadeDurationMs)
        }

        currentPlayer?.play()
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
                .also { focusRequest = it }
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            )
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(focusChangeListener)
        }
    }

    private fun rampVolume(currentVolume: Float, targetVolume: Float, durationMs: Long) {
        if (_isMuted.value) return
        volumeRampJob?.cancel()
        
        volumeRampJob = scope.launch {
            try {
                val steps = 20
                val delayStep = max(10L, durationMs / steps)
                val volStep = (targetVolume - currentVolume) / steps
                
                android.util.Log.d("SpotlightAudio", "Ramping volume: $currentVolume -> $targetVolume in ${steps} steps")
                
                var vol = currentVolume
                for (i in 1..steps) {
                    if (_isMuted.value) break // Stop ramping if muted mid-way
                    
                    vol += volStep
                    val clampedVol = min(1f, max(0f, vol))
                    player?.volume = clampedVol
                    delay(delayStep)
                }
                // Snap to target volume at end of ramp
                if (!_isMuted.value) {
                    player?.volume = targetVolume
                    android.util.Log.d("SpotlightAudio", "Volume ramp complete: $targetVolume")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                 android.util.Log.e("SpotlightAudio", "Volume ramp failed", e)
                 // Safety fallback
                 if (!_isMuted.value) player?.volume = targetVolume
            }
        }
    }

    fun release() {
        isPlayingState = false
        currentUrl = null
        volumeRampJob?.cancel()
        abandonAudioFocus()
        player?.release()
        player = null
        preloadPlayer?.release()
        preloadPlayer = null
        preloadedUrl = null
    }
}
