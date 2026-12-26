package io.github.ctorres345.hemisphere.core.ftp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.ConnectivityManager.NetworkCallback
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import java.net.Inet4Address
import java.net.InetAddress
import javax.inject.Inject

/** The network a computer can reach this device on. */
internal interface LocalNetwork {
    /**
     * The device's address on Wi-Fi or Ethernet, null while it has none. Never the one of mobile data or a VPN.
     * The first value can be null for a moment on a device that is connected.
     */
    val address: Flow<InetAddress?>

    /** Whether Android lets the app talk to devices nearby. */
    fun isAllowed(): Boolean
}

internal class AndroidLocalNetwork
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : LocalNetwork {
        override val address: Flow<InetAddress?> =
            callbackFlow {
                val callback = AddressCallback { trySend(it) }
                trySend(null)
                listen(callback)
                awaitClose { stopListening(callback) }
            }.conflate().distinctUntilChanged()

        private val manager by lazy { checkNotNull(context.getSystemService<ConnectivityManager>()) }

        // Two functions, since detekt 1.23.8 crashes on these calls as statements of the lambda above.
        @SuppressLint("MissingPermission") // The app's manifest has ACCESS_NETWORK_STATE.
        private fun listen(callback: NetworkCallback) = manager.registerNetworkCallback(wifiOrEthernet(), callback)

        private fun stopListening(callback: NetworkCallback) = manager.unregisterNetworkCallback(callback)

        @SuppressLint("InlinedApi") // Read only where Android knows it.
        override fun isAllowed(): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
                context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) ==
                PackageManager.PERMISSION_GRANTED
    }

/** Two transports mean either. A new request also asks for a network that is no VPN. */
internal fun wifiOrEthernet(): NetworkRequest =
    NetworkRequest
        .Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
        .build()

/** Keeps the address of each network, and tells the one of the first that has one. Android calls it on one thread. */
internal class AddressCallback(
    private val onAddress: (InetAddress?) -> Unit,
) : NetworkCallback() {
    private val addresses = LinkedHashMap<Network, InetAddress?>()

    override fun onLinkPropertiesChanged(
        network: Network,
        properties: LinkProperties,
    ) {
        addresses[network] = properties.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address }
        tell()
    }

    override fun onLost(network: Network) {
        addresses -= network
        tell()
    }

    private fun tell() = onAddress(addresses.values.firstNotNullOfOrNull { it })
}
