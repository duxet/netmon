import { useQuery } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { ActivityIcon, GaugeIcon, MonitorSmartphoneIcon, NetworkIcon } from "lucide-react"
import * as React from "react"

import { AppTrafficCard } from "@/components/app-traffic"
import { ChartCard } from "@/components/chart-card"
import { HourOfDayChart, HourOfDayTable } from "@/components/charts/hour-of-day-chart"
import { RankedBarChart, RankedTable, type RankedRow } from "@/components/charts/ranked-bar-chart"
import { TrafficChart, TrafficTable } from "@/components/charts/traffic-chart"
import { Page, PageHeader } from "@/components/page-header"
import { DeviceGlyph } from "@/components/device-icon"
import { NetworkDot } from "@/components/network-badge"
import { EmptyChart, ErrorState } from "@/components/query-state"
import { StatCard, StatGroup } from "@/components/stat-card"
import { Skeleton } from "@/components/ui/skeleton"
import { useRange } from "@/hooks/use-range"
import { useZoom } from "@/hooks/use-zoom"
import {
  formatBitrate,
  formatBytes,
  formatCompact,
  formatDayTime,
  formatHourOfDay,
  formatNumber,
} from "@/lib/format"
import { deviceLabel } from "@/lib/network"
import { useNetworks } from "@/lib/networks"
import { devicesQuery, networkSummaryQuery, statsQuery, trafficQuery } from "@/lib/queries"
import { buildTrafficSeries, DEFAULT_RANGE, rangeInfo, rangePhrase, granularityLabel } from "@/lib/timeseries"

export const Route = createFileRoute("/")({
  staticData: { breadcrumb: "Dashboard", range: true },
  loaderDeps: ({ search }) => ({ range: search.range ?? DEFAULT_RANGE }),
  loader: ({ context: { queryClient }, deps: { range } }) => {
    void queryClient.prefetchQuery(trafficQuery(range))
    void queryClient.prefetchQuery(statsQuery(range))
  },
  component: Dashboard,
})

const TOP_DEVICES = 8

/** Each network's traffic, for telling the VLANs or subnets apart at a glance. */
function NetworkTrafficCard({ className }: { className?: string }) {
  const range = useRange()
  const networks = useNetworks()
  const summary = useQuery(networkSummaryQuery(range))

  const rows: RankedRow[] = React.useMemo(() => {
    const traffic = new Map(summary.data?.Networks.map((n) => [n.NetworkID, n]))
    return networks.list
      .map((network) => {
        const t = traffic.get(network.ID)
        const download = t?.Download ?? 0
        const upload = t?.Upload ?? 0
        return {
          key: String(network.ID),
          label: network.Name,
          download,
          upload,
          total: download + upload,
          icon: <NetworkDot color={network.Color} className="mx-1" />,
        }
      })
      .sort((a, b) => b.total - a.total)
  }, [networks.list, summary.data])

  return (
    <ChartCard
      className={className}
      to="/networks"
      title="Traffic by network"
      description="From each network's side"
      legend={rows.some((row) => row.total > 0)}
      table={rows.length > 0 && <RankedTable rows={rows} labelHeader="Network" />}
    >
      {summary.isError ? (
        <ErrorState error={summary.error} onRetry={() => void summary.refetch()} />
      ) : summary.isPending || networks.isPending ? (
        <Skeleton className="h-56 w-full" />
      ) : rows.some((row) => row.total > 0) ? (
        <RankedBarChart
          rows={rows}
          linkFor={(row) => ({ to: "/networks/$networkId", params: { networkId: row.key } })}
        />
      ) : (
        <EmptyChart icon={<NetworkIcon />} title="No traffic in any network in this period" />
      )}
    </ChartCard>
  )
}

function Dashboard() {
  const range = useRange()
  const zoom = useZoom()
  const info = rangeInfo(range)

  const traffic = useQuery(trafficQuery(range))
  const stats = useQuery(statsQuery(range))
  const devices = useQuery(devicesQuery(range))
  const networks = useNetworks()

  // Anchor the window to when the data was fetched, so it stays stable
  // between refreshes and moves forward with each one.
  const series = React.useMemo(
    () =>
      traffic.data ? buildTrafficSeries(traffic.data, range, traffic.dataUpdatedAt) : undefined,
    [traffic.data, traffic.dataUpdatedAt, range]
  )

  const topDevices: RankedRow[] = React.useMemo(
    () =>
      (devices.data ?? []).slice(0, TOP_DEVICES).map((device) => ({
        key: device.mac,
        label: deviceLabel(device),
        download: device.download,
        upload: device.upload,
        total: device.total,
        icon: <DeviceGlyph icon={device.icon} />,
      })),
    [devices.data]
  )

  const addressCount = devices.data?.reduce((sum, device) => sum + device.addresses.length, 0)
  const loadingSeries = traffic.isPending
  const delta = (current: number, previous: number | undefined) =>
    previous
      ? { ratio: (current - previous) / previous, period: info.short === "Custom" ? "period" : info.label.replace("Last ", "") }
      : null
  const peakHour = series?.hourOfDay.reduce(
    (best, hour) => (hour.average > best.average ? hour : best),
    { hour: 0, average: 0 }
  )

  return (
    <Page>
      <PageHeader title="Dashboard" description={`Traffic across your network · ${rangePhrase(range)}`} />

      <StatGroup>
        <StatCard
          label="Downloaded"
          seriesColor="var(--chart-1)"
          loading={loadingSeries}
          value={series ? formatBytes(series.totals.download) : "—"}
          delta={series && delta(series.totals.download, series.previous?.download)}
          footer={series && `Avg ${formatBitrate(series.totals.download, series.coveredSeconds)}`}
        />
        <StatCard
          label="Uploaded"
          seriesColor="var(--chart-2)"
          loading={loadingSeries}
          value={series ? formatBytes(series.totals.upload) : "—"}
          delta={series && delta(series.totals.upload, series.previous?.upload)}
          footer={series && `Avg ${formatBitrate(series.totals.upload, series.coveredSeconds)}`}
        />
        <StatCard
          label={series?.granularity === "minute" ? "Busiest minute" : "Busiest hour"}
          icon={GaugeIcon}
          loading={loadingSeries}
          value={series?.peak ? formatBytes(series.peak.total) : "—"}
          footer={series?.peak ? formatDayTime(new Date(series.peak.time)) : "No traffic yet"}
        />
        <StatCard
          label="Active clients"
          icon={MonitorSmartphoneIcon}
          loading={stats.isPending}
          value={stats.data ? formatNumber(stats.data.TotalClients) : "—"}
          footer={
            [
              addressCount !== undefined && `${formatNumber(addressCount)} addresses`,
              stats.data?.TotalPackets && `${formatCompact(stats.data.TotalPackets)} packets`,
            ]
              .filter(Boolean)
              .join(" · ") || "None in this period"
          }
        />
      </StatGroup>

      <ChartCard
        to="/traffic"
        title="Traffic"
        description={
          series
            ? `${granularityLabel(series.granularity)} download and upload · drag across to zoom in`
            : "Download and upload over time"
        }
        legend={series?.hasData}
        table={
          series?.hasData && (
            <TrafficTable buckets={series.buckets} granularity={series.granularity} />
          )
        }
      >
        {traffic.isError ? (
          <ErrorState error={traffic.error} onRetry={() => void traffic.refetch()} />
        ) : !series ? (
          <Skeleton className="h-64 w-full sm:h-72" />
        ) : series.hasData ? (
          <TrafficChart
            buckets={series.buckets}
            granularity={series.granularity}
            spansDays={series.spansDays}
            onZoom={zoom}
          />
        ) : (
          <EmptyChart
            icon={<ActivityIcon />}
            title="No traffic in this period"
            description="netmon records flows as they close. Try a longer range."
            className="h-64 sm:h-72"
          />
        )}
      </ChartCard>

      <div className="grid grid-cols-1 gap-4 @3xl/main:grid-cols-2 @4xl/main:grid-cols-3">
        <ChartCard
          to="/clients"
          title="Top clients"
          description="By total traffic"
          legend={topDevices.length > 0}
          table={topDevices.length > 0 && <RankedTable rows={topDevices} labelHeader="Client" />}
        >
          {devices.isError ? (
            <ErrorState error={devices.error} onRetry={() => void devices.refetch()} />
          ) : devices.isPending ? (
            <Skeleton className="h-80 w-full" />
          ) : topDevices.length > 0 ? (
            <RankedBarChart
              rows={topDevices}
              linkFor={(row) => ({ to: "/clients/$clientId", params: { clientId: row.key } })}
            />
          ) : (
            <EmptyChart icon={<MonitorSmartphoneIcon />} title="No clients active in this period" />
          )}
        </ChartCard>

        <AppTrafficCard to="/apps" />

        {/* Two short cards, which together are about as tall as the lists beside them. */}
        <div className="flex flex-col gap-4 @3xl/main:col-span-2 @3xl/main:flex-row @4xl/main:col-span-1 @4xl/main:flex-col">
          <ChartCard
            className="min-w-0 flex-1"
            to="/hours"
            title="Busiest hours"
            description={
              peakHour && peakHour.average > 0
                ? `Average per hour of day · peaks around ${formatHourOfDay(peakHour.hour)}`
                : "Average traffic per hour of day"
            }
            table={series?.hasData && <HourOfDayTable data={series.hourOfDay} />}
          >
            {traffic.isError ? (
              <ErrorState error={traffic.error} />
            ) : !series ? (
              <Skeleton className="h-40 w-full" />
            ) : series.hasData ? (
              <HourOfDayChart data={series.hourOfDay} className={networks.list.length > 0 ? "h-40" : "h-72"} />
            ) : (
              <EmptyChart icon={<ActivityIcon />} title="No traffic in this period" />
            )}
          </ChartCard>
          {networks.list.length > 0 && <NetworkTrafficCard className="min-w-0 @3xl/main:flex-1 @4xl/main:flex-none" />}
        </div>
      </div>
    </Page>
  )
}
