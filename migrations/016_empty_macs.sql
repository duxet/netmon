-- +migrate Up
-- Collectors before the live meter stored the empty address of hosts that
-- never answered ARP or NDP (incomplete or failed neighbor entries) instead
-- of NULL. Those rows looked like one client, with every such host's IP
-- address, so they get NULL like the rows of hosts without a neighbor entry.
UPDATE flows SET src_mac = NULL WHERE octet_length(src_mac) = 0;
UPDATE flows SET dst_mac = NULL WHERE octet_length(dst_mac) = 0;
UPDATE flows_hourly SET src_mac = NULL WHERE octet_length(src_mac) = 0;
UPDATE flows_hourly SET dst_mac = NULL WHERE octet_length(dst_mac) = 0;
UPDATE flows_daily SET src_mac = NULL WHERE octet_length(src_mac) = 0;
UPDATE flows_daily SET dst_mac = NULL WHERE octet_length(dst_mac) = 0;

-- +migrate Down
-- Which addresses were empty rather than missing isn't kept.
