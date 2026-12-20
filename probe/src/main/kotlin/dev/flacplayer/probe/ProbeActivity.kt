package dev.flacplayer.probe

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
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
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

private const val TAG = "PROBE"
private const val CODEC_CHANGED = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"

/** Logs what a normal app can learn about the audio output. Device names and addresses are never logged. */
@SuppressLint("MissingPermission", "SetTextI18n")
class ProbeActivity : Activity() {
    private lateinit var log: TextView
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var a2dp: BluetoothA2dp? = null
    @Volatile private var tone: AudioTrack? = null

    private val codecReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            out("BROADCAST ${intent.action?.substringAfterLast('.')}")
            val status = intent.getParcelableExtra(BluetoothCodecStatus.EXTRA_CODEC_STATUS, BluetoothCodecStatus::class.java)
            out(if (status == null) "  no codec status extra" else "  " + describe(status))
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) =
            added.filter { it.isSink }.forEach { out("device added: ${describe(it)}") }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) =
            removed.filter { it.isSink }.forEach { out("device removed: ${typeName(it.type)}") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        log = TextView(this).apply { textSize = 11f; setTextIsSelectable(true) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        fun button(label: String, action: () -> Unit) = root.addView(
            Button(this).apply { text = label; setOnClickListener { action() } },
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        button("1. Run probe") { probe() }
        button("2. Play / stop quiet 24/96 test tone") { toggleTone() }
        button("3. Associate headphones (companion), then probe") { associate() }
        button("4. dumpsys through Shizuku") { shizuku() }
        root.addView(ScrollView(this).apply { addView(log) })
        setContentView(root)

        File(getExternalFilesDir(null), "probe.txt").delete()
        registerReceiver(codecReceiver, IntentFilter(CODEC_CHANGED), RECEIVER_EXPORTED)
        audio.registerAudioDeviceCallback(deviceCallback, null)
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
        } else {
            connectProfile()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) connectProfile()
        else out("BLUETOOTH_CONNECT denied")
    }

    override fun onDestroy() {
        super.onDestroy()
        tone = null
        unregisterReceiver(codecReceiver)
        audio.unregisterAudioDeviceCallback(deviceCallback)
    }

    private fun connectProfile() {
        val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return out("no Bluetooth adapter")
        adapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                a2dp = proxy as BluetoothA2dp
                probe()
            }
            override fun onServiceDisconnected(profile: Int) { a2dp = null }
        }, BluetoothProfile.A2DP)
    }

    private fun out(line: String) {
        Log.i(TAG, line)
        File(getExternalFilesDir(null), "probe.txt").appendText(line + "\n")
        runOnUiThread { log.append(line + "\n") }
    }

    private fun attempt(name: String, block: () -> Any?) {
        val result = try {
            block().toString()
        } catch (e: Throwable) {
            val cause = e.cause ?: e
            "FAILED ${cause.javaClass.simpleName}: ${cause.message?.replace(Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}"), "XX")?.take(160)}"
        }
        out("$name: $result")
    }

    private fun probe() {
        out("--- probe, API ${android.os.Build.VERSION.SDK_INT}, ${android.os.Build.MODEL}")

        out("[routing APIs]")
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).forEach { out("  " + describe(it)) }
        attempt("  mixer rate property") { audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) }
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        attempt("  media goes to") { audio.getAudioDevicesForAttributes(media).map { typeName(it.type) } }
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).forEach { device ->
            attempt("  mixer attributes ${typeName(device.type)}") {
                audio.getSupportedMixerAttributes(device).map {
                    "${it.format.sampleRate}/enc${it.format.encoding}/behavior${it.mixerBehavior}"
                }
            }
        }

        out("[system codec API]")
        val proxy = a2dp ?: return out("  A2DP proxy not connected (permission?)")
        attempt("  supported codec types (public)") { proxy.supportedCodecTypes.map { it.codecName } }
        val devices = proxy.connectedDevices
        out("  connected A2DP devices: ${devices.size}")
        attempt("  companion associations") {
            getSystemService(CompanionDeviceManager::class.java).myAssociations.size
        }
        devices.forEach { device ->
            attempt("  getCodecStatus (reflection)") {
                val method = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
                (method.invoke(proxy, device) as BluetoothCodecStatus?)?.let(::describe)
            }
        }

        out("[dumpsys as a normal app]")
        thread {
            attempt("  exec dumpsys bluetooth_manager") {
                val text = ProcessBuilder("dumpsys", "bluetooth_manager").redirectErrorStream(true)
                    .start().inputStream.bufferedReader().readText()
                "${text.length} chars, first line: ${text.lineSequence().first().take(100)}"
            }
        }
    }

    private fun describe(status: BluetoothCodecStatus): String {
        val c = status.codecConfig ?: return "status without codec config"
        return "codec=${c.codecType} rate=0x${c.sampleRate.toString(16)} bits=0x${c.bitsPerSample.toString(16)} " +
            "channels=0x${c.channelMode.toString(16)} specific1=${c.codecSpecific1}; raw=$c"
    }

    private fun describe(d: AudioDeviceInfo) =
        "${typeName(d.type)} rates=${d.sampleRates.toList()} encodings=${d.encodings.toList()}"

    private fun typeName(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "bt_a2dp"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bt_sco"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "ble_headset"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "ble_speaker"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "usb_device"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "usb_headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired_headphones"
        else -> "type$type"
    }

    private fun toggleTone() {
        if (tone != null) {
            tone = null
            return
        }
        val rate = 96_000
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
            )
            .build()
        tone = track
        track.play()
        thread {
            // 1 kHz at -34 dBFS, for up to two minutes.
            val buffer = FloatArray(rate / 10 * 2)
            for (i in 0 until rate / 10) {
                val v = (0.02 * sin(2 * PI * 1000 * i / rate)).toFloat()
                buffer[i * 2] = v
                buffer[i * 2 + 1] = v
            }
            var blocks = 0
            while (tone === track && blocks < 1200) {
                track.write(buffer, 0, buffer.size, AudioTrack.WRITE_BLOCKING)
                if (++blocks == 10) {
                    out("tone: track ${track.sampleRate} Hz, routed to ${track.routedDevice?.let { typeName(it.type) }}")
                }
            }
            track.release()
            if (tone === track) tone = null
            out("tone stopped")
        }
    }

    private fun associate() {
        val manager = getSystemService(CompanionDeviceManager::class.java)
        // Ask for the connected headphones specifically; a connected device may not show up in a scan.
        val connected = a2dp?.connectedDevices?.firstOrNull()
        val filter = BluetoothDeviceFilter.Builder()
        connected?.let { filter.setAddress(it.address) }
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter.build())
            .setSingleDevice(connected != null)
            .build()
        manager.associate(request, mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) =
                startIntentSenderForResult(intentSender, 2, null, 0, 0, 0)
            override fun onAssociationCreated(associationInfo: android.companion.AssociationInfo) {
                out("association created")
            }
            override fun onFailure(error: CharSequence?) = out("association failed: $error")
        })
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 2) {
            out("companion dialog result: $resultCode")
            probe()
        }
    }

    private fun shizuku() {
        if (!Shizuku.pingBinder()) return out("Shizuku is not running")
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(3)
            return out("allow Shizuku access, then press again")
        }
        thread {
            attempt("Shizuku (uid ${Shizuku.getUid()}) dumpsys") {
                // Private API, acceptable in a throwaway; the real app should use a Shizuku UserService.
                val newProcess = Shizuku::class.java.getDeclaredMethod(
                    "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
                ).apply { isAccessible = true }
                val process = newProcess.invoke(null, arrayOf("dumpsys", "bluetooth_manager"), null, null) as Process
                val text = process.inputStream.bufferedReader().readText()
                "${text.length} chars, has A2DP section: ${"A2dpService" in text}"
            }
        }
    }
}
