package com.cuts.editor.engine.audio

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Finds the beat of a piece of music from its loudness over time.
 *
 * The method is the textbook one, in four steps:
 *  1. Turn loudness into "onset strength": how sharply the sound gets louder at each instant.
 *  2. Find the tempo as the delay at which onset strength best repeats itself.
 *  3. Decide whether there is a steady beat at all, by asking how much of the onset strength a
 *     grid of that spacing collects compared with what a grid would collect by luck. Speech and
 *     noise fail this, and then no beats are reported: a wrong grid is worse than none.
 *  4. Place the beats with dynamic programming (Ellis, "Beat Tracking by Dynamic Programming",
 *     2007): the sequence of moments that lands on the most onsets while keeping close to the
 *     tempo. Unlike a rigid grid, this follows small drifts and doesn't slide off over a long song.
 */
object BeatFinder {

    /** Loudness samples per second expected by [find]. */
    const val RATE = 100

    /**
     * [loudness] holds one value per hundredth of a second, on any non-negative scale. Returns
     * beat times in microseconds from the start, or an empty list if there is no steady beat.
     */
    fun find(loudness: FloatArray): List<Long> = find(listOf(loudness))

    /**
     * The same, from loudness measured separately in several frequency bands (bass, middle,
     * treble). Each band's onsets are found on their own and added up, so a quiet drum is not
     * drowned out by a loud instrument holding a note in another band.
     */
    fun find(bands: List<FloatArray>): List<Long> {
        val size = bands.minOfOrNull { it.size } ?: return emptyList()
        if (size < RATE * 4) return emptyList()
        val onset = FloatArray(size)
        for (band in bands) {
            val strength = onsetStrength(band)
            for (i in 0 until size) onset[i] += strength[i]
        }
        if (onset.sum() <= 1e-4f) return emptyList()

        val period = tempoPeriod(onset) ?: return emptyList()
        if (!hasSteadyBeat(onset, period)) return emptyList()
        return track(onset, period).map { ((it + 0.5) * 1_000_000.0 / RATE).toLong() }
    }

    /** Beats a minute for a list of beat times, or 0 if there are too few to say. */
    fun tempo(beats: List<Long>): Int {
        if (beats.size < 2) return 0
        val gaps = beats.zipWithNext { a, b -> b - a }.sorted()
        val typical = gaps[gaps.size / 2]
        return if (typical > 0) (60_000_000.0 / typical).roundToInt() else 0
    }

    /** Keeps every second beat: for music whose detected pulse is twice as fast as it feels. */
    fun halve(beats: List<Long>): List<Long> = beats.filterIndexed { index, _ -> index % 2 == 0 }

    /** Adds a beat halfway between each pair. */
    fun double(beats: List<Long>): List<Long> {
        if (beats.size < 2) return beats
        val out = ArrayList<Long>(beats.size * 2)
        for (i in 0 until beats.size - 1) {
            out += beats[i]
            out += (beats[i] + beats[i + 1]) / 2
        }
        out += beats.last()
        return out
    }

    /**
     * How sharply the sound is getting louder at each sample, with the background taken away so
     * that only events standing out from their surroundings remain.
     */
    private fun onsetStrength(loudness: FloatArray): FloatArray {
        val n = loudness.size
        val peak = loudness.max()
        // A band with next to nothing in it holds only hiss; scaling it up would invent onsets.
        if (peak <= 1e-4f) return FloatArray(n)
        // Compressing the scale lets a quiet hi-hat count next to a loud kick.
        val log = FloatArray(n) { ln(1f + 50f * max(0f, loudness[it]) / peak) }
        val rise = FloatArray(n)
        for (i in 1 until n) rise[i] = max(0f, log[i] - log[i - 1])

        // An onset split across two samples should count once.
        val smooth = FloatArray(n)
        for (i in 0 until n) {
            val a = if (i > 0) rise[i - 1] else 0f
            val b = if (i < n - 1) rise[i + 1] else 0f
            smooth[i] = 0.25f * a + 0.5f * rise[i] + 0.25f * b
        }

        // Subtract the average of the surrounding second.
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + smooth[i]
        val half = RATE / 2
        return FloatArray(n) { i ->
            val from = max(0, i - half)
            val to = min(n, i + half + 1)
            val local = ((prefix[to] - prefix[from]) / (to - from)).toFloat()
            max(0f, smooth[i] - local)
        }
    }

    /** The spacing between beats, in samples, or null if nothing repeats. */
    private fun tempoPeriod(onset: FloatArray): Float? {
        val minLag = RATE * 60 / MAX_BPM
        val maxLag = RATE * 60 / MIN_BPM
        var bestLag = 0
        var bestScore = 0f
        for (lag in minLag..maxLag) {
            if (lag >= onset.size) break
            var sum = 0f
            for (i in lag until onset.size) sum += onset[i] * onset[i - lag]
            // Most music people cut to sits near 120 beats a minute. A gentle preference for that
            // region decides between a tempo and its double or half, which repeat equally well.
            val octaves = ln(RATE * 60f / lag / 120f) / LN2
            val score = sum / (onset.size - lag) * exp(-0.5f * (octaves / 0.9f) * (octaves / 0.9f))
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }
        if (bestLag == 0) return null

        // Whole samples are too coarse: 128 beats a minute is 46.875 of them. Try spacings around
        // the best one and keep the one whose grid collects the most over the whole track.
        var best = bestLag.toFloat()
        var bestSum = -1f
        for ((span, step) in listOf(1f to 0.05f, 0.05f to 0.005f)) {
            val centre = best
            var candidate = centre - span
            while (candidate <= centre + span) {
                val sum = bestGridSum(onset, 0, onset.size, candidate)
                if (sum > bestSum) {
                    bestSum = sum
                    best = candidate
                }
                candidate += step
            }
        }
        return best
    }

    /** The most onset strength a rigid grid of [spacing] can collect in [from, to), at any offset. */
    private fun bestGridSum(onset: FloatArray, from: Int, to: Int, spacing: Float): Float {
        var best = 0f
        var phase = 0f
        while (phase < spacing) {
            var sum = 0f
            var t = from + phase
            while (t < to) {
                val i = t.roundToInt()
                if (i < to) {
                    sum += onset[i]
                    if (i > from) sum += onset[i - 1]
                    if (i + 1 < to) sum += onset[i + 1]
                }
                t += spacing
            }
            if (sum > best) best = sum
            phase += 1f
        }
        return best
    }

    /**
     * True if a grid of [period] collects clearly more onset strength than luck would give it.
     * Judged in stretches of fifteen seconds, each with its own offset, so an intro without drums
     * or a break in the middle doesn't spoil the verdict; most stretches must pass.
     */
    private fun hasSteadyBeat(onset: FloatArray, period: Float): Boolean {
        val window = RATE * 15
        val chance = 3f / period
        var windows = 0
        var passed = 0
        var start = 0
        while (start < onset.size) {
            val end = if (onset.size - (start + window) < window / 2) onset.size else start + window
            var total = 0.0
            var squares = 0.0
            for (i in start until end) {
                total += onset[i]
                squares += onset[i] * onset[i]
            }
            if (total > 1e-4 && squares > 0) {
                windows++
                // Roughly how many separate events the stretch holds. With few events a grid can
                // hit several by luck, so the bar is higher.
                val events = (total * total / squares / SMEAR).coerceAtLeast(1.0)
                val needed = max(2f * chance, chance + 5f * sqrt(chance * (1 - chance) / events).toFloat())
                val collected = bestGridSum(onset, start, end, period) / total.toFloat()
                if (collected >= needed) passed++
            }
            start = end
        }
        return windows > 0 && passed * 2 > windows
    }

    /** Ellis's dynamic programme. Returns beat positions in samples. */
    private fun track(onset: FloatArray, period: Float): List<Int> {
        val n = onset.size
        var mean = 0.0
        for (v in onset) mean += v
        mean /= n
        var variance = 0.0
        for (v in onset) variance += (v - mean) * (v - mean)
        val deviation = sqrt(variance / n).toFloat().coerceAtLeast(1e-6f)

        val nearest = (period / 2).roundToInt().coerceAtLeast(1)
        val farthest = (period * 2).roundToInt()
        // Cost of a gap that isn't exactly one beat long.
        val penalty = FloatArray(farthest + 1) { gap ->
            if (gap < nearest) Float.NEGATIVE_INFINITY else -TIGHTNESS * ln(gap / period).let { it * it }
        }
        val score = FloatArray(n)
        val previous = IntArray(n) { -1 }
        for (t in 0 until n) {
            var best = 0f
            var from = -1
            val lo = max(0, t - farthest)
            val hi = t - nearest
            for (tau in lo..hi) {
                val candidate = score[tau] + penalty[t - tau]
                if (candidate > best) {
                    best = candidate
                    from = tau
                }
            }
            score[t] = onset[t] / deviation + best
            previous[t] = from
        }

        // The last beat is the best-scoring moment in the final beat's worth of the track.
        var last = n - 1
        for (t in max(0, n - period.roundToInt()) until n) if (score[t] > score[last]) last = t
        val beats = ArrayList<Int>()
        var t = last
        while (t >= 0) {
            beats += t
            t = previous[t]
        }
        beats.reverse()
        return beats
    }

    private const val MIN_BPM = 60
    private const val MAX_BPM = 180
    private const val TIGHTNESS = 100f
    // Smoothing spreads each onset over three samples; this turns "samples" back into "events".
    private const val SMEAR = 2.67
    private val LN2 = ln(2f)
}
