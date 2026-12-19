package io.couchwire.core.tv

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Wake-on-LAN: the "magic packet" (6 × 0xFF, then the MAC 16 times) over UDP, ports 9 and 7. Sent to the TV's own
 * address (an asleep LG with "Turn on via Wi-Fi" that the network still knows), to its subnet's broadcast address and
 * to 255.255.255.255. Blocking: call it off the main thread.
 */
object WakeOnLan {
    fun packet(mac: String): ByteArray? {
        val hex = mac.replace(":", "").replace("-", "")
        if (hex.length != 12) return null
        val address = runCatching { ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()
            ?: return null
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { address[it % 6] }
    }

    fun send(macs: List<String>, tvIp: String) {
        val targets = buildList {
            runCatching { InetAddress.getByName(tvIp) }.getOrNull()?.let(::add)
            broadcastFor(tvIp)?.let(::add)
            add(InetAddress.getByName("255.255.255.255"))
        }.distinct()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (mac in macs) {
                val bytes = packet(mac) ?: continue
                for (target in targets) for (port in listOf(9, 7)) {
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, target, port)) }
                }
            }
        }
    }

    /** The broadcast address of this device's network that holds the TV's address. */
    private fun broadcastFor(tvIp: String): InetAddress? {
        val tv = runCatching { InetAddress.getByName(tvIp) as? Inet4Address }.getOrNull() ?: return null
        val tvBits = tv.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull() ?: return null
        for (nic in interfaces) for (entry in nic.interfaceAddresses) {
            val local = entry.address as? Inet4Address ?: continue
            val prefix = entry.networkPrefixLength.toInt()
            if (prefix !in 1..31) continue
            val mask = -1 shl (32 - prefix)
            val localBits = local.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
            if (localBits and mask == tvBits and mask) return entry.broadcast
        }
        return null
    }
}
