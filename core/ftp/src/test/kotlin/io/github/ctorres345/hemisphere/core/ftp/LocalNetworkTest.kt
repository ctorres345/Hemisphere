package io.github.ctorres345.hemisphere.core.ftp

import android.net.LinkAddress
import android.net.LinkProperties
import android.net.NetworkCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import org.robolectric.util.ReflectionHelpers.callConstructor
import java.net.InetAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalNetworkTest {
    private val told = mutableListOf<String?>()
    private val callback = AddressCallback { told += it?.hostAddress }

    private fun properties(vararg addresses: String) =
        LinkProperties().apply {
            setLinkAddresses(
                addresses.map {
                    val address = from(InetAddress::class.java, InetAddress.getByName(it))
                    callConstructor(LinkAddress::class.java, address, from(Int::class.java, 24))
                },
            )
        }

    @Test
    fun `it looks at Wi-Fi and Ethernet, never at mobile data or a VPN`() {
        val request = wifiOrEthernet()
        assertTrue(request.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        assertTrue(request.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        assertFalse(request.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
        assertFalse(request.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
        assertTrue(request.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))
    }

    @Test
    fun `it tells the IPv4 address of the first network, and when that is gone`() {
        val wifi = ShadowNetwork.newInstance(1)
        val cable = ShadowNetwork.newInstance(2)
        callback.onLinkPropertiesChanged(wifi, properties("fe80::1"))
        callback.onLinkPropertiesChanged(wifi, properties("fe80::1", "192.168.1.20"))
        callback.onLinkPropertiesChanged(cable, properties("192.168.1.30"))
        callback.onLost(wifi)
        callback.onLost(cable)
        assertEquals(listOf(null, "192.168.1.20", "192.168.1.20", "192.168.1.30", null), told)
    }
}
