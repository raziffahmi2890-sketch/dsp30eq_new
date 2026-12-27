package com.rafa.audiodsp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Real-time spectrum analyzer memakai [Visualizer] pada global output.
 * Semua kegagalan (izin belum diberikan / perangkat tidak mendukung) ditangani
 * dengan aman tanpa membuat aplikasi crash.
 */
class SpectrumAnalyzer {

    private var visualizer: Visualizer? = null
    private val _state = MutableStateFlow(SpectrumState())
    val state: StateFlow<SpectrumState> = _state

    private var smoothed = FloatArray(Frequencies.BAND_COUNT)

    @Synchronized
    fun start(context: Context): Boolean {
        if (visualizer != null) return true

        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            _state.value = SpectrumState(permissionRequired = true)
            return false
        }

        return try {
            val viz = Visualizer(0)
            val range = Visualizer.getCaptureSizeRange()
            val minSize = range.getOrNull(0) ?: 128
            val maxSize = range.getOrNull(1) ?: 512
            // Ukuran capture harus pangkat dua di dalam rentang yang didukung hardware.
            var captureSize = minSize.coerceAtLeast(1)
            while (captureSize < 512 && captureSize * 2 <= maxSize) {
                captureSize *= 2
            }
            runCatching { viz.setCaptureSize(captureSize) }
            runCatching { viz.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED) }
            runCatching { viz.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS) }

            val listener = object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(
                    visualizer: Visualizer?,
                    waveform: ByteArray?,
                    samplingRate: Int
                ) {
                    if (waveform == null || waveform.isEmpty()) return
                    var sum = 0.0
                    for (sample in waveform) {
                        val normalized = (((sample.toInt() and 0xFF) - 128) / 128f).toDouble()
                        sum += normalized * normalized
                    }
                    val rms = sqrt(sum / waveform.size).toFloat().coerceIn(0f, 1f)
                    val level = rms
                    val current = _state.value
                    val newPeak = max(level, current.peak * 0.94f)
                    _state.value = current.copy(level = level, peak = newPeak)
                }

                override fun onFftDataCapture(
                    visualizer: Visualizer?,
                    fft: ByteArray?,
                    samplingRate: Int
                ) {
                    if (fft == null || fft.size < 4) return
                    val rate = (samplingRate.takeIf { it > 0 }
                        ?: runCatching { visualizer?.samplingRate }.getOrNull()
                        ?: 44100).toFloat()
                    val fftSize = fft.size
                    val lastBin = fftSize / 2
                    val ratio = MAX_FREQ / MIN_FREQ
                    val bands = FloatArray(Frequencies.BAND_COUNT)

                    // Format FFT Visualizer: [0]=DC, [1]=Nyquist, lalu pasangan (real, imajiner)
                    // untuk k = 1..(n/2 - 1) pada indeks 2k dan 2k+1; frekuensi bin k = k * rate / n.
                    fun magnitudeAt(bin: Int): Float {
                        val k = bin.coerceIn(0, lastBin)
                        val magnitude = when (k) {
                            0 -> abs(fft[0].toInt()).toFloat()
                            lastBin -> abs(fft[1].toInt()).toFloat()
                            else -> hypot((fft[k * 2].toInt() and 0xFF).toDouble(),
                                (fft[k * 2 + 1].toInt() and 0xFF).toDouble()).toFloat()
                        }
                        return (magnitude / 255f).coerceIn(0f, 1f)
                    }

                    for (band in 0 until Frequencies.BAND_COUNT) {
                        val lowFreq = MIN_FREQ * ratio.pow(band.toFloat() / Frequencies.BAND_COUNT)
                        val highFreq = MIN_FREQ * ratio.pow((band + 1).toFloat() / Frequencies.BAND_COUNT)
                        val binLow = (lowFreq * fftSize / rate).toInt().coerceIn(0, lastBin)
                        val binHigh = (highFreq * fftSize / rate).toInt().coerceIn(binLow, lastBin)
                        var magnitude = 0f
                        for (bin in binLow..binHigh) {
                            magnitude = max(magnitude, magnitudeAt(bin))
                        }
                        val previous = smoothed[band]
                        val next = max(magnitude, previous * 0.74f)
                        smoothed[band] = next
                        bands[band] = next
                    }

                    val current = _state.value
                    _state.value = current.copy(bands = bands.toList())
                }
            }

            val rate = (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1)
            val attached = viz.setDataCaptureListener(listener, rate, true, true)
            if (attached != Visualizer.SUCCESS) {
                runCatching { viz.release() }
                _state.value = SpectrumState(error = "Visualizer tidak dapat diinisialisasi (kode $attached)")
                return false
            }
            val enabledResult = runCatching { viz.setEnabled(true) }.getOrDefault(Visualizer.ERROR)
            if (enabledResult != Visualizer.SUCCESS) {
                runCatching { viz.setDataCaptureListener(null, 0, false, false) }
                runCatching { viz.release() }
                _state.value = SpectrumState(error = "Visualizer gagal diaktifkan (kode $enabledResult)")
                return false
            }

            visualizer = viz
            smoothed = FloatArray(Frequencies.BAND_COUNT)
            _state.value = SpectrumState(
                bands = List(Frequencies.BAND_COUNT) { 0f },
                isActive = true
            )
            true
        } catch (e: RuntimeException) {
            _state.value = SpectrumState(error = e.message ?: "Visualizer tidak didukung perangkat")
            false
        }
    }

    @Synchronized
    fun stop() {
        val viz = visualizer
        visualizer = null
        if (viz != null) {
            runCatching { viz.setDataCaptureListener(null, 0, false, false) }
            runCatching { viz.setEnabled(false) }
            runCatching { viz.release() }
        }
        smoothed = FloatArray(Frequencies.BAND_COUNT)
        _state.value = SpectrumState()
    }

    private companion object {
        const val MIN_FREQ = 25f
        const val MAX_FREQ = 20000f
    }
}
