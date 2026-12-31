package com.cuts.editor.engine.audio

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Turns a stream of sound samples into its shape: for every hundredth of a second, the tallest
 * sample (for drawing a waveform) and the average energy in the bass, the middle and the treble
 * (for finding beats). A kick drum under a held chord barely moves the overall level but is plain
 * to see in the bass alone, which is why the bands are kept apart.
 *
 * Plain arithmetic with no Android classes, so it can be tested with made-up sound on any machine.
 */
class LoudnessMeter(sampleRate: Int) {

    private val peaks = ByteArrayOutputStream(SLOTS_PER_SECOND * 240)
    private val energy = List(BANDS) { FloatList() }
    // Each band's energy, smoothed. Averaging raw samples over a hundredth of a second isn't
    // enough: a bass note's wave is longer than that, so the average would bob up and down with
    // the wave itself and look like a string of onsets that aren't there.
    private val smooth1 = FloatArray(BANDS)
    private val smooth2 = FloatArray(BANDS)
    private var smoothA = 0f
    private var slotPeak = 0f
    // Counts hundredths of a second exactly, whatever the sample rate. 22,050 samples a second
    // is 220.5 a slot; rounding that would put the end of a three-minute song 0.4 s out.
    private var clock = 0
    private var rate = 1
    // Two simple low-pass filters split the sound in three: below about 200 Hz, above about
    // 4 kHz, and what lies between.
    private var lowA = 0f
    private var highA = 0f
    private var low1 = 0f
    private var low2 = 0f
    private var high1 = 0f

    init {
        setSampleRate(sampleRate)
    }

    /** Decoders sometimes announce the real rate only once the first sound comes out. */
    fun setSampleRate(sampleRate: Int) {
        rate = max(1, sampleRate)
        lowA = (1.0 - exp(-2.0 * Math.PI * LOW_HZ / rate)).toFloat()
        highA = (1.0 - exp(-2.0 * Math.PI * HIGH_HZ / rate)).toFloat()
        smoothA = (1.0 - exp(-2.0 * Math.PI * ENVELOPE_HZ / rate)).toFloat()
    }

    /** Slots completed so far. */
    val size: Int get() = peaks.size()

    /**
     * One moment of sound: [mix] is the average of the channels (what gets analysed), [loudest]
     * the largest channel's size (what gets drawn).
     */
    fun add(mix: Float, loudest: Float) {
        if (loudest > slotPeak) slotPeak = loudest
        low1 += lowA * (mix - low1)
        low2 += lowA * (low1 - low2)
        high1 += highA * (mix - high1)
        val bass = low2
        val treble = mix - high1
        val middle = high1 - low2
        follow(0, bass * bass)
        follow(1, middle * middle)
        follow(2, treble * treble)
        clock += SLOTS_PER_SECOND
        if (clock >= rate) {
            clock -= rate
            peaks.write((slotPeak.coerceIn(0f, 1f) * 255f).toInt())
            for (b in 0 until BANDS) energy[b].add(sqrt(smooth2[b]).coerceIn(0f, 1f))
            slotPeak = 0f
        }
    }

    private fun follow(band: Int, power: Float) {
        smooth1[band] += smoothA * (power - smooth1[band])
        smooth2[band] += smoothA * (smooth1[band] - smooth2[band])
    }

    /** A mono sample. */
    fun add(sample: Float) = add(sample, abs(sample))

    fun peaks(): ByteArray = peaks.toByteArray()

    fun bands(): List<FloatArray> = energy.map { it.toArray() }

    /** A growable array of floats without boxing each one. */
    private class FloatList {
        private var data = FloatArray(SLOTS_PER_SECOND * 240)
        private var count = 0

        fun add(value: Float) {
            if (count == data.size) data = data.copyOf(count * 2)
            data[count++] = value
        }

        fun toArray(): FloatArray = data.copyOf(count)
    }

    companion object {
        const val SLOTS_PER_SECOND = 100
        const val BANDS = 3
        private const val LOW_HZ = 200f
        private const val HIGH_HZ = 4000f
        private const val ENVELOPE_HZ = 16f

        /**
         * The smoothing makes every rise in loudness show up a little late: this long, measured
         * with clicks at known times. Subtract it from anything timed off [bands].
         */
        const val DELAY_US = 10_000L
    }
}
