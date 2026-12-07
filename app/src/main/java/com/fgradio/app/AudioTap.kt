package com.fgradio.app

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue

/**
 * Copies the audio that ExoPlayer is playing (what you hear) as 16 kHz mono PCM-16 into a queue,
 * so a speech recognizer can read the radio itself instead of the phone microphone. Only active while captions need it.
 */
object AudioTap {
    @Volatile var enabled = false
    val queue = LinkedBlockingQueue<ByteArray>(300) // ~30 s of audio at most

    private const val OUT_RATE = 16000
    private var acc = 0.0; private var cnt = 0; private var phase = 0
    private val chunk = ByteArray(3200); private var chunkPos = 0

    @Synchronized fun clear() { queue.clear(); acc = 0.0; cnt = 0; phase = 0; chunkPos = 0 }

    @Synchronized fun feed(buf: ByteBuffer, sampleRate: Int, channels: Int, float: Boolean) {
        if (sampleRate <= 0 || channels <= 0) return
        val b = buf.order(ByteOrder.LITTLE_ENDIAN)
        val bytesPerSample = if (float) 4 else 2
        val frame = bytesPerSample * channels
        while (b.remaining() >= frame) {
            var sum = 0.0
            for (c in 0 until channels) sum += if (float) (b.float * 32767.0) else b.short.toDouble()
            acc += sum / channels; cnt++
            phase += OUT_RATE
            if (phase >= sampleRate) {
                phase -= sampleRate
                val v = (acc / cnt).toInt().coerceIn(-32768, 32767)
                acc = 0.0; cnt = 0
                chunk[chunkPos++] = (v and 0xFF).toByte(); chunk[chunkPos++] = ((v shr 8) and 0xFF).toByte()
                if (chunkPos >= chunk.size) {
                    if (!queue.offer(chunk.copyOf())) { queue.poll(); queue.offer(chunk.copyOf()) }
                    chunkPos = 0
                }
            }
        }
    }
}

/** Pass-through audio processor: the sound is not modified, a copy goes to [AudioTap]. */
@OptIn(UnstableApi::class)
class TapProcessor : BaseAudioProcessor() {
    private var rate = 0; private var ch = 0; private var enc = C.ENCODING_INVALID

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        rate = inputAudioFormat.sampleRate; ch = inputAudioFormat.channelCount; enc = inputAudioFormat.encoding
        return inputAudioFormat // never changes the format, never rejects it
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val n = inputBuffer.remaining()
        if (n == 0) return
        if (AudioTap.enabled && (enc == C.ENCODING_PCM_16BIT || enc == C.ENCODING_PCM_FLOAT)) {
            try { AudioTap.feed(inputBuffer.duplicate(), rate, ch, enc == C.ENCODING_PCM_FLOAT) } catch (e: Exception) { }
        }
        val out = replaceOutputBuffer(n)
        out.put(inputBuffer)
        out.flip()
    }
}
