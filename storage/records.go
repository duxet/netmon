package storage

import (
	"github.com/duxet/netmon/common"
	"time"
)

// FlowRecord is the traffic of one flow, seen from its source, which opened
// the connection: In is the replies, what the source received.
type FlowRecord struct {
	SourceMACAddress      common.MACAddress
	DestinationMACAddress common.MACAddress
	SourceIPAddress       common.IPAddress
	DestinationIPAddress  common.IPAddress
	IPProto               uint8
	Port                  uint16
	InBytes               uint64
	InPackets             uint64
	OutBytes              uint64
	OutPackets            uint64
	// Inbound is whether the connection was opened from outside the network,
	// so that In is what the network uploaded.
	Inbound bool
}

// ClientRecord is the traffic of a client's address, from the client's side:
// In is what it received, whichever end opened the connection.
type ClientRecord struct {
	MACAddress common.MACAddress
	IPAddress  common.IPAddress
	InBytes    uint64
	InPackets  uint64
	OutBytes   uint64
	OutPackets uint64
}

type StatsRecord struct {
	TotalClients uint64
	TotalBytes   *uint64
	TotalPackets *uint64
}

// TrafficMeasurementRecord is the traffic of one hour. InBytes is what the
// filtered client or network downloaded and OutBytes what it uploaded, or
// without a filter what the whole network did.
type TrafficMeasurementRecord struct {
	InBytes  uint64
	OutBytes uint64
	Date     time.Time
	// Hours is how long the measurement covers from Date: 1, or 24 for days
	// that were rolled up.
	Hours int
}

// EndpointPairTrafficRecord is the traffic of the connections from one address
// to another, seen from the source.
type EndpointPairTrafficRecord struct {
	SourceIPAddress      common.IPAddress
	DestinationIPAddress common.IPAddress
	// Inbound is as in FlowRecord.
	Inbound    bool
	InBytes    uint64
	InPackets  uint64
	OutBytes   uint64
	OutPackets uint64
	// Hour is the start of the hour, for GetEndpointPairTrafficByHour, and
	// Hours how long it covers: 1, or 24 for days that were rolled up.
	Hour  time.Time
	Hours int
}

// DeviceRecord is a device seen in flows, identified by its MAC address.
type DeviceRecord struct {
	MACAddress common.MACAddress
	// IPAddress is the address the device used last.
	IPAddress common.IPAddress
	// Name is the name the user gave the device, if any.
	Name *string
	// Icon is the icon the user picked for the device, if any.
	Icon      *string
	FirstSeen time.Time
	LastSeen  time.Time
}

// CompactResult reports what Compact changed.
type CompactResult struct {
	// RolledUp is the number of hourly rows written.
	RolledUp int64
	// Removed is the number of per-minute rows they replaced.
	Removed int64
	// Expired is the number of hourly and daily rows deleted for being past
	// retention.
	Expired int64
	// RolledUpDaily is the number of daily rows written, and RemovedHourly
	// the number of hourly rows they replaced.
	RolledUpDaily int64
	RemovedHourly int64
}

// DeviceTrafficRecord is what a device exchanged with one remote address,
// from the device's side: Download is what it received.
type DeviceTrafficRecord struct {
	MACAddress common.MACAddress
	Peer       common.IPAddress
	Download   uint64
	Upload     uint64
}

// PortTrafficRecord is what a device exchanged with a remote address on a
// port it connected to.
type PortTrafficRecord struct {
	MACAddress common.MACAddress
	Peer       common.IPAddress
	Port       uint16
	IPProto    uint8
	Bytes      uint64
}

// NetworkTrafficRecord is the traffic of flows from addresses of one network
// to those of another, as GetNetworkTraffic returns it. Source and
// Destination are network IDs, nil for addresses in no network. In is the
// replies, what the source received; Out is what it sent.
type NetworkTrafficRecord struct {
	Source      *int64
	Destination *int64
	InBytes     uint64
	InPackets   uint64
	OutBytes    uint64
	OutPackets  uint64
}
