# 刷剧播放单与推荐流取数规范（Core `feed.page`）

本文档描述多端共用的刷剧取数规则：Core 负责类型/播放单映射、上游榜单混排、循环刷新与轮内去重；调用方负责维护推荐冷却/最近观看等状态并按接口传入过滤参数。

## 1. 产品结构

### 类型

| id | 文案 |
| --- | --- |
| `all` | 全部 |
| `comic_series_rank` | 漫剧 |
| `human` | 真人剧 |
| `ai_playlet` | AI 剧 |

### 播放单

| id | 文案 |
| --- | --- |
| `recommend` | 推荐 |
| `hot` | 热榜 |
| `new` | 新剧 |

### 来源映射

| 类型 | 推荐 | 热榜 | 新剧 |
| --- | --- | --- | --- |
| 全部 | `foryou(channel=16)` 单频道；耗尽后 `ranklist_hot_sc` 推荐榜兜底 | 热播、热搜、追更、必看、收藏（5 榜） | 新剧榜 + 追更榜（4:1） |
| 漫剧 | `foryou(channel=36)` 单频道；耗尽后 `comic_series_hot_rank` 推荐榜兜底 | 热播、热搜（2 榜） | `comic_series_new_rank` |
| 真人剧 | `foryou(channel=39)` 单频道；耗尽后 `human_hot_sc` 推荐榜兜底 | 热播、热搜、必看、收藏（4 榜） | `human_new_rank` |
| AI 剧 | `ai_playlet_hot_sc` 榜单循环 | 热播、热搜、必看、收藏（4 榜） | `ai_playlet_new_rank` |

要点：

- 热榜不再包含各类型推荐榜；推荐榜仅用于推荐流兜底（AI 推荐主榜）。
- 全部 / 漫剧 / 真人剧 + 推荐：先走对应类型 `foryou` 单频道，连续无新增、上游结束或请求失败后切到本类型推荐榜兜底；`cooledIds` 命中的条目不立即返回，进入 fallback 池，其它来源耗尽后补回。
- AI 没有 `foryou` 频道，推荐由 `ai_playlet_hot_sc` 顶上。
- 单类型推荐保持类型纯净，不自动串到其他类型或榜单。

## 2. 上游榜单清单

以下由 `category.options(type)` 实测获得（2026-12-19 游客态，条数会随时间和采样波动，常见约 50～101 条，不是固定长度）。实际榜单以接口返回为准，Core 会与白名单求交集。

### 全部 `all`

| 榜单 | board id | 实测约条数 | 刷剧用途 |
| --- | --- | ---: | --- |
| 推荐榜 | `ranklist_hot_sc` | 98 | 全部推荐兜底 |
| 热播榜 | `ranklist_hot_play_sc` | 101 | 热榜 |
| 臻果榜 | `ranklist_prestige` | 50 | 未使用 |
| 预约榜 | `ranklist_subscribe` | 99 | 未使用 |
| 新剧榜 | `ranklist_new_rank_sc` | 101 | 新剧（主） |
| 热搜榜 | `ranklist_hot_search_sc` | 99 | 热榜 |
| 追更榜 | `ranklist_chase_update` | 99 | 热榜、新剧（辅） |
| 必看榜 | `ranklist_must_watch` | 50 | 热榜 |
| 收藏榜 | `ranklist_followed` | 50 | 热榜 |

### 漫剧 `comic_series_rank`

| 榜单 | board id | 实测约条数 | 刷剧用途 |
| --- | --- | ---: | --- |
| 推荐榜 | `comic_series_hot_rank` | 99 | 漫剧推荐兜底 |
| 热播榜 | `comic_series_hot_play` | 99 | 热榜 |
| 臻果榜 | `comic_series_prestige` | 49～99（有波动） | 未使用 |
| 新剧榜 | `comic_series_new_rank` | 99 | 新剧 |
| 预约榜 | `comic_series_subscribe` | 99 | 未使用 |
| 热搜榜 | `comic_series_hot_search` | 98～99 | 热榜 |

漫剧没有追更榜、必看榜、收藏榜。

### 真人剧 `human`

| 榜单 | board id | 实测约条数 | 刷剧用途 |
| --- | --- | ---: | --- |
| 推荐榜 | `human_hot_sc` | 98 | 真人剧推荐兜底 |
| 热播榜 | `human_hot_play` | 101 | 热榜 |
| 臻果榜 | `human_prestige` | 50～98（有波动） | 未使用 |
| 新剧榜 | `human_new_rank` | 99～100 | 新剧 |
| 预约榜 | `human_subscribe` | 80 | 未使用 |
| 热搜榜 | `human_hot_search` | 99 | 热榜 |
| 必看榜 | `human_must_watch` | 50 | 热榜 |
| 收藏榜 | `human_followed` | 50 | 热榜 |

真人剧没有追更榜。

### AI 剧 `ai_playlet`

| 榜单 | board id | 实测约条数 | 刷剧用途 |
| --- | --- | ---: | --- |
| 推荐榜 | `ai_playlet_hot_sc` | 99 | AI 推荐 |
| 热播榜 | `ai_playlet_hot_play` | 99 | 热榜 |
| 臻果榜 | `ai_playlet_prestige` | 50～99（有波动） | 未使用 |
| 新剧榜 | `ai_playlet_new_rank` | 99 | 新剧 |
| 预约榜 | `ai_playlet_subscribe` | 99 | 未使用 |
| 热搜榜 | `ai_playlet_hot_search` | 99 | 热榜 |
| 必看榜 | `ai_playlet_must_watch` | 69 | 热榜 |
| 收藏榜 | `ai_playlet_followed` | 99 | 热榜 |

AI 剧没有追更榜。

### 排除说明

- **预约榜**：条目普遍 `episodes=0` 且无 `firstVid`，无法播放，不进入刷剧。
- **臻果榜**：同类型内容与热门榜单重合度高，不是新剧语义；官网定位也偏真人剧精品榜，不进入热榜/新剧。

## 3. Core 取数算法

### 通用

- Action：`feed.page`
- 会话保存在 Core 内存，首次不传 `session` 时创建并返回新的 session id。
- 会话 TTL 10 分钟，最多 48 个，超限淘汰最久未使用；`session` 过期返回错误，宿主重建会话。
- 会话记录 `type` 与 `playlist`，后续请求必须一致。
- 返回按页给数据，不清空未播放部分；宿主拿到 item 后自行维护当前队列与播放下标。

### 全部 / 漫剧 / 真人剧 + 推荐（单频道 + 推荐榜兜底）

- 全部：`foryou(channel=16)` → `ranklist_hot_sc`；漫剧：`foryou(channel=36)` → `comic_series_hot_rank`；真人剧：`foryou(channel=39)` → `human_hot_sc`。
- `foryou` 阶段使用传入的 `filterIds`；每页按 `seen_ids` 去重，`cooledIds` 命中的条目放入 fallback 池。
- 连续 2 页无新增、上游 `more=false` 或请求失败时切换到同类型推荐榜。
- 推荐榜阶段同样按 `seen_ids` 去重、`cooledIds` 入 fallback 池；上游 `more=false`、连续 2 页无新增或失败时来源耗尽。
- 所有来源耗尽后按入池顺序补回 fallback 条目，全部补完后返回 `exhausted=true`、`more=false`；首轮无任何内容且无已返回条目时返回最后错误。

### 榜单播放单（热榜 / 新剧 / AI 推荐）

1. 启动时调用 `category.options(type)` 取可用榜单，与白名单求交集；无交集报错。
2. 每轮按需向每个仍存活的榜单拉**一页**（并发），不在首屏拉全量。
3. 本轮内去重：`seriesId` 相同跳过；同剧不同季作为不同条目保留。
4. 候选条目按榜单权重做加权随机排序：
   - 热榜：各榜均权 1.0；
   - 全部新剧：新剧榜 4.0、追更榜 1.0（约 80/20）；
   - 排序键 `rand^(1/weight)` 降序。
5. `avoidIds` 命中的剧不删除，只整体挪到袋子尾部。
6. 某一页内所有榜单都耗尽时，清空轮内去重集合、重置所有榜单游标到 0，轮次 +1 并重新拉首屏。
7. 单个榜单失败只把该榜本轮视为耗尽，其他榜继续。
8. 连续 4 次填充无内容返回错误；正常情况下列表不会因 `more=false` 提前结束。

## 4. `feed.page` 接口

Web 端通过 HTTP 路由 `POST /api/feed/page`（JSON 请求体，字段同下表）调用；其它宿主可直接调用 Core action `feed.page`。

### 请求参数

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `session` | string | 空字符串创建新会话，否则沿用返回的会话 id |
| `type` | string | `all` / `comic_series_rank` / `human` / `ai_playlet` |
| `playlist` | string | `recommend` / `hot` / `new` |
| `filterIds` | string | 逗号分隔剧集 ID；仅推荐流 `foryou` 透传上游 |
| `cooledIds` | string[] / 逗号字符串 | 全部 / 漫剧 / 真人剧 + 推荐使用；命中的冷却条目进入 fallback 池，其它来源耗尽后按顺序补回；其它不使用 |
| `avoidIds` | string[] / 逗号字符串 | 最近看过的剧，榜单袋子尾部降权；新会话首次传入并保留 |
| `limit` | int | 单次最多返回条数，默认 12，范围 1～30 |

### 响应字段

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `session` | string | Core 会话 id |
| `items` | Series[] | 本页内容 |
| `more` | bool | 是否还能继续取；榜单源正常恒为 `true` |
| `exhausted` | bool | 来源是否已耗尽 |
| `source` | string | `for_you` / `board` / `boards`，调试与未来多端展示用 |
| `round` | int | 榜单模式会出现，当前轮次 |

### 错误

- 会话过期：宿主需新建会话（不清冷却）。
- `type`/`playlist` 与已有会话不一致：报错。
- 榜单全部失败或连续空填充：报错。

## 5. 数据接入约定

### `cooledIds` 使用范围

| 播放单 | `cooledIds` |
| --- | --- |
| 全部 / 漫剧 / 真人剧 + 推荐 | 使用 |
| 其它 | 不使用 |

- 推荐冷却与最近观看 ID 由调用方维护并按接口传入：
  - `filterIds`：推荐流过滤 ID，调用方自行控制长度；
  - `cooledIds`：仅「全部 / 漫剧 / 真人剧 + 推荐」使用；命中的条目不立即返回，进入 fallback 池，其它来源耗尽后按顺序补回；其它播放单不使用；
  - `avoidIds`：榜单播放单使用，命中的剧不删除，只排到本轮袋子尾部。
- 推荐冷却只作用于「全部 / 漫剧 / 真人剧 + 推荐」；热榜 / 新剧以及 AI 剧推荐不读取长期冷却，只通过 `avoidIds` 做软避让。
- 会话过期后，调用方需用相同的 `type` / `playlist` 新建会话；重建会话时可将旧列表 ID 作为临时 `avoidIds` 或 `filterIds` 传入，不应写入长期冷却。
- 同剧不同季按不同剧集条目返回，不做标题归并；轮内仅按 `seriesId` 去重，不需要调用方使用 `seasonKey`。
- 旧 Core action（`home`、`foryou`、`rank`、`category.options`、`category.list`、`search` 等）保持不变；未调用 `feed.page` 的前端不受影响。

## 6. 兼容性与发布注意

- Core 改动为纯新增：`FeedManager` 字段、`feed.page` action、`feed_board_page` 包装、`upstream/feed` 模块、文档；既有 action 行为未变。
- `CORE_ABI_VERSION` 保持 1，JNI 导出签名未变。
- 当前 `core/Cargo.toml` 版本未 bump；若通过 Core 热更新通道分发，需要按发布流程提升版本号并生成新 manifest。
- 上游榜单长度和排序会波动，少数榜单跨页可能出现重复，Core 轮内去重已覆盖。
- 榜单满页阈值/权重、会话 TTL/上限当前为代码常量，如需调优改 `core/src/upstream/feed.rs` 顶部常量或对应函数并同步本文档。
