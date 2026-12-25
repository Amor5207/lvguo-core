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
| `detailCacheTtlSecs` | int | `600` | `0..=3600` | 详情 / 季列表 / 演员表 / 创作者信息内存缓存有效期（秒）；`0` 表示禁用缓存。 |
| `feedCacheTtlSecs` | int | `180` | `0..=3600` | 推荐流分页内存缓存有效期（秒）；`0` 表示禁用缓存。 |
| `channelsCacheTtlSecs` | int | `1800` | `0..=86400` | 频道列表内存缓存有效期（秒）；`0` 表示禁用缓存。 |
| `seriesReviewsMode` | string | `"auto"` | `"auto"` / `"web"` / `"app"` | 整剧剧评来源策略：`"auto"` 优先官网公开实名剧评、失败或为空时自动回退 App 签名接口；`"web"` 仅走官网；`"app"` 仅走 App 签名接口（`/reading/ugc/novel_comment/book/v1/`）。 |
| `seriesReviewsCacheTtlSecs` | int | `120` | `0..=3600` | 整剧剧评与回复内存缓存有效期（秒）；`0` 表示禁用缓存。 |
| `seriesReviewsTimeoutMs` | int | `10000` | `1000..=30000` | 官网整剧剧评接口单次请求超时时间（毫秒）。 |
| `seriesReviewsBaseUrl` | string | `"https://hongguoduanju.com"` | `http(s)://...` | 官网整剧剧评接口基址覆盖，留空沿用官方官网地址（支持自建反代）。 |
| `relatedWorksCacheTtlSecs` | int | `600` | `0..=3600` | 原著资料（`book.info`）与同 IP 相关作品（`related.works`）内存缓存有效期（秒）；`0` 表示禁用缓存。 |
| `discoveryCacheTtlSecs` | int | `300` | `0..=3600` | 搜索发现类接口（`search.hot`、`search.hot_tags`、`search.cue`、`search.rank_list`、`category.daily_rank`、`user.preferences`）内存缓存有效期（秒）；`0` 禁用缓存。 |
| `celebrityCacheTtlSecs` | int | `600` | `0..=3600` | 演员列表（`celebrity.list`）与用户资料（`user.profile`、`user.basic_info`）内存缓存有效期（秒）；`0` 禁用缓存。 |
| `bookDirectoryCacheTtlSecs` | int | `600` | `0..=3600` | 原著目录（`book.directory`）、批量详情（`book.multi_detail`）、详情同榜（`detail.rank`）、看剧推书（`video.recommend_books`）与扩展信息（`book.extra`）内存缓存有效期（秒）；`0` 禁用缓存。 |
| `searchBookstoreTab` | int | `2` | `0..=20` | 搜索发现类接口默认频道 Tab（`2` = 短剧/视频）；单次传 `tab` 时覆盖。 |
| `searchHotLimit` | int | `20` | `1..=50` | `search.hot` / `search.hot_tags` / `search.cue` 默认返回条数。 |
| `celebrityPageSize` | int | `20` | `1..=50` | `celebrity.list` / `search.users` / `user.comments` / `user.relations` 默认分页条数。 |
| `shareBaseUrl` | string | `"https://novelquickapp.com"` | `http(s)://...` | `share.short_url` 仅传 `seriesId` 时用于拼装默认详情页 URL 的基址。 |
| `msgPageSize` | int | `20` | `1..=50` | `msg.interactions` 默认分页条数。 |
| `fastDns` | string | 未覆盖（走环境变量/默认） | `"auto"` / `"on"` / `"off"` | 初始化时直接覆盖 FastDNS 并发竞速模式（等价于启动后调用 `dns.config`）。 |
| `fastDnsServers` | string[] | 内置国内+国际梯队 | `["223.5.5.5:53", ...]` | 自定义 FastDNS 上游 DNS 服务器列表（省略端口默认 `:53`）；命中失败时自动回退内置梯队。 |
| `httpTimeoutSecs` | int | `30` | `5..=120` | 上游 HTTP 客户端单次请求超时时间（秒）。 |
| `proxyUrl` | string | `""`（直连） | HTTP / SOCKS 代理 URL | 为上游请求配置统一代理（例如 `"http://127.0.0.1:7890"`），留空直连。 |
| `mediaServerEnabled` | bool | `true` | `true` / `false` | 是否启动本地流式解密媒体代理服务；纯接口或自解密宿主可设为 `false` 省端口与线程。 |
| `mediaServerBind` | string | `"127.0.0.1:0"` | `host:port` | 本地流式媒体服务监听地址（如 `"127.0.0.1:18080"` 或 `"0.0.0.0:18080"`）。 |
| `mediaMetaTtlSecs` | int | `90` | `10..=600` | 本地流式解密媒体服务的元信息缓存有效期（秒）。 |
| `mediaMetaMaxEntries` | int | `16` | `4..=128` | 本地流式媒体服务索引缓存最大条目数（低内存设备可调小，预热多集可调大）。 |
| `mediaConnectTimeoutSecs` | int | `10` | `3..=60` | 流式媒体上游连接超时时间（秒）。 |
| `mediaChunkTimeoutSecs` | int | `25` | `5..=120` | 流式媒体单块读取超时时间（秒），海外弱网环境可适当放宽。 |
| `danmakuMaxPages` | int | `40` | `1..=100` | 单集弹幕最大翻页次数。 |
| `danmakuMaxItems` | int | `10000` | `50..=50000` | 单集弹幕最大返回条数上限。 |
| `downloadDir` | string | 数据目录下默认路径 | 本地目录路径 | 默认下载保存目录。 |
| `downloadConcurrency` | int | `2` | `1..=8` | 默认同时下载任务数上限。 |
| `downloadThreadsPerTask` | int | `4` | `1..=16` | 默认单任务并发分片线程数。 |
| `downloadTimeoutSecs` | int | `60` | `10..=300` | 下载器单次 HTTP 请求超时时间（秒）。 |
| `defaultCountryCode` | string | `"+86"` | `"+<1-4位数字>"` | 手机号登录未填国际区号时的默认国码（海外发行版可设为 `"+886"` / `"+852"` / `"+65"` 等）。 |
| `updateBaseUrl` | string | 留空（走默认/独立 URL） | `https://update.example.com` | **自建统一更新服务基址**：自动推导 Core 自更新（`/api/v1/core/check`）与客户端更新（`/api/v1/desktop/check`）并启用 `custom` 渠道，完全不访问官方更新服务器。Android TV 宿主亦可通过 `AndroidManifest.xml` 的 `lvguo.update.base` 统一配置。 |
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
| `search` | `contentType` | string | 空（不过滤） | 内容类型过滤：`short_play` / `ai_playlet` / `comic` / `human`（或别名与上游 id 字符串，如 `comic_series_rank`）。上游 App 搜索接口固定 `tab_type=11` 无类型参数，Core 不向上游透传该字段，而是在返回结果上按可用类型字段（标题、简介、分类、详情标签）过滤；若过滤后无结果则回退返回未过滤结果，保证可用性。 |
| `play` | `fresh` / `prefetch` | bool | `false` | 跳过播放缓存 / 后台预热所选清晰度的 CENC 索引；`fresh=true` 也会忽略播放空响应冷却。 |

---

## 三、Core Actions 总表

> **无邀请码 / 无强制登录**：浏览、榜单、分类筛选、搜索、详情、分季、评论与 1080p/720p 在线播放/下载全部默认直接可用；登录仅用于云端同步个人收藏、观看历史与预约提醒。

### 基础信息
| Action | 参数 | 返回说明 |
| --- | --- | --- |
| `core.info` | `{}` | 返回 `version`、`abiVersion`、`target`、`mediaBaseUrl`、`dataDir`、`capabilities`、`options`、`supportedOptions`、`multiAccount` |
| `core.set_options` | `{"detailCacheTtlSecs": 60, "updateBaseUrl": "https://..."}` | 运行时动态更新 `CoreOptions` 与更新渠道，返回 `{ok, options, appliedLive, requiresRestart}` |
| `core.diagnostics` | `{"probe": false}` | 统一诊断：返回 `core`（version/abiVersion/target/platform/arch/hostKind/uptimeSec）、`media`（enabled/baseUrl）、`dns`（mode）、`device`（registered）、`memory`、`downloads`（total/active/completed/failed）与 `network`（`probe:true` 时探测上游与更新服务连通性）。Web 多用户隔离模式下不探测网络、不读宿主机下载/设备信息并脱敏（与 `/api/diagnostics` 完全一致）。 |
| `core.selfcheck` | `{}` | 一键接口自检：依次执行 `local`→`media`→`home`→`search(q="逆袭",page=1)`→`suggest(q="t")`→`play(1080p)`（取搜索结果首条→详情 lite 首集 vid→解析播放地址，不真实拉流），每步独立 8s 超时且失败不中断。返回 `{ok, passed, failed, total, steps:[{name, ok, ms, error?, detail?}]}`。**Web 隔离模式 `/api/call` 中返回 403**（不允许远端触发完整接口探测）。 |
| `dns.config` | `{"mode":"auto|on|off","clearCache":false}` | 读取/切换快速 DNS 并发竞速模式并可选清缓存（`auto` 在 Android/鸿蒙默认启用） |
| `dns.probe` | `{"host":"api5-normal-sinfonlinea.fqnovel.com"}` | 并发 DNS 解析并对多 IPv4 节点执行 TCP 443 延迟测速排序 |

### 内容浏览、解析与流媒体
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `home` | `{"filterIds":"","videoTypePreferences":[]}` | 首页继续观看、推荐频道与首屏推荐流（可选透传 `videoTypePreferences`） |
| `foryou` | `{"channel":"16","offset":0,"cell":"","session":"","filterIds":"","videoTypePreferences":[]}` | 个性化推荐流分页（可选 `videoTypePreferences` 覆盖账号级推荐偏好，也支持在 `CoreInitConfig.options.videoTypePreferences` 全局配置） |
| `rank` | `{"board":"ranklist_hot_sc","offset":0,"session":""}` | 榜单分页（`ranklist_hot_sc` / `ranklist_hot_play_sc` / `ranklist_new_rank_sc`） |
| `feed.page` | `{"session":"","type":"all","playlist":"recommend","filterIds":"","cooledIds":[],"avoidIds":[],"limit":12}` | 多端通用刷剧取数会话：`type` 为 `all/comic_series_rank/human/ai_playlet`，`playlist` 为 `recommend/hot/new`；`all/comic_series_rank/human + recommend` 走对应 `for_you` 单频道并在耗尽后切本类型推荐榜兜底（`cooledIds` 进入 fallback 池），`ai_playlet + recommend` 与热榜/新剧走榜单加权洗牌循环；返回 `{session,items,more,exhausted,source}`（榜单另含 `round`）。完整规则见 [`docs/feed-playlists.md`](../docs/feed-playlists.md) |
| `category.options` | `{"type":"all"}` | 返回 `types` 与各板块筛选维度 `boards` |
| `category.list` | `{"type":"all","board":"...","selected":{},"offset":0,"session":"","maxRounds":4}` | 多维组合筛选列表（可选 `maxRounds` 覆盖单次最大翻页轮次） |
| `search` | `{"q":"关键词","page":1,"contentType":"ai_playlet"}` | 在线搜索（支持剧名/演员）。可选 `contentType`（可空）：上游搜索接口固定 `tab_type=11` 且现有协议中不存在内容类型参数，Core 不会编造透传，而是对合并去重后的结果按可用类型字段（标题/简介/分类/详情缓存标签，空字段跳过）做关键词过滤；过滤后为空时自动回退为未过滤结果。关键词映射：`short_play`/`短剧`→`短剧`/`short_play`；`ai_playlet`/`ai-playlet`/`ai_play`/`ai短剧`→`ai短剧`/`ai真人`/`ai漫剧`/`ai生成`/`ai漫`/`ai_playlet`/`aigc`；`comic`/`comic_series_rank`/`漫剧`/`动漫`→`漫剧`/`动漫`/`漫画`/`二次元`/`comic_series_rank`/`comic`；`human`/`真人`/`真人剧`→`真人`/`真人剧`/`human`；其他非空字符串按原文不区分大小写匹配。HTTP：`GET /api/search?q=...&page=...&contentType=...` |
| `suggest` | `{"q":"关键词","mode":"fused","limit":10,"forceRefresh":false}` | 搜索联想词与直达剧卡（支持按次覆盖 `mode` / `limit` / `forceRefresh`） |
| `detail` | `{"id":"seriesId","lite":false,"fresh":false}` | 剧集详情、全集列表、演职员、分季标记及本地/云端进度（`fresh`/`forceRefresh` 强制回源）；返回 `serialStatus`（`finished`=已完结 / `ongoing`=连载中 / `upcoming`=待上线 / `unknown`=未知）与可选 `statusText`（上游状态原文案，如「全215集」「更新至350集」）；返回 `collectCount`（收藏/追剧人数，缺失时为 0） |
| `seasons` | `{"id":"seriesId","quick":false,"fresh":false}` | 同专辑多季列表（`fresh`/`forceRefresh` 强制回源） |
| `book.info` | `{"series":"seriesId"}` | 以剧集为锚点返回原著资料：`id`（原著书籍 ID）、书名/短名、作者、封面、简介、标签、阅读量、字数、章节数、评分、`creationStatus`（0=已完结，1=连载中）与 `statusText` |
| `related.works` | `{"id":"seriesId"}` | 官方相关作品扁平列表：`series[]`，含 `albumId`（官方系列/专辑 ID，单季为空）、`tag`（第N季/同IP）、`seasonIndex`、`seasonLabel`、`upcoming`、`firstVid`；前端按 `albumId || seriesId` 分组去重 |
| `comments` | `{"id":"seriesId","vid":"epVid","offset":0,"count":20,"cursor":"","mode":"auto"}` | 剧评与分集评论：`vid` 为空时按 `seriesReviewsMode`（或单次 `mode`: `"auto"` / `"web"` / `"app"`）获取整剧剧评（返回 `source`、公开昵称/头像/1-10 评分、`offset`/`next_offset`）；`vid` 非空时返回分集评论，用 `cursor` 翻页 |
| `comments.replies` | `{"seriesId":"seriesId","vid":"epVid","commentId":"...","offset":0,"count":20,"cursor":"","mode":"auto"}` | 某条评论/剧评的回复：`vid` 为空时按 `seriesReviewsMode`（或单次 `mode`）获取整剧剧评回复；`vid` 非空时返回分集评论回复，用 `cursor` 翻页 |
| `danmaku` | `{"id":"seriesId","vid":"epVid","startMs":0,"durationMs":0,"count":90,"cursor":"","all":true,"forceRefresh":false}` | 原生时间轴弹幕查询（仅含官方弹幕、不混入评论，含 `offsetMs`、`likes`、`plusOnes`、`liked`、`isMine`；未传 `cursor` 时默认 `all:true` 返回多高配额设备合并后的全集，上层自行控制渲染密度；传 `all:false` 或 `cursor` 可单窗分页；`forceRefresh:true` 跳过缓存） |
| `danmaku.send` | `{"id":"seriesId","vid":"epVid","text":"弹幕内容","offsetMs":12500,"color":"#FFFFFF","mode":"scroll"}` | 发送带时间轴位置的弹幕（需登录） |
| `danmaku.like` | `{"commentId":"...","liked":true}` | 弹幕点赞 / 取消点赞（需登录） |
| `play` | `{"vid":"epVid","q":"1080p","fresh":false,"prefetch":false}` | 清晰度列表、分辨率与本地解密流地址 `mediaUrl`。播放上游空响应/限流/签名失败错误会附带 `errorCode`（`empty_response` / `rate_limited` / `signature_failed`）与 `retryAfterMs`；同一 `vid` 空响应等失败会短时冷却 3–5s（`fresh=true` 可立即重试），成功后清除冷却 |
| `media.prefetch` | `{"items":[{"vid":"epVid","q":"1080p"}]}` 或 `{"vid":"epVid","q":"1080p"}` | 批量预热本地解密流媒体元信息缓存（CENC 索引/首片）。`q` 为空默认 `1080p`，自动过滤空 `vid` 并去重；返回 `{accepted, items:[{vid,q}], enabled}`；`mediaServerEnabled=false` 时 `accepted:0` 不报错 |
| `media.prefetch.status` | `{"vid":"epVid","q":"1080p"}` | 只读查询元信息缓存是否已就绪（不触发上游请求）；返回 `{vid, q, ready}`，`q` 为空按 `1080p`；服务未启用时 `ready:false` |
| `share.resolve` | `{"q":"分享文案或短链"}` | 解析红果分享口令、短链或网页链接，返回 `bookId`、`itemId`、`resolvedUrl` |

### 可选账号同步与多账号管理（Core 1.3.0+）
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `me` | `{}` | 返回 `loggedIn`、`accountId`、`accountsCount`、`profile`、`daysLeft`；游客态 `loggedIn:false` 且 `accountId:"guest"` |
| `accounts.list` | `{}` | 返回 `activeId` 与全部已保存有效账号列表 `accounts`（含 `id`/`uid`/`name`/`avatar`/`vip`/`active`/`daysLeft`/`lastUsedAt`） |
| `accounts.switch` | `{"accountId":"..."}` | 免密切换到指定已保存账号槽位，或传 `"guest"` 切到本机游客态（不退出、不删除已保存账号）；返回新账号资料与完整账号列表 |
| `accounts.remove` | `{"accountId":"..."}` | 从本机移除指定账号槽位（不影响红果云端数据；若移除当前账号则切回游客态） |
| `login.qr.start` | `{}` | 获取扫码登录二维码 Base64 与轮询 `token` |
| `login.qr.poll` | `{"token":"...","addAccount":false}` | 轮询扫码状态（`waiting`/`scanned`/`confirmed`/`expired`/`canceled`）及落盘 `accountId`；`addAccount:true` 保留原账号并同 UID 自动去重 |
| `login.phone.send` | `{"phone":"138...","sessionId":""}` | 发送短信验证码 |
| `login.phone.login` | `{"sessionId":"...","code":"123456","addAccount":false}` | 短信登录（需要二次验证时返回 `status:"mfa"`） |
| `login.phone.verify` | `{"sessionId":"...","addAccount":false}` | 查询并确认风控上行短信 |
| `logout` | `{}` | 仅退出当前活跃账号并切回游客态，其它已保存账号完好保留；当前已是游客时为空操作 |
| `history.list` / `history.delete` | `limit` / `seriesId` | 观看历史读取（优先云端，未登录走本地缓存）与删除 |
| `favorites.list` / `favorite.set` | `seriesId`, `add`（可选 `title`/`cover`） | 登录后读写云端收藏；**未登录时自动读写加密 `library.json` 本地收藏**（返回 `local:true` / `favorite`，本地库沿用 `LVG1:` 加密并兼容旧历史格式）。登录态列表会合并尚未上传成功的本地待同步收藏，响应含 `local:false` 与 `pendingLocal` 计数；登录成功时自动尝试把本地/游客收藏合并上传，失败静默保留本地待下次重试 |
| `reservations.list` / `reservation.set` | `online`, `seriesId`, `add`（可选 `title`/`cover`/`desc`/`episodeCount`/`publishText`/`time`） | 在线/待上线预约读写。**未登录时自动读写加密 `library.json` 本地预约**：`reservation.set` 返回 `local:true`/`reserved`，`reservations.list` 返回 `local:true`；`online` 缺省时游客列表返回全部，登录后云端逻辑不变。登录成功时自动尝试合并上传，失败保留本地 |
| `progress.report` | `seriesId`, `vid`, `index`, `positionMs`, `title`, `cover`, `episodeCount` | 本地与云端播放进度上报 |

### 扩展能力：搜索发现 / 演员主创 / 详情扩展 / 分享短链 / 剧评写 / 用户与消息
所有接口均同时提供 RPC Action 与对应的 HTTP REST 路由（`/api/...`），读接口支持 `fresh=true` 强刷缓存，写接口需登录红果账号：

| Action | HTTP 路由 | 主要参数 | 返回说明 |
| --- | --- | --- | --- |
| `search.hot` | `GET /api/search/hot` | `tab`, `limit`, `fresh` | 热门搜索词与热门剧/书列表 |
| `search.hot_tags` | `GET /api/search/hot-tags` | `tab`, `limit`, `fresh` | 热门搜索标签列表 |
| `search.cue` | `GET /api/search/cue` | `tab`, `limit`, `fresh` | 搜索框默认推荐热词与标签 |
| `search.rank_list` | `GET /api/search/rank-list` | `fresh` | 完整搜索热搜榜（含更新日期与热搜值） |
| `search.users` | `GET /api/search/users` | `q`, `page`, `count` | 搜索演员 / 创作者 / 用户（返回 `actorId`、简介、头像等） |
| `celebrity.list` | `GET /api/celebrity/list` | `listType` (`hot`/`all`/`creators`), `seriesId`, `offset`, `count`, `fresh` | 热门演员榜、全部演员表，或指定短剧的主创/主演分组列表 |
| `detail.rank` | `GET /api/detail/rank` | `bookId`/`id`, `fresh` | 详情页同榜 / 同分类推荐作品 |
| `video.recommend_books` | `GET /api/video/recommend-books` | `seriesId`/`id`, `fresh` | 看短剧推荐关联原著/书籍 |
| `category.daily_rank` | `GET /api/category/daily-rank` | `categoryIds`, `fresh` | 分类日榜频道列表 |
| `book.multi_detail` | `GET /api/book/multi-detail` | `ids`（数组或逗号分隔，最多 30 个）, `fresh` | 批量查询多部短剧/原著基础详情 |
| `book.extra` | `GET /api/book/extra` | `bookId`/`id`, `fresh` | 剧集/原著扩展状态标志 |
| `book.directory` | `GET /api/book/directory` | `bookId`/`id`, `fresh` | 原著小说完整章节目录（卷名、章节标题、`itemId`、字数） |
| `share.short_url` | `GET /api/share/short-url` | `target`/`url` 或 `seriesId`/`id` | 生成红果官方短链（`shortUrl`） |
| `share.info` | `GET /api/share/info` | `groupId`/`seriesId`/`id` | 获取官方分享卡片信息与 `uniqueShareId` |
| `user.profile` | `GET /api/user/profile` | `userId`/`id`, `fresh` | 用户/演员主页资料 |
| `user.works` | `GET /api/user/works` | `userId`/`id`, `cursor` | 红果号主页作品列表（分页返回 `items`、`hasMore`、`cursor`，`cursor` 为空表示第一页） |
| `user.basic_info` | `GET /api/user/basic-info` | `userId`/`id`, `fresh` | 用户基础信息 |
| `user.comments` | `GET /api/user/comments` | `userId`/`id`, `offset`, `count` | 指定用户的历史评论/剧评列表 |
| `user.relations` | `GET /api/user/relations` | `userId`/`id`, `relationType`（默认 `2` 公开可查；`1` 需登录）, `offset`, `count` | 用户关注/粉丝关系列表 |
| `user.follow` | `POST /api/user/follow` | `userId`, `follow` (`true`/`false`), `relativeType` | 关注或取消关注演员/用户（需登录） |
| `user.read_stat` | `GET /api/user/read-stat` | `bookId`（可选） | 个人观影/阅读统计（天数、时长、完播数、评论数等） |
| `user.preferences` | `GET /api/user/preferences` | `fresh` | 用户观影/阅读偏好分类标签 |
| `reviews.send` | `POST /api/reviews/send` | `bookId`/`id`, `text`, `score` (1..=10) | 发表整剧剧评（需登录） |
| `reviews.like` | `POST /api/reviews/like` | `bookId`, `commentId`, `like` | 点赞/取消点赞整剧剧评（需登录） |
| `reviews.delete` | `POST /api/reviews/delete` | `commentId` | 删除自己的整剧剧评（需登录） |
| `ugc.emoticons` | `GET /api/ugc/emoticons` | `keyword`, `offset`, `count` | 评论表情包列表 |
| `bookshelf.check` | `GET /api/bookshelf/check` | `bookId`/`id` | 检查指定剧/书是否在收藏/书架中 |
| `bookshelf.topping` | `GET /api/bookshelf/topping` | `{}` | 获取收藏置顶信息 |
| `msg.unread` | `GET /api/msg/unread` | `{}` | 未读消息汇总（点赞、回复、@我、系统通知） |
| `msg.notifications` | `GET /api/msg/notifications` | `{}` | 系统通知列表 |
| `msg.interactions` | `GET /api/msg/interactions` | `offset`, `count` | 互动消息列表 |

### 多线程断点下载（PC / 原生宿主）
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `download.list` | `{}` | 当前所有下载任务与实时速度 |
| `download.summary` | `{}` | 活跃任务数 |
| `download.add` / `download.add_batch` | `seriesId`, `seriesTitle`, `vid`, `episodeIndex`, `definition` 等 | 添加单集或批量剧集（支持 HTTP Range 多线程分段与 CENC 解密落盘） |
| `download.action` | `{"id":"...","action":"pause|resume|delete"}` | 单任务控制 |
| `download.delete_batch` | `{"seriesId":"...","ids":[...]}` | 批量清理任务及本地文件 |
| `download.settings.get` / `download.settings.set` | `DownloadSettings`：`downloadDir`、`maxConcurrent`、`threadsPerTask`、`speedLimitKbps`、`preferredQuality`、`autoRetryCount`、`createSeriesSubdir`、`notifyOnComplete`、`autoResumeOnStart`、`wifiOnly`、`storageQuotaMb` | 读取/更新并发数、限速、仅 Wi-Fi 与存储配额配置。`wifiOnly` 默认 `false`（仅持久化，Core 不感知网络，由宿主在非 Wi-Fi 时调用 `download.action pause_all` 并在恢复 Wi-Fi 后仅恢复宿主标记的任务）；`storageQuotaMb` 默认 `0` 表示不限制，normalize 上限 `1048576` MB（1 TiB）。配额 >0 时，`download.add` / `download.add_batch` 在排队前校验「已完成占用 + 运行中任务预估」超限返回 `超出下载存储配额` 错误；任务探测到真实体积后也会再次校验，超限任务以 `failed` + 可读 `error` 结束（`download.action clear_completed` 可释放已完成占用） |
| `download.local` / `download.open` | `vid` / `seriesId` | 查询已下载文件路径或调用系统文件管理器打开 |
| `download.merge` | `{"seriesId":"...","outputName":"可选剧名","engine":"auto\|native\|ffmpeg","progressToken":"可选"}` | 将指定剧集已完成分集 MP4 无损拼接为单一 `+faststart` MP4（Android/iOS 默认及桌面无 `ffmpeg` 时自动走纯 Rust 原生重封装，无需外部 `ffmpeg`） |
| `download.merge.status` | `{"progressToken":"..."}` | 查询指定 `progressToken` 的整剧合并进度（`status` / `engine` / `completedEpisodes` / `totalEpisodes` / `percent` / `outputPath`） |

### 客户端自身升级与单文件 Core 热更新（详见 [UPDATE_SPEC.md](./UPDATE_SPEC.md)）
| Action | 主要参数 | 返回说明 |
| --- | --- | --- |
| `app.update.check` | `{"appVersion":"1.0.0","url":""}` | 检查宿主客户端本身安装包升级（禁用更新渠道时纯离线返回 `disabled:true`）。新增解析可选 `sha256`（仅接受 64 位 hex，否则为空）与 `signature` 字段透传宿主校验；也会缓存最近一次 `(downloadUrl, sha256)` 供紧随的下载缺省校验 |
| `app.update.download` | `{"url":"...","assetName":"...","sha256":"可选 64 位 hex"}` | 下载宿主安装包到 `<dataDir>/updates/<安全文件名>`：已存在 `.part` 且服务器支持 Range 时以 `Range: bytes=<已下载>-` 续传（206 校验 `Content-Range` 起始匹配并追加，200 忽略续传自动全量重下）；`.part` 流式写入，≤512 MiB、完成后 <1 KiB 判残缺；`sha256` 非空（或复用最近一次 check 的同 URL 摘要）时校验完整性，不匹配删除 `.part` 并保留旧安装包；下载/校验全程状态持久化到 `updates/app_update_status.json`。返回 `{ok, path, fileName, size, sha256, resumed}`（未提供摘要时 `sha256` 为空） |
| `app.update.status` | `{}` | 查询最近一次宿主安装包下载/校验状态（读取 `<dataDir>/updates/app_update_status.json`）：`{status: "idle"|"downloading"|"completed"|"failed", progress, downloadedBytes, totalBytes, path, fileName, url, sha256, error, updatedAt}`（`progress` 为 0–100 百分比）。HTTP：`GET /api/app/update/status`；**Web 隔离模式 `/api/call` 与 REST 均返回 403** |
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
  "target": "windows-x86_64",
  "hostKind": "pc",
  "formFactor": "desktop",
  "inputMode": "mouse_keyboard",
  "multiWindow": true,
  "pictureInPicture": false,
  "lowMemory": false
}
```

能力协商 v2 新增字段均为可选（`#[serde(default)]`，旧宿主不传不报错）：`hostKind`（`pc / web / android-tv / android-phone / android-tablet / android-car`）、`formFactor`（`tv / phone / tablet / car / desktop / web`）、`inputMode`（`remote / pointer / touch / mouse_keyboard`）、`multiWindow`、`pictureInPicture`、`lowMemory`。
Core 初始化默认能力：`hostKind` 取 `CoreInitConfig.hostKind`，`lowMemory` 为配置值或 Android 目标或 `android-tv/android-car`；已知 hostKind 会推导默认 `formFactor/inputMode`（`android-tv→tv/remote`、`android-car→car/touch`、`android-phone→phone/touch`、`android-tablet→tablet/touch`、`pc→desktop/mouse_keyboard`、`web→web/mouse_keyboard`）；`pc` 仍默认 `desktop=true, download=true`。`android-car` 与 `android-tv/android-phone/android-tablet` 均走低内存线程档（Tokio worker 2–4、线程栈 4 MiB）。

- Web 服务端模式（`lvguo-web`）：仅开启 `coreUpdate: true`，界面聚焦纯浏览与网页播放；同时默认启用多用户会话隔离（`session_isolation`），对宿主机配置、下载、DNS 探测/配置、Core/App 更新、本地播放与**完整自检 `core.selfcheck`** 等受保护 RPC Action 与 REST 路由统一返回 `403 Forbidden`（`app.update.status` 同样 403），并对 `core.info`、`/api/core/update`、`/api/diagnostics` 与 **`core.diagnostics`** 敏感路径与配置自动脱敏；`core.diagnostics` 在隔离模式下允许调用但 `network.probed=false`、下载统计清零、不探测内存/宿主机文件；`/api/diagnostics?probe=1` 行为保持一致；
- PC 桌面模式（`lvguo-pc`）：解锁多集批量多线程下载、离线优先播放、`mpv` 独立 GPU 硬件解码窗口（CAS 锐化 / FSR 超分 GLSL 着色器）、热更新渠道配置。
