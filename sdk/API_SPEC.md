# 绿果 Core SDK 接入指南与动作手册（API_SPEC v1）

`lvguo-core` 将全部上游协议签名、设备注册、扫码/短信登录、内容检索、CENC 流式解密、多线程离线下载以及单文件热更新封装在单一原生动态库内。任何语言或 UI 框架均可直接嵌入或复用。

---

## 一、三层对接方式（全语言通用）

1. **C / C++ / Rust / Go / Python / Electron / Qt / .NET（推荐 C-ABI + `libloading`/`dlopen`）**
   - 直接引入 [lvguo_core.h](./lvguo_core.h)，先按「热更目录 `<dataDir>/core_hot/<lib>` 优先 + `.attempt` 防崩回退基线」加载动态库；
   - 移动端（iOS 等）从后台回到前台时，建议调用 `lvguo_media_revive()` 确保本地媒体监听端口在原端口复活；
   - 若只需要做自定义原生 UI：调用 `lvguo_init` 后通过 `lvguo_call(action, paramsJson)` 驱动全套业务；
   - 若要复用现成前端（`web-ui/`）：再调用 `lvguo_start_http(...)` 直接开放统一 `/api/*` 与 `/media/:vid.mp4` 端点。
2. **Android / Android TV（内置 JNI）**
   - `liblvguo_core.so` 已内置 `ink.pengfei.lvguo.core.CoreBridge` JNI 符号：
     - `nativeAbiVersion() -> int`
     - `nativeVersion() -> String`
     - `nativeInit(String configJson) -> String`
     - `nativeCall(String action, String paramsJson) -> String`
     - `nativeShutdown() -> void`
   - 启动 `nativeInit` 时会自动开启低内存适配的本地解密流媒体端口（返回 `mediaBaseUrl`），直接交给 Media3 / ExoPlayer 拖动播放，Java 层无需保留任何加解密或签名逻辑。
3. **跨语言 HTTP RPC（`POST /api/call`）**
   - 请求体：`{"action": "<action_name>", "params": { ... }}`
   - 响应体：`{"ok": true, "data": ...}` 或 `{"ok": false, "error": "..."}`

---

## 二、`lvguo_init` 初始化配置与 `options` 可选策略参数（Core 1.3.0+）

> **零破坏兼容**：所有 `options` 字段均为可选，不传或传 `{}` 时完全保持既有的默认行为；下游客户端（Android / iOS / 鸿蒙 / 桌面 / Web）可按需定制策略，无需自行修改 Core 源码。可通过 `core.info` 的 `options` 与 `supportedOptions` 字段实时查询当前生效配置。

### 1. `CoreInitConfig.options` 全量可选参数

| 参数名（JSON key） | 类型 | 默认值 | 取值 / 范围 | 含义与适用场景 |
| --- | --- | --- | --- | --- |
| `hevcLevelPatch` | string | `"auto"` | `"auto"` / `"always"` / `"never"` | 控制 CENC 解密流是否修正上游虚标的 HEVC Level 6.2（改写 `hvcC` + SPS）。Android Media3 建议保持 `"auto"`；iOS VideoToolbox 或需要原样透传时可设为 `"never"`。 |
| `categoryMaxRounds` | int | `4` | `1..=8` | 分类列表单次请求最多串行翻页补齐的轮数。桌面/TV 默认 `4` 保证单屏卡片充足；手机端追求首屏秒返可设为 `1`。 |
| `suggestMode` | string | `"fused"` | `"fused"` / `"app"` / `"web"` | 搜索联想来源策略：`"fused"` 并发融合 App 签名联想与官网公开联想；`"app"` 仅走 App 签名接口；`"web"` 仅走官网公开联想。 |
| `suggestWebTimeoutMs` | int | `1500` | `300..=10000` | 搜索联想中官网公开接口的独立超时时间（毫秒），超时自动降级到 App 签名源，避免拖慢整体响应。 |
| `suggestCacheTtlSecs` | int | `120` | `0..=3600` | 搜索联想结果内存缓存有效期（秒）；`0` 表示禁用缓存。 |
| `danmakuCacheTtlSecs` | int | `600` | `0..=3600` | 弹幕内存缓存有效期（秒）；`0` 表示禁用缓存。 |
| `fastDns` | string | 未覆盖（走环境变量/默认） | `"auto"` / `"on"` / `"off"` | 初始化时直接覆盖 FastDNS 并发竞速模式（等价于启动后调用 `dns.config`）。 |
| `httpTimeoutSecs` | int | `30` | `5..=120` | 上游 HTTP 客户端单次请求超时时间（秒）。 |
| `proxyUrl` | string | `""`（直连） | HTTP / SOCKS 代理 URL | 为上游请求配置统一代理（例如 `"http://127.0.0.1:7890"`），留空直连。 |
| `mediaMetaTtlSecs` | int | `90` | `10..=600` | 本地流式解密媒体服务的元信息缓存有效期（秒）。 |
| `deviceProfile` | object | 内置稳定基线 | 局部字段覆盖 | 覆盖设备注册与签名使用的设备画像，仅填写需要替换的字段即可（支持 `versionCode`、`versionName`、`deviceBrand`、`deviceManufacturer`、`deviceType`、`osVersion`、`osApi`、`channel`、`resolution`、`dpi`、`romVersion`、`ua`）。 |

初始化 JSON 示例：

```json
{
  "dataDir": "/path/to/data",
  "hostKind": "custom",
  "lowMemory": false,
  "options": {
    "hevcLevelPatch": "never",
    "categoryMaxRounds": 1,
    "suggestMode": "fused",
    "suggestWebTimeoutMs": 1200,
    "suggestCacheTtlSecs": 120,
    "danmakuCacheTtlSecs": 600,
    "fastDns": "on",
    "httpTimeoutSecs": 20,
    "proxyUrl": "",
    "mediaMetaTtlSecs": 90,
    "deviceProfile": {
      "deviceBrand": "Xiaomi",
      "deviceType": "23116PN5BC"
    }
  }
}
```

### 2. 调用级可选覆盖参数（`lvguo_call` / `POST /api/call`）

除初始化配置外，以下动作支持在单次调用的 `params` 中按需临时覆盖：

| 适用范围 / Action | 可选参数 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- | --- |
| 任意非 `accounts.*` 动作 | `accountId` | string | 当前活跃账号 | 临时指定本次调用使用的已保存账号槽位 ID，不影响全局活跃账号。 |
| `category.list` | `maxRounds` | int (`1..=8`) | 沿用 `options.categoryMaxRounds` | 单次分类请求覆盖最大串行翻页轮次。 |
| `suggest` | `mode` | `"fused"` \| `"app"` \| `"web"` | 沿用 `options.suggestMode` | 单次覆盖搜索联想来源。 |
| `suggest` | `limit` | int | 默认全量 | 限制返回联想词与直达剧卡的最大条数。 |
| `suggest` | `forceRefresh` | bool | `false` | 忽略搜索联想缓存，强制回源拉取。 |
| `detail` / `seasons` | `forceRefresh` / `fresh` | bool | `false` | 跳过本地/内存缓存强制回源，用于连载剧上新集/新季时立即刷新。 |
| `danmaku` / `danmaku.list` | `forceRefresh` | bool | `false` | 跳过弹幕内存缓存强制回源拉取最新弹幕。 |
| `login.qr.poll` / `login.phone.login` / `login.phone.verify` | `addAccount` | bool | `false` | `true` 时作为新增账号保存并自动切换，不覆盖原活跃账号；若新登录 UID 与已有槽位相同则自动合并去重并刷新凭据。 |

---

## 三、Core Actions 总表

> **无邀请码 / 无强制登录**：浏览、榜单、分类筛选、搜索、详情、分季、评论与 1080p/720p 在线播放/下载全部默认直接可用；登录仅用于云端同步个人收藏、观看历史与预约提醒。

### 基础信息
| Action | 参数 | 返回说明 |
| --- | --- | --- |
| `core.info` | `{}` | 返回 `version`、`abiVersion`、`target`、`mediaBaseUrl`、`dataDir`、`capabilities`、`options`、`supportedOptions`、`multiAccount` |
| `dns.config` | `{"mode":"auto|on|off","clearCache":false}` | 读取/切换快速 DNS 并发竞速模式并可选清缓存（`auto` 在 Android/鸿蒙默认启用） |
| `dns.probe` | `{"host":"api5-normal-sinfonlinea.fqnovel.com"}` | 并发 DNS 解析并对多 IPv4 节点执行 TCP 443 延迟测速排序 |

### 内容浏览、解析与流媒体
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `home` | `{}` | 首页继续观看、推荐频道与首屏推荐流 |
| `foryou` | `{"channel":"16","offset":0,"cell":"","session":""}` | 个性化推荐流分页 |
| `rank` | `{"board":"ranklist_hot_sc","offset":0,"session":""}` | 榜单分页（`ranklist_hot_sc` / `ranklist_hot_play_sc` / `ranklist_new_rank_sc`） |
| `category.options` | `{"type":"all"}` | 返回 `types` 与各板块筛选维度 `boards` |
| `category.list` | `{"type":"all","board":"...","selected":{},"offset":0,"session":"","maxRounds":4}` | 多维组合筛选列表（可选 `maxRounds` 覆盖单次最大翻页轮次） |
| `search` | `{"q":"关键词","page":1}` | 在线搜索（支持剧名/演员） |
| `suggest` | `{"q":"关键词","mode":"fused","limit":10,"forceRefresh":false}` | 搜索联想词与直达剧卡（支持按次覆盖 `mode` / `limit` / `forceRefresh`） |
| `detail` | `{"id":"seriesId","lite":false,"fresh":false}` | 剧集详情、全集列表、演职员、分季标记及本地/云端进度（`fresh`/`forceRefresh` 强制回源） |
| `seasons` | `{"id":"seriesId","quick":false,"fresh":false}` | 同专辑多季列表（`fresh`/`forceRefresh` 强制回源） |
| `comments` | `{"id":"seriesId","vid":"epVid","offset":0}` | 剧评与分集评论 |
| `danmaku` | `{"id":"seriesId","vid":"epVid","startMs":0,"durationMs":0,"count":90,"cursor":"","all":true,"forceRefresh":false}` | 原生时间轴弹幕查询（仅含官方弹幕、不混入评论，含 `offsetMs`、`likes`、`plusOnes`、`liked`、`isMine`；未传 `cursor` 时默认 `all:true` 返回多高配额设备合并后的全集，上层自行控制渲染密度；传 `all:false` 或 `cursor` 可单窗分页；`forceRefresh:true` 跳过缓存） |
| `danmaku.send` | `{"id":"seriesId","vid":"epVid","text":"弹幕内容","offsetMs":12500,"color":"#FFFFFF","mode":"scroll"}` | 发送带时间轴位置的弹幕（需登录） |
| `danmaku.like` | `{"commentId":"...","liked":true}` | 弹幕点赞 / 取消点赞（需登录） |
| `play` | `{"vid":"epVid","q":"1080p","fresh":false,"prefetch":false}` | 清晰度列表、分辨率与本地解密流地址 `mediaUrl` |
| `share.resolve` | `{"q":"分享文案或短链"}` | 解析红果分享口令、短链或网页链接，返回 `bookId`、`itemId`、`resolvedUrl` |

### 可选账号同步与多账号管理（Core 1.3.0+）
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `me` | `{}` | 返回 `loggedIn`、`accountId`、`accountsCount`、`profile`、`daysLeft` |
| `accounts.list` | `{}` | 返回 `activeId` 与全部已保存有效账号列表 `accounts`（含 `id`/`uid`/`name`/`avatar`/`vip`/`active`/`daysLeft`/`lastUsedAt`） |
| `accounts.switch` | `{"accountId":"..."}` | 免密切换到指定已保存账号槽位，返回新账号资料与完整账号列表 |
| `accounts.remove` | `{"accountId":"..."}` | 从本机移除指定账号槽位（不影响红果云端数据；若移除当前账号则切回游客态） |
| `login.qr.start` | `{}` | 获取扫码登录二维码 Base64 与轮询 `token` |
| `login.qr.poll` | `{"token":"...","addAccount":false}` | 轮询扫码状态（`waiting`/`scanned`/`confirmed`/`expired`/`canceled`）及落盘 `accountId`；`addAccount:true` 保留原账号并同 UID 自动去重 |
| `login.phone.send` | `{"phone":"138...","sessionId":""}` | 发送短信验证码 |
| `login.phone.login` | `{"sessionId":"...","code":"123456","addAccount":false}` | 短信登录（需要二次验证时返回 `status:"mfa"`） |
| `login.phone.verify` | `{"sessionId":"...","addAccount":false}` | 查询并确认风控上行短信 |
| `logout` | `{}` | 仅退出当前活跃账号并切回游客态，其它已保存账号完好保留 |
| `history.list` / `history.delete` | `limit` / `seriesId` | 观看历史读取（优先云端，未登录走本地缓存）与删除 |
| `favorites.list` / `favorite.set` | `seriesId`, `add` | 云端收藏读写（需已登录） |
| `reservations.list` / `reservation.set` | `online`, `seriesId`, `add` | 在线/待上线预约读写 |
| `progress.report` | `seriesId`, `vid`, `index`, `positionMs`, `title`, `cover`, `episodeCount` | 本地与云端播放进度上报 |

### 多线程断点下载（PC / 原生宿主）
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `download.list` | `{}` | 当前所有下载任务与实时速度 |
| `download.summary` | `{}` | 活跃任务数 |
| `download.add` / `download.add_batch` | `seriesId`, `seriesTitle`, `vid`, `episodeIndex`, `definition` 等 | 添加单集或批量剧集（支持 HTTP Range 多线程分段与 CENC 解密落盘） |
| `download.action` | `{"id":"...","action":"pause|resume|delete"}` | 单任务控制 |
| `download.delete_batch` | `{"seriesId":"...","ids":[...]}` | 批量清理任务及本地文件 |
| `download.settings.get` / `download.settings.set` | `maxConcurrent`, `threadsPerTask`, `speedLimitKbps`, `preferredQuality`, `downloadDir` 等 | 读取/更新并发数与限速配置 |
| `download.local` / `download.open` | `vid` / `seriesId` | 查询已下载文件路径或调用系统文件管理器打开 |
| `download.merge` | `{"seriesId":"...","outputName":"可选剧名"}` | 将指定剧集已完成分集 MP4 无损拼接为单一 MP4（需本机 `ffmpeg`） |

### 客户端自身升级与单文件 Core 热更新（详见 [UPDATE_SPEC.md](./UPDATE_SPEC.md)）
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `app.update.check` | `{"appVersion":"1.0.0","url":""}` | 检查宿主客户端本身安装包升级（禁用更新渠道时纯离线返回 `disabled:true`） |
| `core.update.status` | `{}` | 当前核心版本、更新渠道、是否已就绪新包及错误状态 |
| `core.update.check` | `{"autoDownload":true}` | 立即按当前渠道拉取清单并单文件校验落盘 |
| `core.update.channel` | `{"mode":"default|custom|disabled","customUrl":"..."}` | 切换更新源插槽 |
| `core.update.rollback` | `{}` | 删除待生效热更文件，下次启动回退基线 |

---

## 四、能力协商接口（`GET /api/capabilities`）

统一 Web 前端（`web-ui/`）启动后首先请求 `/api/capabilities`，据此动态决定是否显示桌面专属高级面板：

```json
{
  "desktop": true,
  "download": true,
  "nativePlayer": true,
  "gpuShaders": true,
  "coreUpdate": true,
  "coreVersion": "1.0.0",
  "target": "windows-x86_64"
}
```

- Web 服务端模式（`lvguo-web`）：仅开启 `coreUpdate: true`，界面聚焦纯浏览与网页播放；
- PC 桌面模式（`lvguo-pc`）：解锁多集批量多线程下载、离线优先播放、`mpv` 独立 GPU 硬件解码窗口（CAS 锐化 / FSR 超分 GLSL 着色器）、热更新渠道配置。
