package dev.flacplayer.core.playback.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CastDevice(val name: String, val host: String, val port: Int = 8009, val model: String = "")

enum class CastPhase { Off, Connecting, Casting }

data class CastState(
    val devices: List<CastDevice> = emptyList(),
    val searching: Boolean = false,
    /** The TV asked for, while not [CastPhase.Off]. */
    val target: CastDevice? = null,
    val phase: CastPhase = CastPhase.Off,
    val volume: Float = 0f,
    val error: String? = null,
)

/**
 * What the screen and the playback service share about casting: the screen chooses a TV here, and the
 * service does the rest. Main thread only.
 */
object Casting {
    internal val mutable = MutableStateFlow(CastState())
    val state = mutable.asStateFlow()

    /** Set by the service while it holds a connection. */
    internal var setVolume: ((Float) -> Unit)? = null

    fun connect(device: CastDevice) = mutable.update {
        it.copy(target = device, phase = CastPhase.Connecting, error = null)
    }

    fun disconnect() = mutable.update { it.copy(target = null, phase = CastPhase.Off, error = null) }

    fun changeVolume(by: Float) {
        val level = (state.value.volume + by).coerceIn(0f, 1f)
        mutable.update { it.copy(volume = level) }
        setVolume?.invoke(level)
    }

    // --- Looking for TVs on the network. ---

    private val main = Handler(Looper.getMainLooper())
    private var nsd: NsdManager? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val unresolved = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    fun search(context: Context) {
        if (discovery != null) return
        val manager = context.applicationContext.getSystemService(NsdManager::class.java) ?: return
        nsd = manager
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                main.post {
                    discovery = null
                    mutable.update { it.copy(searching = false, error = "Could not search the network") }
                }
            }
            override fun onServiceFound(info: NsdServiceInfo) {
                main.post {
                    unresolved.add(info)
                    resolveNext()
                }
            }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        discovery = listener
        mutable.update { it.copy(devices = emptyList(), searching = true) }
        manager.discoverServices("_googlecast._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopSearch() {
        val listener = discovery ?: return
        discovery = null
        unresolved.clear()
        runCatching { nsd?.stopServiceDiscovery(listener) }
        mutable.update { it.copy(searching = false) }
    }

    /** Older Android resolves only one service at a time. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving) return
        val info = unresolved.removeFirstOrNull() ?: return
        resolving = true
        nsd?.resolveService(
            info,
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(failed: NsdServiceInfo, errorCode: Int) = done(null)
                override fun onServiceResolved(found: NsdServiceInfo) {
                    fun text(key: String) = found.attributes[key]?.let(::String).orEmpty()
                    val host = found.host?.hostAddress
                    done(host?.let { CastDevice(text("fn").ifEmpty { found.serviceName }, it, found.port, text("md")) })
                }
                private fun done(device: CastDevice?) {
                    main.post {
                        resolving = false
                        if (device != null && discovery != null) {
                            mutable.update { s ->
                                s.copy(devices = (s.devices.filter { it.host != device.host || it.port != device.port } + device)
                                    .sortedBy { it.name.lowercase() })
                            }
                        }
                        resolveNext()
                    }
                }
            },
        )
    }
}
