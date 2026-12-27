package com.rafa.audiodsp

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Mendeteksi perangkat output aktif dan menyimpan profil EQ/FX per jenis perangkat
 * (Speaker, Wired Headset, Bluetooth).
 */
class AudioDeviceProfileManager(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager: AudioManager? =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var callback: AudioDeviceCallback? = null

    /** Mengembalikan daftar perangkat output. getDevices(int) baru tersedia sejak API 28. */
    private fun getOutputDevices(): List<AudioDeviceInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
        } else {
            // getDevices(int) tidak tersedia di bawah API 28; default kosong (ditangani sebagai SPEAKER).
            emptyList()
        }
    }

    val activeDevice: AudioDeviceInfo?
        get() {
            val outputs = getOutputDevices()
            val type = detectProfileType(outputs)
            return pickDevice(outputs, type)
        }

    val activeDeviceName: String
        get() {
            val device = activeDevice
            val name = device?.productName?.toString()?.takeIf { it.isNotBlank() }
            return name ?: "Default Output"
        }

    val activeDeviceType: DeviceProfileType
        get() = detectProfileType(getOutputDevices())

    fun outputSampleRate(): Int {
        // PROPERTY_OUTPUT_SAMPLE_RATE baru tersedia sejak API 28.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val raw = audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
            raw?.toIntOrNull()?.takeIf { it > 0 } ?: 48000
        } else 48000
    }

    fun outputFramesPerBuffer(): Int {
        // PROPERTY_OUTPUT_FRAMES_PER_BUFFER baru tersedia sejak API 28.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val raw = audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            raw?.toIntOrNull()?.takeIf { it > 0 } ?: 256
        } else 256
    }

    var autoSwitchEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SWITCH, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_SWITCH, value).apply()
        }

    fun hasProfile(type: DeviceProfileType): Boolean =
        prefs.contains(profileKey(type))

    fun loadProfile(type: DeviceProfileType): DeviceProfile {
        val raw = prefs.getString(profileKey(type), null)
            ?: return DeviceProfile(type = type)
        return try {
            val obj = JSONObject(raw)
            val gains = obj.optJSONArray("gains")?.let { array ->
                List(Frequencies.BAND_COUNT) { index ->
                    val value = array.optDouble(index, 0.0)
                    if (value.isFinite()) value.toFloat().coerceIn(EQ_MIN_DB, EQ_MAX_DB) else 0f
                }
            } ?: List(Frequencies.BAND_COUNT) { 0f }
            DeviceProfile(
                type = type,
                gains = gains,
                preampDb = obj.optDouble("preampDb", 0.0).toFloat()
                    .takeIf { it.isFinite() }?.coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB) ?: 0f,
                bassBoost = obj.optDouble("bassBoost", 0.0).toFloat()
                    .takeIf { it.isFinite() }?.coerceIn(0f, 1000f) ?: 0f,
                virtualizer = obj.optDouble("virtualizer", 0.0).toFloat()
                    .takeIf { it.isFinite() }?.coerceIn(0f, 1000f) ?: 0f,
                balance = obj.optDouble("balance", 0.0).toFloat()
                    .takeIf { it.isFinite() }?.coerceIn(-100f, 100f) ?: 0f
            )
        } catch (_: Exception) {
            DeviceProfile(type = type)
        }
    }

    fun saveProfile(profile: DeviceProfile) {
        val safe = profile.copy(
            gains = EqSettings.normalizeGains(profile.gains),
            preampDb = profile.preampDb.takeIf { it.isFinite() }
                ?.coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB) ?: 0f,
            bassBoost = profile.bassBoost.takeIf { it.isFinite() }?.coerceIn(0f, 1000f) ?: 0f,
            virtualizer = profile.virtualizer.takeIf { it.isFinite() }?.coerceIn(0f, 1000f) ?: 0f,
            balance = profile.balance.takeIf { it.isFinite() }?.coerceIn(-100f, 100f) ?: 0f
        )
        val obj = JSONObject()
        obj.put("gains", JSONArray().also { array -> safe.gains.forEach { array.put(it.toDouble()) } })
        obj.put("preampDb", safe.preampDb.toDouble())
        obj.put("bassBoost", safe.bassBoost.toDouble())
        obj.put("virtualizer", safe.virtualizer.toDouble())
        obj.put("balance", safe.balance.toDouble())
        prefs.edit().putString(profileKey(safe.type), obj.toString()).apply()
    }

    fun startListening(onChange: () -> Unit) {
        val manager = audioManager ?: return
        if (callback != null) return
        val handler = Handler(Looper.getMainLooper())
        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                onChange()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                onChange()
            }
        }
        try {
            manager.registerAudioDeviceCallback(deviceCallback, handler)
            callback = deviceCallback
        } catch (_: RuntimeException) {
            callback = null
        }
    }

    fun stopListening() {
        val manager = audioManager ?: return
        val deviceCallback = callback ?: return
        try {
            manager.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: RuntimeException) {
            // Abaikan jika callback sudah tidak terdaftar.
        }
        callback = null
    }

    private fun detectProfileType(outputs: List<AudioDeviceInfo>): DeviceProfileType {
        val bluetoothTypes = buildSet {
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
        val wiredTypes = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE
        )
        return when {
            outputs.any { it.type in bluetoothTypes } -> DeviceProfileType.BLUETOOTH
            outputs.any { it.type in wiredTypes } -> DeviceProfileType.WIRED_HEADSET
            outputs.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } -> DeviceProfileType.SPEAKER
            else -> DeviceProfileType.SPEAKER
        }
    }

    private fun pickDevice(outputs: List<AudioDeviceInfo>, type: DeviceProfileType): AudioDeviceInfo? {
        val preferredTypes = when (type) {
            DeviceProfileType.BLUETOOTH -> buildSet {
                add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
                add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                    add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
                }
            }
            DeviceProfileType.WIRED_HEADSET -> setOf(
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE
            )
            DeviceProfileType.SPEAKER -> setOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        }
        return outputs.firstOrNull { it.type in preferredTypes }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: outputs.firstOrNull()
    }

    private fun profileKey(type: DeviceProfileType) = "profile_${type.name}"

    private companion object {
        const val PREFS_NAME = "rafa_dsp_profiles"
        const val KEY_AUTO_SWITCH = "auto_switch"
    }
}
