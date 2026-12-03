# netmon

Easy to set up tool for monitoring network traffic flows in your home network.

**[Project page](https://duxet.github.io/netmon/)** · [Quick start](https://duxet.github.io/netmon/#quick-start)

![The netmon dashboard](site/screenshots/dashboard-dark.webp)

## Installing

Every [release](https://github.com/duxet/netmon/releases) has an archive per
platform, which holds the `netmon` binary (the web UI is built in), and a
`SHA256SUMS` file to check them against:

| Platform              | File                                 |
|-----------------------|--------------------------------------|
| Linux, x86-64         | `netmon_<version>_linux_amd64.tar.gz`  |
| Linux, arm64          | `netmon_<version>_linux_arm64.tar.gz`  |
| macOS, Intel          | `netmon_<version>_darwin_amd64.tar.gz` |
| macOS, Apple silicon  | `netmon_<version>_darwin_arm64.tar.gz` |
| OpenWrt               | an `.apk` package, see [below](#running-on-openwrt) |
| Docker                | `ghcr.io/duxet/netmon`, see [below](#running-in-docker) |
| Android app           | `netmon_<version>_android.apk`, see [below](#android-app) |

By default netmon keeps its database (`flows.db`) in the directory it is started
from; see [Configuration](#configuration) to change that.
Windows is not supported, as there is no collector for it yet.

`netmon -version` prints which release it is; the web UI shows it at the bottom of
the sidebar.

The Linux binaries are statically linked, so they don't depend on the C library
of your distribution. The macOS binaries aren't signed, so Gatekeeper blocks
them when they were downloaded with a browser; allow them with
`xattr -d com.apple.quarantine netmon`.

## Running on macOS

On macOS traffic is observed by capturing packets with libpcap (which ships
with macOS) and aggregating them into flows. Capturing requires access to the
BPF devices, so start netmon as root:

```sh
sudo ./netmon
```

It captures on the interface the default route goes through. Set
`NETMON_INTERFACE` to capture on another one:

```sh
sudo NETMON_INTERFACE=en5 ./netmon
```

Things to know:

- Only traffic that reaches the chosen interface is recorded. For most Macs
  that is their own traffic; the traffic of other hosts shows up when the Mac
  routes or bridges it (e.g. Internet Sharing), or is plugged into a mirrored
  switch port.
- MAC addresses are recorded for hosts on the interface's local network only.
  Interfaces without Ethernet frames, such as VPN tunnels, give no MAC
  addresses, so there will be no clients listed for them.
- Building needs cgo and the Xcode command line tools (`xcode-select --install`).
- `flows.db` is created in the working directory, so it will be owned by root
  when started with `sudo`.

## Running on Linux

On Linux traffic is observed through the kernel's connection tracking, which
netmon reads over netlink. Because the router sees all the traffic of your
network, run it on the router for the whole network, or on any other Linux
machine for its own traffic. It needs:

- root (or `CAP_NET_ADMIN`),
- the `nf_conntrack` and `nf_conntrack_netlink` kernel modules,
- connection tracking accounting, as the kernel only keeps byte and packet
  counters when it is on,
- and, better, connection tracking timestamps, which tell apart connections that
  reuse the ports of one that just closed, as the kernel gives them the same ID:

```sh
sudo sysctl -w net.netfilter.nf_conntrack_acct=1
sudo sysctl -w net.netfilter.nf_conntrack_timestamp=1
sudo ./netmon
```

Connections to a port the router forwards to a device on your network count as that
device's traffic, though they were sent to the router's address.

The web UI says so at the top of every page when netmon isn't recording traffic: when
the collector couldn't start (without root, say), recording fails or seems stuck, or
connection tracking doesn't count traffic because accounting is off. If writing to the
database fails, netmon keeps what it recorded, summed up per flow (a device's traffic
with one address and port), for when it works again: up to 65,536 flows, and it leaves
out the rest.

Once a minute netmon reads every connection conntrack tracks, and in between conntrack
tells it about the connections that close, whose last traffic it would miss otherwise.
When these events come faster than netmon reads them, the kernel drops some: netmon then
logs "Lost Netfilter events" and counts it in `netmon_collector_event_overflows_total`.
[`loadtest/`](loadtest) simulates a busy router on a Linux machine and compares what
netmon records with what went through it. With up to 6,100 new connections a second and
213,000 tracked at once, netmon recorded every byte, lost no events, and used up to
360 MB of memory, most of it for a moment while reading conntrack; at 600 a second,
140 MB.

## Running in Docker

Each release is also a container image for `linux/amd64` and `linux/arm64`, at
`ghcr.io/duxet/netmon`, tagged with its version (`1.2.3`, `1.2` and `1`) and `latest`.
It runs the Linux collector, so it has the same needs, and two more:

- the host's network (`network_mode: host`), as connection tracking is kept per
  network namespace: in a container's own network, netmon would only see the
  container's connections;
- `CAP_NET_ADMIN`, to read connection tracking.

[`compose.yaml`](compose.yaml) has both:

```yaml
services:
  netmon:
    image: ghcr.io/duxet/netmon:latest
    network_mode: host
    cap_add:
      - NET_ADMIN
    volumes:
      - ./data:/data
    environment:
      TZ: Europe/Berlin
    restart: unless-stopped
```

```sh
sudo sysctl -w net.netfilter.nf_conntrack_acct=1
sudo sysctl -w net.netfilter.nf_conntrack_timestamp=1
docker compose up -d
```

netmon starts in `/data`, so `flows.db` is kept there, and it reads `netmon.yaml` and
the GeoLite2 databases from there when you put them in `./data`. Settings can be given
as environment variables too. Set `TZ` to your time zone for quiet hours and the times
in notifications. The image's health check runs `netmon -healthcheck` (see
[Monitoring netmon](#monitoring-netmon)), and `docker compose exec netmon netmon -backup
backup.db` writes a [backup](#backups) to `./data/backup.db`. To
[learn names](#names-clients-look-up) from dnsmasq's query log, mount the log file into
the container and set `NETMON_DNS_LOG` to its path; `logread` isn't in the image. To
[name devices](#names-of-devices) by their DHCP leases, mount the lease file into the
container (`- /var/lib/misc/dnsmasq.leases:/var/lib/misc/dnsmasq.leases:ro`), where
`auto` finds it. With AdGuard Home on the same host,
`NETMON_ADGUARD_URL=http://127.0.0.1:3000` reaches it when both use the host's network.

The image only works on a Linux host: Docker Desktop on macOS and Windows runs
containers in a virtual machine, whose traffic is all that netmon would see. To build it
yourself, for either platform from either one:

```sh
docker buildx build --platform linux/arm64 --build-arg VERSION=v1.2.3 -t netmon .
```

## Running on OpenWrt

Packages for 64-bit targets (`x86_64` and `aarch64`) are attached to each
release, as `netmon_<version>_openwrt-25.12_<architecture>.apk`, built for
OpenWrt 25.12 (older releases, which use `.ipk` packages, aren't built). Find your
architecture with `grep DISTRIB_ARCH /etc/openwrt_release`, copy the matching
package to the router and install it:

```sh
apk add --allow-untrusted ./netmon_<version>_openwrt-25.12_<architecture>.apk
```

This installs the `kmod-nf-conntrack-netlink` kernel module package, enables
connection tracking accounting and timestamps and sets up the `netmon` service, which starts
at boot (start it now with `service netmon start`). The UI is then at
`http://<router>:2137`.

It is configured in `/etc/config/netmon`:

| Option           | Default          |                                                       |
|------------------|------------------|-------------------------------------------------------|
| `enabled`        | `1`              | Start the service                                     |
| `data_dir`       | `/srv/netmon`    | Where `flows.db` and the optional GeoIP databases live |
| `local_dns`      | `127.0.0.1:53`   | `NETMON_LOCAL_DNS`, dnsmasq knows your DHCP names     |
| `public_dns`     | `8.8.8.8:53`     | `NETMON_PUBLIC_DNS`                                   |
| `retention_days` | `0` (keep all)   | `NETMON_RETENTION_DAYS`                               |
| `memory_limit`   | `256MB`          | `NETMON_MEMORY_LIMIT`, empty for DuckDB's default     |
| `threads`        | `2`              | `NETMON_THREADS`, empty for one per core              |
| `dns_log`        | `logread`        | `NETMON_DNS_LOG`, where dnsmasq logs queries          |

```sh
uci set netmon.main.data_dir=/mnt/sda1/netmon
uci commit netmon
service netmon restart
```

Things to know:

- netmon embeds the DuckDB database, which makes the binary about 90 MB
  (the package about 30 MB), and it used around 70 MB of RAM when idle with an
  empty database on x86-64. That doesn't fit the flash of most routers. Use
  an x86 box, or a device with extroot or enough free storage, and keep
  `data_dir` on external storage, as the database is written every minute.
- The package limits the database to 256 MB of memory and 2 threads, so that a query
  over a long range can't take over the router. Raise `memory_limit` if pages showing
  30 days of a busy network fail or are slow.
- There are no packages for 32-bit targets (ARM, MIPS), as the DuckDB libraries
  netmon uses are only built for 64-bit platforms.
- Devices are [named](#names-of-devices) by dnsmasq's leases in `/tmp/dhcp.leases`,
  without setting anything.
- netmon has no authentication unless you turn on [single sign-on](#single-sign-on).
  The default firewall keeps the WAN away from port 2137; don't open it there.
  The service starts in `data_dir`, so put the single sign-on and [UniFi](#unifi) settings
  in a `netmon.yaml` there (see [Configuration](#configuration)), such as
  `/srv/netmon/netmon.yaml`. It holds passwords, so make it readable only by root with
  `chmod 600`.
- The service passes `local_dns`, `public_dns`, `retention_days`, `memory_limit`,
  `threads` and `dns_log` to netmon as environment variables, which override the YAML file, so **Settings → Configuration**
  shows them but leaves them to `/etc/config/netmon`. The other settings it changes in
  `netmon.yaml` in `data_dir`.

## Android app

The Android app ([`android/`](android)) shows a netmon on your phone: the dashboard,
clients and their traffic, the live view, networks and alerts, with the time ranges of
the web UI. It needs Android 8 or later. Install `netmon_<version>_android.apk` from a
release, and give it the address you open the web UI at: `192.168.1.1`, `router.lan`
(both on netmon's port, 2137, unless you add another) or `https://netmon.example.com`.

- Without [single sign-on](#single-sign-on), or signed in, it also renames devices
  and picks their icons, acknowledges alerts and snoozes rules. Settings, networks,
  alert rules and notification channels are changed in the web UI.
- With single sign-on, sign in as in the web UI, in a page the app opens, which keeps
  netmon's session cookie for 7 days; or paste an [API token](#single-sign-on), which
  works until it is revoked but only reads. The token is encrypted with a key that
  stays in the phone's keystore, and nothing is backed up.
- Passkeys don't work in the app's sign-in page, as Android lets an app use them only
  for sites tied to it. With a provider that signs in with passkeys alone, such as
  Pocket ID, use an API token, or another way the provider offers, such as Pocket ID's
  login codes.
- **Notify about new alerts** under Settings asks netmon for alerts that start firing
  every 15 minutes, the shortest Android allows, while the phone can reach it.
  netmon's [notification channels](#notifications) are quicker and work away from home.
- The app talks plain HTTP to the addresses you give it, as netmon is usually served,
  and trusts certificates of CAs installed on the phone, for netmon behind a reverse
  proxy with a certificate of your own.
- netmon answers the app as it does browsers, only at [its addresses](#addresses-netmon-answers-to):
  an IP address, a name in a domain nobody can register such as `.lan`, the name in
  `public_url`, or one in `allowed_hosts`.

## Traffic by app

The dashboard and client pages show how much traffic went to popular services
(YouTube/Google, Telegram, X, Meta, Netflix, Apple, TikTok, Spotify, Twitch, Steam).
Apps are recognized by the remote IP address, using a built-in list of networks
each service operates. For better coverage, put `GeoLite2-ASN.mmdb` (from MaxMind)
next to the binary, or point `geoip_asn` at it: addresses will then also be matched
by the service's ASN.

The same database shows who runs each remote host: client and network pages list the
autonomous system (`AS15169 GOOGLE`) next to a host's country and rank the traffic by
network, which also names the organizations behind traffic that matches no known app.

Services that share infrastructure can't be told apart by IP (YouTube and other
Google services; Facebook, Instagram and WhatsApp), and traffic served from shared
CDNs such as Cloudflare or Akamai is reported as "Other", unless netmon knows the names
clients looked up (see below).

### Names clients look up

Reverse DNS says little about the addresses of CDNs and clouds. netmon can learn
instead which name each address answered for when a client looked it up, such as
`www.netflix.com` for an address of Akamai's: the web UI then shows that name for
remote hosts, search finds them by it, and an address that belongs to no app's networks
counts as the app whose domains its name is in (`nflxvideo.net` is Netflix's).

- **OpenWrt**: turn on dnsmasq's query log, which netmon reads from the system log
  (`dns_log` is `logread` in `/etc/config/netmon`):

  ```sh
  uci set dhcp.@dnsmasq[0].logqueries=1
  uci commit dhcp
  service dnsmasq restart
  ```

- **Other routers running dnsmasq, or Pi-hole**: set `dns_log` to the file dnsmasq logs
  queries to (`log-queries` and `log-facility=/var/log/dnsmasq.log`, or Pi-hole's
  `/var/log/pihole/pihole.log`). netmon follows it as `tail -F` does.
- **AdGuard Home**: set `adguard_url` to the address of its web UI, and
  `adguard_username` and `adguard_password` to an account of it, if it has any (they are
  in `AdGuardHome.yaml` under `users`):

  ```yaml
  adguard_url: http://127.0.0.1:3000
  adguard_username: admin
  adguard_password: secret
  ```

  netmon reads the query log over AdGuard Home's API every 5 seconds, and when it starts
  catches up on the last day of it. The query log has to be on (**Settings → General
  settings → Logs**, as it is by default); netmon warns when it isn't. Queries AdGuard
  Home blocked are left out, as their answers aren't the addresses clients talk to. The
  settings can only be changed in the file, so that nobody can send the password
  elsewhere from the web UI.
- **macOS**: netmon reads the DNS answers among the packets it captures, without
  setting anything.

The names are kept for 30 days after they were last seen, in `flows.db`. A name is the
latest an address answered for, so an address shared by many sites shows whichever was
looked up last. Lookups that don't go through the DNS server netmon reads, such as a
browser's DNS over HTTPS or Android's Private DNS, aren't seen; turn those off on the
clients, or have the router send all DNS traffic to the server.

### Names of devices

Devices are named by the name they asked the DHCP server for, such as `Johns-iPhone`,
or else the one they announce over multicast DNS (mDNS, Bonjour), such as
`Living-Room-TV.local`, and only when netmon knows neither by reverse DNS of their
address. The names are kept per MAC address in `flows.db`, so a device keeps its name
when its lease is gone, it got another address or it is offline. A name you give a
device in the web UI, or one from [UniFi](#unifi), is shown in their place.

- **DHCP leases**: with `dhcp_leases: auto`, netmon reads the first of these there
  is, and again whenever it changes: dnsmasq's (`/tmp/dhcp.leases` on OpenWrt,
  `/var/lib/misc/dnsmasq.leases`, Pi-hole's `/etc/pihole/dhcp.leases`), ISC dhcpd's
  (`/var/lib/dhcp/dhcpd.leases`, `/var/db/dhcpd.leases`), Kea's
  (`/var/lib/kea/kea-leases4.csv`) and macOS's for Internet Sharing
  (`/var/db/dhcpd_leases`). Set it to the paths of other files, separated by
  commas, or to `off`. When netmon doesn't run on the DHCP server, copy or mount its
  lease file over, or rely on mDNS and reverse DNS.
- **mDNS**: netmon listens on every interface with a private IPv4 address for what
  devices announce, and asks them every 15 minutes for the services phones,
  computers, TVs, speakers, printers and smart home devices offer, which they answer
  with their names. Names that are random identifiers, as Chromecasts' are, are
  skipped. It shares port 5353 with Avahi and macOS's mDNSResponder; set `mdns:
  false` to turn it off.

Forgetting a device forgets its name too, until netmon learns it again.

## Networks

Group devices into networks, such as VLANs or subnets, under **Networks**: a network
is a name and the blocks of addresses it uses, in CIDR notation (`192.168.20.0/24`,
`fd00:20::/64`) or as single addresses. With no networks yet, the page lists the
blocks your devices use (the `/24` or `/64` of each one's last address), each a click
away from a network, and later the blocks of devices that are still in none.

Each device is then shown with its network's name and color: on the Clients page,
which can be filtered by network or to the devices in none, on its own page and in the
Live view. Every network has a page with its traffic over time, devices, destinations,
services, apps, countries and networks, the Networks page compares them, and the dashboard shows
the traffic of each.

- An address belongs to the network with the most specific block that holds it, as a
  router picks a route, so a network can sit inside another one's block: with
  `10.0.0.0/8` for Home and `10.0.20.0/24` for IoT, the IoT subnet's addresses belong
  to IoT and all others to Home. Two networks can't have the same block.
- A network's traffic is counted from its side: download is what its addresses
  received, from the internet or from other networks. Traffic between two networks
  counts for both, so the traffic of all networks can add up to more than the whole
  network's.
- Devices are matched by their IP addresses only. The VLAN ID is only shown for
  reference: netmon doesn't record VLAN tags. A device with
  addresses in two networks, such as an IPv4 address in one and an IPv6 address in
  another, is in both.
- Matching happens when traffic is read, not when it is recorded, so a new or changed
  network applies to past traffic too.
- IPv6 blocks your provider delegates can change; update the network when they do.

## Time ranges

Every page shows the last hour, 24 hours, 7 days, 30 days or all time, kept as you go
from page to page, or a range of your own: pick its start and end with the calendar
button, or drag across a traffic chart to zoom into part of it, and go back with your
browser's Back button. The last hour is drawn per minute, ranges up to 7 days per hour,
and longer ones per day. A range is part of the page's address (`?range=24h`, or the
start and end in seconds since 1970 such as `?range=1795644000-1795748400`), so it can be
bookmarked or shared.

## Live view

The Live page (`/live`) shows what each device is using right now: download and upload
for every device and for the whole network, updated every second, next to the last two
minutes. Rates are in bits per second, seen from each device's own side. As elsewhere,
only devices on the local network with a known MAC address are listed.

How the rates are measured depends on the platform:

- **Linux** reads the byte counters of Netfilter's connection tracking every second, but
  only while someone is looking: dumping every connection that often is not free on a
  small router, so measuring starts with the first request and stops about 10 seconds after
  the last one. The history therefore begins when the page is opened. The kernel only
  counts bytes with accounting enabled (`sysctl net.netfilter.nf_conntrack_acct=1`), which
  the recording of flows needs as well.
- **macOS** counts packets as they are captured, all the time, so the history is already
  there when the page is opened.

## Backups

`netmon -backup backup.db` writes a copy of the database, with everything netmon
recorded and its settings, to a new file. It works while netmon runs: the database is
locked then, so it asks the netmon running with the same configuration for the copy,
which is taken at one moment without stopping it. **Settings → Configuration** has the
same backup as a download. To restore one, stop netmon, put the copy in place of
`flows.db`, remove `flows.db.wal` if there is one, and start netmon again.

The settings alone, without the traffic, can be exported there too, as JSON: the
networks, the names and icons of devices, the notification channels and the alert
rules. Importing such a file, here or on another netmon, replaces the networks,
channels and rules with the same names and adds the others; nothing changes when any of
it is invalid. The channels' URLs, which hold their credentials, are only exported when
you ask for them; without them, importing changes the channels with the same names but
can't add new ones.

## Home Assistant

netmon can publish devices to [Home Assistant](https://www.home-assistant.io) over MQTT,
such as the Mosquitto add-on's broker. Set the broker in `mqtt_broker`, with
`mqtt_username` and `mqtt_password` if it asks for them:

```yaml
mqtt_broker: tcp://homeassistant.lan:1883
mqtt_username: netmon
```

and keep the password in `NETMON_MQTT_PASSWORD`. Home Assistant then finds every device
you gave a name or an icon, or with `mqtt_all_devices: true` every device seen in the
last day, through MQTT discovery, each with:

- a device tracker, `home` while it had traffic in the last 10 minutes, for presence
  detection, such as to tell who is home by their phone;
- its download and upload, in bytes per second over the last minute.

A netmon device has the download and upload of the whole network. Everything is
published once a minute, after the traffic is recorded, to `netmon/device/<mac>/state`
(the MAC address without colons) and `netmon/network/state` as JSON, retained; the topic
is `mqtt_topic`, and Home Assistant's discovery prefix `mqtt_discovery_prefix`
(`homeassistant`). `netmon/status` says `online`, and `offline` once netmon stops or the
broker loses it, which makes the entities unavailable. A device that is renamed is
updated; one that loses its name and icon, or is forgotten, is taken out of Home Assistant.

## Monitoring netmon

`GET /healthz` answers `200` with `{"Status": "ok"}` while netmon can read its database
and records traffic, and `503` with `{"Status": "unhealthy", "Problems": [...]}` when it
can't: the collector didn't start, the last round of recording failed, or nothing has
been recorded for 3 minutes. It needs no session, even with
[single sign-on](#single-sign-on), so uptime monitors and container health checks can use
it. `netmon -healthcheck` asks the netmon running with the same configuration, and exits
with 0 when it is healthy and 1 when it isn't; the Docker image uses it as its
`HEALTHCHECK`.

`GET /metrics` serves metrics for [Prometheus](https://prometheus.io), in its text format:

| Metric | |
|--------|-|
| `netmon_info{version}` | Always 1, with the version as a label |
| `netmon_collector_running` | Whether the collector started |
| `netmon_collector_rounds_total`, `netmon_collector_failed_rounds_total` | Rounds of recording traffic, about one a minute, and those that failed |
| `netmon_collector_flows_written_total` | Flows written to the database |
| `netmon_collector_last_recorded_timestamp_seconds` | When traffic was last recorded |
| `netmon_collector_event_overflows_total` | Times the kernel dropped events about connections closing (Linux) |
| `netmon_collector_dropped_connections_total` | Closed connections left out while conntrack couldn't be read (Linux) |
| `netmon_collector_dropped_flows_total` | Flows whose traffic was left out while writing to the database failed (Linux) |
| `netmon_collector_warnings` | Problems that keep traffic from being recorded in full, such as accounting being off |
| `netmon_database_size_bytes` | Size of `flows.db`, with its write-ahead log |
| `netmon_alerts_firing` | Alerts firing now |
| `netmon_notification_deliveries_total{status}` | Notifications about alerts, per alert and channel: `sent`, `failed` or `suppressed` |
| `netmon_device_received_bytes_total{mac,name}`, `netmon_device_sent_bytes_total{mac,name}` | Traffic of each device, from its own side |

Counters start at 0 when netmon starts. The traffic of devices is what netmon records,
so it leaves out [local traffic](#local-traffic) unless that is recorded too, and goes
up once a minute. `name` is the name you gave the device, or empty. With single sign-on
on, `/metrics` needs an [API token](#single-sign-on) like the API.

```yaml
scrape_configs:
  - job_name: netmon
    authorization:
      credentials_file: /etc/prometheus/netmon-token # only with single sign-on
    static_configs:
      - targets: ["router.lan:2137"]
```

### Error tracking

netmon can send its errors to [Rustrak](https://github.com/rustrak/rustrak), or to
another error tracker that takes what Sentry's SDKs send, such as GlitchTip or Sentry
itself. Make a project there, and set `sentry_dsn` to its DSN:

```yaml
sentry_dsn: https://<key>@rustrak.example.com/1
```

- **Errors netmon logs** are sent as they are logged, with where in the code they were
  logged, their details, and the log lines before them, down to the `log_level`. Each
  message is an issue of its own, such as "Failed to compact flows", or "Request failed"
  for the API's.
- **Crashes**, an unhandled panic or another fatal error, end netmon before anything can
  be sent, so the Go runtime writes them to `crash.log`, next to the database, and
  netmon sends them when it starts again, as Docker Compose and the OpenWrt package
  start it.
- **Errors in the web UI** are sent by Sentry's browser SDK to netmon, at `/api/errors`,
  which passes them on. The browser doesn't need to reach the tracker, and the DSN stays
  in netmon. The SDK is only loaded when there is a `sentry_dsn`.

Errors say which release they come from, such as `netmon@1.2.3`, and can name devices,
addresses and hostnames on your network, as the log does. `sentry_dsn` is set in the
file or in `NETMON_SENTRY_DSN`, not in the web UI, and netmon reads it when it starts.
Stack traces of the web UI are of its minified code.

## Notifications

netmon can send notifications through [shoutrrr](https://shoutrrr.nickfedor.com), which
supports Telegram, ntfy, Discord, email (SMTP), Gotify, Pushover, Slack, Matrix, Home
Assistant, plain JSON webhooks and more. Add channels under **Settings → Notifications**:
a channel is a name and a shoutrrr service URL, such as
`telegram://TOKEN@telegram?chats=CHAT_ID` or `ntfy://ntfy.sh/TOPIC`. The page shows the
format of each service's URL and links to its documentation, which explains where to find
the values. Send a test message to check that a channel works, before or after saving it.

Then add **alert rules** under **Settings → Alert rules**, or with **Create alert** on a
device's page: what netmon should alert about, and which channels to send it to. Rules
are checked every minute, right after the traffic is recorded. **Preview** in the rule
form shows what a rule would find before you save it: what it measures right now, or
what it would have alerted about in the last 24 hours.

Rules about something that lasts fire while it does, resolve when it's over, and can be
sent again every hour, 6 hours or day while they last, and once more at the end:

- **Traffic goes over a threshold**: a device's download, upload or total over the last
  5 minutes to 24 hours, for all traffic or one app's, for every device or only the ones
  you pick. With **Whole network**, the internet traffic of all devices is added up
  instead, as an ISP data cap counts it (traffic between local devices doesn't count
  then). The alert resolves once the traffic falls under 90 % of the threshold. Windows
  longer than an hour are rounded to whole hours, as the stored data is (see
  [Configuration](#configuration)).
- **A device has no traffic for a while**: 15 minutes to a day, for the devices you
  pick. netmon can only tell for the time it was running, so after a restart a device
  counts as quiet only from then on. This suits devices that are always on, such as a
  NAS or a camera, rather than phones and laptops, which go quiet when they sleep.

Rules about events alert once per event, at most once a day for the same device and
port or country, and only about traffic after the rule was created:

- **A new device joins the network**: once for every device first seen after the rule
  was created. Phones join with a private, random Wi-Fi address per network, which
  counts as a new device; turn on "Ignore private Wi-Fi addresses" if that is too many,
  or merge the addresses into the phone with **Edit device** on its page.
- **A device connects to a port**: connections a device opens to some ports (TCP, UDP
  or either) of any address, such as telnet (23, 2323) from a smart plug.
- **A device exchanges traffic with a country**: with any of a list of countries, or
  with any country not on it. This needs `GeoLite2-Country.mmdb` next to the binary.
- **A device is back after a quiet while**: once a device that had no traffic for 15
  minutes to a day has some again, such as a child's tablet in use at night or a camera
  back after a power cut. A device first seen meanwhile is new rather than back.
- **A device talks to a new country or network**: its first traffic with a country (or an
  autonomous system, with `GeoLite2-ASN.mmdb`) it hadn't exchanged any with in the last 7,
  30 or 90 days. Each device's own traffic is what is usual for it; devices known for less
  than a day are left out, as everything is new to them.
- **A device talks to an address on a blocklist**: traffic with an address on
  [abuse.ch's Feodo Tracker](https://feodotracker.abuse.ch) (botnets' command and control
  servers) or [Spamhaus DROP](https://www.spamhaus.org/blocklists/do-not-route-or-peer/)
  (hijacked networks), which can mean the device is infected. netmon downloads the lists a
  rule checks once a day, into a `blocklists` directory next to the database, and keeps
  using the last ones when a download fails; the rule form shows how each is doing.

Every rule can be limited to some devices, to the devices in some
[networks](#networks), or to both: a rule about the IoT network is about every device
whose address is in it, including ones that join later, along with the devices picked. A
new-device rule can be limited to networks only. Alerts name the network a device is
in, as "Smart plug (…, 192.168.20.14 on IoT)", and a **Whole network** traffic rule
limited to networks adds up theirs: "Large download on the IoT network". A network an
alert rule is limited to can't be removed until the rule no longer is. Settings
exports name a rule's networks rather than give their IDs, so they import elsewhere.

Every rule can have **quiet hours**, such as 22:00 to 07:00 in netmon's time zone (`TZ`),
and can be **snoozed** for an hour to a week with the bell on the rules page: alerts are
still recorded then, but their notifications aren't sent, which the alert's page shows. A
firing alert can be **acknowledged** on its page, so that it isn't sent again while it
lasts; it is still sent once it is over.

The **Alerts** page shows what is firing now and the history; each alert has a page of
its own, with what it was about and every message sent about it, or why it wasn't.
Messages link to that page, at `NETMON_PUBLIC_URL`. A channel gets at most 20 messages
in 5 minutes: more are held back, and the next message says how many. Several alerts
for one channel at once (new devices after a while offline, say) arrive as one message,
except on webhooks. Failed sends are tried three times, and only while netmon runs:
notifications still queued when it stops are not sent.

Things to know:

- A service URL holds the credentials needed to reach the service, such as a bot token
  or an SMTP password. netmon stores it in `flows.db` as is, and never shows or logs it
  again: the API returns it with its secrets replaced by `REDACTED`. To change a URL,
  paste the whole new one.
- Messages are plain text. Don't add `parsemode=HTML` or `Markdown` to a Telegram URL:
  device names with characters such as `_` or `<` would break the formatting.
- Webhook channels (`generic://HOST/PATH?template=json`, or `generic+https://...` in front
  of any URL) get a JSON object with `title`, `message`, `level` and, for alerts, details
  such as the device's address. Add headers as `@Header=value`, e.g.
  `@Authorization=Bearer+TOKEN`.
- Without [single sign-on](#single-sign-on), anyone who can reach netmon can see and change
  the channels, and make netmon send requests to any URL. Only run it on a network you
  trust, or turn single sign-on on.

## Single sign-on

By default netmon has no authentication: anyone who can reach it can see the traffic
of every device and change the notification channels. To require people to sign in,
point it at an [OpenID Connect](https://openid.net/connect/) provider, such as
[Pocket ID](https://pocket-id.org), Authelia, Authentik or Keycloak.

With [Pocket ID](https://pocket-id.org), add a client for netmon under **OIDC Clients**
in its admin settings, with the callback URL `<public_url>/auth/callback`, and copy its
client ID and secret (the secret is only shown once). Pocket ID's issuer is its own
address. Then configure netmon with the address people open it at, and the client:

```yaml
public_url: https://netmon.example.com
oidc_issuer: https://id.example.com
oidc_client_id: 3d1c1b5a-0f0e-4c8e-9d0b-3a8f7f6a2c11
```

Keep the secret out of the file, in the environment (`NETMON_OIDC_CLIENT_SECRET`), or in
a file only netmon can read. For a client that Pocket ID calls a **Public Client**, leave
the secret out: netmon then relies on PKCE alone, which it uses in any case.

- **`oidc_issuer`** is the provider's issuer URL, exactly as the provider writes it: ID
  tokens are matched against it, so a trailing slash matters. netmon finds the rest in
  `<issuer>/.well-known/openid-configuration`. It has to be `https://`, except for a
  provider on the same machine.
- **`public_url`** has to be the address people open netmon at, as the provider sends
  them back to `<public_url>/auth/callback`, which you register there. Open netmon at
  that address: a session cookie is only sent to the host that set it. When it starts
  with `https://`, cookies are marked `Secure`; over plain `http://` they can't be.
- **Who may sign in** is up to the provider: netmon lets in everyone it does. Limit the
  client to the people who should see your network, such as with **Allowed User Groups**
  on the client's Access tab in Pocket ID, and all the more with a provider that has
  other people's accounts, like Google.
- Without a session, requests to `/api` get a `401` and pages send the browser to
  sign in, and back to the page afterwards. The web UI's sidebar shows who is signed in,
  with **Sign out**, and the page signs in again by itself when a session ends while it is open.
- netmon signs people in with the authorization code flow, with PKCE, `state` and a
  `nonce`, and asks for the `openid`, `profile` and `email` scopes. It shows the name or
  username and email from the ID token, and uses nothing else to tell who is who.
- A session lasts 7 days, from signing in, however much it is used. Sessions live in
  `flows.db`, only as a hash of the cookie's value, so they survive restarts and a copy
  of the database can't be used to sign in. netmon doesn't ask the provider again
  after signing in, so taking away someone's access there only takes effect once their
  netmon session ends. Signing out of netmon doesn't sign them out of the provider.
- The provider is only contacted when someone signs in. If it can't be reached when
  netmon starts, netmon starts anyway (the flows are recorded all the same), logs it, and
  tries again when someone signs in. People who already have a session carry on.
- Scripts, Prometheus and Home Assistant can't sign in, so they use API tokens instead,
  made under **Settings → Configuration → API tokens**: send one as
  `Authorization: Bearer netmon_…`. Tokens are read-only: they can read the traffic and
  settings, but not change anything, download backups or export the channels' credentials.
  A token is only shown when it is made, as netmon keeps its SHA-256 alone, and it works
  until it is revoked.
- Setting `oidc_client_id` or `oidc_client_secret` without `oidc_issuer` is an error, so
  that a setting that has no effect can't leave netmon open without anyone noticing.

## UniFi

netmon can show what a UniFi Network Application knows about your devices: the name
they have in UniFi (the alias you gave them, or the hostname from DHCP), whether they are
wired or on Wi-Fi, and the access point or switch (and port) they are connected to.

It signs in with a local UniFi account, as the UniFi web UI does, which works with every
Network Application, self-hosted ones and UniFi OS consoles alike. Make an account for
netmon in UniFi under **Settings → Admins & Users**: a local one (not a UI.com account),
without two-factor authentication, which netmon can't do. **View Only** access is enough.
Then point netmon at the controller:

```yaml
unifi_url: https://192.168.1.1:8443   # a console is just https://192.168.1.1
unifi_username: netmon
unifi_fingerprint: "AB:CD:EF:…"
```

Keep the password in the environment (`NETMON_UNIFI_PASSWORD`), or put `unifi_password` in
a file only netmon can read.

UniFi Network 9 and later on UniFi OS consoles also have an official Integration API,
with keys made under **Settings → Control Plane → Integrations**. Set `unifi_api_key`
instead of the username and password to use it. It has less to say: no switch ports, and
nothing about clients that aren't connected.

- **`unifi_fingerprint`** is needed because UniFi has a self-signed certificate. netmon
  then trusts that certificate, and no other, for the controller. Get it with
  `openssl s_client -connect 192.168.1.1:443 </dev/null 2>/dev/null | openssl x509 -noout -fingerprint -sha256`
  (with the port of `unifi_url`, `8443` for a self-hosted Network Application), or from
  the browser's certificate viewer. Leave it out for a certificate that is valid for this
  machine, such as one from Let's Encrypt. netmon has no way to turn certificate checks
  off: whoever could answer in the controller's place would get the password.
- **`unifi_site`** is the site's name, as in the URLs of the UniFi web UI, or the name it
  is shown with; `default` unless you have several sites.
- netmon reads the clients every minute. In the web UI, devices are called by their name
  in UniFi unless you named them in netmon, which comes first, and before their reverse-DNS
  name. The client page and the clients list show how they are connected.
- Signed in with an account, netmon also gets the names of clients that aren't connected
  now. With an API key UniFi only reports connected ones. Either way netmon keeps what it
  learnt about the ones that left, marked offline, until it restarts.
- netmon stays signed in, and signs in again when the session runs out. When UniFi rejects
  the password it waits 30 minutes before trying again, and 5 minutes when UniFi limits
  login attempts, so that it doesn't lock the account.
- If the controller can't be reached, netmon logs it, keeps trying, and shows the error on
  the configuration page.
- The UniFi settings can only be changed in the file, so that nobody can send the password
  or key to another address from the web UI.

## Configuration

netmon is configured with a YAML file, environment variables, or both. A
setting is read from the first of these that has it:

1. the environment variable, such as `NETMON_RETENTION_DAYS`,
2. the YAML file,
3. the default.

The file is the one given with `-config path/to/netmon.yaml` or in
`NETMON_CONFIG`, which has to exist, or else `netmon.yaml` in the working
directory, if there is one. Every setting is a top-level key in the file, and
its environment variable is the key in upper case behind `NETMON_`. Empty
environment variables are ignored. A key that isn't a setting is an error, so
a typo doesn't go unnoticed.

| YAML key               | Environment variable          | Default                  |                                                                    |
|------------------------|-------------------------------|--------------------------|--------------------------------------------------------------------|
| `listen`               | `NETMON_LISTEN`               | `:2137`                  | Address of the API and web UI, as `host:port` or `:port`           |
| `database`             | `NETMON_DATABASE`             | `flows.db`               | Path of the database file                                          |
| `geoip_country`        | `NETMON_GEOIP_COUNTRY`        | `GeoLite2-Country.mmdb`  | Path of the GeoIP country database; empty in the file turns countries off |
| `geoip_asn`            | `NETMON_GEOIP_ASN`            | `GeoLite2-ASN.mmdb`      | Path of the GeoIP ASN database; empty in the file turns networks off, and apps go by their built-in prefixes |
| `local_dns`            | `NETMON_LOCAL_DNS`            | `192.168.1.1:54`         | DNS server for reverse lookups of local addresses                  |
| `public_dns`           | `NETMON_PUBLIC_DNS`           | `8.8.8.8:53`             | DNS server for reverse lookups of public addresses                 |
| `retention_days`       | `NETMON_RETENTION_DAYS`       | `0` (keep all)           | Days to keep hourly flow data                                      |
| `alert_retention_days` | `NETMON_ALERT_RETENTION_DAYS` | `30`                     | Days to keep resolved alerts, `0` keeps them                       |
| `hourly_days`          | `NETMON_HOURLY_DAYS`          | `90`                     | Days to keep traffic per hour; older hours are kept per day, `0` keeps every hour |
| `public_url`           | `NETMON_PUBLIC_URL`           | `http://<hostname>:2137` | Where notifications link to; the port is the one of `listen`. Required with `oidc_issuer` |
| `oidc_issuer`          | `NETMON_OIDC_ISSUER`          | none                     | Issuer URL of an OpenID Connect provider; turns [single sign-on](#single-sign-on) on |
| `oidc_client_id`       | `NETMON_OIDC_CLIENT_ID`       | none                     | Client ID at the provider, required with `oidc_issuer`             |
| `oidc_client_secret`   | `NETMON_OIDC_CLIENT_SECRET`   | none                     | Client secret; leave out for a public client                       |
| `unifi_url`            | `NETMON_UNIFI_URL`            | none                     | Address of a UniFi console or Network Application; turns [UniFi](#unifi) on |
| `unifi_username`       | `NETMON_UNIFI_USERNAME`       | none                     | Local UniFi account to sign in with                                |
| `unifi_password`       | `NETMON_UNIFI_PASSWORD`       | none                     | Its password                                                       |
| `unifi_api_key`        | `NETMON_UNIFI_API_KEY`        | none                     | Integration API key, instead of a username and password            |
| `unifi_site`           | `NETMON_UNIFI_SITE`           | `default`                | UniFi site to read clients from                                    |
| `unifi_fingerprint`    | `NETMON_UNIFI_FINGERPRINT`    | none                     | SHA-256 fingerprint of the controller's certificate, to trust a self-signed one |
| `interface`            | `NETMON_INTERFACE`            | the default route's      | Interface to capture on, macOS only                                |
| `ignore_local_traffic` | `NETMON_IGNORE_LOCAL_TRAFFIC` | `true`                   | Leave out [traffic between local addresses](#local-traffic)        |
| `dns_log`              | `NETMON_DNS_LOG`              | none                     | dnsmasq's query log, a file or `logread`, to [learn names](#names-clients-look-up) |
| `dhcp_leases`          | `NETMON_DHCP_LEASES`          | `auto`                   | DHCP lease files to [name devices](#names-of-devices) by, separated by commas; `auto` finds the usual ones, `off` reads none |
| `mdns`                 | `NETMON_MDNS`                 | `true`                   | [Name devices](#names-of-devices) by the names they announce over mDNS |
| `adguard_url`          | `NETMON_ADGUARD_URL`          | none                     | Address of AdGuard Home's web UI, to [learn names](#names-clients-look-up) from its query log |
| `adguard_username`     | `NETMON_ADGUARD_USERNAME`     | none                     | AdGuard Home account to sign in with, if it has any                |
| `adguard_password`     | `NETMON_ADGUARD_PASSWORD`     | none                     | Its password                                                       |
| `mqtt_broker`          | `NETMON_MQTT_BROKER`          | none                     | MQTT broker to publish devices to [Home Assistant](#home-assistant) on |
| `mqtt_username`        | `NETMON_MQTT_USERNAME`        | none                     | User name at the broker                                            |
| `mqtt_password`        | `NETMON_MQTT_PASSWORD`        | none                     | Password at the broker; only in the file or the environment        |
| `mqtt_topic`           | `NETMON_MQTT_TOPIC`           | `netmon`                 | Topic netmon publishes under                                       |
| `mqtt_discovery_prefix` | `NETMON_MQTT_DISCOVERY_PREFIX` | `homeassistant`        | Home Assistant's MQTT discovery prefix                             |
| `mqtt_all_devices`     | `NETMON_MQTT_ALL_DEVICES`     | `false`                  | Publish every device seen in the last day, not only named ones     |
| `allowed_hosts`        | `NETMON_ALLOWED_HOSTS`        | none                     | More [names netmon answers to](#addresses-netmon-answers-to), separated by commas, or `*` |
| `log_level`            | `NETMON_LOG_LEVEL`            | `info`                   | The least severe messages logged: `debug`, `info`, `warn` or `error` |
| `sentry_dsn`           | `NETMON_SENTRY_DSN`           | none                     | DSN of a project in Rustrak or another tracker to [send errors to](#error-tracking); only in the file or the environment |
| `memory_limit`         | `NETMON_MEMORY_LIMIT`         | 80% of the memory        | Memory the database may use: `256MB`, `1GiB`, or a share such as `50%` |
| `threads`              | `NETMON_THREADS`              | `0` (one per core)       | Threads the database runs queries on                               |

For example, in `netmon.yaml`:

```yaml
listen: 0.0.0.0:2137
database: /srv/netmon/flows.db
local_dns: 192.168.1.1:53
retention_days: 90
public_url: http://router.lan:2137
```

Hostnames are looked up with reverse DNS: local addresses on a server that
knows your DHCP names, public addresses on a public resolver. Set either to
`host`, `host:port` or `system` (the OS resolver). Lookups time out after 2
seconds and are cached (names for an hour, failures for a minute). Countries
need the GeoIP database at `geoip_country` (by default `GeoLite2-Country.mmdb`
in the working directory) when netmon starts, and networks (autonomous systems)
the one at `geoip_asn` (`GeoLite2-ASN.mmdb`).

Flows are recorded every minute. At startup and then every hour, the minutes
of complete hours are rolled up into one row per flow and hour, so the
database grows with the number of flows rather than with uptime. The
previous hour is kept per minute along with the current one, so the last 60
minutes can always be read at full detail. Hours of UTC days that ended more than
`hourly_days` ago (90 by default) are rolled up once more, into one row per flow and
day: charts of long ranges show days anyway, but the busiest hour and the traffic by
hour of the day only count the days still kept per hour. With `NETMON_RETENTION_DAYS`
set, data older than that many days is deleted. Resolved alerts and the record of
their notifications are deleted after `NETMON_ALERT_RETENTION_DAYS` (0 keeps them);
alerts still firing are kept. `NETMON_PUBLIC_URL` is where notifications link to,
e.g. `http://router.lan:2137`.

netmon logs to standard error, one line per message with its details as `key=value`
pairs. `info` logs what netmon does, such as settings saved or devices renamed, and
problems; `debug` also logs every request, and lookups that failed.

### Local traffic

By default netmon only records traffic to and from the internet, and leaves out
traffic between two local addresses, such as backups to a NAS, casting to a TV or
DNS queries to the router. Local addresses are those in the private ranges
(`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16` and `fc00::/7`), loopback,
link-local, multicast, broadcast and unspecified ones, and those in the blocks of
the [networks](#networks) you set up, which is how public IPv6 prefixes of your
network count as local too. Set `ignore_local_traffic: false` (or
`NETMON_IGNORE_LOCAL_TRAFFIC=false`) to record all traffic. The setting applies to
the live view as well, and changes to it, or to the networks, apply to new traffic
within a minute; traffic recorded before stays.

### Addresses netmon answers to

netmon only answers requests for its IP addresses, names without a domain (`router`),
names in domains nobody can register (`.lan`, `.local`, `.home`, `.home.arpa`,
`.internal`, `.localdomain` and a few more), and the name in `public_url`. Requests for
any other name get a `403`. That keeps web pages from reading your traffic or changing
settings by pointing a name of their own at netmon's address (DNS rebinding). If you open
netmon at another name, such as a DDNS name or one behind a reverse proxy that doesn't
pass the `Host` header on, add it to `allowed_hosts`.

netmon also refuses changes (any request but `GET`, `HEAD` and `OPTIONS`) that a page on
another site asks for, as browsers say in the `Sec-Fetch-Site` or `Origin` headers, and
answers no CORS requests: the web UI comes from netmon itself. Scripts, which send
neither header, aren't affected.

### Changing settings in the web UI

**Settings → Configuration** shows every setting, where its value comes from (the
environment, the file or the default), and changes most of them. It saves them to the
YAML file: the one netmon read, or else `netmon.yaml` in the working directory, which it
creates, readable by netmon's user only. Only the lines of the settings you change are
touched, so comments, blank lines and the rest of the file stay as they are; a setting
taken back to its default is taken out of the file. A change is checked as netmon would
check the file when starting, and nothing is saved when it fails.

- The DNS servers, the retention of flows and alerts, how long hours are kept, the public URL, the allowed hosts, ignoring local
  traffic, the log level and the database's memory limit and threads apply right away.
  Shortening a retention deletes the older data at once, after asking. The GeoIP
  database and the capture interface apply when netmon starts again, which the page
  reminds you of.
- A setting an environment variable sets can't be changed there, as the variable would
  override the file.
- `listen`, `database` and the single sign-on settings are only shown, with the client
  secret as set or not: a page served on the old address can't move netmon, a new
  database path would start an empty database, and single sign-on can't be turned off or
  pointed at another provider from the web UI. With single sign-on on, the same goes for
  `public_url`, which the provider sends people back to.
- `sentry_dsn` is only shown as set or not, as netmon sends its errors there, which nobody
  should be able to send elsewhere from the web UI.
- Without [single sign-on](#single-sign-on), anyone who can reach netmon can change these
  settings, and delete history by shortening the retention.

## API

The web UI is built on a JSON API at `/api`. Times are RFC 3339 timestamps
(e.g. `2026-11-24T08:00:00Z`); `from` is inclusive and `to` exclusive. Data
from before the previous hour is stored per hour, and from before `hourly_days` per UTC
day, so ranges are effectively rounded to whole hours, or days for old data.

| Endpoint | Parameters |
|----------|------------|
| `GET /api/session` | |
| `GET /api/status` | |
| `POST /api/errors` | an envelope of Sentry's browser SDK, with a `sentry_dsn`; see [Error tracking](#error-tracking) |
| `GET /healthz` | see [Monitoring netmon](#monitoring-netmon) |
| `GET /metrics` | see [Monitoring netmon](#monitoring-netmon) |
| `GET /api/stats` | `network`, `from`, `to` |
| `GET /api/clients` | `network`, `from`, `to` |
| `GET /api/apps` | `mac`, `ip` or `network`, `from`, `to` |
| `GET /api/traffic-measurements` | `mac`, `ip` or `network`, `app`, `from`, `to`, `interval` |
| `GET /api/flows` | `mac`, `ip` or `network`, `from`, `to`, `q`, `sort`, `order`, `limit`, `offset` |
| `GET /api/clients/:mac-or-ip/flows` | as `/api/flows` |
| `GET /api/flows/summary` | `mac`, `ip` or `network`, `from`, `to`, `top` |
| `GET /api/live` | `since` |
| `POST /api/hostnames` | body `{"ip_addresses": [...]}`, at most 256 |
| `GET /api/devices` | |
| `PUT /api/devices/:mac/name` | body `{"name": "..."}`, 1 to 64 characters |
| `DELETE /api/devices/:mac/name` | |
| `PUT /api/devices/:mac/icon` | body `{"icon": "laptop"}`, see below |
| `DELETE /api/devices/:mac/icon` | |
| `DELETE /api/devices/:mac` | `traffic` (`true` to delete its traffic too) |
| `POST /api/devices/:mac/merge` | body `{"macs": ["da:a1:19:00:00:01", ...]}` |
| `DELETE /api/devices/:mac/aliases/:alias` | |
| `GET /api/unifi` | |
| `GET /api/networks` | |
| `POST /api/networks` | body `{"name": "...", "prefixes": ["192.168.20.0/24", ...], "vlan": 20, "color": "orange"}` |
| `GET /api/networks/summary` | `from`, `to` |
| `GET /api/networks/suggestions` | |
| `GET /api/networks/:id` | |
| `PUT /api/networks/:id` | body as for `POST` |
| `DELETE /api/networks/:id` | |
| `GET /api/notification-services` | |
| `GET /api/notification-channels` | |
| `POST /api/notification-channels` | body `{"name": "...", "url": "...", "enabled": true}` |
| `GET /api/notification-channels/:id` | |
| `PUT /api/notification-channels/:id` | body as for `POST`, every field optional |
| `DELETE /api/notification-channels/:id` | |
| `POST /api/notification-channels/:id/test` | |
| `POST /api/notification-channels/test` | body `{"url": "...", "name": "..."}` |
| `GET /api/alert-rule-options` | |
| `POST /api/alert-rules/preview` | body as for `POST /api/alert-rules`, `name` optional |
| `GET /api/alert-rules` | |
| `POST /api/alert-rules` | body, see below |
| `GET /api/alert-rules/:id` | |
| `PUT /api/alert-rules/:id` | body as for `POST` |
| `PATCH /api/alert-rules/:id` | body `{"enabled": false}` |
| `POST /api/alert-rules/:id/snooze` | body `{"for_s": 3600}` or `{"until": "..."}`, at most 30 days |
| `DELETE /api/alert-rules/:id/snooze` | |
| `POST /api/alerts/:id/acknowledge` | |
| `DELETE /api/alerts/:id/acknowledge` | |
| `DELETE /api/alert-rules/:id` | |
| `GET /api/alerts` | `state` (`firing` or `resolved`), `rule_id`, `limit` (default 50, at most 500), `offset` |
| `GET /api/alerts/:id` | |
| `GET /api/backup` | |
| `GET /api/settings-export` | `secrets` (`true` to include the channels' URLs) |
| `POST /api/settings-import` | body as `/api/settings-export` returns it |
| `GET /api/tokens` | |
| `POST /api/tokens` | body `{"name": "Grafana"}` |
| `DELETE /api/tokens/:id` | |
| `GET /api/config` | |
| `PUT /api/config` | body `{"local_dns": "192.168.1.1:53", "retention_days": 90, "public_url": null}` |

- `/api/traffic-measurements` returns `[{"InBytes", "OutBytes", "Date", "Hours"}]`, oldest
  first, where `Hours` is how long a measurement covers from `Date`: 1 for an hour, or 24
  for a day older than `hourly_days`, whose hours were rolled up. `interval=minute` groups
  traffic per minute instead of per hour, which only the last hour or two are stored at;
  older traffic lands on the start of its hour.
- With `mac` or `ip`, traffic is counted from that client's side: what it
  received is download (`InBytes`), whichever side opened the connection.
- With `network` (a network's `ID`), traffic is that of flows with either side in the
  network, counted from the network's side as for a client. `/api/clients` instead
  lists the clients whose own address is in the network, and `/api/stats` counts only
  those. An unknown network is answered with a 404.
- `app` is an app name from `/api/apps`, or `Other`.
- Flows: `q` matches a port, a protocol, or part of the remote host's IP address,
  hostname, the names it was looked up by, country (its code in full, or part of its name), autonomous system (`AS15169`
  or part of the organization) or app (`Other` for none); without a client or network,
  either end's. Names are looked up for the 256 remote hosts with the most traffic, and
  known ones match for the others; `sort` is
  `total` (default), `download`, `upload` or `packets`; `order` is `desc`
  (default) or `asc`; `limit` is at most 1000 (all flows without it). The
  number of matching flows is in the `X-Total-Count` header.
- `/api/flows` has the `Domain` of each endpoint, the name it was last looked up by, and
  `/api/hostnames` each address's `Domain` next to its `Hostname`; the summary labels its
  top remote hosts with it.
- The summary has totals and the `top` (default 8) remote hosts, services
  (`"protocol/port"`), countries and autonomous systems (`ASNs`, keyed by AS number
  with the organization as `Label`), plus the sum of the rest. `/api/flows` has the
  `ASN` (`Number` and `Organization`) of each endpoint next to its `Country`.
- Device names are keyed by MAC address and returned by `/api/clients` as
  `Name`, next to the reverse-DNS `Hostname` and the `Vendor` of the MAC
  address (null when unknown or randomized).
- A device's icon shows what kind of device it is. It is kept apart from its name, so
  a device can have either, and is returned by `/api/clients` and `/api/devices` as
  `Icon`, or null without one. It is one of `desktop`, `laptop`, `tablet`, `smartphone`,
  `watch`, `tv`, `media_player`, `game_console`, `speaker`, `router`, `access_point`,
  `switch`, `server`, `nas`, `printer`, `camera`, `light`, `plug`, `thermostat`,
  `appliance`, `iot`, `phone` or `car`.
- `/api/live` returns the current bandwidth of devices, one sample per second for the last two
  minutes, oldest first: `[{"Time": "...", "Devices": [{"MACAddress", "IPAddress", "Download",
  "Upload"}]}]` with rates in bytes per second. Quiet devices are left out, so a second without
  traffic has no devices. Pass the `Time` of the newest sample you already have as `since`,
  exactly as it was returned, to get only newer ones. Asking is what makes the Linux collector
  measure (see [Live view](#live-view)), so don't poll it while nobody is looking.
- `DELETE /api/devices/:mac` forgets a device: when it was seen, its name and icon, and
  the addresses merged into it. Its traffic stays, unless `traffic=true`, and it is a new
  device if it shows up again. `POST /api/devices/:mac/merge` merges other MAC addresses
  into a device, such as the random ones a phone uses on each network: their traffic so
  far becomes the device's, which can't be undone, and so does their traffic to come,
  in the live view too; alert rules about them are about the device then.
  `DELETE /api/devices/:mac/aliases/:alias` counts an address's traffic to come as its own
  again.
- `/api/devices` lists every MAC address ever seen on either side of a flow,
  most recently seen first, with the `IPAddress` it used last, `FirstSeen`,
  `LastSeen`, `Aliases` (the MAC addresses merged into it), and `Name`, `Icon`,
  `Hostname` and `Vendor` as for clients. Unlike
  `/api/clients` it has no time range and includes devices that only
  received connections, such as a NAS.
- Clients and devices have the `NetworkID` of the network their IP address belongs to,
  or null.
- With [UniFi](#unifi) on, clients and devices UniFi knows have `UniFi`: `{"Name",
  "Connection", "Uplink", "Connected", "ConnectedAt", "LastSeen"}`, where `Connection` is
  `WIRED`, `WIRELESS` or `VPN`; it is null for the others. `/api/unifi` tells how reading
  from UniFi goes: `{"Enabled", "Site", "LastSync", "LastError", "Connected"}`.
- A network has an `ID`, `Name`, `VLAN` (null without one), `Color`, `Prefixes`,
  `CreatedAt` and `UpdatedAt`. `prefixes` are 1 to 32 blocks in CIDR notation or single
  addresses, with host bits cleared (`192.168.20.1/24` is `192.168.20.0/24`); `vlan` is
  1 to 4094, or null; `color` is `blue`, `orange`, `aqua`, `yellow`, `magenta`,
  `green`, `violet` or `red`. A new network without a color gets one no other network
  has, and an update without one keeps it; otherwise an update replaces everything.
  A name (in any case) or a block another network has already is answered with a 409.
- `/api/networks/summary` answers `{"Networks": [{"NetworkID", "Devices", "Download",
  "Upload", "Packets"}], "UnassignedDevices"}`, every network's traffic from its side and
  its number of devices with traffic, and the number of devices with no address in any
  network.
- `/api/networks/suggestions` lists up to 10 blocks of addresses no network has, as
  `[{"Prefix", "Devices"}]`: the `/24` (IPv4) or `/64` (IPv6) of each known device's last
  address, most devices first.
- `/api/notification-services` lists the services channels can use, the common ones
  first with an `ExampleURL`, each with its `DocsURL`.
- Notification channels have an `ID`, `Name`, `Service` (the URL's scheme), `Enabled`,
  `CreatedAt` and `UpdatedAt`. Their URL is write-only: responses have `MaskedURL`, with
  the secrets replaced by `REDACTED`. An update keeps the fields it leaves out, and an
  empty `url` keeps the URL too. `enabled` defaults to true.
- The test endpoints send a test message, to a saved channel or to a URL that isn't saved
  yet, and answer 204. When the service fails, they answer 502 with its reason in `error`.
- An alert rule is `{"name", "type", "params", "severity", "repeat_interval_s",
  "notify_on_resolve", "enabled", "channel_ids", "quiet_from", "quiet_to"}`, where the
  quiet hours are both times such as `"22:00"` or both left out. Rules answer with
  `SnoozedUntil`, `QuietFrom` and `QuietTo` too. `severity` is `info`, `warning`
  (default) or `critical`; `repeat_interval_s` is at least 900, or null to notify once.
  Changing what a rule checks, or turning it off, resolves its firing alerts without a
  notification. `type` and its `params` are one of these (`macs` limits a rule to some
  devices and `networks` to the devices in some networks, by ID; both are optional,
  but `device_inactive` needs one of them):
  - `new_device`: `{"ignore_random_macs": false, "networks": [...]}`
  - `traffic_threshold`: `{"direction": "download" | "upload" | "total",
    "threshold_bytes", "window_s" (300 to 86400), "app", "macs": [...], "network": false}`,
    where `app` is optional and a name from `/api/alert-rule-options`
  - `device_inactive`: `{"inactive_s" (300 to 604800), "macs": [...]}`
  - `destination_port`: `{"ports": [23, ...], "protocol": "tcp" | "udp" | "any", "macs"}`
  - `destination_country`: `{"mode": "deny" | "allow", "countries": ["RU", ...], "macs"}`;
    `GeoIP` in `/api/alert-rule-options` tells whether netmon can look up countries
  - `device_online`: `{"inactive_s" (300 to 604800), "macs"}`; it alerts about a device at
    most once per `inactive_s`
  - `new_destination`: `{"kind": "country" | "asn", "baseline_days" (1 to 90, default 30),
    "macs"}`; `ASNs` in `/api/alert-rule-options` tells whether netmon can look up networks
  - `blocklist`: `{"lists": ["feodo", "spamhaus_drop", "spamhaus_drop_v6"], "macs"}`, with no
    `lists` for all of them; `Blocklists` in `/api/alert-rule-options` has each list's `ID`,
    `Name`, `URL`, `About`, `Entries`, `UpdatedAt` and `Error`
- A preview answers `{"Findings": [...], "Total", "Since"}`: the first 20 findings, each
  with a `Subject`, a `Label`, a `Value` (bytes, or seconds for quiet devices),
  `Fires`, and the `Title` and `Body` it would send. Rules about traffic and quiet
  devices list what they measure now, including what doesn't fire; rules about events
  what they would have found since `Since`, 24 hours ago. Nothing is saved or sent.
- Alerts have the rule's `RuleName`, a `Subject` (the device's MAC address, with the
  port or country for those rules, or `network`), `State`, `Title`, `Body`, `Labels`
  about the device (`mac`, `ip`, `device_name`, `hostname`, `vendor`, and `port`,
  `protocol`, `country`, `country_name`, `peer` or `peers` where they apply; `scope`
  is `network` for the whole network), times, `AcknowledgedAt` and `AcknowledgedBy` (null
  unless someone acknowledged it), and `Deliveries`: per channel and kind (`firing`, `reminder`,
  `resolved`), whether it was `sent`, `failed` (with `Error`), `suppressed` by the rate
  limit, or `held` by a snooze or quiet hours (with why in `Error`). The number of matching alerts is in `X-Total-Count`.
- Webhook channels get alerts as JSON with `title`, `message`, `level`, `event`
  (`alert.firing`, `alert.reminder` or `alert.resolved`), `alert_id`, `rule_id`,
  `rule_name`, `rule_type`, `severity`, `subject`, `state`, `value`, `started_at`,
  `resolved_at`, `url`, the labels, and `payload_version` (`1`). All values are strings.

Invalid parameters are answered with a 400 and `{"error": "..."}`. With
[single sign-on](#single-sign-on) on, every request needs the session cookie or an API
token, or is answered with a 401; changes with a token are answered with a 403.

`/api/config` answers `{"File", "Exists", "OS", "DefaultPublicURL", "Settings"}`, where
each setting has its `Key` (as in the YAML file), `Value` (what netmon would start with
now), `Running` (what it runs with), `Default`, `File` and `InFile`, `Env` (the variable
that sets it, if one does), `Live` (applies without a restart), `Locked` (why it can only
be changed in the file), `Secret` and `Set` (secrets have no values), and `Restart`
(netmon runs with something else until it starts again). `PUT /api/config` changes the
settings in its body, a string, a number or `true` or `false` as the setting is, or `null` to take one out of
the file; settings it leaves out stay. It answers like `GET`, or with a 400 and
`{"error", "setting"}` for a change it refuses, which saves nothing.

`/api/status` tells how netmon is doing: `{"Version": "1.2.3", "Collector": {...}}`, with
`dev` and the commit as the `Version` of builds that aren't releases. `Collector` has
`Running` (whether the collector started), `Error` (why it didn't, or why the last round
of recording failed, or null), `LastRecorded` (when traffic was last written, or null),
`Stale` (whether that was more than 3 minutes ago) and `Warnings`, problems that keep
traffic from being recorded in full, such as accounting being off.
`ErrorTracking` is whether netmon sends errors to an [error tracker](#error-tracking),
and so takes the web UI's at `/api/errors`.

`/api/backup` answers with a copy of the database as a DuckDB file. `/api/settings-export`
answers `{"version": 1, "exported_at", "networks", "devices", "channels", "alert_rules"}`,
where each network, channel and rule has the fields of the request that creates one, rules
name their `channels` instead of their IDs, and devices are `{"mac", "name", "icon"}`.
Channel URLs are redacted unless `secrets=true`. `/api/settings-import` takes the same,
and answers how many of each it `Created` and `Updated`, with `Warnings` about what it left
out; it answers 400, changing nothing, when an entry is invalid, naming it (`networks[1]`).

API tokens have an `ID`, `Name`, `Prefix` (the start of the token, to tell them apart),
`CreatedBy`, `CreatedAt` and `LastUsedAt` (null before the first use; noted at most once a
minute). `POST /api/tokens` answers with the `Token` too, which isn't shown again.

`/api/session` tells whether netmon asks people to sign in and who the request is from:
`{"AuthEnabled": true, "User": {"Name": "...", "Email": "..."}}`, where `Name` and
`Email` are null when the provider didn't say. Without single sign-on it is
`{"AuthEnabled": false, "User": null}`.

## TODO

### Stability
- [x] Return errors from storage queries as HTTP 500s instead of calling `log.Fatal`, which stops the server
- [x] Fix or remove `/api/clients/:clientId/flows`: it scans 8 of the 10 selected columns, so every call fails
- [x] Open the GeoIP database once at startup: `getCountry` opens it for every endpoint, never closes it, and crashes when a lookup fails
- [x] Make reverse DNS configurable (`NETMON_LOCAL_DNS`, `NETMON_PUBLIC_DNS`), cached, parallel and with short timeouts

### API
- [x] Add `from`/`to` time ranges to stats, clients, flows and apps, so the dashboard range filter scopes the whole page
- [x] Add `mac`/`ip` filters to `/api/traffic-measurements` for traffic over time per client and per app
- [x] Add data retention and hourly rollups so the flows table doesn't grow forever
- [x] Use server-side pagination for flows (the `Pagination` type is unused)

### Devices
- [x] Let users rename devices, stored in the database
- [x] Let users pick an icon for each device (desktop, laptop, smartphone, TV, gaming console, access point, IP camera, ...)
- [x] Show the device manufacturer from an offline MAC vendor (OUI) database
- [x] Get local hostnames from the DNS server, DHCP leases or mDNS, and persist resolved names

### Features
- [x] Live view of current bandwidth per device
- [x] Alerts (new device joined, usage over a threshold) via webhook, ntfy or Telegram
- [x] Single sign-on with OpenID Connect, such as Pocket ID
- [x] Networks (VLANs, subnets) to group devices by address, with a summary for each
- [x] Limit alert rules to a network, and name the network in alerts
- [ ] Monthly usage per device, for ISP data caps
- [ ] CSV export

### Security and operations
- [x] Add optional authentication and restrict CORS (currently any origin is allowed)
- [x] Add CI: Go tests and vet; frontend lint, typecheck and build
- [ ] Add frontend unit tests for flow direction and time-series code
- [x] Build the frontend in the Dockerfile (a fresh checkout has no `client/dist` to embed), and build the image for arm64 too
- [x] Make port, database path, the GeoIP country path and DNS servers configurable via a YAML file or environment variables
- [x] Make the path of `GeoLite2-ASN.mmdb` configurable too
- [ ] Add collectors for other platforms (Windows, BSD)

## Development

The web UI lives in `client/` (React 19, Vite, Tailwind CSS v4, [shadcn/ui](https://ui.shadcn.com)
with shadcn charts on Recharts, TanStack Router/Query/Table). It is embedded into the Go binary
from `client/dist`, so build it before the server:

```sh
just build              # npm run build in client/, then go build
```

For UI work, run the API (`./netmon`, port 2137) and the Vite dev server, which proxies `/api`:

```sh
cd client && npm install && npm run dev
```

Add shadcn components with `npx shadcn@latest add <component>` from `client/`.

Device vendors come from the IEEE Registration Authority's public MA-L, MA-M
and MA-S listings, embedded in the binary. Refresh them with:

```sh
go generate ./vendors
```

The Android app is built with Gradle; see [`android/README.md`](android/README.md).

## Releasing

[`.github/workflows/build.yml`](.github/workflows/build.yml) lints and tests
every push and pull request, and builds netmon for each platform (Linux and
macOS on amd64 and arm64), the OpenWrt packages and the container image, which it
starts once to check it. Pushing a version tag also publishes a release with all of
them and their checksums, and pushes the image to `ghcr.io/duxet/netmon`:

```sh
git tag v1.2.3
git push origin v1.2.3
```

GitHub makes a new container package private, so after the first release, make
`netmon` public in the package's settings, or pulling the image needs a login.

The release has the Android app when the repository has its signing key in the
secrets `ANDROID_KEYSTORE_BASE64` (the keystore, `base64 -w0 netmon.jks`),
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` (if it
differs from the keystore's). Keep the key: Android installs an update only when it is
signed with the same key as the app it replaces.

```sh
keytool -genkeypair -keystore netmon.jks -alias netmon -keyalg RSA -keysize 4096 -validity 10000
```

The OpenWrt package (`openwrt/netmon`) installs the static Linux binary
instead of compiling it: DuckDB's prebuilt libraries are built for glibc, while
OpenWrt uses musl. To build it yourself, put the static
`linux_amd64` or `linux_arm64` binary at `openwrt/netmon/src/netmon`, add the
`openwrt` directory as a feed (`src-link netmon /path/to/netmon/openwrt` in
`feeds.conf`) and run `make package/netmon/compile` in the SDK.
