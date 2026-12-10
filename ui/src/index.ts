import { definePlugin } from '@halo-dev/console-shared'
import { IconEye } from '@halo-dev/components'
import { markRaw } from 'vue'
import VisitorLogsView from './views/VisitorLogsView.vue'
import VisitorWidget from './widgets/VisitorWidget.vue'

export default definePlugin({
  components: {},
  routes: [
    {
      parentName: 'Root',
      route: {
        path: '/visitor-logs',
        name: 'VisitorLogs',
        component: VisitorLogsView,
        meta: {
          title: '访客记录',
          searchable: true,
          permissions: ['system:visitor-logs:manage'],
          menu: {
            name: '访客记录',
            group: '工具',
            icon: markRaw(IconEye),
            priority: 1,
          },
        },
      },
    },
  ],
  extensionPoints: {
    'console:dashboard:widgets:create': () => [
      {
        id: 'recent-visitors',
        component: markRaw(VisitorWidget),
        group: '访客统计',
        configFormKitSchema: [
          {
            $formkit: 'text',
            name: 'title',
            label: '标题',
            placeholder: '网站访客记录',
          },
          {
            $formkit: 'number',
            name: 'limit',
            label: '显示条数',
            value: 15,
          },
          {
            $formkit: 'checkbox',
            name: 'hideBots',
            label: '默认隐藏爬虫',
            value: false,
          },
          {
            $formkit: 'checkbox',
            name: 'showVisitorId',
            label: '显示访客 ID',
            value: true,
          },
        ],
        defaultConfig: {
          title: '网站访客记录',
          limit: 15,
          hideBots: false,
          showVisitorId: true,
        },
        defaultSize: {
          w: 12,
          h: 9,
          minW: 6,
          minH: 5,
          maxW: 12,
          maxH: 14,
        },
      },
    ],
  },
})
