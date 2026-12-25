# landpage/v 分类筛选项结构

本文记录上游 `POST /reading/distribution/category/landpage/v` 在 `need_selector_panel=true` 时返回的筛选项结构（`data.selector_rows`），以及当前 TV 分类页的落地规则。

- 抓取时间：2026-12-22
- 更新时间：2026-12-24
- 接口：`POST https://api5-normal-sinfonlinea.fqnovel.com/reading/distribution/category/landpage/v`（签名请求）
- 请求体关键字段：`filter_ids=""`、`offset=0`、`limit=1`、`need_selector_panel=true`、`req_type="default"`、`client_req_type=3`、`session_id=""`
- `req_scene` / `select_items.genre`：
  - `short_play` → `default` / `short_play`
  - `comic_series` → `comic_series` / `comic_series`
  - `ai_series` → `ai_series` / `ai_series`
- 响应顶层字段：`BaseResp`、`code`、`data`、`debug_info`、`log_id`、`message`
- `data` 字段：`has_more`、`max_expand_num`、`next_offset`、`selector_rows`、`session_id`、`video_data`

## selector_rows 模板

每行结构：

```json
{
  "type": "category_dim_theme",
  "row_name": "全部主题",
  "selection_type": 2,
  "items": [
    {
      "is_selected": false,
      "recommend_group_id": "",
      "recommend_info": {},
      "selector_item_id": "cate_5000",
      "selector_item_type": 0,
      "show_name": "爱情",
      "show_type": 0
    }
  ]
}
```

`selector_rows[]` 行字段：

| 字段 | 说明 |
|---|---|
| `type` | 上游筛选字段类型 |
| `row_name` | 行展示名 |
| `selection_type` | 选择方式，实测为 `2` |
| `items` | 候选项数组 |

`items[]` 字段：

| 字段 | 说明 |
|---|---|
| `selector_item_id` | 选项 ID |
| `show_name` | 选项展示名 |
| `is_selected` | 默认是否选中 |
| `selector_item_type` | 选项类型 |
| `show_type` | 展示类型 |
| `recommend_group_id` | 推荐分组 ID |
| `recommend_info` | 推荐附加信息 |

## 各 type 行概览

### 真人剧 `short_play`

| # | type | row_name | selection_type | items |
| ---: | --- | --- | --- | ---: |
| 0 | `genre` | 全部体裁 | `2` | 3 |
| 1 | `category_dim_theme` | 全部主题 | `2` | 26 |
| 2 | `category_dim_role` | 全部设定 | `2` | 74 |
| 3 | `category_dim_epoch` | 全部背景 | `2` | 17 |
| 4 | `sort` | 全部推荐 | `2` | 3 |
| 5 | `content_type` | 全部类型 | `2` | 1 |
| 6 | `update_status` | 全部状态 | `2` | 2 |
| 7 | `gender` | 全部受众 | `2` | 2 |
| 8 | `online_time` | 全部时间 | `2` | 4 |

### 漫剧 `comic_series`

| # | type | row_name | selection_type | items |
| ---: | --- | --- | --- | ---: |
| 0 | `genre` | 全部体裁 | `2` | 3 |
| 1 | `category_dim_art_style` | 全部画风 | `2` | 3 |
| 2 | `category_dim_theme` | 全部主题 | `2` | 26 |
| 3 | `category_dim_role` | 全部设定 | `2` | 87 |
| 4 | `category_dim_epoch` | 全部背景 | `2` | 33 |
| 5 | `sort` | 全部推荐 | `2` | 3 |
| 6 | `content_type` | 全部类型 | `2` | 1 |
| 7 | `update_status` | 全部状态 | `2` | 2 |
| 8 | `gender` | 全部受众 | `2` | 2 |
| 9 | `online_time` | 全部时间 | `2` | 4 |

### AI 剧 `ai_series`

| # | type | row_name | selection_type | items |
| ---: | --- | --- | --- | ---: |
| 0 | `genre` | 全部体裁 | `2` | 3 |
| 1 | `category_dim_theme` | 全部主题 | `2` | 26 |
| 2 | `category_dim_role` | 全部设定 | `2` | 87 |
| 3 | `category_dim_epoch` | 全部背景 | `2` | 33 |
| 4 | `sort` | 全部推荐 | `2` | 3 |
| 5 | `content_type` | 全部类型 | `2` | 1 |
| 6 | `update_status` | 全部状态 | `2` | 2 |
| 7 | `gender` | 全部受众 | `2` | 2 |
| 8 | `online_time` | 全部时间 | `2` | 4 |

## 行类型与典型值

| 上游 type | 归一化 key | 含义 | 典型值 |
|---|---|---|---|
| `category_dim_theme` | `theme` | 主题 | 爱情、悬疑、古装、都市、年代、动作、冒险、传奇 |
| `category_dim_role` | `setting` | 设定 / 人设 | 大女主、大男主、医生、律师、特工、侠客、女帝 |
| `category_dim_epoch` | `background` | 背景 | 现代、古代、民国、乡村、职场、商界、校园、异界 |
| `sort` | `sort` | 推荐 | `online_time` 最新上架、`hot_score` 最高热度、`hot_collect` 最高收藏 |
| `content_type` | `content_type` | 类型 | 系列剧（`content_type_1`） |
| `gender` | `gender` | 受众 | 男频、女频 |
| `update_status` | `status` | 状态 | 系列完结、当季完结、连载中 |
| `online_time` | `days` | 时间 | `days_7`、`days_14`、`days_30`、`days_90` |
| `category_dim_art_style` | `art_style` | 画风（仅漫剧） | 3D漫、2D漫、表情包 |

说明：

- 不同 genre 的候选项 ID 不同，前端按 `show_name` 标签映射到各自 genre 的 `selector_item_id`。
- `sort` 组的空选项为 `id=""`，展示为“全部”；请求时默认排序传 `sort=[]`。
- `content_type` 由 Core 归一化并透传：全部类型传 `[]`，选中“系列剧”传 `["content_type_1"]`；当前 TV/Web 分类筛选暂不调用这项。
- `status` 由 Core 固定输出：全部 / `update_status_1`（系列完结）/ `update_status_2`（当季完结）/ `update_status_3`（连载中）；上游 options 的 `update_status` 行不参与归一化；未选状态时传 `update_status=[]`。
- 上游 `selector_item_id` 为空或 `all` 的项视为“全部/不限”。
- 同一字段传多个值在上游表现不稳定，当前频道查询按“单字段单值子句 + 多子句 OR”构建。

## 当前 TV 分类页规则

### 筛选设置

- 经典分类已从前端移除，Core 分类接口不再作为分类页入口。
- 分类页顶部入口为“筛选设置”，TV 设置页入口为“分类筛选设置”，描述统一为“显示或隐藏筛选项，切换剧集内容的划分类型”；TV/Web 共用同一套状态模型：
  - 6 个行开关：体裁、画幅、推荐、状态、受众、时间。
  - 内容二选一：精选题材 / 精细主题/设定/背景。
- 筛选设置面板顺序：
  1. 体裁
  2. 画幅
  3. 内容
  4. 推荐
  5. 状态
  6. 受众
  7. 时间
- 分类页实际筛选行顺序：
  - 精选题材：体裁 → 画幅 → 选题 / 人设向 / 场景向 → 推荐 → 状态 → 受众 → 时间
  - 精细主题/设定/背景：体裁 → 画幅 → 主题 → 设定 → 背景 → 推荐 → 状态 → 受众 → 时间
- 关闭某行开关时，该行选值立即重置为第一项（全部/默认），行不再显示，且不参与请求；重新打开从第一项开始，不保留关闭前的旧值。
- 切换内容模式时清掉另一内容模式的选择（频道或主题/设定/背景），避免残留筛选。
- 精选题材、精细主题/设定/背景都支持公共筛选（推荐/状态/受众/时间）与“一键刷剧”。
- 分类体裁顺序：全部 → 漫剧 → AI剧 → 真人剧；全部体裁按漫剧 / AI剧 / 真人剧顺序拆成 `comic_series / ai_series / short_play` 三个 genre 并发请求后按轮询合并去重。
- 精选题材：
  - 选题 / 人设 / 场景统一为“选题”三行，共用一个“全部”。
  - 画幅对所有体裁显示。
- 精细主题/设定/背景：
  - 只展示官方列表并按其顺序排序：主题 26 项、设定 39 项、背景 17 项。
  - 官方列表之外的标签不展示，但仍保留在 Core 原始 options 中供精选题材预置频道解析。
- 精细主题/设定/背景中的 theme 行显示为官方名称“主题”；精选题材频道行显示为“选题”，避免同名冲突。
- 状态（系列完结 / 当季完结 / 连载中）对全部体裁生效，不再只限漫剧；系列完结对应 `update_status_1`，当季完结对应 `update_status_2`。
- 画幅顺序：全部 → 横屏 → 竖屏；使用 Core `Series.vertical` 客户端过滤，不下发上游筛选字段。
- 修改某一行筛选不重置其他行；切换体裁按 label 映射并尽量保留通用筛选。
- 一键刷剧、历史、收藏使用同一套归一化筛选快照；后续修改开关不会改写已保存的历史/收藏频道。
- 上游 landpage 可筛选字段包括 `theme/setting/background/art_style/gender/status/days/sort/content_type`；“系统、权谋”等词不出现在可筛选字段中，只可能存在于剧集返回的 `category` 标签里。

### 频道定义

频道 = 若干子句的并集（OR）；每个子句内部是单值字段的交集（AND）；每个频道最多 10 个子句。

#### 频道 ID 规范

- 每个预置频道都有固定英文 ID；Web（`web-ui/pc/landpage.js`）与 TV（`LandpageChannels.java`）的 ID、名称、分组、顺序必须完全一致。
- ID 使用小写英文 `snake_case`，是前端内部标识和 TV 历史/收藏识别字段，不是上游 `selector_item_id`；请求时仍按中文标签解析为各 genre 的 `cate_*` ID。
- 修改展示名、调整频道顺序、增删其他频道或微调子句时，不修改已有频道 ID。
- 若频道核心含义彻底变化，不复用旧 ID；新增 ID。

#### 题材向

| 频道 ID | 频道 | 子句 |
|---|---|---|
| `fantasy` | 玄幻奇幻 | `theme=玄幻/奇幻/魔幻`；`background=异界/游戏世界` |
| `plot_twist` | 反转 | `theme=剧情/反转`；`setting=反套路主角` |
| `action_adventure` | 动作冒险 | `theme=动作/冒险`；`setting=拳击手` |
| `scifi_future` | 科幻 | `theme=科幻`；`background=未来/星际` |
| `romance` | 爱情 | `theme=爱情`；`setting=痴情` |
| `family_baby` | 家庭萌宝 | `theme=家庭/家族/萌宝`；`setting=团宠/神童` |
| `costume_romance` | 古装爱情 | `theme=爱情` + `background=古代/架空/多朝代` |
| `urban_career` | 都市职业 | `background=职场/商界`；`setting=医生 + background=现代`；`setting=律师 + background=现代`；`setting=商界精英 + background=现代`；`setting=特工 + background=现代` |
| `comedy` | 喜剧 | `theme=喜剧`；`setting=戏精/作精/古灵精怪` |
| `pet` | 宠物 | `setting=萌宠/锦鲤` |
| `food` | 美食 | `setting=厨师/厨娘` |
| `war_disaster` | 战争灾难 | `theme=战争/灾难`；`background=乱世` |
| `zhiguai` | 志怪 | `theme=志怪`；`setting=诡物/神怪` |
| `thriller_horror` | 惊悚恐怖 | `theme=惊悚/恐怖`；`setting=变异体` |

#### 人设向

| 频道 ID | 频道 | 子句 |
|---|---|---|
| `comeback` | 逆袭 | `setting=小人物/市井英雄/逆境少年/反套路主角/灰姑娘/落魄女主/废柴`；`theme=成长` |
| `sweet_love` | 甜宠 | `setting=甜妹/宠妻/宠夫/欢喜冤家/年龄差/白月光` |
| `strong_male` | 大男主 | `setting=大男主/天之骄子/热血硬汉/无敌强者` |
| `strong_female` | 大女主 | `setting=大女主/商界女王/直爽女主/美强惨/清冷女主` |
| `mystery_detective` | 悬疑探案 | `theme=悬疑`；`setting=法医/仵作/律师/毒士` |
| `gifted` | 天赋异禀 | `setting=神女/血脉错位/天生灵骨/银发/天才/神童` |
| `power_couple` | 强强联合 | `setting=强强联合/商界精英/业界精英/天才/心思缜密/杀伐果断` |
| `cold_contrast` | 高冷反差 | `setting=高冷/高冷克制/外冷内热/嘴硬心软/反差萌/反差强` |
| `big_shot` | 大佬 | `setting=深藏不露/传奇身份/常胜/无敌强者` |
| `costume_politics` | 古装权谋 | `setting=女帝/将军/书生/毒士` |
| `age_gap` | 年龄差 | `setting=大叔/年龄差/年上/年下` |
| `wuxia` | 侠客江湖 | `setting=侠客/剑客/刺客杀手/武林高手`；`background=江湖` |
| `slice_of_life` | 生活 | `setting=亲缘纠葛/包租公/毒舌/群像` |
| `fantasy_races` | 异族幻想 | `setting=狼人/异族/骑士/龙族/变异体` |

#### 场景向

| 频道 ID | 频道 | 子句 |
|---|---|---|
| `ancient_world` | 古代 | `theme=古装`；`background=古代/架空/多朝代` |
| `modern_urban` | 现代 | `theme=都市`；`background=现代/职场/商界/世家` |
| `period_drama` | 年代 | `theme=年代` |
| `youth_campus` | 青春校园 | `theme=青春`；`background=校园`；`setting=校园焦点/乖乖女/不羁少年` |
| `wild_imagination` | 脑洞 | `background=未来/星际/异界/游戏世界`；`theme=科幻/奇幻` |
| `countryside` | 乡村 | `background=乡村` |
| `showbiz` | 娱乐圈 | `background=星光`；`theme=综艺`；`setting=主播` |
| `republic_era` | 民国 | `background=民国`；`setting=少帅/年代枭雄` |
| `post_apocalyptic` | 末世废土 | `background=废土/极寒/高温/洪荒/海洋` |

### 收藏 / 历史记录

- 按当前账号隔离保存，每个账号独立收藏上限 10 个、最近历史 10 条。
- 记录保存筛选条件和已解析的 queries；其中 `channel` 为固定频道 ID，历史 key 由 `contentMode|genre|orient|channelId|...` 组成，不依赖展示名。
- 从收藏/历史进入时按当前账号和当前选项重新解析 queries，并恢复完整展示名。
- 历史/收藏展示标签只显示 `内容 · 体裁 · 推荐 · 受众`，选值为“全部”的段不显示；精细内容多个标签用 `/` 连接。
- 一键刷剧复用分类页当前已加载列表和分页器快照，首屏不重新请求，后续从快照继续翻页。
- 分类刷剧记录使用 `tv_category_feed_recent_v2` 存储；应用启动时清理所有账号的旧版 `v1` 收藏/历史记录。

## Core 归一化接口

- `landpage.options {genre}`：返回 `genres` 与归一化 `groups`（`theme/setting/background/art_style/gender/status/days/sort`）。
- `landpage.list {genre, selected, offset, limit, session, filterIds}`：`selected` 支持单值字符串或数组（同字段 OR、字段间 AND）；返回 `{items, next, more, session}`。
- HTTP 对应：`GET /api/landpage/options`、`GET /api/landpage`。
