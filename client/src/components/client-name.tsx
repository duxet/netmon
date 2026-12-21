import { useQuery } from "@tanstack/react-query"

import { useRange } from "@/hooks/use-range"
import { deviceLabel, findDevice, isMacAddress } from "@/lib/network"
import { devicesQuery } from "@/lib/queries"

/** What a client is called, for the breadcrumb; an address of a remote host stays as it is. */
export function ClientName({ id }: { id: string }) {
  const { data: devices } = useQuery(devicesQuery(useRange()))
  const device = devices && findDevice(devices, id)
  if (device) return deviceLabel(device)
  return <span className={isMacAddress(id) ? "font-mono" : undefined}>{id}</span>
}
