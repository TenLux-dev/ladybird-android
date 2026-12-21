package tech.tenlux.ladybird

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * Список аудиоустройств для процесса AudioServer: движку нужен перечень микрофонов
 * и динамиков, иначе getUserMedia висит, а enumerateDevices пуст.
 *
 * Формат строки на устройство (поля через табуляцию):
 *   вход/выход, id, название, группа, частота, каналы, по умолчанию (1/0)
 */
object AudioDevicesBridge {
    private var manager: AudioManager? = null
    private var callback: AudioDeviceCallback? = null

    fun attach(context: Context) {
        val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        manager = audioManager
        nativeRegister()
        if (callback == null) {
            val deviceCallback = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                    nativeDeviceListChanged()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                    nativeDeviceListChanged()
                }
            }
            callback = deviceCallback
            runCatching {
                audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
            }
        }
        nativeDeviceListChanged()
    }

    /** Перечень устройств в строчном формате; первая строка — количество. */
    fun listDevices(): String {
        val audioManager = manager ?: return ""
        val builder = StringBuilder()
        val devices = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_ALL) }.getOrNull() ?: return ""
        for (device in devices) {
            val input = device.isSource
            val output = device.isSink
            if (!input && !output)
                continue
            val direction = if (input) "I" else "O"
            val defaultFlag = if (isDefault(audioManager, device, direction)) "1" else "0"
            val rate = device.sampleRates.firstOrNull()?.takeIf { it > 0 } ?: 48000
            val channels = device.channelCounts.firstOrNull()?.takeIf { it > 0 } ?: 1
            val group = groupFor(device)
            builder.append(direction).append('\t')
                .append(device.id).append('\t')
                .append(device.productName.toString().replace('\t', ' ')).append('\t')
                .append(group).append('\t')
                .append(rate).append('\t')
                .append(channels).append('\t')
                .append(defaultFlag).append('\n')
        }
        return builder.toString()
    }

    private fun isDefault(audioManager: AudioManager, device: AudioDeviceInfo, direction: String): Boolean {
        val preferred = if (direction == "I")
            AudioDeviceInfo.TYPE_BUILTIN_MIC
        else
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        if (device.type == preferred)
            return true
        return device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
    }

    private fun groupFor(device: AudioDeviceInfo): String {
        val address = device.address
        return if (address.isNullOrEmpty() || address == "00:00:00:00:00:00") device.productName.toString() else address
    }

    private external fun nativeRegister()
    private external fun nativeDeviceListChanged()
}
