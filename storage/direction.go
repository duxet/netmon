package storage

import (
	"fmt"
	"net/netip"
	"strings"

	"github.com/duxet/netmon/networks"
)

// Traffic is recorded as conntrack has it: from the side of the source, which
// opened the connection, with what it received as in and what it sent as out.
// For a device at home that is its download and upload, but when someone on
// the internet opened the connection, such as to a forwarded port, it is the
// other way around.

// homePrefixes are the addresses that can't be of a host on the internet: the
// private ranges, loopback, link-local and unspecified ones.
var homePrefixes = []netip.Prefix{
	netip.MustParsePrefix("0.0.0.0/32"),
	netip.MustParsePrefix("10.0.0.0/8"),
	netip.MustParsePrefix("127.0.0.0/8"),
	netip.MustParsePrefix("169.254.0.0/16"),
	netip.MustParsePrefix("172.16.0.0/12"),
	netip.MustParsePrefix("192.168.0.0/16"),
	netip.MustParsePrefix("::/127"), // unspecified and loopback
	netip.MustParsePrefix("fc00::/7"),
	netip.MustParsePrefix("fe80::/10"),
}

// inboundFlow is a condition that is true for flows someone outside the
// network opened to a host in it. A host is at home when it has a MAC address
// or an address that isn't one of the internet. Between two hosts at home, or
// two that can't be told to be, such as the router's public address and a
// server, the source counts as the one at home.
//
// Nearly every flow comes from a device with a MAC address. CASE settles those
// without looking at the addresses, which DuckDB would do for every row in a
// plain AND.
var inboundFlow = "CASE WHEN octet_length(src_mac) > 0 THEN FALSE" +
	" ELSE NOT " + atHome("src_mac", "src_ip") + " AND " + atHome("dst_mac", "dst_ip") + " END"

// atHome returns a condition that is true for the end of a flow in macCol and
// ipCol when it is a host in the network. It is never NULL, and has no
// arguments, so that it can be used anywhere in a query.
func atHome(macCol, ipCol string) string {
	conds := []string{"octet_length(" + macCol + ") > 0"}
	for _, prefix := range homePrefixes {
		r := networks.RangeOf(prefix)
		conds = append(conds, fmt.Sprintf("(octet_length(%s) = %d AND %s BETWEEN %s AND %s)",
			ipCol, r.First.BitLen()/8, ipCol, blobLiteral(r.First), blobLiteral(r.Last)))
	}
	return "coalesce(" + strings.Join(conds, " OR ") + ", FALSE)"
}

// blobLiteral is an address as a BLOB, the way flows hold it.
func blobLiteral(addr netip.Addr) string {
	return fmt.Sprintf("unhex('%x')", addr.AsSlice())
}
