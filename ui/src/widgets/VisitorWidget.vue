<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  Dialog,
  IconComputer,
  IconEye,
  IconPhone,
  IconRefreshLine,
  IconTablet,
  IconToolsFill,
  Toast,
  VButton,
  VCard,
  VEmpty,
  VLoading,
  VTag,
} from '@halo-dev/components'
import { type RecordItem, type StatsResponse, api, formatTime } from '@/api'

const props = withDefaults(
  defineProps<{
    config?: {
      title?: string
      limit?: number | string
      hideBots?: boolean
      showVisitorId?: boolean
    }
    previewMode?: boolean
    editMode?: boolean
  }>(),
  {
    config: () => ({ title: '网站访客记录', limit: 15, hideBots: false, showVisitorId: true }),
    previewMode: false,
    editMode: false,
  },
)

const router = useRouter()
const items = ref<RecordItem[]>([])
const stats = ref<StatsResponse | null>(null)
const loading = ref(false)
const localHideBots = ref(Boolean(props.config?.hideBots))
const localShowVisitorId = ref(props.config?.showVisitorId !== false)

const widgetTitle = computed(() => props.config?.title?.trim() || '网站访客记录')
const pageLimit = computed(() => {
  const n = Number(props.config?.limit)
  if (!Number.isFinite(n) || n <= 0) return 15
  return Math.min(100, Math.max(5, Math.round(n)))
})

async function fetchData() {
  if (props.previewMode) return
  loading.value = true
  try {
    const [recRes, statRes] = await Promise.all([
      api.records({
        page: 1,
        size: pageLimit.value,
        hideBots: localHideBots.value,
        days: 3,
      }),
      api.stats(localHideBots.value),
    ])
    items.value = recRes.data.items
    stats.value = statRes.data
  } catch (e) {
    console.error('Failed to fetch visitor widget data:', e)
  } finally {
    loading.value = false
  }
}

function toggleHideBots() {
  localHideBots.value = !localHideBots.value
  fetchData()
}

function toggleShowVisitorId() {
  localShowVisitorId.value = !localShowVisitorId.value
}

function openFullPage(keyword?: string) {
  if (props.editMode || props.previewMode) return
  if (keyword) {
    router.push({ path: '/visitor-logs', query: { keyword } })
  } else {
    router.push('/visitor-logs')
  }
}

function hideFromDashboard() {
  if (props.editMode || props.previewMode) return
  Dialog.warning({
    title: '从仪表盘隐藏访客记录',
    description: '隐藏后该小部件将从仪表盘移除，您随时可以在左侧菜单「工具 → 访客记录」右上角重新开启仪表盘展示。',
    confirmType: 'primary',
    onConfirm: async () => {
      try {
        await api.setDashboardVisibility(false)
        Toast.success('已从仪表盘隐藏，刷新页面生效；可在「工具 → 访客记录」中随时重新开启')
      } catch (e: any) {
        Toast.error(e?.response?.data?.detail || '操作失败')
      }
    },
  })
}

function confirmBlock(item: RecordItem) {
  if (props.editMode || props.previewMode) return
  Dialog.warning({
    title: '拉黑 IP',
    description: `确定拉黑 IP ${item.ip}（${item.city || '未知'}）吗？拉黑后该 IP 将立即无法访问网站。`,
    confirmType: 'danger',
    onConfirm: async () => {
      try {
        await api.blockIp({
          ip: item.ip,
          reason: '仪表盘手动拉黑',
          city: item.city,
          deviceModel: item.deviceModel,
        })
        Toast.success(`已拉黑 ${item.ip}`)
        await fetchData()
      } catch (e: any) {
        Toast.error(e?.response?.data?.detail || e?.response?.data?.message || '拉黑失败')
      }
    },
  })
}

function confirmUnblock(item: RecordItem) {
  if (props.editMode || props.previewMode) return
  Dialog.warning({
    title: '解除拉黑',
    description: `确定将 IP ${item.ip} 移出黑名单并恢复访问吗？`,
    confirmType: 'primary',
    onConfirm: async () => {
      try {
        await api.unblockIp(item.ip)
        Toast.success(`已解封 ${item.ip}`)
        await fetchData()
      } catch (e: any) {
        Toast.error(e?.response?.data?.detail || '解封失败')
      }
    },
  })
}

function confirmBlockDevice(item: RecordItem) {
  if (props.editMode || props.previewMode || !item.visitorId) return
  Dialog.warning({
    title: '拉黑设备',
    description: `确定拉黑设备 ${item.visitorId}（${item.deviceModel || '未知设备'}，IP ${item.ip}）吗？即使更换 IP 也会继续拦截。`,
    confirmType: 'danger',
    onConfirm: async () => {
      try {
        await api.blockVisitor({
          visitorId: item.visitorId!,
          reason: '仪表盘手动拉黑设备',
          lastIp: item.ip,
          city: item.city,
          deviceModel: item.deviceModel,
          os: item.os,
          browser: item.browser,
          screen: item.screen,
        })
        Toast.success(`已拉黑设备 ${item.visitorId}`)
        await fetchData()
      } catch (e: any) {
        Toast.error(e?.response?.data?.detail || e?.response?.data?.message || '拉黑设备失败')
      }
    },
  })
}

function confirmUnblockDevice(item: RecordItem) {
  if (props.editMode || props.previewMode || !item.visitorId) return
  Dialog.warning({
    title: '解封设备',
    description: `确定将设备 ${item.visitorId} 移出设备黑名单吗？（若之前曾关联自动拉黑过该设备的新 IP，请在「IP 黑名单」中按需一并解封）`,
    confirmType: 'primary',
    onConfirm: async () => {
      try {
        await api.unblockVisitor(item.visitorId!)
        Toast.success(`已解封设备 ${item.visitorId}`)
        await fetchData()
      } catch (e: any) {
        Toast.error(e?.response?.data?.detail || '解封设备失败')
      }
    },
  })
}

function deviceKind(item: RecordItem): 'bot' | 'phone' | 'tablet' | 'pc' {
  if (item.bot) return 'bot'
  const dev = (item.deviceModel || '').toLowerCase()
  const os = (item.os || '').toLowerCase()
  if (dev.includes('ipad') || os.includes('ipados')) return 'tablet'
  if (
    dev.includes('iphone') ||
    dev.includes('vivo') ||
    dev.includes('oppo') ||
    dev.includes('小米') ||
    dev.includes('redmi') ||
    dev.includes('华为') ||
    dev.includes('荣耀') ||
    dev.includes('一加') ||
    dev.includes('三星') ||
    dev.includes('realme') ||
    dev.includes('android') ||
    os.includes('ios') ||
    os.includes('android') ||
    os.includes('harmony')
  ) {
    return 'phone'
  }
  return 'pc'
}

watch(
  () => [props.config?.limit, props.config?.hideBots, props.config?.showVisitorId],
  ([, hideBots, showVisitorId]) => {
    localHideBots.value = Boolean(hideBots)
    localShowVisitorId.value = showVisitorId !== false
    fetchData()
  },
)

onMounted(fetchData)
</script>

<template>
  <VCard class="vl-widget-card" :body-class="['vl-widget-body']">
    <template #header>
      <div class="vl-widget-header">
        <div class="vl-widget-title-wrap">
          <IconEye class="vl-title-icon" />
          <span class="vl-widget-title">{{ widgetTitle }}</span>
          <span v-if="stats" class="vl-stat-pill">
            近 3 天 IP：<strong>{{ stats.last3DaysUniqueIps }}</strong>
          </span>
          <span v-if="stats" class="vl-stat-pill">
            今日 IP：<strong>{{ stats.todayUniqueIps }}</strong>
          </span>
          <span v-if="stats" class="vl-stat-pill vl-stat-pill-muted">
            近 3 天访问：<strong>{{ stats.last3DaysVisits }}</strong>
          </span>
          <span v-if="stats && stats.blockedIpCount > 0" class="vl-stat-pill vl-stat-pill-danger">
            已拉黑 IP：<strong>{{ stats.blockedIpCount }}</strong>
          </span>
          <span v-if="stats && stats.blockedVisitorCount > 0" class="vl-stat-pill vl-stat-pill-danger">
            已拉黑设备：<strong>{{ stats.blockedVisitorCount }}</strong>
          </span>
        </div>

        <div class="vl-widget-actions">
          <VButton size="xs" @click="toggleShowVisitorId">
            {{ localShowVisitorId ? '隐藏访客ID' : '显示访客ID' }}
          </VButton>
          <VButton size="xs" @click="toggleHideBots">
            {{ localHideBots ? '已隐藏爬虫' : '显示全部' }}
          </VButton>
          <VButton size="xs" :loading="loading" @click="fetchData">
            <template #icon>
              <IconRefreshLine />
            </template>
            刷新
          </VButton>
          <VButton v-if="!editMode && !previewMode" size="xs" @click="hideFromDashboard">
            从仪表盘隐藏
          </VButton>
          <VButton v-if="!editMode && !previewMode" size="xs" type="secondary" @click="openFullPage()">
            全部记录
          </VButton>
        </div>
      </div>
    </template>

    <div class="vl-widget-content">
      <div v-if="loading && items.length === 0" class="vl-center-state">
        <VLoading />
      </div>
      <div v-else-if="items.length === 0" class="vl-center-state">
        <VEmpty title="近 3 天暂无访客记录" message="网站收到公开页面访问后将自动记录在此处" />
      </div>
      <div v-else class="vl-table-scroll">
        <table class="vl-table">
          <thead>
            <tr>
              <th>IP 地址</th>
              <th v-if="localShowVisitorId">访客 ID</th>
              <th>访问时间</th>
              <th>城市</th>
              <th>设备型号</th>
              <th>访问页面</th>
              <th style="width: 138px; text-align: right;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in items" :key="item.name">
              <td>
                <div class="vl-ip-row">
                  <span class="vl-ip" :title="item.isp ? `运营商: ${item.isp}` : item.ip">
                    {{ item.ip }}
                  </span>
                  <VTag v-if="item.blocked" theme="danger">已拉黑</VTag>
                </div>
                <div v-if="item.isp" class="vl-sub">{{ item.isp }}</div>
              </td>
              <td v-if="localShowVisitorId">
                <div v-if="item.visitorId" class="vl-vid-row">
                  <button
                    type="button"
                    class="vl-vid-pill"
                    :title="`点击查看访客 ${item.visitorId} 的全部访问记录`"
                    @click="openFullPage(item.visitorId)"
                  >
                    {{ item.visitorId }}
                  </button>
                  <VTag v-if="item.deviceBlocked" theme="danger">已拉黑</VTag>
                </div>
                <span v-else class="vl-sub">-</span>
              </td>
              <td class="vl-time">{{ formatTime(item.visitedAt) }}</td>
              <td>
                <span class="vl-city">{{ item.city || '未知' }}</span>
              </td>
              <td>
                <div class="vl-device" :title="item.userAgent">
                  <IconToolsFill v-if="deviceKind(item) === 'bot'" class="vl-dev-icon vl-dev-bot" />
                  <IconPhone v-else-if="deviceKind(item) === 'phone'" class="vl-dev-icon vl-dev-phone" />
                  <IconTablet v-else-if="deviceKind(item) === 'tablet'" class="vl-dev-icon vl-dev-phone" />
                  <IconComputer v-else class="vl-dev-icon vl-dev-pc" />
                  <span>{{ item.deviceModel || '未知设备' }}</span>
                  <VTag v-if="item.bot" theme="default" class="vl-bot-tag">爬虫</VTag>
                </div>
                <div class="vl-sub">
                  {{ [item.os, item.browser, item.screen].filter(Boolean).join(' · ') }}
                </div>
              </td>
              <td>
                <span class="vl-path" :title="item.path">{{ item.path || '/' }}</span>
              </td>
              <td style="text-align: right; white-space: nowrap;">
                <div class="vl-action-btns">
                  <VButton
                    v-if="!item.blocked"
                    size="xs"
                    type="danger"
                    @click="confirmBlock(item)"
                  >
                    拉黑IP
                  </VButton>
                  <VButton
                    v-else
                    size="xs"
                    @click="confirmUnblock(item)"
                  >
                    解封IP
                  </VButton>
                  <VButton
                    v-if="item.visitorId && !item.deviceBlocked"
                    size="xs"
                    type="danger"
                    @click="confirmBlockDevice(item)"
                  >
                    拉黑设备
                  </VButton>
                  <VButton
                    v-else-if="item.visitorId && item.deviceBlocked"
                    size="xs"
                    @click="confirmUnblockDevice(item)"
                  >
                    解封设备
                  </VButton>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </VCard>
</template>

<style scoped>
.vl-widget-card {
  height: 100%;
  display: flex;
  flex-direction: column;
}
:deep(.vl-widget-body) {
  padding: 0 !important;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.vl-widget-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}
.vl-widget-title-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.vl-title-icon {
  width: 16px;
  height: 16px;
  color: #4f46e5;
}
.vl-widget-title {
  font-size: 14px;
  font-weight: 600;
  color: #111827;
}
.vl-stat-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 9999px;
  background: #eef2ff;
  color: #3730a3;
  font-size: 12px;
  line-height: 1.4;
}
.vl-stat-pill-muted {
  background: #f3f4f6;
  color: #4b5563;
}
.vl-stat-pill-danger {
  background: #fef2f2;
  color: #b91c1c;
}
.vl-widget-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.vl-widget-content {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.vl-center-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}
.vl-table-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
}
.vl-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12.5px;
  text-align: left;
}
.vl-table thead th {
  position: sticky;
  top: 0;
  z-index: 1;
  background: #f9fafb;
  color: #6b7280;
  font-weight: 500;
  padding: 8px 12px;
  border-bottom: 1px solid #e5e7eb;
  white-space: nowrap;
}
.vl-table tbody td {
  padding: 8px 12px;
  border-bottom: 1px solid #f3f4f6;
  vertical-align: middle;
  color: #1f2937;
}
.vl-table tbody tr:hover {
  background: #f9fafb;
}
.vl-ip-row,
.vl-vid-row {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.vl-action-btns {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
}
.vl-ip {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-weight: 500;
  color: #111827;
  white-space: nowrap;
}
.vl-vid-pill {
  display: inline-block;
  padding: 2px 7px;
  border-radius: 6px;
  border: 1px solid #e0e7ff;
  background: #eef2ff;
  color: #3730a3;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11.5px;
  cursor: pointer;
  white-space: nowrap;
}
.vl-vid-pill:hover {
  background: #e0e7ff;
}
.vl-time {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  color: #374151;
}
.vl-city {
  white-space: nowrap;
  color: #111827;
}
.vl-device {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-weight: 500;
  white-space: nowrap;
}
.vl-dev-icon {
  width: 14px;
  height: 14px;
  flex: none;
}
.vl-dev-phone {
  color: #059669;
}
.vl-dev-pc {
  color: #2563eb;
}
.vl-dev-bot {
  color: #9ca3af;
}
.vl-bot-tag {
  margin-left: 2px;
}
.vl-sub {
  font-size: 11px;
  color: #6b7280;
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.vl-path {
  display: inline-block;
  max-width: 190px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  color: #4b5563;
}
</style>
