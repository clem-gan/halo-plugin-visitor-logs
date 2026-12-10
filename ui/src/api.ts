import { axiosInstance } from '@halo-dev/api-client'

export const BASE = '/apis/console.api.visitorlogs.clem.dev/v1alpha1'

export interface RecordItem {
  name: string
  ip: string
  visitedAt: string
  country: string
  region: string
  city: string
  isp: string
  deviceModel: string
  os: string
  browser: string
  path: string
  userAgent: string
  source: string
  bot: boolean
  blocked: boolean
  deviceBlocked: boolean
  visitorId: string | null
  screen: string | null
}

export interface RecordPage {
  items: RecordItem[]
  total: number
  page: number
  size: number
}

export interface NameCount {
  name: string
  count: number
}

export interface StatsResponse {
  totalVisits: number
  uniqueIps: number
  todayVisits: number
  todayUniqueIps: number
  last3DaysVisits: number
  last3DaysUniqueIps: number
  blockedIpCount: number
  blockedVisitorCount: number
  uniqueVisitors: number
  topCities: NameCount[]
  topDevices: NameCount[]
}

export interface BlockedIpItem {
  name: string
  ip: string
  reason: string
  city: string
  deviceModel: string
  blockedAt: string
}

export interface BlockedVisitorItem {
  name: string
  visitorId: string
  reason: string
  lastIp: string
  city: string
  deviceModel: string
  os: string
  browser: string
  screen: string
  blockedAt: string
}

export const api = {
  records: (params: {
    page: number
    size: number
    keyword?: string
    hideBots?: boolean
    days?: number
  }) => axiosInstance.get<RecordPage>(`${BASE}/records`, { params }),
  stats: (hideBots = false) =>
    axiosInstance.get<StatsResponse>(`${BASE}/stats`, { params: { hideBots } }),
  deleteRecord: (name: string) =>
    axiosInstance.delete(`${BASE}/records/${encodeURIComponent(name)}`),
  clearAll: () => axiosInstance.delete<{ deletedCount: number }>(`${BASE}/records`),
  blockedIps: () => axiosInstance.get<BlockedIpItem[]>(`${BASE}/blocked-ips`),
  blockIp: (payload: { ip: string; reason?: string; city?: string; deviceModel?: string }) =>
    axiosInstance.post<BlockedIpItem>(`${BASE}/blocked-ips`, payload),
  unblockIp: (ip: string) =>
    axiosInstance.delete(`${BASE}/blocked-ips/${encodeURIComponent(ip)}`),
  blockedVisitors: () => axiosInstance.get<BlockedVisitorItem[]>(`${BASE}/blocked-visitors`),
  blockVisitor: (payload: {
    visitorId: string
    reason?: string
    lastIp?: string
    city?: string
    deviceModel?: string
    os?: string
    browser?: string
    screen?: string | null
  }) => axiosInstance.post<BlockedVisitorItem>(`${BASE}/blocked-visitors`, payload),
  unblockVisitor: (visitorId: string) =>
    axiosInstance.delete(`${BASE}/blocked-visitors/${encodeURIComponent(visitorId)}`),
  dashboardVisibility: () =>
    axiosInstance.get<{ enabled: boolean }>(`${BASE}/dashboard-visibility`),
  setDashboardVisibility: (enabled: boolean) =>
    axiosInstance.put<{ enabled: boolean }>(`${BASE}/dashboard-visibility`, { enabled }),
}

export function formatTime(value: string | null | undefined): string {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString('zh-CN', {
    timeZone: 'Asia/Shanghai',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  })
}
