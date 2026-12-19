package com.opencodego.chat.data.speech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

interface AudioRecorder {
    /** Starts capturing a 16 kHz mono WAV recording. Returns false when the mic is unavailable. */
    fun start(): Boolean

    /** Stops recording and returns the finished WAV file, or null if nothing was captured. */
    fun stop(): File?

    fun cancel()
}

/**
 * Captures microphone audio as 16 kHz mono 16-bit PCM wrapped in a WAV container. WAV is accepted
 * by every OpenCode transcription model, and a minute of audio is only about 1.9 MB.
 */
class AndroidAudioRecorder(context: Context) : AudioRecorder {
    private val appContext = context.applicationContext
    private val dir = File(appContext.cacheDir, "dictation").apply { mkdirs() }
    private var record: AudioRecord? = null
    private var worker: Thread? = null
    private var wavFile: File? = null

    @Volatile
    private var running = false

    @Synchronized
    override fun start(): Boolean {
        cancel()
        return try {
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) return false
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer * 2, 4096)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return false
            }
            val file = File(dir, "dictation_${System.currentTimeMillis()}.wav")
            val raf = RandomAccessFile(file, "rw")
            raf.write(ByteArray(WAV_HEADER_SIZE))
            recorder.startRecording()
            record = recorder
            wavFile = file
            running = true
            worker = Thread({
                val buffer = ShortArray(1600)
                try {
                    while (running) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        if (read > 0) {
                            val bytes = ByteArray(read * 2)
                            for (i in 0 until read) {
                                val sample = buffer[i].toInt()
                                bytes[i * 2] = (sample and 0xFF).toByte()
                                bytes[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
                            }
                            raf.write(bytes)
                        } else if (read < 0) {
                            break
                        }
                    }
                } catch (_: Exception) {
                    // Stopping the recorder interrupts read() on some devices; handled below.
                } finally {
                    runCatching { raf.close() }
                }
            }, "opencode-dictation-recorder").apply { start() }
            true
        } catch (e: Exception) {
            cancelInternal()
            false
        }
    }

    @Synchronized
    override fun stop(): File? {
        val recorder = record ?: return null
        running = false
        val file = wavFile
        worker?.let { runCatching { recorder.stop() } }
        worker?.let { runCatching { it.join(1500) } }
        runCatching { recorder.release() }
        record = null
        worker = null
        wavFile = null
        if (file == null || !file.exists()) return null
        return try {
            RandomAccessFile(file, "rw").use { raf ->
                val dataLength = raf.length() - WAV_HEADER_SIZE
                if (dataLength <= 0L) {
                    file.delete()
                    return null
                }
                raf.seek(0)
                raf.write(wavHeader(dataLength.toInt()))
                raf.setLength(WAV_HEADER_SIZE + dataLength)
            }
            file
        } catch (e: Exception) {
            runCatching { file.delete() }
            null
        }
    }

    @Synchronized
    override fun cancel() {
        cancelInternal()
    }

    private fun cancelInternal() {
        running = false
        val recorder = record
        if (recorder != null) {
            runCatching { recorder.stop() }
            worker?.let { runCatching { it.join(600) } }
            runCatching { recorder.release() }
        }
        record = null
        worker = null
        wavFile?.let { runCatching { it.delete() } }
        wavFile = null
    }

    private fun wavHeader(dataLength: Int): ByteArray {
        val byteRate = SAMPLE_RATE * 2
        return ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataLength)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(SAMPLE_RATE)
            putInt(byteRate)
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLength)
        }.array()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val WAV_HEADER_SIZE = 44
    }
}
