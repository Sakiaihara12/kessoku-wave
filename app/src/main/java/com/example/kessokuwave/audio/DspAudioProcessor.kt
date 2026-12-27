package com.example.kessokuwave.audio

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

enum class LimiterMode {
    TRANSPARENT, // Netral, envelope-follower peak limiter
    ANALOG_WARM, // Saturasi halus berbasis tanh
    OFF          // Tanpa limiter (hanya safety clamp di ujung)
}

data class EqBand(
    val index: Int,
    val frequencyHz: Float,
    val gainDb: Float = 0f,
    val qFactor: Float = 1.41f
)

private class BiquadFilter {
    @Volatile var b0 = 1.0
    @Volatile var b1 = 0.0
    @Volatile var b2 = 0.0
    @Volatile var a1 = 0.0
    @Volatile var a2 = 0.0

    // State per channel (support sampai 8 channel)
    private val z1 = DoubleArray(8)
    private val z2 = DoubleArray(8)

    fun updatePeaking(sampleRate: Int, freqHz: Float, gainDb: Float, q: Float) {
        if (sampleRate <= 0) return
        val safeFreq = freqHz.toDouble().coerceIn(20.0, sampleRate * 0.49)
        val safeQ = q.toDouble().coerceIn(0.1, 18.0)

        if (abs(gainDb) < 0.01f) {
            b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
            return
        }

        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * safeFreq / sampleRate
        val sinW = sin(omega)
        val cosW = cos(omega)
        val alpha = sinW / (2.0 * safeQ)

        val a0 = 1.0 + alpha / a
        b0 = (1.0 + alpha * a) / a0
        b1 = (-2.0 * cosW) / a0
        b2 = (1.0 - alpha * a) / a0
        a1 = (-2.0 * cosW) / a0
        a2 = (1.0 - alpha / a) / a0
    }

    fun process(sample: Double, channel: Int): Double {
        val ch = channel.coerceIn(0, 7)
        val out = b0 * sample + z1[ch]
        z1[ch] = b1 * sample - a1 * out + z2[ch]
        z2[ch] = b2 * sample - a2 * out
        return out
    }

    fun reset() {
        z1.fill(0.0)
        z2.fill(0.0)
    }
}

@OptIn(UnstableApi::class)
class DspAudioProcessor : BaseAudioProcessor() {

    companion object {
        val DEFAULT_FREQUENCIES = floatArrayOf(
            31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
        )
    }

    @Volatile var preampGainDb: Float = 0f
        set(value) {
            field = value.coerceIn(-12f, 12f)
            linearGain = 10f.pow(field / 20f)
        }

    @Volatile private var linearGain: Float = 1f

    @Volatile var isBypassed: Boolean = false
    @Volatile var isEqEnabled: Boolean = true

    @Volatile var limiterMode: LimiterMode = LimiterMode.TRANSPARENT

    @Volatile var isClipping: Boolean = false
        private set

    @Volatile var peakDb: Float = -96f
        private set

    @Volatile var gainReductionDb: Float = 0f
        private set

    @Volatile var lastEncodingName: String = "WAITING..."
        private set

    // 10-Band Parametric EQ state
    private val eqFilters = Array(10) { BiquadFilter() }
    @Volatile var eqBands: Array<EqBand> = Array(10) { i ->
        EqBand(index = i, frequencyHz = DEFAULT_FREQUENCIES[i], gainDb = 0f, qFactor = 1.41f)
    }
        private set

    private var currentSampleRate = 48000
    private var currentChannelCount = 2
    private var hasLoggedQueueInput = false

    // Parameter Envelope-Follower Peak Limiter (ceiling -0.3 dBFS ≈ 0.966f)
    private val ceiling = 0.966f
    private var limiterGain = 1.0f
    private var attackCoeff = 0.0f
    private var releaseCoeff = 0.0f

    init {
        Log.d("KessokuDSP", "0. DspAudioProcessor initialized!")
    }

    fun resetClippingIndicator() {
        isClipping = false
        peakDb = -96f
        gainReductionDb = 0f
    }

    fun updateEqBand(index: Int, frequencyHz: Float, gainDb: Float, qFactor: Float) {
        if (index !in 0..9) return
        val clamped = EqBand(
            index = index,
            frequencyHz = frequencyHz.coerceIn(20f, 20000f),
            gainDb = gainDb.coerceIn(-12f, 12f),
            qFactor = qFactor.coerceIn(0.1f, 10f)
        )
        val updated = eqBands.copyOf()
        updated[index] = clamped
        eqBands = updated
        eqFilters[index].updatePeaking(currentSampleRate, clamped.frequencyHz, clamped.gainDb, clamped.qFactor)
    }

    fun setEqPreset(gainsDb: FloatArray, qFactor: Float = 1.41f) {
        if (gainsDb.size != 10) return
        val updated = eqBands.copyOf()
        for (i in 0 until 10) {
            val g = gainsDb[i].coerceIn(-12f, 12f)
            val b = updated[i].copy(gainDb = g, qFactor = qFactor)
            updated[i] = b
            eqFilters[i].updatePeaking(currentSampleRate, b.frequencyHz, b.gainDb, b.qFactor)
        }
        eqBands = updated
    }

    fun resetEq() {
        val updated = Array(10) { i ->
            EqBand(index = i, frequencyHz = DEFAULT_FREQUENCIES[i], gainDb = 0f, qFactor = 1.41f)
        }
        eqBands = updated
        updated.forEach { b ->
            eqFilters[b.index].updatePeaking(currentSampleRate, b.frequencyHz, 0f, b.qFactor)
        }
    }

    private fun recalculateAllEqFilters() {
        val bands = eqBands
        for (i in 0 until 10) {
            val b = bands[i]
            eqFilters[i].updatePeaking(currentSampleRate, b.frequencyHz, b.gainDb, b.qFactor)
        }
    }

    private fun updateLimiterCoeffs(sampleRate: Int) {
        val sr = sampleRate.coerceAtLeast(8000).toFloat()
        // Attack super cepat (~0.5 ms), release halus (~80 ms) biar nggak pumping
        attackCoeff = exp(-1.0f / (0.0005f * sr))
        releaseCoeff = exp(-1.0f / (0.080f * sr))
    }

    private fun processEqChain(sample: Float, channel: Int): Float {
        if (!isEqEnabled) return sample
        var s = sample.toDouble()
        for (b in 0 until 10) {
            s = eqFilters[b].process(s, channel)
        }
        return s.toFloat()
    }

    private fun processSampleLimiter(sample: Float): Float {
        return when (limiterMode) {
            LimiterMode.OFF -> {
                limiterGain = 1.0f
                sample
            }
            LimiterMode.ANALOG_WARM -> {
                limiterGain = 1.0f
                if (abs(sample) > 0.7f) {
                    (tanh(sample.toDouble()) * ceiling).toFloat()
                } else {
                    sample
                }
            }
            LimiterMode.TRANSPARENT -> {
                val absSample = abs(sample)
                val targetGain = if (absSample > ceiling) ceiling / absSample else 1.0f
                limiterGain = if (targetGain < limiterGain) {
                    // Attack: turun cepat saat ada puncak lewat ceiling
                    attackCoeff * (limiterGain - targetGain) + targetGain
                } else {
                    // Release: naik pelan kembali ke 1.0f
                    releaseCoeff * (limiterGain - targetGain) + targetGain
                }
                sample * limiterGain
            }
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encName = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> "PCM_16BIT"
            C.ENCODING_PCM_24BIT -> "PCM_24BIT"
            C.ENCODING_PCM_32BIT -> "PCM_32BIT"
            C.ENCODING_PCM_FLOAT -> "PCM_FLOAT"
            else -> "OTHER(${inputAudioFormat.encoding})"
        }
        lastEncodingName = encName
        currentSampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        currentChannelCount = inputAudioFormat.channelCount.coerceIn(1, 8)

        updateLimiterCoeffs(currentSampleRate)
        recalculateAllEqFilters()
        limiterGain = 1.0f
        eqFilters.forEach { it.reset() }

        Log.d("KessokuDSP", "onConfigure called! encoding=$encName rate=$currentSampleRate ch=$currentChannelCount")

        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_FLOAT,
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun onFlush() {
        eqFilters.forEach { it.reset() }
        limiterGain = 1.0f
    }

    override fun onReset() {
        onFlush()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        if (!hasLoggedQueueInput) {
            hasLoggedQueueInput = true
            Log.d("KessokuDSP", "3. queueInput called! remaining=$remaining enc=${inputAudioFormat.encoding}")
        }

        val buffer = replaceOutputBuffer(remaining)
        inputBuffer.order(ByteOrder.nativeOrder())
        buffer.order(ByteOrder.nativeOrder())

        var maxAbs = 0f
        var minGainThisBlock = 1.0f
        var clippedThisBlock = false
        val bypass = isBypassed
        val gain = linearGain
        val chCount = currentChannelCount
        var ch = 0

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_FLOAT -> {
                while (inputBuffer.hasRemaining()) {
                    val sample = inputBuffer.float
                    val processed = if (bypass) sample else {
                        processSampleLimiter(processEqChain(sample * gain, ch))
                    }
                    ch = (ch + 1) % chCount

                    if (limiterGain < minGainThisBlock) minGainThisBlock = limiterGain
                    val absVal = abs(processed)
                    if (absVal > maxAbs) maxAbs = absVal
                    if (absVal > 1.0f) clippedThisBlock = true

                    buffer.putFloat(processed.coerceIn(-1.0f, 1.0f))
                }
            }
            C.ENCODING_PCM_16BIT -> {
                while (inputBuffer.hasRemaining()) {
                    val sampleFloat = inputBuffer.short / 32768f
                    val processed = if (bypass) sampleFloat else {
                        processSampleLimiter(processEqChain(sampleFloat * gain, ch))
                    }
                    ch = (ch + 1) % chCount

                    if (limiterGain < minGainThisBlock) minGainThisBlock = limiterGain
                    val absVal = abs(processed)
                    if (absVal > maxAbs) maxAbs = absVal
                    if (absVal > 1.0f) clippedThisBlock = true

                    val outShort = (processed.coerceIn(-1.0f, 1.0f) * 32767f).toInt().toShort()
                    buffer.putShort(outShort)
                }
            }
            C.ENCODING_PCM_24BIT -> {
                while (inputBuffer.remaining() >= 3) {
                    val b0 = inputBuffer.get().toInt() and 0xFF
                    val b1 = inputBuffer.get().toInt() and 0xFF
                    val b2 = inputBuffer.get().toInt()
                    val intVal = (b2 shl 16) or (b1 shl 8) or b0
                    val sampleFloat = intVal / 8388608f
                    val processed = if (bypass) sampleFloat else {
                        processSampleLimiter(processEqChain(sampleFloat * gain, ch))
                    }
                    ch = (ch + 1) % chCount

                    if (limiterGain < minGainThisBlock) minGainThisBlock = limiterGain
                    val absVal = abs(processed)
                    if (absVal > maxAbs) maxAbs = absVal
                    if (absVal > 1.0f) clippedThisBlock = true

                    val outInt = (processed.coerceIn(-1.0f, 1.0f) * 8388607f).toInt()
                    buffer.put((outInt and 0xFF).toByte())
                    buffer.put(((outInt shr 8) and 0xFF).toByte())
                    buffer.put(((outInt shr 16) and 0xFF).toByte())
                }
            }
            C.ENCODING_PCM_32BIT -> {
                while (inputBuffer.hasRemaining()) {
                    val sampleFloat = inputBuffer.int / 2147483648f
                    val processed = if (bypass) sampleFloat else {
                        processSampleLimiter(processEqChain(sampleFloat * gain, ch))
                    }
                    ch = (ch + 1) % chCount

                    if (limiterGain < minGainThisBlock) minGainThisBlock = limiterGain
                    val absVal = abs(processed)
                    if (absVal > maxAbs) maxAbs = absVal
                    if (absVal > 1.0f) clippedThisBlock = true

                    val outInt = (processed.coerceIn(-1.0f, 1.0f) * 2147483647f).toInt()
                    buffer.putInt(outInt)
                }
            }
        }

        peakDb = if (maxAbs > 0.00001f) 20f * log10(maxAbs) else -96f
        gainReductionDb = if (minGainThisBlock < 0.999f) 20f * log10(minGainThisBlock) else 0f
        if (clippedThisBlock) {
            isClipping = true
        }

        inputBuffer.position(inputBuffer.limit())
        buffer.flip()
    }
}