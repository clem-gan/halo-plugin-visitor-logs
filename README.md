# Halo 访客记录插件（`visitor-logs`）

适用于 **Halo 2.27+** 的轻量级网站访客记录与黑名单管理插件，支持在 Halo 后台仪表盘（Dashboard）直接查看近期访客，并提供完整的访客记录检索、浏览器访客 ID 关联、真实机型识别，以及**一键拉黑/解封 IP 与设备（访客 ID）**功能。

## 主要功能

- **自动记录网站访客**：通过 `AdditionalWebFilter` 拦截公开页面 `GET` 请求（自动排除后台、API 与静态资源），记录：
  - **访客 IP**（自动读取 `X-Real-IP` / `X-Forwarded-For`）与运营商信息
  - **访问时间**（`Asia/Shanghai`）
  - **所属城市**（通过 `ip-api.com` 解析并持久化到本地缓存，自动过滤内网 IP）
  - **设备型号、系统、浏览器与屏幕分辨率**：
    - 结合 `User-Agent` 与 **User-Agent Client Hints**（后端自动下发 `Accept-CH` 响应头读取 `Sec-CH-UA-Model`、`Sec-CH-UA-Platform`、`Sec-CH-UA-Platform-Version`，并配合前端 `navigator.userAgentData.getHighEntropyValues` 补充），有效绕过 Chrome/Android UA 折叠（如 `Android 10; K`），精准识别真实手机型号（vivo / 小米 / Redmi / OPPO / 华为 / 荣耀 / 一加 / 三星等）并区分 **Windows 10** 与 **Windows 11**。
  - **浏览器级访客 ID（`v-xxxxxxxxxxxx`）**：
    - 通过 `TemplateHeadProcessor` 向站点页面注入轻量脚本 `/visitor-logs/beacon.js`（约 2.5KB，无第三方依赖），基于屏幕参数、时区、语言、硬件线程/内存、2D Canvas 与 WebGL 渲染器生成匿名访客 ID（持久化于 `localStorage` 与 `vl_vid` Cookie），通过 CSRF 安全的 `GET /visitor-logs/beacon` 补全（正常返回 `204`，命中设备黑名单返回 `403`）。
    - 点击任意访客 ID 即可筛选该设备在不同 IP 下的全部访问记录。
    - **隐私与局限说明**：浏览器访客 ID 并非硬件设备码或网卡 MAC 地址（Web 标准与现代浏览器禁止网页读取 MAC/IMEI/序列号），若访客切换不同浏览器、开启强反指纹隐私模式，指纹可能发生变化；建议面向公网开放时在站点隐私政策中予以说明。
  - **访问路径**，内置 60 秒同 IP + 同路径防刷去重。
- **仪表盘小部件（Dashboard Widget）与一键显隐开关**：
  - 在「仪表盘」展示近期访客 IP、访客 ID（支持随时显示/隐藏与已拉黑状态标记）、访问时间、城市、设备型号与访问路径，以及近 3 天独立 IP、今日独立 IP、近 3 天访问次数与已拉黑 IP / 设备数，支持直接一键 **拉黑IP / 解封IP** 与 **拉黑设备 / 解封设备**。
  - 支持在 **「工具 → 访客记录」右上角** 点击 **「仪表盘展示：已开启 / 已关闭」** 一键控制是否在仪表盘显示该小部件，也可直接在仪表盘小部件右上角点击 **「从仪表盘隐藏」**。
- **完整管理页面（左侧菜单「工具 → 访客记录」）**：
  - 支持按 **近 3 天 / 今日 / 近 7 天 / 全部记录** 筛选及关键词搜索（支持搜索 IP、访客 ID、城市、设备、屏幕分辨率、路径）
  - 支持单条删除、清空历史记录
  - 提供独立 **IP 黑名单** 与 **设备黑名单** 标签页，支持手动输入 IP 或访客 ID（`v-xxxxxxxxxxxx`）拉黑（带原因备注）与一键解封
- **IP 与设备双重黑名单实时拦截**：
  - **IP 黑名单**：被拉黑的 IP 访问站点任何路径将直接返回 `HTTP 403 Forbidden`（持久化在 Halo 数据库并在启动时加载到内存集合）。
  - **设备黑名单（双层拦截 + 联动封禁）**：
    1. **跨 IP 服务端直接拦截**：请求携带已被拉黑的 `vl_vid` Cookie 时，即使访客更换了新 IP，`VisitorLogWebFilter` 也会在服务端直接返回 `HTTP 403 Forbidden`。
    2. **清 Cookie 指纹重识别 + 自动关联封禁 IP**：即使被拉黑设备清除 Cookie/本地缓存后换新 IP 访问，`/visitor-logs/beacon.js` 会重新计算出相同的访客 ID 并在上报 `/visitor-logs/beacon` 时触发服务端封禁校验：返回 `403` 使前端立即切换为禁止访问页面，同时后端更新设备最近 IP 并自动将该新 IP 关联写入 **IP 黑名单**（原因记为 `关联拉黑设备 <visitorId>`），拦截后续全部请求。
  - **内置自保护**：禁止拉黑本地回环地址、当前管理员正在使用的 IP 与当前管理员浏览器正在使用的设备（`vl_vid`）。

## 安装使用

### 方式一：直接安装 Release JAR
1. 在 GitHub Releases 下载最新 `visitor-logs-1.2.0.jar`。
2. 登录 Halo 后台 → **插件 → 安装插件**，上传 JAR 并启用。
3. 进入 **工具 → 访客记录**，点击右上角 **「仪表盘展示：已关闭」** 即可一键启用仪表盘小部件（或进入 Halo **仪表盘 → 编辑** 手动添加 **「访客统计 / 网站访客记录」**）。

### 方式二：导入历史 Nginx 访问日志（可选）
如果你希望把启用插件前几天的历史访问 IP 一并导入 Halo（PostgreSQL 存储），可使用随附脚本：

```bash
python3 scripts/import_nginx_logs.py --days 3 --logs /var/log/nginx/access.log /var/log/nginx/access.log.1 /var/log/nginx/access.log.2.gz
```

脚本执行完毕后重启 Halo 使索引同步即可。

## 从源码构建

1. 构建前端 Console UI（需要 Node.js 20+ 与 pnpm/npm）：
   ```bash
   cd ui
   pnpm install
   pnpm build
   ```
2. 准备 Halo 2.27+ 的 compile-only 依赖 JAR 至 `.lib/`（从运行中的 `halo.jar` 的 `BOOT-INF/lib/` 提取 `api-*.jar`、`thymeleaf-*.jar`、Spring WebFlux、Jackson、Reactor 等依赖），然后执行：
   ```bash
   ./build.sh
   ```
   构建产物位于 `build/libs/visitor-logs-1.2.0.jar`。

## 更新日志

### v1.2.0
- 新增 **一键拉黑/解封设备（访客 ID）**：新增 `BlockedVisitor` 扩展与 `BlockedVisitorService`、`GET/POST/DELETE .../blocked-visitors` 接口及 RBAC 权限声明
- 实现 **双层设备拦截与 IP 联动**：携带已拉黑 `vl_vid` Cookie 访问时无论是否更换 IP 均由服务端直接返回 `403`；若清 Cookie 后访问，信标重识别同一浏览器指纹后会返回 `403` 并自动将该设备的新 IP 关联写入 IP 黑名单
- 仪表盘小部件与「工具 → 访客记录」页面新增 **拉黑设备 / 解封设备** 按钮与独立 **设备黑名单** 标签页，并内置当前管理员设备自保护防止误封

### v1.1.0
- 新增 **User-Agent Client Hints** 支持（`Accept-CH` + `Sec-CH-UA-*` 请求头 + 前端 `getHighEntropyValues` 信标补充），精准还原安卓手机真实型号并区分 Windows 10 / 11
- 新增 **浏览器访客 ID**（基于 Canvas/WebGL/屏幕/硬件特征生成，支持点击跨 IP 关联同一设备记录）及屏幕分辨率展示
- 新增 **仪表盘展示开关按钮**（支持在「工具 → 访客记录」页一键开启/关闭，或从仪表盘小部件一键隐藏）

### v1.0.0
- 初始版本：访客 IP / 时间 / 城市 / 设备型号采集、仪表盘小部件、完整管理页、一键拉黑 / 解封 IP 及历史 Nginx 日志导入脚本

## 许可证

[MIT](LICENSE)
