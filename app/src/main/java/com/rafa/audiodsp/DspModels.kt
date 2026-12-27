package com.rafa.audiodsp

import kotlin.math.roundToInt

internal const val EQ_MIN_DB = -15f
internal const val EQ_MAX_DB = 15f
internal const val PREAMP_MIN_DB = -15f
internal const val PREAMP_MAX_DB = 15f
internal const val ENGINE_MIN_GAIN_DB = -15f
internal const val ENGINE_MAX_GAIN_DB = 15f

enum class EqChannel { LEFT, RIGHT }

enum class CurveMode(val label: String) {
    ANALOG_FADER("FADER ANALOG"),
    TOUCH_DRAW("TOUCH DRAW")
}

enum class RackId(val index: Int, val title: String, val subtitle: String) {
    EQ(1, "RACK 1", "30-BAND EQ & PRE-AMP"),
    DYNAMICS(2, "RACK 2", "MBC & LIMITER"),
    FX(3, "RACK 3", "BASS BOOST & STEREO"),
    PRESETS(4, "RACK 4", "PRESET & DEVICE PROFILE"),
    ANALYZER(5, "RACK 5", "SPECTRUM & OUTPUT INFO")
}

enum class DeviceProfileType(val label: String, val shortLabel: String) {
    SPEAKER("Speaker", "SPK"),
    WIRED_HEADSET("Wired Headset", "WIRED"),
    BLUETOOTH("Bluetooth", "BT")
}

data class EqSettings(
    val gains: List<Float> = List(Frequencies.BAND_COUNT) { 0f },
    val preampDb: Float = 0f,
    val bypass: Boolean = false
) {
    fun sanitized(): EqSettings = copy(
        gains = normalizeGains(gains),
        preampDb = preampDb.takeIf { it.isFinite() }?.coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB) ?: 0f
    )

    companion object {
        fun normalizeGains(gains: List<Float>): List<Float> = List(Frequencies.BAND_COUNT) { index ->
            val value = gains.getOrElse(index) { 0f }
            if (value.isFinite()) value.coerceIn(EQ_MIN_DB, EQ_MAX_DB) else 0f
        }
    }
}

data class MbcSettings(
    val enabled: Boolean = false,
    val thresholdDb: Float = -18f,
    val ratio: Float = 2.5f,
    val attackMs: Float = 10f,
    val releaseMs: Float = 120f,
    val kneeDb: Float = 6f
) {
    fun sanitized(): MbcSettings = copy(
        thresholdDb = thresholdDb.takeIf { it.isFinite() }?.coerceIn(-60f, 0f) ?: -18f,
        ratio = ratio.takeIf { it.isFinite() }?.coerceIn(1f, 20f) ?: 2.5f,
        attackMs = attackMs.takeIf { it.isFinite() }?.coerceIn(0.1f, 200f) ?: 10f,
        releaseMs = releaseMs.takeIf { it.isFinite() }?.coerceIn(5f, 2000f) ?: 120f,
        kneeDb = kneeDb.takeIf { it.isFinite() }?.coerceIn(0f, 30f) ?: 6f
    )
}

data class LimiterSettings(
    val enabled: Boolean = true,
    val thresholdDb: Float = -1f,
    val ratio: Float = 8f,
    val attackMs: Float = 5f,
    val releaseMs: Float = 60f
) {
    fun sanitized(): LimiterSettings = copy(
        thresholdDb = thresholdDb.takeIf { it.isFinite() }?.coerceIn(-20f, 0f) ?: -1f,
        ratio = ratio.takeIf { it.isFinite() }?.coerceIn(1f, 20f) ?: 8f,
        attackMs = attackMs.takeIf { it.isFinite() }?.coerceIn(0.1f, 100f) ?: 5f,
        releaseMs = releaseMs.takeIf { it.isFinite() }?.coerceIn(5f, 1000f) ?: 60f
    )
}

data class FxSettings(
    val bassBoost: Float = 0f,
    val virtualizer: Float = 0f,
    val balance: Float = 0f,
    val bypass: Boolean = false
) {
    fun sanitized(): FxSettings = copy(
        bassBoost = bassBoost.takeIf { it.isFinite() }?.coerceIn(0f, 1000f) ?: 0f,
        virtualizer = virtualizer.takeIf { it.isFinite() }?.coerceIn(0f, 1000f) ?: 0f,
        balance = balance.takeIf { it.isFinite() }?.coerceIn(-100f, 100f) ?: 0f
    )
}

data class DspSettings(
    val eq: EqSettings = EqSettings(),
    val mbc: MbcSettings = MbcSettings(),
    val limiter: LimiterSettings = LimiterSettings(),
    val fx: FxSettings = FxSettings()
) {
    fun sanitized(): DspSettings = copy(
        eq = eq.sanitized(),
        mbc = mbc.sanitized(),
        limiter = limiter.sanitized(),
        fx = fx.sanitized()
    )
}

data class DeviceProfile(
    val type: DeviceProfileType,
    val gains: List<Float> = List(Frequencies.BAND_COUNT) { 0f },
    val preampDb: Float = 0f,
    val bassBoost: Float = 0f,
    val virtualizer: Float = 0f,
    val balance: Float = 0f
)

data class OutputInfo(
    val sampleRate: Int = 48000,
    val bitDepth: Int = 16,
    val framesPerBuffer: Int = 256,
    val deviceName: String = "Default Output",
    val deviceType: DeviceProfileType = DeviceProfileType.SPEAKER,
    val eqBandsAvailable: Int = 0,
    val eqBandsRequested: Int = Frequencies.BAND_COUNT,
    val mbcAvailable: Boolean = false,
    val limiterAvailable: Boolean = false,
    val bassBoostAvailable: Boolean = false,
    val virtualizerAvailable: Boolean = false,
    val status: EngineStatus = EngineStatus.UNSUPPORTED,
    val errorMessage: String? = null
)

data class EngineState(
    val status: EngineStatus = EngineStatus.UNSUPPORTED,
    val isEnabled: Boolean = false,
    val initialized: Boolean = false,
    val error: String? = null,
    val output: OutputInfo = OutputInfo()
)

data class SpectrumState(
    val bands: List<Float> = List(Frequencies.BAND_COUNT) { 0f },
    val level: Float = 0f,
    val peak: Float = 0f,
    val isActive: Boolean = false,
    val permissionRequired: Boolean = false,
    val error: String? = null
)

/** Rounding helper untuk nilai dB UI. */
internal fun roundDb(value: Float, step: Float = 0.5f): Float =
    ((value / step).roundToInt() * step).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
