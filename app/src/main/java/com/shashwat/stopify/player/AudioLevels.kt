package com.shashwat.stopify.player

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Loudness of bass, mid and treble of the song being played, taken from ExoPlayer's own PCM, so no
 * microphone permission is needed. The audio passes here before it is heard (it waits in the output
 * buffer), so each 20 ms window is stamped with the moment it should be audible.
 */
object AudioLevels : TeeAudioProcessor.AudioBufferSink {
    private const val WINDOW_MS = 20L

    private class Frame(var at: Long, val bands: FloatArray)

    private val frames = ArrayDeque<Frame>()
    private var nextAt = 0L
    private var pausedAt = 0L
    private var last: Frame? = null

    private var channels = 2
    private var isFloat = false
    private var windowSize = 882
    private var lowStep = 0f
    private var midStep = 0f
    private var low = 0f
    private var mid = 0f
    private var count = 0
    private val sums = FloatArray(3)
    private val peaks = FloatArray(3) { 0.05f }

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) = synchronized(this) {
        channels = channelCount.coerceAtLeast(1)
        isFloat = encoding == C.ENCODING_PCM_FLOAT
        windowSize = (sampleRateHz * WINDOW_MS / 1000).toInt().coerceAtLeast(1)
        lowStep = 1f - exp(-2f * PI.toFloat() * 180f / sampleRateHz)
        midStep = 1f - exp(-2f * PI.toFloat() * 2500f / sampleRateHz)
        frames.clear()
        nextAt = 0L
        last = null
        low = 0f
        mid = 0f
        count = 0
        sums.fill(0f)
    }

    override fun handleBuffer(buffer: ByteBuffer) = synchronized(this) {
        buffer.order(ByteOrder.nativeOrder())
        val frameBytes = channels * if (isFloat) 4 else 2
        while (buffer.remaining() >= frameBytes) {
            var x = 0f
            repeat(channels) { x += if (isFloat) buffer.float else buffer.short / 32768f }
            x /= channels
            low += lowStep * (x - low)
            mid += midStep * (x - mid)
            val high = x - mid
            val middle = mid - low
            sums[0] += low * low
            sums[1] += middle * middle
            sums[2] += high * high
            if (++count >= windowSize) emit()
        }
    }

    private fun emit() {
        val bands = FloatArray(3) { i ->
            val rms = sqrt(sums[i] / count)
            // Follows the loudest recent part, so quiet songs still move.
            peaks[i] = max(max(rms, peaks[i] * 0.997f), 0.02f)
            val v = (abs(rms) / peaks[i]).coerceIn(0f, 1f)
            v * v
        }
        val now = SystemClock.elapsedRealtime()
        nextAt = max(nextAt + WINDOW_MS, now).coerceAtMost(now + 2_000L)
        frames.addLast(Frame(nextAt, bands))
        while (frames.size > 200) frames.removeFirst()
        count = 0
        sums.fill(0f)
    }

    /** Keeps the queued windows in step with the audio still waiting in the output buffer. */
    fun setPlaying(playing: Boolean) = synchronized(this) {
        val now = SystemClock.elapsedRealtime()
        if (!playing) {
            if (pausedAt == 0L) pausedAt = now
        } else if (pausedAt != 0L) {
            val gap = now - pausedAt
            frames.forEach { it.at += gap }
            if (nextAt != 0L) nextAt += gap
            last?.let { it.at += gap }
            pausedAt = 0L
        }
    }

    /** What is audible now, or null when this phone is not producing the sound. */
    fun current(): FloatArray? = synchronized(this) {
        val now = SystemClock.elapsedRealtime()
        while (frames.isNotEmpty() && frames.first().at <= now) last = frames.removeFirst()
        last?.takeIf { now - it.at < 300L }?.bands
    }
}

/** The normal ExoPlayer renderers, with a tap on the audio for [AudioLevels]. */
internal class LevelRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(TeeAudioProcessor(AudioLevels)))
        .build()
}
