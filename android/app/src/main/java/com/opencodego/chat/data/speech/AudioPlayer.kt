package com.opencodego.chat.data.speech

import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File

/** Small playback abstraction so speech flows can be unit-tested without a real MediaPlayer. */
interface AudioPlayer {
    fun play(
        file: File,
        onPrepared: (durationMs: Int) -> Unit,
        onCompletion: () -> Unit,
        onError: (Throwable) -> Unit
    )

    fun pause()
    fun resume()
    fun stop()
    fun release()
    val currentPositionMs: Int
}

class AndroidAudioPlayer : AudioPlayer {
    private var player: MediaPlayer? = null

    override fun play(
        file: File,
        onPrepared: (durationMs: Int) -> Unit,
        onCompletion: () -> Unit,
        onError: (Throwable) -> Unit
    ) {
        stop()
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { prepared ->
                if (player === prepared) {
                    runCatching { onPrepared(prepared.duration) }
                    runCatching { prepared.start() }
                }
            }
            mp.setOnCompletionListener { completed ->
                if (player === completed) {
                    runCatching { onCompletion() }
                }
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    runCatching { onError(IllegalStateException("Audio playback failed.")) }
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            stop()
            onError(e)
        }
    }

    override fun pause() {
        runCatching { player?.takeIf { it.isPlaying }?.pause() }
    }

    override fun resume() {
        runCatching { player?.takeIf { !it.isPlaying }?.start() }
    }

    override fun stop() {
        val current = player
        player = null
        if (current != null) {
            runCatching { if (current.isPlaying) current.stop() }
            runCatching { current.reset() }
            runCatching { current.release() }
        }
    }

    override fun release() = stop()

    override val currentPositionMs: Int
        get() = runCatching { player?.takeIf { it.isPlaying || it.duration > 0 }?.currentPosition ?: 0 }.getOrDefault(0)
}
