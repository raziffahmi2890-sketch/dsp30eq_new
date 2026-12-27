package com.rafa.audiodsp

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

/**
 * Facade kompatibilitas untuk [DspAudioEngine].
 *
 * Sebelumnya kelas ini membuat instance DynamicsProcessing kedua pada audio session 0,
 * yang berisiko memicu duplikasi effect chain (audio doubling) dan kebocoran resource.
 * Semua panggilan kini didelegasikan ke singleton [DspAudioEngine] yang sama dengan UI.
 */
class DspEngineManager private constructor() {

    private val engine: DspAudioEngine = DspAudioEngine.getInstance()

    val state: StateFlow<EngineState> = engine.state

    fun initialize(context: Context, requestedSessionId: Int = 0) {
        engine.initialize(context, requestedSessionId)
    }

    fun setEnabled(enabled: Boolean) {
        engine.setEnabled(enabled)
    }

    fun apply(settings: DspSettings) {
        engine.apply(settings)
    }

    fun refreshOutputInfo() {
        engine.refreshOutputInfo()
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
