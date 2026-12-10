<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  Dialog,
  IconComputer,
  IconDeleteBin,
  IconEye,
  IconEyeOff,
  IconForbidLine,
  IconPhone,
  IconRefreshLine,
  IconSearch,
  IconTablet,
  IconToolsFill,
  Toast,
  VButton,
  VCard,
  VEmpty,
  VLoading,
  VPageHeader,
  VSpace,
  VTag,
} from '@halo-dev/components'
import { type BlockedIpItem, type RecordItem, type StatsResponse, api, formatTime } from '@/api'

const route = useRoute()
const activeTab = ref<'records' | 'blocked'>('records')

const items = ref<RecordItem[]>([])
const total = ref(0)
const page = ref(1)
const size = 20
const keyword = ref(typeof route.query.keyword === 'string' ? route.query.keyword : '')
const hideBots = ref(false)
const days = ref(3)
const loading = ref(false)
const stats = ref<StatsResponse | null>(null)

const dashboardEnabled = ref<boolean | null>(null)
const dashboardLoading = ref(false)

const blockedList = ref<BlockedIpItem[]>([])
const blockedLoading = ref(false)
const manualIp = ref('')
const manualReason = ref('')
const blockingManual = ref(false)

const dayTabs = [
  { label: '近 3 天', value: 3 },
  { label: '今日', value: 1 },
  { label: '近 7 天', value: 7 },
  { label: '全部记录', value: 0 },
]

const maxPage = computed(() => Math.max(1, Math.ceil(total.value / size)))

async function fetchAll() {
  loading.value = true
  try {
    const [recRes, statRes] = await Promise.all([
      api.records({
        page: page.value,
        size,
        keyword: keyword.value.trim(),
        hideBots: hideBots.value,
        days: days.value,
      }),
      api.stats(hideBots.value),
    ])
    items.value = recRes.data.items
    total.value = recRes.data.total
    stats.value = statRes.data
  } catch (e) {
    console.error(e)
    Toast.error('加载访客记录失败')
  } finally {
    loading.value = false
  }
}

async function fetchBlocked() {
  blockedLoading.value = true
  try {
    const [listRes, statRes] = await Promise.all([
      api.blockedIps(),
      api.stats(hideBots.value),
    ])
    blockedList.value = listRes.data
    stats.value = statRes.data
  } catch (e) {
    console.error(e)
    Toast.error('加载黑名单失败')
  } finally {
    blockedLoading.value = false
  }
}

async function fetchDashboardVisibility() {
  try {
    const { data } = await api.dashboardVisibility()
    dashboardEnabled.value = data.enabled
  } catch (e) {
    console.error(e)
  }
}

async function toggleDashboardVisibility() {
  if (dashboardEnabled.value === null) return
  const next = !dashboardEnabled.value
  dashboardLoading.value = true
  try {
    const { data } = await api.setDashboardVisibility(next)
    dashboardEnabled.value = data.enabled
    Toast.success(data.enabled ? '已开启仪表盘展示，进入「仪表盘」即可查看' : '已关闭仪表盘展示')
  } catch (e: any) {
    Toast.error(e?.response?.data?.detail || '切换仪表盘展示失败')
  } finally {
    dashboardLoading.value = false
  }
}

function switchTab(tab: 'records' | 'blocked') {
  activeTab.value = tab
  if (tab === 'records') {
    fetchAll()
  } else {
    fetchBlocked()
  }
}

function selectDays(val: number) {
  days.value = val
  page.value = 1
  fetchAll()
}

function toggleBots() {
  hideBots.value = !hideBots.value
  page.value = 1
  fetchAll()
}

function onSearch() {
  page.value = 1
  fetchAll()
}

function filterByVisitorId(vid: string) {
  keyword.value = vid
  page.value = 1
  activeTab.value = 'records'
  fetchAll()
}

function clearSearch() {
  keyword.value = ''
  page.value = 1
  fetchAll()
}

function changePage(next: number) {
  if (next < 1 || next > maxPage.value) return
  page.value = next
  fetchAll()
}

function blockFromRecord(item: RecordItem) {
  Dialog.warning({
    title: '拉黑 IP',
    description: `确定拉黑 IP ${item.ip}（${item.city || '未知'}）吗？拉黑后该 IP 将立即无法访问网站。`,
    confirmType: 'danger',
    onConfirm: async () => {
      try {
        await api.blockIp({
          ip: item.ip,
          reason: '访客记录手动拉黑',
          city: item.city,
          deviceModel: item.deviceModel,
        })
        Toast.success(`已拉黑 ${item.ip}`)
        await fetchAll()
      } catch (e: any) {
        Toast.error(e?.response?.data?.detail || e?.response?.data?.message || '拉黑失败')
      }
    },
  })
}

function unblockIp(ip: string) {
  Dialog.warning({
    title: '解除拉黑',
    description: `确定将 IP ${ip} 移出黑名单并恢复访问吗？`,
    confirmType: 'primary',
    onConfirm: async () => {
      try {
        await api.unblockIp(ip)
        Toast.success(`已解封 ${ip}`)
        if (activeTab.value === 'records') {
          await fetchAll()
        } else {
          await fetchBlocked()
        }
      } catch (e: any) {
        Toast.error(e?.response?.data?.detail || '解封失败')
      }
    },
  })
}

async function addManualBlock() {
  const ip = manualIp.value.trim()
  if (!ip) {
    Toast.warning('请输入要拉黑的 IP 地址')
    return
  }
  blockingManual.value = true
  try {
    await api.blockIp({
      ip,
      reason: manualReason.value.trim() || '手动拉黑',
    })
    manualIp.value = ''
    manualReason.value = ''
    Toast.success(`已拉黑 ${ip}`)
    await fetchBlocked()
  } catch (e: any) {
    Toast.error(e?.response?.data?.detail || e?.response?.data?.message || '拉黑失败')
  } finally {
    blockingManual.value = false
  }
}

function removeOne(item: RecordItem) {
  Dialog.warning({
    title: '删除访客记录',
    description: `确定删除 ${item.ip}（${formatTime(item.visitedAt)}）这条记录吗？`,
    confirmType: 'danger',
    onConfirm: async () => {
      try {
        await api.deleteRecord(item.name)
        Toast.success('已删除')
        await fetchAll()
      } catch (e) {
        Toast.error('删除失败')
      }
    },
  })
}

function clearAll() {
  Dialog.warning({
    title: '清空全部访客记录',
    description: '此操作将删除所有历史访客记录（不影响黑名单），且无法恢复，确定继续吗？',
    confirmType: 'danger',
    onConfirm: async () => {
      try {
        const { data } = await api.clearAll()
        Toast.success(`已清空 ${data.deletedCount} 条记录`)
        page.value = 1
        await fetchAll()
      } catch (e) {
        Toast.error('清空失败')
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
  () => route.query.keyword,
  (val) => {
    const kw = typeof val === 'string' ? val : ''
    if (kw !== keyword.value) {
      keyword.value = kw
      page.value = 1
      fetchAll()
    }
  },
)

onMounted(() => {
  fetchAll()
  fetchBlocked()
  fetchDashboardVisibility()
})
</script>

<template>
  <VPageHeader title="访客记录">
    <template #icon>
      <IconEye class="vl-header-icon" />
    </template>
    <template #actions>
      <VSpace>
        <VButton
          v-if="dashboardEnabled !== null"
          :type="dashboardEnabled ? 'secondary' : 'default'"
          :loading="dashboardLoading"
          @click="toggleDashboardVisibility"
        >
          <template #icon>
            <IconEye v-if="dashboardEnabled" />
            <IconEyeOff v-else />
          </template>
          {{ dashboardEnabled ? '仪表盘展示：已开启' : '仪表盘展示：已关闭' }}
        </VButton>
        <VButton v-if="activeTab === 'records'" @click="toggleBots">
          {{ hideBots ? '已隐藏爬虫' : '显示全部（含爬虫）' }}
        </VButton>
        <VButton :loading="loading || blockedLoading" @click="activeTab === 'records' ? fetchAll() : fetchBlocked()">
          <template #icon>
            <IconRefreshLine />
          </template>
          刷新
        </VButton>
        <VButton v-if="activeTab === 'records'" type="danger" @click="clearAll">
          <template #icon>
            <IconDeleteBin />
          </template>
          清空记录
        </VButton>
      </VSpace>
    </template>
  </VPageHeader>

  <div class="vl-page">
    <!-- 主 Tab 切换 -->
    <div class="vl-main-tabs">
      <button
        type="button"
        class="vl-main-tab"
        :class="{ active: activeTab === 'records' }"
        @click="switchTab('records')"
      >
        访问记录
      </button>
      <button
        type="button"
        class="vl-main-tab"
        :class="{ active: activeTab === 'blocked' }"
        @click="switchTab('blocked')"
      >
        <IconForbidLine class="vl-tab-icon" />
        <span>IP 黑名单 ({{ stats?.blockedIpCount ?? blockedList.length }})</span>
      </button>
    </div>

    <!-- KPI 卡片 -->
    <div v-if="stats" class="vl-kpi-grid">
      <div class="vl-kpi-card">
        <div class="vl-kpi-label">近 3 天独立 IP</div>
        <div class="vl-kpi-value">{{ stats.last3DaysUniqueIps }}</div>
        <div class="vl-kpi-sub">近 3 天访问 {{ stats.last3DaysVisits }} 次</div>
      </div>
      <div class="vl-kpi-card">
        <div class="vl-kpi-label">今日独立 IP</div>
        <div class="vl-kpi-value">{{ stats.todayUniqueIps }}</div>
        <div class="vl-kpi-sub">今日访问 {{ stats.todayVisits }} 次 · 识别访客设备 {{ stats.uniqueVisitors }} 台</div>
      </div>
      <div class="vl-kpi-card">
        <div class="vl-kpi-label">黑名单 IP 数</div>
        <div class="vl-kpi-value vl-kpi-danger">{{ stats.blockedIpCount }}</div>
        <div class="vl-kpi-sub">累计独立 IP {{ stats.uniqueIps }} / 共 {{ stats.totalVisits }} 次</div>
      </div>
      <div class="vl-kpi-card">
        <div class="vl-kpi-label">热门城市 / 设备</div>
        <div class="vl-kpi-tags">
          <span v-for="c in stats.topCities.slice(0, 3)" :key="c.name" class="vl-mini-pill">
            {{ c.name }} ({{ c.count }})
          </span>
        </div>
        <div class="vl-kpi-tags" style="margin-top: 6px;">
          <span v-for="d in stats.topDevices.slice(0, 3)" :key="d.name" class="vl-mini-pill vl-mini-pill-gray">
            {{ d.name }} ({{ d.count }})
          </span>
        </div>
      </div>
    </div>

    <!-- Tab 1: 访问记录 -->
    <VCard v-if="activeTab === 'records'" :body-class="['!p-0']">
      <template #header>
        <div class="vl-toolbar">
          <div class="vl-day-tabs">
            <button
              v-for="tab in dayTabs"
              :key="tab.value"
              type="button"
              class="vl-day-tab"
              :class="{ active: days === tab.value }"
              @click="selectDays(tab.value)"
            >
              {{ tab.label }}
            </button>
          </div>
          <form class="vl-search-box" @submit.prevent="onSearch">
            <IconSearch class="vl-search-icon" />
            <input
              v-model="keyword"
              type="text"
              class="vl-search-input"
              placeholder="搜索 IP / 访客 ID / 城市 / 设备 / 路径..."
            />
            <VButton size="sm" @click="onSearch">搜索</VButton>
            <VButton v-if="keyword" size="sm" @click="clearSearch">重置</VButton>
          </form>
        </div>
      </template>

      <div v-if="loading && items.length === 0" class="vl-loading">
        <VLoading />
      </div>
      <div v-else-if="items.length === 0" class="vl-empty">
        <VEmpty title="暂无匹配的访客记录" message="尝试切换时间范围或清空搜索关键词" />
      </div>
      <div v-else class="vl-table-wrap">
        <table class="vl-table">
          <thead>
            <tr>
              <th>IP 地址</th>
              <th>访客 ID</th>
              <th>访问时间</th>
              <th>城市</th>
              <th>设备型号</th>
              <th>系统 / 浏览器</th>
              <th>访问路径</th>
              <th>来源</th>
              <th style="width: 132px; text-align: right;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in items" :key="item.name">
              <td>
                <div class="vl-ip-row">
                  <span class="vl-ip">{{ item.ip }}</span>
                  <VTag v-if="item.blocked" theme="danger">已拉黑</VTag>
                </div>
                <div v-if="item.isp" class="vl-sub">{{ item.isp }}</div>
              </td>
              <td>
                <button
                  v-if="item.visitorId"
                  type="button"
                  class="vl-vid-pill"
                  :title="`点击筛选同一访客设备 (${item.visitorId}) 的所有 IP 记录`"
                  @click="filterByVisitorId(item.visitorId)"
                >
                  {{ item.visitorId }}
                </button>
                <span v-else class="vl-sub">-</span>
              </td>
              <td class="vl-time">{{ formatTime(item.visitedAt) }}</td>
              <td>{{ item.city || '未知' }}</td>
              <td>
                <div class="vl-device" :title="item.userAgent">
                  <IconToolsFill v-if="deviceKind(item) === 'bot'" class="vl-dev-icon vl-dev-bot" />
                  <IconPhone v-else-if="deviceKind(item) === 'phone'" class="vl-dev-icon vl-dev-phone" />
                  <IconTablet v-else-if="deviceKind(item) === 'tablet'" class="vl-dev-icon vl-dev-phone" />
                  <IconComputer v-else class="vl-dev-icon vl-dev-pc" />
                  <span>{{ item.deviceModel || '未知设备' }}</span>
                  <VTag v-if="item.bot" theme="default">爬虫</VTag>
                </div>
              </td>
              <td>
                <div class="vl-os">{{ [item.os, item.browser].filter(Boolean).join(' · ') || '-' }}</div>
                <div v-if="item.screen" class="vl-sub">屏幕 {{ item.screen }}</div>
              </td>
              <td>
                <span class="vl-path" :title="item.path">{{ item.path || '/' }}</span>
              </td>
              <td>
                <VTag :theme="item.source === 'LIVE' ? 'primary' : 'default'">
                  {{ item.source === 'LIVE' ? '实时' : '日志导入' }}
                </VTag>
              </td>
              <td style="text-align: right; white-space: nowrap;">
                <VSpace>
                  <VButton
                    v-if="!item.blocked"
                    size="xs"
                    type="danger"
                    @click="blockFromRecord(item)"
                  >
                    拉黑
                  </VButton>
                  <VButton
                    v-else
                    size="xs"
                    @click="unblockIp(item.ip)"
                  >
                    解封
                  </VButton>
                  <VButton size="xs" @click="removeOne(item)">删除</VButton>
                </VSpace>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <template v-if="total > 0" #footer>
        <div class="vl-pagination">
          <span class="vl-page-meta">共 {{ total }} 条记录 · 第 {{ page }} / {{ maxPage }} 页</span>
          <VSpace>
            <VButton size="sm" :disabled="page <= 1" @click="changePage(page - 1)">上一页</VButton>
            <VButton size="sm" :disabled="page >= maxPage" @click="changePage(page + 1)">下一页</VButton>
          </VSpace>
        </div>
      </template>
    </VCard>

    <!-- Tab 2: IP 黑名单 -->
    <VCard v-else :body-class="['!p-0']">
      <template #header>
        <form class="vl-block-form" @submit.prevent="addManualBlock">
          <input
            v-model="manualIp"
            type="text"
            class="vl-search-input"
            placeholder="输入要拉黑的 IP（如 1.2.3.4）"
          />
          <input
            v-model="manualReason"
            type="text"
            class="vl-search-input"
            placeholder="拉黑原因（可选，默认：手动拉黑）"
          />
          <VButton type="danger" :loading="blockingManual" @click="addManualBlock">
            <template #icon>
              <IconForbidLine />
            </template>
            拉黑 IP
          </VButton>
        </form>
      </template>

      <div v-if="blockedLoading && blockedList.length === 0" class="vl-loading">
        <VLoading />
      </div>
      <div v-else-if="blockedList.length === 0" class="vl-empty">
        <VEmpty title="黑名单为空" message="在访客记录中点击「拉黑」或在上方手动输入 IP 即可立即生效" />
      </div>
      <div v-else class="vl-table-wrap">
        <table class="vl-table">
          <thead>
            <tr>
              <th>IP 地址</th>
              <th>城市</th>
              <th>设备型号</th>
              <th>拉黑原因</th>
              <th>拉黑时间</th>
              <th style="width: 90px; text-align: right;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="b in blockedList" :key="b.name">
              <td>
                <span class="vl-ip">{{ b.ip }}</span>
              </td>
              <td>{{ b.city || '未知' }}</td>
              <td>{{ b.deviceModel || '-' }}</td>
              <td>{{ b.reason || '手动拉黑' }}</td>
              <td class="vl-time">{{ formatTime(b.blockedAt) }}</td>
              <td style="text-align: right;">
                <VButton size="xs" @click="unblockIp(b.ip)">解封</VButton>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </VCard>
  </div>
</template>

<style scoped>
.vl-header-icon {
  margin-right: 8px;
  color: #4f46e5;
}
.vl-page {
  margin: 16px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.vl-main-tabs {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  background: #ffffff;
  border: 1px solid #e5e7eb;
  padding: 4px;
  border-radius: 8px;
  align-self: flex-start;
}
.vl-main-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: none;
  background: transparent;
  padding: 6px 14px;
  border-radius: 6px;
  font-size: 13.5px;
  color: #4b5563;
  cursor: pointer;
}
.vl-main-tab.active {
  background: #4f46e5;
  color: #ffffff;
  font-weight: 500;
}
.vl-tab-icon {
  width: 14px;
  height: 14px;
}
.vl-kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 12px;
}
.vl-kpi-card {
  background: #ffffff;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  padding: 14px 16px;
}
.vl-kpi-label {
  font-size: 12px;
  color: #6b7280;
}
.vl-kpi-value {
  font-size: 24px;
  font-weight: 600;
  color: #111827;
  margin: 4px 0;
  font-variant-numeric: tabular-nums;
}
.vl-kpi-danger {
  color: #dc2626;
}
.vl-kpi-sub {
  font-size: 12px;
  color: #6b7280;
}
.vl-kpi-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.vl-mini-pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 9999px;
  background: #eef2ff;
  color: #3730a3;
  font-size: 11.5px;
}
.vl-mini-pill-gray {
  background: #f3f4f6;
  color: #374151;
}
.vl-toolbar,
.vl-block-form {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.vl-block-form {
  justify-content: flex-start;
}
.vl-day-tabs {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  background: #f3f4f6;
  padding: 3px;
  border-radius: 8px;
}
.vl-day-tab {
  border: none;
  background: transparent;
  padding: 5px 12px;
  border-radius: 6px;
  font-size: 13px;
  color: #4b5563;
  cursor: pointer;
}
.vl-day-tab.active {
  background: #ffffff;
  color: #111827;
  font-weight: 500;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.06);
}
.vl-search-box {
  display: flex;
  align-items: center;
  gap: 8px;
}
.vl-search-icon {
  color: #9ca3af;
  width: 16px;
  height: 16px;
}
.vl-search-input {
  width: 240px;
  height: 32px;
  padding: 0 10px;
  border: 1px solid #d1d5db;
  border-radius: 6px;
  font-size: 13px;
  outline: none;
}
.vl-search-input:focus {
  border-color: #4f46e5;
}
.vl-loading,
.vl-empty {
  padding: 40px 16px;
  display: flex;
  justify-content: center;
}
.vl-table-wrap {
  overflow-x: auto;
}
.vl-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
  text-align: left;
}
.vl-table thead th {
  background: #f9fafb;
  color: #6b7280;
  font-weight: 500;
  padding: 10px 14px;
  border-bottom: 1px solid #e5e7eb;
  white-space: nowrap;
}
.vl-table tbody td {
  padding: 10px 14px;
  border-bottom: 1px solid #f3f4f6;
  vertical-align: middle;
  color: #1f2937;
}
.vl-table tbody tr:hover {
  background: #f9fafb;
}
.vl-ip-row {
  display: inline-flex;
  align-items: center;
  gap: 6px;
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
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
}
.vl-vid-pill:hover {
  background: #e0e7ff;
}
.vl-sub {
  font-size: 11.5px;
  color: #6b7280;
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.vl-time {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.vl-device {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 500;
  white-space: nowrap;
}
.vl-dev-icon {
  width: 15px;
  height: 15px;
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
.vl-os {
  color: #4b5563;
  white-space: nowrap;
}
.vl-path {
  display: inline-block;
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  color: #4b5563;
}
.vl-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 0;
}
.vl-page-meta {
  font-size: 12.5px;
  color: #6b7280;
}
</style>
