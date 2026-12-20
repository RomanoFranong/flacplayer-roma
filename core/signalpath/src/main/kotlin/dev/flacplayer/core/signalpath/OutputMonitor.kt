package dev.flacplayer.core.signalpath

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "OutputMonitor"

// Neither this action nor the codec getter is in the public SDK (see milestone0/README.md).
private const val CODEC_CHANGED = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"

/**
 * Where media audio is going right now. The Bluetooth codec needs Android 13, the "Nearby devices"
 * permission and a companion association with the headphones; without them only the basics show.
 * Main thread only.
 */
class OutputMonitor(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var a2dp: BluetoothA2dp? = null
    private var connecting = false

    private val _output = MutableStateFlow(Output())
    val output = _output.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
    }

    private val codecReceiver = object : BroadcastReceiver() {
        // Only a nudge: the status itself is always read from the system.
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    val supportsCodec: Boolean get() = Build.VERSION.SDK_INT >= 33

    val hasBluetoothPermission: Boolean
        get() = !supportsCodec ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    init {
        audio.registerAudioDeviceCallback(deviceCallback, null)
        if (supportsCodec) {
            context.registerReceiver(codecReceiver, IntentFilter(CODEC_CHANGED), Context.RECEIVER_EXPORTED)
        }
        refresh()
    }

    fun close() {
        audio.unregisterAudioDeviceCallback(deviceCallback)
        if (supportsCodec) context.unregisterReceiver(codecReceiver)
        a2dp?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }
        a2dp = null
    }

    fun refresh() {
        connectProfile()
        val device = mediaDevice()
        if (device == null) {
            _output.value = Output()
            return
        }
        val kind = kindOf(device.type)
        var codec: Codec? = null
        var canPair = false
        if (kind == OutputKind.Bluetooth && supportsCodec) {
            val headphones = headphones(device)
            val paired = headphones != null && isAssociated(headphones)
            if (paired) codec = readCodec(headphones!!)
            canPair = !paired
        }
        _output.value = Output(
            kind = kind,
            // Built-in outputs report the phone's model name, which says nothing.
            name = if (kind == OutputKind.Speaker) "" else device.productName.toString(),
            mixerRate = device.sampleRates.singleOrNull(),
            codec = codec,
            canPair = canPair,
        )
    }

    /** A pairing request waiting for the list of connected headphones. */
    private var pending: (() -> Unit)? = null

    /**
     * Shows Android's dialog asking the user to let this app see the connected headphones. [failed] is
     * told why if no dialog can be shown, so the request never just disappears.
     */
    fun pair(launchDialog: (IntentSender) -> Unit, failed: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) return failed("This needs Android 13 or later")
        if (!hasBluetoothPermission) return failed("Nearby devices permission is off")
        if (a2dp == null) {
            // The permission may have only just been given.
            pending = { pair(launchDialog, failed) }
            connectProfile()
            if (!connecting) {
                pending = null
                failed("Bluetooth is not available")
            }
            return
        }
        val headphones = mediaDevice()?.let(::headphones) ?: return failed("No Bluetooth headphones found")
        Log.i(TAG, "Asking to pair")
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(headphones.address).build())
            .setSingleDevice(true)
            .build()
        context.getSystemService(CompanionDeviceManager::class.java).associate(
            request,
            context.mainExecutor,
            object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) = launchDialog(intentSender)
                override fun onAssociationCreated(associationInfo: AssociationInfo) {
                    Log.i(TAG, "Paired")
                    refresh()
                }
                override fun onFailure(error: CharSequence?) {
                    Log.w(TAG, "Pairing failed: $error")
                    failed("Pairing did not finish")
                }
            },
        )
    }

    private fun connectProfile() {
        if (a2dp != null || connecting || !supportsCodec || !hasBluetoothPermission) return
        connecting = adapter?.getProfileProxy(
            context,
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    connecting = false
                    a2dp = proxy as BluetoothA2dp
                    refresh()
                    pending?.also { pending = null }?.invoke()
                }

                override fun onServiceDisconnected(profile: Int) {
                    a2dp = null
                }
            },
            BluetoothProfile.A2DP,
        ) == true
    }

    private fun mediaDevice(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT >= 33) {
            val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            val routed = audio.getAudioDevicesForAttributes(media).firstOrNull() ?: return null
            // The routing answer carries less detail than the full device list.
            return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == routed.type && it.address == routed.address } ?: routed
        }
        // Older releases cannot be asked, so take the output Android would prefer.
        val preferred = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )
        val devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return preferred.firstNotNullOfOrNull { type -> devices.firstOrNull { it.type == type } }
    }

    private fun kindOf(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> OutputKind.Speaker
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> OutputKind.Wired
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> OutputKind.Usb
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> OutputKind.Bluetooth
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> OutputKind.LeAudio
        else -> OutputKind.Other
    }

    @SuppressLint("MissingPermission") // Guarded by hasBluetoothPermission.
    private fun headphones(route: AudioDeviceInfo): BluetoothDevice? {
        if (!hasBluetoothPermission) return null
        val connected = a2dp?.connectedDevices.orEmpty()
        return connected.firstOrNull { it.address.equals(route.address, ignoreCase = true) }
            ?: connected.singleOrNull()
    }

    private fun isAssociated(device: BluetoothDevice): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            context.getSystemService(CompanionDeviceManager::class.java).myAssociations.any {
                it.deviceMacAddress?.toString().equals(device.address, ignoreCase = true)
            }

    private fun readCodec(device: BluetoothDevice): Codec? {
        if (Build.VERSION.SDK_INT < 33) return null
        return try {
            val method = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
            val config = (method.invoke(a2dp, device) as BluetoothCodecStatus?)?.codecConfig ?: return null

            @Suppress("DEPRECATION")
            val type = config.codecType
            val name = (if (Build.VERSION.SDK_INT >= 35) config.extendedCodecType?.codecName else null)
                ?: listOf("SBC", "AAC", "aptX", "aptX HD", "LDAC", "LC3", "Opus").getOrNull(type)
                ?: "Vendor codec"
            val rate = listOf(44_100, 48_000, 88_200, 96_000, 176_400, 192_000)
                .filterIndexed { i, _ -> config.sampleRate and (1 shl i) != 0 }.singleOrNull() ?: return null
            val bits = listOf(16, 24, 32)
                .filterIndexed { i, _ -> config.bitsPerSample and (1 shl i) != 0 }.singleOrNull() ?: return null
            val quality = if (!name.equals("LDAC", ignoreCase = true)) null else when (config.codecSpecific1) {
                1000L -> "990 kbps"
                1001L -> "660 kbps"
                1002L -> "330 kbps"
                else -> "adaptive bitrate"
            }
            Codec(name, rate, bits, if (config.channelMode == 1) "mono" else "stereo", quality)
        } catch (e: Exception) {
            // A later release may close this; the basic level still works.
            Log.w(TAG, "Codec status is unavailable", e)
            null
        }
    }
}
