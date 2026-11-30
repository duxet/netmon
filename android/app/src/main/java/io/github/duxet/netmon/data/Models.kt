package io.github.duxet.netmon.data

import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement

// These mirror the DTOs in netmon's api/dto.go. The Go structs have no JSON
// tags, so the fields are named exactly as they are declared there. Go
// encodes empty slices as null, which the JSON configuration turns into the
// defaults (empty lists) below.

/** Reads RFC 3339 timestamps, which Go writes with the server's UTC offset. */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Instant = parseInstant(decoder.decodeString())

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
}

fun parseInstant(text: String): Instant = OffsetDateTime.parse(text).toInstant()

@Serializable
data class Endpoint(
    /** Colon-separated, or empty when the collector had none. */
    @SerialName("MACAddress") val macAddress: String = "",
    @SerialName("IPAddress") val ipAddress: String = "",
    /** ISO 3166-1 alpha-2 code from GeoIP; only set by /api/flows. */
    @SerialName("Country") val country: String? = null,
    @SerialName("ASN") val asn: AutonomousSystem? = null,
    /** The name the address answered for when it was last looked up. */
    @SerialName("Domain") val domain: String? = null,
)

@Serializable
data class AutonomousSystem(
    @SerialName("Number") val number: Long,
    @SerialName("Organization") val organization: String = "",
)

@Serializable
data class Traffic(
    @SerialName("InBytes") val inBytes: Long = 0,
    @SerialName("InPackets") val inPackets: Long = 0,
    @SerialName("OutBytes") val outBytes: Long = 0,
    @SerialName("OutPackets") val outPackets: Long = 0,
) {
    operator fun plus(other: Traffic) = Traffic(
        inBytes + other.inBytes,
        inPackets + other.inPackets,
        outBytes + other.outBytes,
        outPackets + other.outPackets,
    )

    companion object {
        val Empty = Traffic()
    }
}

/** What the UniFi Network Application knows about a device. */
@Serializable
data class UniFiClient(
    @SerialName("Name") val name: String = "",
    /** WIRED, WIRELESS or VPN. */
    @SerialName("Connection") val connection: String = "",
    @SerialName("Uplink") val uplink: String = "",
    @SerialName("Connected") val connected: Boolean = false,
    @SerialName("ConnectedAt") @Serializable(InstantSerializer::class) val connectedAt: Instant? = null,
    @SerialName("LastSeen") @Serializable(InstantSerializer::class) val lastSeen: Instant? = null,
)

/** One address of a device that had traffic in a range, from /api/clients. */
@Serializable
data class Client(
    @SerialName("Name") val name: String? = null,
    @SerialName("Icon") val icon: String? = null,
    @SerialName("Hostname") val hostname: String? = null,
    @SerialName("Vendor") val vendor: String? = null,
    @SerialName("NetworkID") val networkId: Long? = null,
    @SerialName("UniFi") val uniFi: UniFiClient? = null,
    @SerialName("Endpoint") val endpoint: Endpoint = Endpoint(),
    @SerialName("Traffic") val traffic: Traffic = Traffic.Empty,
)

/** A device seen on the network, from /api/devices. */
@Serializable
data class KnownDevice(
    @SerialName("MACAddress") val macAddress: String,
    @SerialName("IPAddress") val ipAddress: String = "",
    @SerialName("Name") val name: String? = null,
    @SerialName("Icon") val icon: String? = null,
    @SerialName("Hostname") val hostname: String? = null,
    @SerialName("Vendor") val vendor: String? = null,
    @SerialName("NetworkID") val networkId: Long? = null,
    @SerialName("UniFi") val uniFi: UniFiClient? = null,
    @SerialName("FirstSeen") @Serializable(InstantSerializer::class) val firstSeen: Instant? = null,
    @SerialName("LastSeen") @Serializable(InstantSerializer::class) val lastSeen: Instant? = null,
    /** MAC addresses merged into the device, whose traffic counts as its. */
    @SerialName("Aliases") val aliases: List<String> = emptyList(),
)

@Serializable
data class Flow(
    @SerialName("Source") val source: Endpoint,
    @SerialName("Destination") val destination: Endpoint,
    @SerialName("IPProto") val ipProto: Int,
    @SerialName("Port") val port: Int,
    @SerialName("Traffic") val traffic: Traffic = Traffic.Empty,
)

@Serializable
data class Stats(
    @SerialName("TotalClients") val totalClients: Long = 0,
    @SerialName("TotalBytes") val totalBytes: Long? = null,
    @SerialName("TotalPackets") val totalPackets: Long? = null,
)

@Serializable
data class TrafficMeasurement(
    @SerialName("InBytes") val inBytes: Long = 0,
    @SerialName("OutBytes") val outBytes: Long = 0,
    @SerialName("Date") @Serializable(InstantSerializer::class) val date: Instant,
    /** How long it covers from Date: 1, or 24 for a day whose hours were rolled up. */
    @SerialName("Hours") val hours: Int = 1,
)

@Serializable
data class HostnameEntry(
    @SerialName("IPAddress") val ipAddress: String,
    @SerialName("Hostname") val hostname: String? = null,
    @SerialName("Domain") val domain: String? = null,
)

@Serializable
data class AppTraffic(
    /** App name, or "Other" for traffic to unrecognized remote hosts. */
    @SerialName("Name") val name: String,
    /** From the local network's side: In is download. */
    @SerialName("Traffic") val traffic: Traffic = Traffic.Empty,
)

/** Traffic of one group of flows, seen from the subject a summary is for. */
@Serializable
data class Group(
    /** An IP address, "protocol/port" (6/443), a country code or an AS number. Empty for the rest. */
    @SerialName("Key") val key: String = "",
    /** The organization of an AS number, or the name a host was looked up by. */
    @SerialName("Label") val label: String = "",
    @SerialName("Download") val download: Long = 0,
    @SerialName("Upload") val upload: Long = 0,
    @SerialName("Connections") val connections: Long = 0,
)

@Serializable
data class Groups(
    @SerialName("Items") val items: List<Group> = emptyList(),
    @SerialName("Rest") val rest: Group = Group(),
)

@Serializable
data class FlowSummary(
    @SerialName("Download") val download: Long = 0,
    @SerialName("Upload") val upload: Long = 0,
    @SerialName("Packets") val packets: Long = 0,
    @SerialName("Connections") val connections: Long = 0,
    /** Distinct remote hosts. */
    @SerialName("Peers") val peers: Long = 0,
    @SerialName("TopPeers") val topPeers: Groups = Groups(),
    @SerialName("Services") val services: Groups = Groups(),
    @SerialName("Countries") val countries: Groups = Groups(),
    @SerialName("ASNs") val asns: Groups = Groups(),
)

/** What one device used during a live sample, in bytes per second from its own side. */
@Serializable
data class LiveDevice(
    @SerialName("MACAddress") val macAddress: String,
    @SerialName("IPAddress") val ipAddress: String = "",
    @SerialName("Download") val download: Long = 0,
    @SerialName("Upload") val upload: Long = 0,
)

/** The traffic of about one second on the local network. */
@Serializable
data class LiveSample(
    /** As the server wrote it: handed back as `since` unchanged. */
    @SerialName("Time") val time: String,
    @SerialName("Devices") val devices: List<LiveDevice> = emptyList(),
) {
    val instant: Instant by lazy { parseInstant(time) }
}

@Serializable
data class User(
    @SerialName("Name") val name: String? = null,
    @SerialName("Email") val email: String? = null,
)

@Serializable
data class Session(
    /** False when netmon has no sign-in: anyone who can reach it can use it. */
    @SerialName("AuthEnabled") val authEnabled: Boolean = false,
    @SerialName("User") val user: User? = null,
)

@Serializable
data class CollectorStatus(
    @SerialName("Running") val running: Boolean = false,
    @SerialName("Error") val error: String? = null,
    @SerialName("LastRecorded") @Serializable(InstantSerializer::class) val lastRecorded: Instant? = null,
    @SerialName("Stale") val stale: Boolean = false,
    @SerialName("Warnings") val warnings: List<String> = emptyList(),
)

@Serializable
data class Status(
    /** The release, such as 1.2.3, or "dev" with the commit it was built from. */
    @SerialName("Version") val version: String = "",
    @SerialName("Collector") val collector: CollectorStatus? = null,
)

@Serializable
data class Network(
    @SerialName("ID") val id: Long,
    @SerialName("Name") val name: String,
    @SerialName("VLAN") val vlan: Int? = null,
    /** blue, orange, aqua, yellow, magenta, green, violet or red. */
    @SerialName("Color") val color: String = "blue",
    @SerialName("Prefixes") val prefixes: List<String> = emptyList(),
)

@Serializable
data class NetworkTraffic(
    @SerialName("NetworkID") val networkId: Long,
    @SerialName("Devices") val devices: Int = 0,
    @SerialName("Download") val download: Long = 0,
    @SerialName("Upload") val upload: Long = 0,
    @SerialName("Packets") val packets: Long = 0,
)

@Serializable
data class NetworkSummary(
    @SerialName("Networks") val networks: List<NetworkTraffic> = emptyList(),
    @SerialName("UnassignedDevices") val unassignedDevices: Int = 0,
)

@Serializable
data class Delivery(
    @SerialName("ChannelID") val channelId: Long = 0,
    /** firing, reminder or resolved. */
    @SerialName("Kind") val kind: String = "",
    /** sent, failed, suppressed or held. */
    @SerialName("Status") val status: String = "",
    @SerialName("Attempts") val attempts: Int = 0,
    @SerialName("Error") val error: String? = null,
    @SerialName("CreatedAt") @Serializable(InstantSerializer::class) val createdAt: Instant? = null,
)

/** A rule firing for a subject, usually a device. */
@Serializable
data class Alert(
    @SerialName("ID") val id: Long,
    @SerialName("RuleID") val ruleId: Long = 0,
    @SerialName("RuleName") val ruleName: String = "",
    @SerialName("Subject") val subject: String = "",
    /** firing or resolved. */
    @SerialName("State") val state: String = "",
    /** info, warning or critical. */
    @SerialName("Severity") val severity: String = "warning",
    @SerialName("Value") val value: Double? = null,
    @SerialName("Title") val title: String = "",
    @SerialName("Body") val body: String = "",
    @SerialName("Labels") val labels: Map<String, String> = emptyMap(),
    @SerialName("StartedAt") @Serializable(InstantSerializer::class) val startedAt: Instant? = null,
    @SerialName("LastEvaluatedAt") @Serializable(InstantSerializer::class) val lastEvaluatedAt: Instant? = null,
    @SerialName("LastNotifiedAt") @Serializable(InstantSerializer::class) val lastNotifiedAt: Instant? = null,
    @SerialName("ResolvedAt") @Serializable(InstantSerializer::class) val resolvedAt: Instant? = null,
    @SerialName("AcknowledgedAt") @Serializable(InstantSerializer::class) val acknowledgedAt: Instant? = null,
    @SerialName("AcknowledgedBy") val acknowledgedBy: String? = null,
    @SerialName("Deliveries") val deliveries: List<Delivery> = emptyList(),
) {
    val firing: Boolean get() = state == "firing"
}

@Serializable
data class AlertRule(
    @SerialName("ID") val id: Long,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("Params") val params: JsonElement? = null,
    @SerialName("Severity") val severity: String = "warning",
    @SerialName("Enabled") val enabled: Boolean = true,
    @SerialName("FiringAlerts") val firingAlerts: Int = 0,
    @SerialName("SnoozedUntil") @Serializable(InstantSerializer::class) val snoozedUntil: Instant? = null,
)

@Serializable
data class NotificationChannel(
    @SerialName("ID") val id: Long,
    @SerialName("Name") val name: String = "",
    @SerialName("Service") val service: String = "",
)

/** One page of a list the API pages, with how many items there are in all. */
data class Page<T>(val items: List<T>, val total: Int)
