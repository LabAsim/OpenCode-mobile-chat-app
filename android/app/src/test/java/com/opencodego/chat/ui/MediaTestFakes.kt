package com.opencodego.chat.ui

import android.net.Uri
import com.opencodego.chat.data.files.DownloadResult
import com.opencodego.chat.data.files.DownloadSaver
import com.opencodego.chat.data.speech.AudioPlayer
import com.opencodego.chat.data.speech.AudioRecorder
import java.io.File

/** Test doubles shared by media ViewModel and Compose tests. */
class FakeAudioPlayer : AudioPlayer {
    var lastFile: File? = null
    var playCount = 0
    var pauseCount = 0
    var resumeCount = 0
    var stopCount = 0
    var releaseCount = 0
    var positionMs = 0
    var preparedDurationMs = 1800
    private var onCompletion: (() -> Unit)? = null

    override fun play(
        file: File,
        onPrepared: (durationMs: Int) -> Unit,
        onCompletion: () -> Unit,
        onError: (Throwable) -> Unit
    ) {
        lastFile = file
        playCount++
        this.onCompletion = onCompletion
        onPrepared(preparedDurationMs)
    }

    override fun pause() {
        pauseCount++
    }

    override fun resume() {
        resumeCount++
    }

    override fun stop() {
        stopCount++
    }

    override fun release() {
        releaseCount++
    }

    override val currentPositionMs: Int
        get() = positionMs

    fun complete() {
        onCompletion?.invoke()
    }
}

class FakeDownloadSaver : DownloadSaver {
    var result: DownloadResult = DownloadResult.Saved("Downloads/Opencode Chat")
    var lastFileName: String? = null
    var lastMimeType: String? = null
    var lastBytes: ByteArray? = null
    var saveCount = 0
    var uriBytes: ByteArray? = null
    var uriSaveResult = true

    override fun save(fileName: String, mimeType: String, bytes: ByteArray): DownloadResult {
        lastFileName = fileName
        lastMimeType = mimeType
        lastBytes = bytes.copyOf()
        saveCount++
        return result
    }

    override fun saveToUri(uri: Uri, bytes: ByteArray): Boolean {
        uriBytes = bytes.copyOf()
        return uriSaveResult
    }
}

class FakeAudioRecorder(private val cacheDir: File) : AudioRecorder {
    var startResult = true
    var startCount = 0
    var stopCount = 0
    var cancelCount = 0
    var recordingActive = false

    override fun start(): Boolean {
        startCount++
        if (!startResult) return false
        recordingActive = true
        return true
    }

    override fun stop(): File? {
        stopCount++
        if (!recordingActive) return null
        recordingActive = false
        val dir = File(cacheDir, "dictation").apply { mkdirs() }
        val file = File(dir, "dictation_test_$stopCount.wav")
        val bytes = ByteArray(44 + 320) { index -> (index % 256).toByte() }
        file.writeBytes(bytes)
        return file
    }

    override fun cancel() {
        cancelCount++
        recordingActive = false
    }
}
