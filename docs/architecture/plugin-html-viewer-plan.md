# 插件自带 HTML 页面应用内打开方案（DSHN）

## 1. 背景与现状

DSHN 目前采用全原生 Compose 界面，未内置 `WebView` 引擎（见 `PROJECT.md`）。当 DSH 插件自带 HTML 管理面板、可视化报表、交互式配置页或本地生成静态网页产物时，应用内缺乏渲染入口，无法直接打开并交互。

本方案旨在在不破坏 DSHN 原生体验、不削弱 `files/security/` 隔离边界的前提下，为插件 HTML 页面提供安全、轻量的应用内浏览能力。

## 2. 方案对比

| 方案 | 优点 | 缺点 | 结论 |
|---|---|---|---|
| **A. 外部浏览器（`FileProvider` / 本地 HTTP）** | 零 WebView 体积与安全维护成本 | 跳出 App、体验割裂；部分浏览器拒绝渲染 `content://` HTML 或阻断 ES Module/子资源 | 仅作兜底 |
| **B. Android Custom Tabs** | 共用系统浏览器内核与登录态、安全性好 | 仍需本地 HTTP 服务托管资源；无法自定义顶部返回/权限提示与受控 JS 策略 | 适合**外部 HTTPS 页面**（OAuth/文档） |
| **C. 隔离进程 `WebView` 容器（推荐）** | 原生内嵌、可完整渲染本地/回环插件 HTML/CSS/JS/ES Module、无跳转割裂 | 需维护严格的资源拦截与权限沙箱 | **推荐用于插件 HTML 面板** |

**推荐组合策略**：
- **插件本地静态 HTML / `127.0.0.1` 面板** → 方案 **C**（隔离进程 `WebView`）；
- **外部 `https://` 文档/授权页** → 方案 **B**（Custom Tabs / 系统浏览器，不进入插件沙箱 `WebView`）。

## 3. 架构设计

### 3.1 独立进程隔离（防渲染崩溃拖垮主进程）
新增轻量路由/Activity：`PluginHtmlViewerActivity`（声明 `android:process=":webview"`，`android:exported="false"`）：
- WebView 渲染器崩溃或 OOM 只影响 `:webview` 进程，不会终止 `:app` 对话界面或 `:runtime` 容器进程；
- 与 `RuntimeService` / `SettingsStore` 不共享内存，天然无法直接读取内存态 Keystore 密钥。

### 3.2 插件面板发现契约（最小扩展 `dshn-session-bridge.mjs`）
1. 插件在自身 `package.json`（或 DSH 插件 manifest）中声明可选字段：
   ```json
   {
     "dshn": {
       "uiPanels": [
         {
           "id": "dashboard",
           "title": "面板",
           "entry": "ui/index.html",
           "allowNetwork": false
         }
       ]
     }
   }
   ```
2. `dshn-session-bridge.mjs` 增加只读 RPC `plugins.panels`：返回已启用插件的 `{ bundleName, panelId, title, entryRelPath, kind }`；同时兼容对话中用户/Agent 主动打开的容器内白名单目录（如 `/root/.dsh/...` 或 `/mnt/workspace/...` 下显式点击的 `.html` 产物）。
3. `PluginsScreen` 插件行在存在 `uiPanels` 时展示「打开面板」按钮；另注册应用内路由 `dshn://plugin-ui/<bundle>/<panelId>`。

### 3.3 静态资源加载（禁 `file://`，采用虚拟域名拦截）
绝不使用 `loadUrl("file://...")`，而是仿照 `WebViewAssetLoader` 在 `shouldInterceptRequest` 中挂载专属虚拟来源：
- 虚拟 Origin：`https://plugin-local.dshn.invalid/<bundle>/<panelId>/...`
- 宿主读取流程：
  1. 严格校验 `<bundle>` 与相对路径，规范化后禁止 `..`、符号链接逃逸和访问 `files/security/`；
  2. 根据扩展名返回正确 MIME（`text/html`、`text/javascript`、`text/css`、`application/json`、`image/svg+xml` 等），确保 ES Module `<script type="module">` 正常工作；
  3. 对动态面板（插件自身监听 `127.0.0.1:<port>`），仅放行已登记且通过本地端口探活的回环地址，通过 `dshn-session-bridge` 登记授权端口与短期随机令牌。

### 3.4 安全沙箱硬边界
- `settings.allowFileAccess = false`
- `settings.allowContentAccess = false`
- `settings.allowFileAccessFromFileURLs = false`
- `settings.allowUniversalAccessFromFileURLs = false`
- `settings.javaScriptEnabled = true`（仅对显式声明面板或用户点击确认的 HTML 启用，可在右上角菜单切换禁用/重载）
- **禁止挂载高危 `addJavascriptInterface`**：不向网页暴露任何 Keystore、ADB、Root、文件系统写入接口；若未来确需回传消息，仅允许白名单 JSON `postMessage`（如复制文本、请求主 App 打开外部链接）。
- **CSP 注入**：对本地静态 HTML 响应头附加默认 `Content-Security-Policy`（`default-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'`；仅当 `allowNetwork: true` 且用户授权时放宽 `connect-src`）。
- **导航拦截 (`shouldOverrideUrlLoading`)**：离开 `plugin-local.dshn.invalid` 或授权回环端口的 `http/https` 链接一律弹窗提示后交由外部浏览器/Custom Tabs 打开；拒绝 `intent://`、`file://`、`content://`、`javascript:` 等非预期协议。
- **生命周期与数据隔离**：每次打开按 `<bundle>` 独立清理或隔离 `CookieManager` / `WebStorage`；页面销毁时调用 `webView.destroy()` 释放内存。

## 4. 界面与交互设计
- 顶部精简工具栏：返回按钮、面板标题（副标题显示来源插件包名与「离线沙箱」状态徽标）、菜单（刷新 / 用外部浏览器打开 / JS 开关 / 清除缓存）。
- 加载中展示顶栏细进度条；资源读取失败展示原生错误页与重试按钮。
- 支持深浅色模式同步（`WebSettingsCompat.setAlgorithmicDarkeningAllowed` 或注入 `prefers-color-scheme` 提示）。
- 仅当外部 ACP Agent 不提供 DSH 桥接时，仍允许直接打开工作区内已授权路径的本地 `.html` 报告预览。

## 5. 分阶段落地计划

1. **Phase 1 — 纯静态 HTML 预览器（最小可用，1–2 天）**
   - 新增 `:feature:viewer` 或在 `app` 内置隔离进程 `PluginHtmlViewerActivity`；
   - 支持虚拟域名拦截打开单文件/多文件静态 HTML（覆盖插件离线面板与工作区生成的 HTML 报告）；
   - 默认禁用外部联网，拦截外部跳转并交由系统浏览器。
2. **Phase 2 — 插件清单发现与入口集成（1 天）**
   - 扩展 `dshn-session-bridge.mjs` 增加 `plugins.panels`；
   - `PluginsScreen` 增加「打开面板」入口，聊天消息中检测到 `.html` 产物路径时增加「应用内预览」按钮。
3. **Phase 3 — 回环动态面板与按需授权（1–2 天）**
   - 支持插件声明的 `127.0.0.1` 本地 HTTP 服务（绑定端口白名单与一次性 token）；
   - 增加网络权限确认弹窗与 `AuditLogger` 记录。

## 6. 验收测试清单
- 静态单文件 HTML、带 `./app.js`（ES Module）和 `./style.css` 的多文件面板可正常加载与交互；
- 构造 `../`、符号链接、`/data/data/dev.dshn.app/files/security/secrets.enc` 路径均返回 `403/404`；
- `file://`、`content://`、`intent://` 跳转均被拦截；外部 `https://` 跳转触发系统浏览器确认；
- 模拟 WebView 崩溃（`chrome://crash` 或 renderer kill）时 `:app` 与 `:runtime` 进程保持存活；
- 页面关闭后 `WebView` 实例与临时缓存正常回收。
