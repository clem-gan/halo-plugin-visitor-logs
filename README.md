# Halo 访客记录插件（`visitor-logs`）

适用于 **Halo 2.27+** 的轻量级网站访客记录与 IP 黑名单管理插件，支持在 Halo 后台仪表盘（Dashboard）直接查看近期访客，并提供完整的访客记录检索与一键拉黑/解封功能。

## 主要功能

- **自动记录网站访客**：通过 `AdditionalWebFilter` 拦截公开页面 `GET` 请求（自动排除后台、API 与静态资源），记录：
  - **访客 IP**（自动读取 `X-Real-IP` / `X-Forwarded-For`）与运营商信息
  - **访问时间**（`Asia/Shanghai`）
  - **所属城市**（通过 `ip-api.com` 解析并持久化到本地缓存，自动过滤内网 IP）
  - **设备型号、系统与浏览器**（支持识别 iPhone / iPad / 华为 / 荣耀 / 小米 Redmi / vivo / OPPO / 一加 / 三星 / Windows / Mac / Linux 及常见搜索引擎爬虫）
  - **访问路径**，内置 60 秒同 IP + 同路径防刷去重
- **仪表盘小部件（Dashboard Widget）**：
  - 在「仪表盘」展示近期访客 IP、访问时间、城市、设备型号与访问路径
  - 展示近 3 天独立 IP、今日独立 IP、近 3 天访问次数与已拉黑 IP 数
  - 支持隐藏爬虫、刷新、调整显示条数与 **一键拉黑 / 解封 IP**
- **完整管理页面（左侧菜单「工具 → 访客记录」）**：
  - 支持按 **近 3 天 / 今日 / 近 7 天 / 全部记录** 筛选及关键词搜索
  - 支持单条删除、清空历史记录
  - 提供独立 **IP 黑名单** 标签页，支持手动输入 IP 拉黑（带原因备注）与一键解封
- **IP 黑名单实时拦截**：
  - 被拉黑的 IP 访问站点任何路径将直接返回 `HTTP 403 Forbidden`（黑名单持久化在 Halo 数据库并在启动时加载到内存集合）
  - 内置保护：禁止拉黑回环地址与当前管理员操作端正在使用的 IP

## 安装使用

### 方式一：直接安装 Release JAR
1. 在 GitHub Releases 下载 `visitor-logs-1.0.0.jar`。
2. 登录 Halo 后台 → **插件 → 安装插件**，上传 JAR 并启用。
3. 进入 Halo **仪表盘** → 点击右上角 **编辑** → 添加 **「访客统计 / 网站访客记录」** 小部件并保存；或直接从左侧菜单 **「工具 → 访客记录」** 进入完整页面。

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
2. 准备 Halo 2.27+ 的 compile-only 依赖 JAR 至 `.lib/`（可直接从运行中的 `halo.jar` 的 `BOOT-INF/lib/` 提取 `api-*.jar`、Spring WebFlux、Jackson、Reactor 等依赖），然后执行：
   ```bash
   ./build.sh
   ```
   构建产物位于 `build/libs/visitor-logs-1.0.0.jar`。

## 许可证

[MIT](LICENSE)
