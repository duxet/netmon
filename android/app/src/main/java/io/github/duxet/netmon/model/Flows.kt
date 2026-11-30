package io.github.duxet.netmon.model

import io.github.duxet.netmon.data.Endpoint
import io.github.duxet.netmon.data.Flow

/** Whom the flows are about: a device by its MAC address, or a host by its IP address. */
sealed interface Subject {
    data class Mac(val mac: String) : Subject
    data class Ip(val ip: String) : Subject

    companion object {
        /** A client page's ID: a MAC address, or else an IP address. */
        fun parse(id: String): Subject = if (isMacAddress(id)) Mac(normalizeMac(id)) else Ip(id)
    }
}

/** A flow seen from its subject's side. */
data class SubjectFlow(
    /** Outbound when the subject opened the connection, inbound when the peer did. */
    val outbound: Boolean,
    val self: Endpoint,
    val peer: Endpoint,
    val protocol: Int,
    val port: Int,
    val download: Long,
    val upload: Long,
    val packets: Long,
) {
    val total: Long get() = download + upload
}

private fun Endpoint.isSubject(subject: Subject): Boolean = when (subject) {
    is Subject.Mac -> normalizeMac(macAddress) == subject.mac
    is Subject.Ip -> ipAddress == subject.ip
}

/**
 * Conntrack records the side that opened a connection as Source: its "Out"
 * counters are what it sent and "In" the replies. Re-orients each flow so that
 * download and upload are from the subject's side. Without a subject (a
 * network's flows), the source is taken as the local side.
 */
fun Flow.fromSide(subject: Subject?): SubjectFlow {
    val outbound = subject == null || source.isSubject(subject) || !destination.isSubject(subject)
    return SubjectFlow(
        outbound = outbound,
        self = if (outbound) source else destination,
        peer = if (outbound) destination else source,
        protocol = ipProto,
        port = port,
        download = if (outbound) traffic.inBytes else traffic.outBytes,
        upload = if (outbound) traffic.outBytes else traffic.inBytes,
        packets = traffic.inPackets + traffic.outPackets,
    )
}
