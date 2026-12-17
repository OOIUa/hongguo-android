// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class DlnaDevice(
    val id: String,
    val name: String,
    val localAddress: Inet4Address,
    val address: Inet4Address,
    val controlUrl: URI = URI("http://${address.hostAddress}/AVTransport"),
    val serviceType: String = AV_TRANSPORT + "1",
    val networkHandle: Long? = null,
)

internal data class DlnaStatus(
    val state: String,
    val positionMs: Long?,
    val durationMs: Long?,
    val uri: String?,
)

internal class DlnaClient(context: Context) : CastTransport {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private class Lan(val network: Network, val local: Inet4Address, val prefix: Int) {
        fun http(peer: Inet4Address): DlnaHttp {
            if (!sameLan(local, prefix, peer)) throw IOException("电视已不在当前局域网，请重新搜索。")
            return DlnaHttp(local, peer) { network.socketFactory.createSocket() }
        }
    }

    private fun activeLan(): Lan {
        val manager = connectivity ?: throw IOException("无法获取当前网络。")
        val network = manager.activeNetwork
        if (network != null) {
            val caps = manager.getNetworkCapabilities(network)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) {
                manager.getLinkProperties(network)?.linkAddresses?.forEach { link ->
                    val ip = link.address
                    if (ip is Inet4Address && (ip.isSiteLocalAddress || ip.isLinkLocalAddress) &&
                        link.prefixLength in 1..31) return Lan(network, ip, link.prefixLength)
                }
            }
        }
        throw IOException("请将手机和电视连接到同一个 Wi-Fi 或有线局域网。")
    }

    override suspend fun discover(onDevice: (DlnaDevice) -> Unit) {
        val delivered = mutableSetOf<String>()
        channelFlow {
            val lan = activeLan()
            try {
                val requests = Semaphore(4)
                withTimeoutOrNull(6_000L) {
                    receiveLocations(lan) { peer, location ->
                        launch {
                            val device = try {
                                requests.withPermit {
                                    val xml = lan.http(peer).request(location)
                                    parseRenderer(xml, location, lan.local, peer)?.copy(networkHandle = lan.network.networkHandle)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                null // A malformed or offline renderer must not hide other devices.
                            }
                            if (device != null) send(device)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                throw IOException("无法搜索电视，请检查局域网连接和访问权限。", error)
            }
        }.flowOn(Dispatchers.IO).collect { device ->
            if (delivered.add(device.id)) onDevice(device)
        }
    }

    /** The sender receives unicast responses on its ephemeral port. Never join a multicast group. */
    private suspend fun receiveLocations(lan: Lan, found: (Inet4Address, URI) -> Unit) {
        val seen = mutableSetOf<URI>()
        val group = InetAddress.getByAddress(byteArrayOf(239.toByte(), -1, -1, 250.toByte()))
        MulticastSocket(null).use { socket ->
            lan.network.bindSocket(socket)
            socket.bind(InetSocketAddress(lan.local, 0))
            socket.networkInterface = NetworkInterface.getByInetAddress(lan.local)
                ?: throw IOException("局域网连接已断开。")
            socket.timeToLive = 1
            socket.soTimeout = 200
            for (target in listOf(MEDIA_RENDERER + "1", AV_TRANSPORT + "1")) {
                val probe = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\nUSER-AGENT: Android UPnP/1.1 Hongguo/1\r\n\r\n")
                    .toByteArray(Charsets.US_ASCII)
                socket.send(DatagramPacket(probe, probe.size, group, 1900))
            }
            val start = System.nanoTime()
            val buffer = ByteArray(8193)
            while (seen.size < 16 && System.nanoTime() - start < 2_500_000_000L) {
                currentCoroutineContext().ensureActive()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val peer = packet.address as? Inet4Address ?: continue
                if (!sameLan(lan.local, lan.prefix, peer) || packet.length == buffer.size) continue
                val location = ssdpLocation(String(buffer, 0, packet.length, Charsets.ISO_8859_1), peer) ?: continue
                if (seen.add(location)) found(peer, location)
            }
        }
    }

    private suspend fun <T> command(device: DlnaDevice, action: suspend DlnaTransport.() -> T): T =
        withContext(Dispatchers.IO) {
            try {
                val lan = activeLan()
                if (device.networkHandle != lan.network.networkHandle || lan.local != device.localAddress) {
                    throw IOException("局域网已更改，请重新搜索电视。")
                }
                DlnaTransport(device, lan.http(device.address)).action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                throw IOException("电视未响应或不支持此操作，请检查投屏连接。", error)
            }
        }

    override suspend fun load(device: DlnaDevice, url: String, title: String, mimeType: String) =
        command(device) { load(url, title, mimeType) }

    override suspend fun play(device: DlnaDevice) = command(device) { play() }
    override suspend fun pause(device: DlnaDevice) = command(device) { pause() }
    override suspend fun stop(device: DlnaDevice) = command(device) { stop() }
    override suspend fun seek(device: DlnaDevice, positionMs: Long) = command(device) { seek(positionMs) }
    override suspend fun status(device: DlnaDevice): DlnaStatus = command(device) { status() }
}

internal fun sameLan(local: Inet4Address, prefix: Int, remote: Inet4Address): Boolean {
    if (prefix !in 1..31 || local == remote || !(remote.isSiteLocalAddress || remote.isLinkLocalAddress)) return false
    fun Inet4Address.bits() = address.fold(0) { n, b -> (n shl 8) or (b.toInt() and 255) }
    val mask = -1 shl (32 - prefix)
    val ip = remote.bits()
    if ((local.bits() and mask) != (ip and mask)) return false
    val host = ip and mask.inv()
    return prefix == 31 || (host != 0 && host != mask.inv())
}
