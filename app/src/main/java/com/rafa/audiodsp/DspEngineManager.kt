package com.rafa.audiodsp

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Virtualizer
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Production-ready Global Output DSP Engine attached to audioSessionId = 0 (global mix).
 * Designed for TaGunner EQ Premium with safe fallback, throttling, device route recovery, and StateFlow telemetry.
 */
class DspEngineManager private constructor() {

    private var appContext: Context? = null
    private var audioManager: AudioManager? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var applyJob: Job? = null

    private var currentSettings = DspSettings()
    private var sessionId = 0
    private var eqBandsAvailable = 0
    private var mbcAvailable = false
    private var limiterAvailable = false

    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            relaunchEngineSafely("Audio route added")
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            relaunchEngineSafely("Audio route removed")
        }
    }

    @Synchronized
    fun initialize(context: Context, requestedSessionId: Int = 0) {
        appContext = context.applicationContext
        audioManager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        sessionId = requestedSessionId

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            _state.value = EngineState(
                status = EngineStatus.UNSUPPORTED,
                isEnabled = false,
                initialized = false,
                error = "DynamicsProcessing membutuhkan Android 9 (API 28) ke atas",
                output = OutputInfo(status = EngineStatus.UNSUPPORTED, errorMessage = "API < 28")
            )
            return
        }

        try {
            audioManager?.registerAudioDeviceCallback(audioDeviceCallback, null)
        } catch (_: Exception) {}

        if (dynamicsProcessing != null) {
            refreshOutputInfo()
            return
        }

        engineScope.launch {
            initEngineInternal()
        }
    }

    private suspend fun initEngineInternal() {
        val attempts = listOf(
            30, 20, 15, 10, 8, 6, 5, 3, 1
        )

        var created: DynamicsProcessing? = null
        var lastError: String? = null

        for (bandCount in attempts) {
            try {
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true,
                    bandCount,
                    true,
                    bandCount.coerceAtMost(5),
                    false,
                    1,
                    true
                ).build()

                val dp = DynamicsProcessing(0, sessionId, config)
                dp.enabled = false
                created = dp
                eqBandsAvailable = bandCount
                break
            } catch (e: Exception) {
                lastError = e.message
            }
        }

        if (created == null) {
            _state.value = EngineState(
                status = EngineStatus.UNSUPPORTED,
                isEnabled = false,
                initialized = false,
                error = lastError ?: "DynamicsProcessing tidak didukung pada hardware ini",
                output = OutputInfo(status = EngineStatus.UNSUPPORTED, errorMessage = lastError)
            )
            return
        }

        dynamicsProcessing = created
        initAuxEffects(sessionId)

        mbcAvailable = runCatching {
            val mbc = created.getMbcByChannelIndex(0)
            mbc != null && mbc.isInUse
        }.getOrDefault(false)

        limiterAvailable = runCatching {
            val limiter = created.getLimiterByChannelIndex(0)
            limiter != null && limiter.isInUse
        }.getOrDefault(false)

        applyInternal(currentSettings)

        _state.value = EngineState(
            status = EngineStatus.ACTIVE,
            isEnabled = created.enabled,
            initialized = true,
            error = null,
            output = buildOutputInfo(EngineStatus.ACTIVE)
        )
    }

    private fun initAuxEffects(sid: Int) {
        try {
            bassBoost?.release()
            virtualizer?.release()
            bassBoost = BassBoost(0, sid).apply { setEnabled(true) }
            virtualizer = Virtualizer(0, sid).apply { setEnabled(true) }
        } catch (_: Exception) {
            bassBoost = null
            virtualizer = null
        }
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        val dp = dynamicsProcessing
        if (dp == null) {
            _state.value = _state.value.copy(isEnabled = false, status = EngineStatus.UNSUPPORTED)
            return
        }
        val success = runCatching {
            dp.enabled = enabled
            true
        }.getOrDefault(false)

        val status = if (success && enabled) EngineStatus.ACTIVE else if (success) EngineStatus.BYPASSED else EngineStatus.ERROR
        _state.value = _state.value.copy(
            isEnabled = success && enabled,
            status = status,
            output = buildOutputInfo(status)
        )
    }

    fun apply(settings: DspSettings) {
        val sanitized = settings.sanitized()
        currentSettings = sanitized
        applyJob?.cancel()
        applyJob = engineScope.launch {
            delay(25) // Throttling rapid slider drags (25ms debounce)
            applyInternal(sanitized)
        }
    }

    private fun applyInternal(settings: DspSettings) {
        val dp = dynamicsProcessing ?: return
        if (!dp.enabled) return

        runCatching {
            val eqGains = EqBandMapper.mapToHardwareBands(settings.eq.gains, eqBandsAvailable)
            val preamp = settings.eq.preampDb

            for (channel in 0 until 2) {
                // Pre-EQ
                val preEq = dp.getPreEqByChannelIndex(channel)
                if (preEq != null) {
                    val count = minOf(eqGains.size, preEq.bandCount)
                    for (i in 0 until count) {
                        val band = preEq.getBand(i) ?: continue
                        band.gain = (eqGains[i] + preamp).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
                        preEq.setBand(i, band)
                    }
                    dp.setPreEqByChannelIndex(channel, preEq)
                }

                // MBC
                if (mbcAvailable) {
                    val mbc = dp.getMbcByChannelIndex(channel)
                    if (mbc != null) {
                        mbc.isEnabled = settings.mbc.enabled
                        for (i in 0 until mbc.bandCount) {
                            val band = mbc.getBand(i) ?: continue
                            band.threshold = settings.mbc.thresholdDb
                            band.ratio = settings.mbc.ratio
                            band.attackTime = settings.mbc.attackMs
                            band.releaseTime = settings.mbc.releaseMs
                            mbc.setBand(i, band)
                        }
                        dp.setMbcByChannelIndex(channel, mbc)
                    }
                }

                // Limiter
                if (limiterAvailable) {
                    val limiter = dp.getLimiterByChannelIndex(channel)
                    if (limiter != null) {
                        limiter.isEnabled = settings.limiter.enabled
                        limiter.threshold = settings.limiter.thresholdDb
                        limiter.ratio = settings.limiter.ratio
                        limiter.attackTime = settings.limiter.attackMs
                        limiter.releaseTime = settings.limiter.releaseMs
                        limiter.postGain = 0f
                        dp.setLimiterByChannelIndex(channel, limiter)
                    }
                }
            }

            // Aux Effects (BassBoost / Virtualizer)
            bassBoost?.let { bb ->
                if (bb.strengthSupported) {
                    bb.setStrength(settings.fx.bassBoost.toInt().coerceIn(0, 1000).toShort())
                }
            }
            virtualizer?.let { virt ->
                if (virt.strengthSupported) {
                    virt.setStrength(settings.fx.virtualizer.toInt().coerceIn(0, 1000).toShort())
                }
            }
        }.onFailure { e ->
            _state.update {
                it.copy(status = EngineStatus.ERROR, error = e.message)
            }
        }
    }

    private fun relaunchEngineSafely(reason: String) {
        engineScope.launch {
            delay(300)
            dynamicsProcessing?.release()
            dynamicsProcessing = null
            initEngineInternal()
        }
    }

    fun refreshOutputInfo() {
        val status = _state.value.status
        _state.value = _state.value.copy(output = buildOutputInfo(status))
    }

    private fun buildOutputInfo(status: EngineStatus): OutputInfo {
        val deviceName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull()?.productName?.toString()
        } else null

        return OutputInfo(
            sampleRate = 48000,
            deviceName = deviceName ?: "Global Audio Output (Session 0)",
            eqBandsAvailable = eqBandsAvailable,
            mbcAvailable = mbcAvailable,
            limiterAvailable = limiterAvailable,
            status = status
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: DspEngineManager? = null

        fun getInstance(): DspEngineManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: DspEngineManager().also { INSTANCE = it }
            }
        }
    }
}
