package io.github.duxet.netmon.model

import io.github.duxet.netmon.data.Client
import io.github.duxet.netmon.data.KnownDevice
import io.github.duxet.netmon.data.Traffic
import io.github.duxet.netmon.data.UniFiClient

// A port of the device helpers of client/src/lib/network.ts. /api/clients
// returns one row per MAC and IP address; a device is a MAC address with all
// of the addresses it used.

private val MAC_PATTERN = Regex("^([0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}$")

fun isMacAddress(value: String): Boolean = MAC_PATTERN.matches(value)

fun normalizeMac(value: String): String = value.lowercase().replace('-', ':')

/**
 * Locally administered addresses, such as the private per-network addresses
 * phones and laptops pick, belong to no manufacturer.
 */
fun isRandomizedMac(mac: String): Boolean {
    val firstOctet = mac.take(2).toIntOrNull(16) ?: return false
    return firstOctet and 0x02 != 0
}

/** Reverse DNS names come back fully qualified ("nas.lan."). */
fun cleanHostname(hostname: String?): String? = hostname?.takeIf { it.isNotEmpty() }?.removeSuffix(".")

data class DeviceAddress(
    val ip: String,
    val hostname: String?,
    /** The network the address belongs to, if any. */
    val networkId: Long?,
    val traffic: Traffic,
)

data class Device(
    val mac: String,
    /** The name the user gave the device. */
    val name: String?,
    /** The icon the user picked, as the API names it. */
    val icon: String?,
    /** UniFi's name for the device, else the first hostname of its addresses. */
    val hostname: String?,
    val uniFi: UniFiClient?,
    val vendor: String?,
    /** Busiest address first. */
    val addresses: List<DeviceAddress>,
    /** The networks its addresses belong to, busiest address first. */
    val networks: List<Long>,
    val traffic: Traffic,
) {
    /** Client rows are counted from the device's side, whichever end opened the connection: In is its download. */
    val download: Long get() = traffic.inBytes
    val upload: Long get() = traffic.outBytes
    val total: Long get() = download + upload
    val packets: Long get() = traffic.inPackets + traffic.outPackets

    /** How the device is called: its name, hostname, first address or MAC address. */
    val label: String get() = name ?: hostname ?: addresses.firstOrNull()?.ip ?: mac
}

/** Groups client rows into devices, busiest first. */
fun groupDevices(clients: List<Client>): List<Device> {
    class Builder(val first: Client) {
        var hostname: String? = first.uniFi?.name?.takeIf { it.isNotEmpty() }
        val addresses = mutableListOf<DeviceAddress>()
        var traffic = Traffic.Empty
    }

    val byMac = LinkedHashMap<String, Builder>()
    for (client in clients) {
        val mac = normalizeMac(client.endpoint.macAddress)
        val hostname = cleanHostname(client.hostname)
        val builder = byMac.getOrPut(mac) { Builder(client) }
        if (builder.hostname == null) builder.hostname = hostname
        builder.addresses += DeviceAddress(client.endpoint.ipAddress, hostname, client.networkId, client.traffic)
        builder.traffic += client.traffic
    }

    return byMac.map { (mac, builder) ->
        val addresses = builder.addresses.sortedByDescending { it.traffic.inBytes + it.traffic.outBytes }
        Device(
            mac = mac,
            name = builder.first.name,
            icon = builder.first.icon?.takeIf { it in DEVICE_ICONS },
            hostname = builder.hostname,
            uniFi = builder.first.uniFi,
            vendor = builder.first.vendor,
            addresses = addresses,
            networks = addresses.mapNotNull { it.networkId }.distinct(),
            traffic = builder.traffic,
        )
    }.sortedByDescending { it.total }
}

/**
 * What to say under a device's label: its address and vendor, without
 * repeating what the label already says.
 */
fun Device.about(): String {
    val ip = addresses.firstOrNull()?.ip?.takeIf { it != label }
    val maker = vendor ?: if (isRandomizedMac(mac)) "Private address" else null
    return listOfNotNull(ip, maker).ifEmpty { listOf(mac) }.joinToString(" · ")
}

/** How a known device is called: its name, UniFi's name, hostname, vendor or MAC address. */
fun KnownDevice.label(): String =
    name ?: uniFi?.name?.takeIf { it.isNotEmpty() } ?: cleanHostname(hostname) ?: vendor?.let { "$it device" } ?: macAddress

/** How UniFi says a device is connected: "Wi-Fi · Living room AP", "Wired", "VPN". */
fun UniFiClient.connectionLabel(): String {
    val kind = when (connection) {
        "WIRELESS" -> "Wi-Fi"
        "WIRED" -> "Wired"
        "VPN" -> "VPN"
        else -> connection.lowercase()
    }
    return if (uplink.isNotEmpty()) "$kind · $uplink" else kind
}

/** The icons a device can be shown with, as the API names them, in the order the picker offers them. */
val DEVICE_ICONS = listOf(
    "desktop", "laptop", "tablet", "smartphone", "watch", "tv", "media_player", "game_console", "speaker",
    "router", "access_point", "switch", "server", "nas", "printer", "camera", "light", "plug", "thermostat",
    "appliance", "iot", "phone", "car",
)

/** What each icon stands for, as the web UI's picker calls it. */
val DEVICE_ICON_LABELS = mapOf(
    "desktop" to "Desktop",
    "laptop" to "Laptop",
    "tablet" to "Tablet",
    "smartphone" to "Smartphone",
    "watch" to "Smartwatch",
    "tv" to "TV",
    "media_player" to "Media player",
    "game_console" to "Gaming console",
    "speaker" to "Smart speaker",
    "router" to "Router",
    "access_point" to "Access point",
    "switch" to "Switch",
    "server" to "Server",
    "nas" to "NAS",
    "printer" to "Printer",
    "camera" to "IP camera",
    "light" to "Smart light",
    "plug" to "Smart plug",
    "thermostat" to "Thermostat",
    "appliance" to "Appliance",
    "iot" to "IoT device",
    "phone" to "VoIP phone",
    "car" to "Car",
)
