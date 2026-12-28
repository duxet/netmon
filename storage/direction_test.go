package storage

import (
	"testing"
)

const (
	serverMAC = "00:11:32:9b:c4:02"
	remoteIP  = "203.0.113.9"
)

// Traffic across the whole network is seen from the network's side: what a
// server at home sends to someone who connected to it is upload, though it
// is the reply (In) of their connection.
func TestDirectionOfConnectionsFromOutside(t *testing.T) {
	for name, tt := range map[string]struct {
		row      row
		down, up uint64
	}{
		"device to the internet":         {row{mustMAC(t, laptopMAC), nil, mustIP("192.168.1.23"), mustIP(remoteIP), 6, 443, 1000, 10, seedAt}, 1000, 10},
		"forwarded port":                 {row{nil, mustMAC(t, serverMAC), mustIP(remoteIP), mustIP("192.168.1.10"), 6, 32400, 1000, 10, seedAt}, 10, 1000},
		"forwarded port, empty MAC":      {row{[]byte{}, mustMAC(t, serverMAC), mustIP(remoteIP), mustIP("192.168.1.10"), 6, 32400, 1000, 10, seedAt}, 10, 1000},
		"forwarded port, no MACs":        {row{nil, nil, mustIP(remoteIP), mustIP("10.8.0.2"), 6, 22, 1000, 10, seedAt}, 10, 1000},
		"from outside over IPv6":         {row{nil, mustMAC(t, serverMAC), mustIP("2a00:1450::1"), mustIP("2001:db8::10"), 6, 443, 1000, 10, seedAt}, 10, 1000},
		"from outside over IPv6 ULA":     {row{nil, nil, mustIP("2a00:1450::1"), mustIP("fd00:1::5"), 6, 443, 1000, 10, seedAt}, 10, 1000},
		"device to the internet on IPv6": {row{mustMAC(t, laptopMAC), nil, mustIP("2001:db8::11"), mustIP("2a00:1450::1"), 6, 443, 1000, 10, seedAt}, 1000, 10},
		// The router isn't in its own neighbor table, so it has no MAC address.
		"router to a device":              {row{nil, mustMAC(t, serverMAC), mustIP("192.168.1.1"), mustIP("192.168.1.10"), 6, 22, 1000, 10, seedAt}, 1000, 10},
		"router's WAN address to outside": {row{nil, nil, mustIP("198.51.100.7"), mustIP(remoteIP), 6, 443, 1000, 10, seedAt}, 1000, 10},
		"between devices":                 {row{mustMAC(t, laptopMAC), mustMAC(t, nasMAC), mustIP("192.168.1.23"), mustIP("192.168.1.10"), 6, 445, 1000, 10, seedAt}, 1000, 10},
	} {
		t.Run(name, func(t *testing.T) {
			db := openTestDB(t)
			insert(t, db, tt.row)

			measurements, err := GetTrafficMeasurements(db, FlowsFilter{}, Hourly)
			if err != nil {
				t.Fatal(err)
			}
			if len(measurements) != 1 || measurements[0].InBytes != tt.down || measurements[0].OutBytes != tt.up {
				t.Errorf("measurements = %+v, want %d down and %d up", measurements, tt.down, tt.up)
			}

			services, err := GetServiceTraffic(db, FlowsFilter{})
			if err != nil {
				t.Fatal(err)
			}
			if len(services) != 1 || services[0].Download != tt.down || services[0].Upload != tt.up {
				t.Errorf("services = %+v, want %d down and %d up", services, tt.down, tt.up)
			}

			inbound := tt.down < tt.up
			flows, err := GetFlows(db, FlowsFilter{})
			if err != nil {
				t.Fatal(err)
			}
			if len(flows) != 1 || flows[0].Inbound != inbound || flows[0].InBytes != 1000 {
				t.Errorf("flows = %+v, want one that is inbound: %v", flows, inbound)
			}
			pairs, err := GetEndpointPairTraffic(db, FlowsFilter{})
			if err != nil {
				t.Fatal(err)
			}
			if len(pairs) != 1 || pairs[0].Inbound != inbound {
				t.Errorf("pairs = %+v, want one that is inbound: %v", pairs, inbound)
			}
		})
	}
}

// Every client's traffic is counted from its own side, whichever end of the
// connection it is, as on the client's own page.
func TestClientsAreSeenFromTheirSide(t *testing.T) {
	db := openTestDB(t)
	insert(t, db,
		// Someone on the internet streams from the server, which backs up to
		// the NAS and downloads an update.
		row{nil, mustMAC(t, serverMAC), mustIP(remoteIP), mustIP("192.168.1.11"), 6, 32400, 100_000, 1000, seedAt},
		row{mustMAC(t, serverMAC), mustMAC(t, nasMAC), mustIP("192.168.1.11"), mustIP("192.168.1.10"), 6, 445, 70, 5000, seedAt},
		row{mustMAC(t, serverMAC), nil, mustIP("192.168.1.11"), mustIP("140.82.121.4"), 6, 443, 300, 20, seedAt},
	)

	clients, err := GetClients(db, FlowsFilter{})
	if err != nil {
		t.Fatal(err)
	}
	got := map[string]ClientRecord{}
	for _, c := range clients {
		got[c.MACAddress.String()] = c
	}
	if len(clients) != 2 || clients[0].MACAddress.String() != serverMAC {
		t.Fatalf("clients = %+v, want the server and then the NAS", clients)
	}
	if server := got[serverMAC]; server.InBytes != 1000+70+300 || server.OutBytes != 100_000+5000+20 ||
		server.InPackets != 100+7+30 || server.OutPackets != 10_000+500+2 {
		t.Errorf("server = %+v, want 1370 down and 105020 up", server)
	}
	if nas := got[nasMAC]; nas.InBytes != 5000 || nas.OutBytes != 70 || nas.IPAddress.String() != "192.168.1.10" {
		t.Errorf("NAS = %+v, want 5000 down and 70 up", nas)
	}

	stats, err := GetStats(db, FlowsFilter{})
	if err != nil {
		t.Fatal(err)
	}
	if stats.TotalClients != 2 || *stats.TotalBytes != 101_000+5070+320 {
		t.Errorf("stats = %+v, want 2 clients, and every flow counted once", stats)
	}

	// The list says the same as each client's own page.
	for address, c := range got {
		measurements, err := GetTrafficMeasurements(db, FlowsFilter{MAC: mac(t, address)}, Hourly)
		if err != nil {
			t.Fatal(err)
		}
		if len(measurements) != 1 || measurements[0].InBytes != c.InBytes || measurements[0].OutBytes != c.OutBytes {
			t.Errorf("%s: its page has %+v, the list %+v", address, measurements, c)
		}
	}
}
