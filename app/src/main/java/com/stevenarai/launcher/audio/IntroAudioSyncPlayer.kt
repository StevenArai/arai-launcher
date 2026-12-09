package com.stevenarai.launcher.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RawRes
import com.stevenarai.launcher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sample-accurate streaming audio player dedicated to the startup intro soundtrack.
 *
 * Preloads and resamples the intro WAV to the device's native mixer sample rate at maximum
 * priority without trimming any leading frames so frame 0 of the Lottie animation stays
 * tightly locked to sample 0 of the hardware [AudioTrack] playback head.
 */
class IntroAudioSyncPlayer(context: Context) {

    private val appContext = context.applicationContext
    private val released = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val completed = AtomicBoolean(false)

    @Volatile
    private var preparedPcm: LauncherSoundEffects.DecodedWav? = null

    @Volatile
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var streamBufferBytes: Int = 8_192

    @Volatile
    private var targetSampleRate: Int = 44_100

    @Volatile
    private var startElapsedMs: Long = 0L

    @Volatile
    private var firstAudioHeadMs: Long = 0L

    @Volatile
    private var streamThread: Thread? = null

    suspend fun prepare(@RawRes rawResId: Int = R.raw.sfx_system_ready): Boolean =
        withContext(Dispatchers.IO) {
            if (released.get()) return@withContext false
            if (preparedPcm != null) return@withContext true

            val prevPriority = Thread.currentThread().priority
            Thread.currentThread().priority = Thread.MAX_PRIORITY
            try {
                val rawBytes = runCatching {
                    appContext.resources.openRawResource(rawResId).use { it.readBytes() }
                }.getOrNull() ?: return@withContext false

                val parsed = LauncherSoundEffects.parseWav(rawBytes) ?: return@withContext false
                val stereo16 = LauncherSoundEffects.ensureStereo16Pcm(parsed)
                val nativeRate = queryNativeSampleRate()
                val resampled = LauncherSoundEffects.resampleStereo16(
                    stereo16 = stereo16,
                    srcRate = parsed.sampleRate,
                    dstRate = nativeRate
                )
                targetSampleRate = resampled.sampleRate
                streamBufferBytes = computeBufferBytes(resampled.sampleRate)
                preparedPcm = resampled
                audioTrack = createStreamingTrack(resampled.sampleRate, streamBufferBytes)
                true
            } finally {
                Thread.currentThread().priority = prevPriority
            }
        }

    fun startSynced(): Boolean {
        if (released.get() || !started.compareAndSet(false, true)) return false
        val wav = preparedPcm ?: return false
        val pcm = wav.pcmBytes
        if (pcm.isEmpty()) {
            completed.set(true)
            return false
        }

        val track = audioTrack ?: createStreamingTrack(targetSampleRate, streamBufferBytes)?.also {
            audioTrack = it
        }
        startElapsedMs = SystemClock.uptimeMillis()

        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            // Audio HAL unavailable (e.g. headless test runner): fall back to monotonic wall clock
            return false
        }

        val initialChunk = minOf(pcm.size, streamBufferBytes)
        val firstWritten = writeBlocking(track, pcm, 0, initialChunk)
        if (firstWritten <= 0) {
            releaseTrackSafely(track)
            audioTrack = null
            return false
        }

        track.play()

        val worker = Thread({
            var offset = firstWritten
            try {
                while (!released.get() && offset < pcm.size) {
                    val chunk = minOf(streamBufferBytes, pcm.size - offset)
                    val written = writeBlocking(track, pcm, offset, chunk)
                    if (written <= 0) break
                    offset += written
                }

                if (!released.get()) {
                    val tailZeros = ByteArray(minOf(streamBufferBytes, 2_048))
                    writeBlocking(track, tailZeros, 0, tailZeros.size)
                    val totalFrames = (pcm.size / 4).toLong()
                    val deadlineMs = SystemClock.uptimeMillis() + wav.durationMs + 320L
                    while (!released.get() && SystemClock.uptimeMillis() < deadlineMs) {
                        val head = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        if (head >= totalFrames) break
                        Thread.sleep(15L)
                    }
                }
            } catch (_: Throwable) {
                // Safe guard on teardown
            } finally {
                completed.set(true)
                releaseTrackSafely(track)
                if (audioTrack === track) {
                    audioTrack = null
                }
            }
        }, "IntroSyncAudioThread").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
        streamThread = worker
        return true
    }

    /**
     * Returns the current playback timestamp in seconds locked to the live hardware audio head.
     * Holds at 0f briefly while the audio pipeline primes frame 0, with a short fallback guard
     * in case the device audio HAL is muted or virtualized without advancing playbackHeadPosition.
     */
    fun getPlaybackSeconds(): Float {
        if (!started.get()) return 0f
        val track = audioTrack
        val nowMs = SystemClock.uptimeMillis()
        if (track != null && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
            val headFrames = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (headFrames > 0L) {
                if (firstAudioHeadMs == 0L) {
                    firstAudioHeadMs = nowMs
                }
                return headFrames.toFloat() / targetSampleRate.toFloat()
            }
        }
        val elapsedSincePlayMs = (nowMs - startElapsedMs).coerceAtLeast(0L)
        if (elapsedSincePlayMs < AUDIO_HEAD_PRIME_WAIT_MS && !completed.get()) {
            return 0f
        }
        val fallbackOrigin = startElapsedMs + AUDIO_HEAD_PRIME_WAIT_MS
        return ((nowMs - fallbackOrigin).coerceAtLeast(0L)) / 1000f
    }

    fun isCompleted(): Boolean = completed.get()

    fun release() {
        if (!released.compareAndSet(false, true)) return
        streamThread?.interrupt()
        streamThread = null
        audioTrack?.let { releaseTrackSafely(it) }
        audioTrack = null
        preparedPcm = null
    }

    private fun queryNativeSampleRate(): Int {
        val raw = runCatching {
            AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
        }.getOrDefault(44_100)
        return if (raw in 8_000..192_000) raw else 44_100
    }

    private fun computeBufferBytes(sampleRate: Int): Int {
        val minBuf = runCatching {
            AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        }.getOrDefault(8_192)
        val raw = if (minBuf > 0) minBuf else 8_192
        val clamped = maxOf(raw, 4_096)
        return ((clamped + 3) / 4) * 4
    }

    private fun createStreamingTrack(sampleRate: Int, bufferBytes: Int): AudioTrack? {
        if (released.get()) return null
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val lowLatency = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
            }.getOrNull()
            if (lowLatency != null && lowLatency.state == AudioTrack.STATE_INITIALIZED) {
                return lowLatency
            }
            lowLatency?.let { releaseTrackSafely(it) }
        }

        val fallback = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    attrs,
                    format,
                    bufferBytes,
                    AudioTrack.MODE_STREAM,
                    0
                )
            }
        }.getOrNull()

        return if (fallback != null && fallback.state == AudioTrack.STATE_INITIALIZED) {
            fallback
        } else {
            fallback?.let { releaseTrackSafely(it) }
            null
        }
    }

    private fun writeBlocking(track: AudioTrack, data: ByteArray, offset: Int, length: Int): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            track.write(data, offset, length, AudioTrack.WRITE_BLOCKING)
        } else {
            track.write(data, offset, length)
        }
    }

    private fun releaseTrackSafely(track: AudioTrack) {
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.stop()
        }
        runCatching { track.release() }
    }

    private companion object {
        private const val AUDIO_HEAD_PRIME_WAIT_MS = 90L
    }
}
