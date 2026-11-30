package io.github.duxet.netmon.model

import java.util.Locale

// Protocols, services, countries and autonomous systems, as the web UI names them.

private val PROTOCOLS = mapOf(
    1 to "ICMP",
    2 to "IGMP",
    6 to "TCP",
    17 to "UDP",
    41 to "IPv6",
    47 to "GRE",
    50 to "ESP",
    51 to "AH",
    58 to "ICMPv6",
    132 to "SCTP",
)

fun protocolName(protocol: Int): String = PROTOCOLS[protocol] ?: "IP $protocol"

private val SERVICES = mapOf(
    "tcp/20" to "FTP data",
    "tcp/21" to "FTP",
    "tcp/22" to "SSH",
    "tcp/23" to "Telnet",
    "tcp/25" to "SMTP",
    "tcp/53" to "DNS",
    "udp/53" to "DNS",
    "udp/67" to "DHCP",
    "udp/68" to "DHCP",
    "tcp/80" to "HTTP",
    "tcp/110" to "POP3",
    "udp/123" to "NTP",
    "tcp/143" to "IMAP",
    "udp/137" to "NetBIOS",
    "udp/138" to "NetBIOS",
    "tcp/139" to "NetBIOS",
    "tcp/445" to "SMB",
    "tcp/443" to "HTTPS",
    "udp/443" to "QUIC",
    "tcp/465" to "SMTPS",
    "udp/500" to "IKE",
    "tcp/554" to "RTSP",
    "tcp/587" to "SMTP",
    "tcp/853" to "DNS over TLS",
    "udp/853" to "DNS over QUIC",
    "tcp/993" to "IMAPS",
    "tcp/995" to "POP3S",
    "udp/1194" to "OpenVPN",
    "tcp/1883" to "MQTT",
    "udp/1900" to "SSDP",
    "tcp/3074" to "Xbox Live",
    "udp/3074" to "Xbox Live",
    "tcp/3389" to "RDP",
    "udp/3478" to "STUN",
    "udp/4500" to "IPsec NAT-T",
    "tcp/5222" to "XMPP",
    "tcp/5223" to "Apple Push",
    "tcp/5228" to "Google Play",
    "udp/5353" to "mDNS",
    "tcp/8080" to "HTTP alt",
    "tcp/8443" to "HTTPS alt",
    "tcp/8883" to "MQTT TLS",
    "tcp/32400" to "Plex",
    "udp/51820" to "WireGuard",
)

fun serviceName(protocol: Int, port: Int): String? = SERVICES["${protocolName(protocol).lowercase()}/$port"]

/** "HTTPS · TCP 443", or "TCP 8123" for unknown ports, or "ICMP" for protocols without ports. */
fun serviceLabel(protocol: Int, port: Int): String {
    val proto = protocolName(protocol)
    if (port == 0) return proto
    return serviceName(protocol, port)?.let { "$it · $proto $port" } ?: "$proto $port"
}

/** A summary's "protocol/port" service key, such as "6/443". */
fun serviceKeyLabel(key: String): String {
    val parts = key.split('/')
    return serviceLabel(parts.getOrNull(0)?.toIntOrNull() ?: 0, parts.getOrNull(1)?.toIntOrNull() ?: 0)
}

fun countryName(code: String, locale: Locale = Locale.getDefault()): String {
    if (code.length != 2) return code
    val name = Locale.Builder().setRegion(code.uppercase()).build().getDisplayCountry(locale)
    return name.ifEmpty { code.uppercase() }
}

fun countryFlag(code: String): String {
    if (code.length != 2 || !code.all { it.isLetter() && it.code < 128 }) return ""
    return code.uppercase().map { Character.toChars(0x1F1E6 + (it - 'A')) }.joinToString("") { String(it) }
}

/** "AS15169 · GOOGLE", or just the number when the organization isn't known. */
fun asnLabel(number: Any, organization: String? = null): String =
    if (organization.isNullOrEmpty()) "AS$number" else "AS$number · $organization"
