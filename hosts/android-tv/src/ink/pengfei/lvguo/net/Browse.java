package ink.pengfei.lvguo.net;

import ink.pengfei.lvguo.core.CoreBridge;
import ink.pengfei.lvguo.model.Series;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 首页信息流、榜单、分类筛选与评论接口外观类（全部委托给 {@link CoreBridge}）。
 */
public final class Browse {
    private Browse() {}

    public static final String CH_RECOMMEND = "16";

    private static volatile List<String[]> cachedChannels = new ArrayList<>();
    private static final long DM_CACHE_TTL_MS = 300_000L;
    private static final long CM_CACHE_TTL_MS = 120_000L;
    private static final int ENGAGEMENT_CACHE_CAP = 24;

    private static final class CachedJson {
        final JSONObject data;
        final long atMs;
        CachedJson(JSONObject data, long atMs) { this.data = data; this.atMs = atMs; }
    }

    private static final java.util.Map<String, CachedJson> engagementCache =
            new java.util.LinkedHashMap<String, CachedJson>(ENGAGEMENT_CACHE_CAP, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, CachedJson> eldest) {
                    return size() > ENGAGEMENT_CACHE_CAP;
                }
            };

    private static JSONObject getEngagementCached(String key, long ttlMs) {
        synchronized (engagementCache) {
            CachedJson hit = engagementCache.get(key);
            if (hit != null && System.currentTimeMillis() - hit.atMs < ttlMs) {
                return hit.data;
            }
            if (hit != null) engagementCache.remove(key);
            return null;
        }
    }

    private static void putEngagementCached(String key, JSONObject data) {
        if (data == null) return;
        synchronized (engagementCache) {
            engagementCache.put(key, new CachedJson(data, System.currentTimeMillis()));
        }
    }

    /** 预热指定剧集的弹幕（仅开启弹幕时）与首屏评论（严格独立缓存，绝不混入弹幕）。 */
    public static void preloadEngagement(String id, String episodeId, int durationSec, boolean includeDanmaku) {
        if (id == null || id.isEmpty() || episodeId == null || episodeId.isEmpty()) return;
        if (includeDanmaku) {
            try { danmaku(id, episodeId, durationSec); } catch (Exception ignored) {}
        }
        try { comments(id, episodeId, 0); } catch (Exception ignored) {}
    }

    public static final class Result {
        public final List<Series> items = new ArrayList<>();
        public int next;
        public boolean more;
        public String session = "";
        public String cell = "";
        public JSONObject selector;
    }

    public static synchronized List<String[]> feedChannels() {
        if (!cachedChannels.isEmpty()) return new ArrayList<>(cachedChannels);
        try {
            JSONObject home = CoreBridge.call("home", null);
            JSONArray arr = home.optJSONArray("channels");
            List<String[]> list = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject c = arr.optJSONObject(i);
                    if (c == null) continue;
                    String id = c.optString("id");
                    String label = c.optString("label");
                    if (!id.isEmpty() && !label.isEmpty()) list.add(new String[]{id, label});
                }
            }
            if (!list.isEmpty()) {
                cachedChannels = list;
                return new ArrayList<>(list);
            }
        } catch (Exception ignored) {}
        List<String[]> fallback = new ArrayList<>();
        fallback.add(new String[]{CH_RECOMMEND, "推荐"});
        return fallback;
    }

    public static Result forYou(int offset) throws Exception {
        return forYou(CH_RECOMMEND, offset, false);
    }

    public static Result forYou(String channel, int offset) throws Exception {
        return forYou(channel, offset, false);
    }

    public static Result forYou(String channel, int offset, boolean first) throws Exception {
        return forYou(channel, offset, "", "", "");
    }

    public static Result forYou(String channel, int offset, String cell, String session, String filterIds) throws Exception {
        JSONObject p = new JSONObject()
                .put("channel", channel == null || channel.isEmpty() ? CH_RECOMMEND : channel)
                .put("offset", Math.max(0, offset));
        if (cell != null && !cell.isEmpty()) p.put("cell", cell);
        if (session != null && !session.isEmpty()) p.put("session", session);
        if (filterIds != null && !filterIds.isEmpty()) p.put("filterIds", filterIds);
        JSONObject res = CoreBridge.call("foryou", p);
        JSONObject pageObj = res.optJSONObject("page");
        Result r = parseResult(pageObj != null ? pageObj : res);
        r.cell = res.optString("cell", "");
        if (r.session == null || r.session.isEmpty()) {
            r.session = res.optString("session", "");
        }
        return r;
    }

    public static Result page(String board, String filter, int offset, String session) throws Exception {
        return page("all", board, filter, offset, session);
    }

    public static Result page(String type, String board, String filter, int offset, String session) throws Exception {
        if (filter != null && !filter.isEmpty()) {
            JSONObject sel = new JSONObject();
            sel.put("精选", filter);
            return categoryPage(type, board, sel, offset, session);
        }
        JSONObject p = new JSONObject()
                .put("board", board == null || board.isEmpty() ? Repo.BOARD_RECOMMEND : board)
                .put("offset", Math.max(0, offset))
                .put("session", session == null ? "" : session);
        JSONObject res = CoreBridge.call("rank", p);
        return parseResult(res);
    }

    public static JSONObject categoryOptions(String type) throws Exception {
        return CoreBridge.call("category.options", new JSONObject()
                .put("type", type == null || type.isEmpty() ? "all" : type));
    }

    public static Result categoryPage(String type, String board, JSONObject selected, int offset, String session) throws Exception {
        JSONObject p = new JSONObject()
                .put("type", type == null || type.isEmpty() ? "all" : type)
                .put("board", board == null ? "" : board)
                .put("selected", selected == null ? new JSONObject() : selected)
                .put("offset", Math.max(0, offset))
                .put("session", session == null ? "" : session);
        JSONObject res = CoreBridge.call("category.list", p);
        return parseResult(res);
    }

    /** landpage/v 归一化筛选项（genre：short_play / comic_series / ai_series）。 */
    public static JSONObject landpageOptions(String genre) throws Exception {
        JSONObject p = new JSONObject()
                .put("genre", genre == null || genre.isEmpty() ? "short_play" : genre);
        return CoreBridge.call("landpage.options", p);
    }

    /** landpage/v 筛选列表；selected 支持单值字符串或 ID 数组（同字段 OR、字段间 AND）。 */
    public static Result landpagePage(String genre, JSONObject selected, int offset, String session,
                                      List<String> seenIds, int limit) throws Exception {
        JSONObject p = new JSONObject()
                .put("genre", genre == null || genre.isEmpty() ? "short_play" : genre)
                .put("selected", selected == null ? new JSONObject() : selected)
                .put("offset", Math.max(0, offset))
                .put("session", session == null ? "" : session)
                .put("limit", Math.max(1, Math.min(30, limit)));
        if (seenIds != null && !seenIds.isEmpty()) {
            JSONArray arr = new JSONArray();
            for (String id : seenIds) {
                if (id != null && !id.isEmpty()) arr.put(id);
            }
            if (arr.length() > 0) p.put("filterIds", arr);
        }
        JSONObject res = CoreBridge.call("landpage.list", p);
        return parseResult(res);
    }

    /** 拉取分集原生时间轴弹幕（TV 端只读，返回 items 含 text/offsetMs/likes）。 */
    public static JSONObject danmakuCached(String id, String episodeId) {
        String key = "dm|" + (id == null ? "" : id) + "|" + (episodeId == null ? "" : episodeId);
        return getEngagementCached(key, DM_CACHE_TTL_MS);
    }

    public static JSONObject danmakuPage(String id, String episodeId, int startMs, int durationSec) throws Exception {
        JSONObject p = new JSONObject()
                .put("id", id == null ? "" : id)
                .put("vid", episodeId == null ? "" : episodeId)
                .put("startMs", Math.max(0, startMs))
                .put("durationMs", durationSec > 0 ? (long) durationSec * 1000L : 0L)
                .put("count", 200)
                .put("all", false);
        return CoreBridge.call("danmaku", p);
    }

    public static JSONObject danmaku(String id, String episodeId, int durationSec) throws Exception {
        String key = "dm|" + (id == null ? "" : id) + "|" + (episodeId == null ? "" : episodeId);
        JSONObject hit = getEngagementCached(key, DM_CACHE_TTL_MS);
        if (hit != null) return hit;
        JSONObject p = new JSONObject()
                .put("id", id == null ? "" : id)
                .put("vid", episodeId == null ? "" : episodeId)
                .put("durationMs", durationSec > 0 ? (long) durationSec * 1000L : 0L)
                .put("all", true);
        JSONObject res = CoreBridge.call("danmaku", p);
        if (res != null) putEngagementCached(key, res);
        return res;
    }

    public static JSONObject comments(String id, int offset) throws Exception {
        return comments(id, null, offset, "");
    }

    public static JSONObject comments(String id, String episodeId, int offset) throws Exception {
        return comments(id, episodeId, offset, "");
    }

    public static JSONObject comments(String id, String episodeId, int offset, String cursor) throws Exception {
        int off = Math.max(0, offset);
        String cur = cursor == null ? "" : cursor;
        String key = off == 0 && cur.isEmpty()
                ? ("cm|" + (id == null ? "" : id) + "|" + (episodeId == null ? "" : episodeId)) : null;
        if (key != null) {
            JSONObject hit = getEngagementCached(key, CM_CACHE_TTL_MS);
            if (hit != null) return hit;
        }
        JSONObject p = new JSONObject()
                .put("id", id == null ? "" : id)
                .put("vid", episodeId == null ? "" : episodeId)
                .put("offset", off);
        if (!cur.isEmpty()) p.put("cursor", cur);
        JSONObject res = CoreBridge.call("comments", p);
        JSONArray src = res.optJSONArray("items");
        JSONArray mapped = new JSONArray();
        if (src != null) {
            for (int i = 0; i < src.length(); i++) {
                JSONObject it = src.optJSONObject(i);
                if (it == null) continue;
                JSONObject row = new JSONObject();
                String cid = it.optString("id");
                if (cid.isEmpty()) cid = id + "_" + off + "_" + cur + "_" + i;
                row.put("comment_id", cid);
                row.put("text", it.optString("text"));
                row.put("score", it.optString("score"));
                row.put("digg_count", it.optLong("likes"));
                row.put("user_info", new JSONObject()
                        .put("user_name", it.optString("user", "观众"))
                        .put("user_avatar", it.optString("avatar", "")));
                mapped.put(row);
            }
        }
        JSONObject out = new JSONObject();
        out.put("comment", mapped);
        out.put("comment_cnt", res.optLong("comment_cnt", res.optLong("total", mapped.length())));
        out.put("cursor", res.optString("cursor", ""));
        int next = res.optInt("next_offset", offset + mapped.length());
        out.put("next_offset", next);
        out.put("has_more", res.optBoolean("has_more", false));
        if (key != null) putEngagementCached(key, out);
        return out;
    }

    public static String commentText(JSONObject row) {
        if (row == null) return "";
        String t = row.optString("text");
        if (!t.isEmpty()) return t;
        return row.optString("content");
    }

    public static JSONArray commentImages(JSONObject row) {
        JSONArray arr = row == null ? null : row.optJSONArray("images");
        return arr != null ? arr : new JSONArray();
    }

    public static List<Series> search(String query) throws Exception {
        return OnlineSearch.page(query, 1).items;
    }

    public static void collect(Object value, List<Series> out, java.util.Set<String> seen) {
        // 兼容接口保留：搜索直连 Core
    }

    public static String categoryNames(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (!raw.trim().startsWith("[")) return raw;
        try {
            JSONArray a = new JSONArray(raw);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                String v = a.optString(i);
                if (v == null || v.isEmpty()) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null) v = o.optString("name", o.optString("category_name"));
                }
                if (v != null && !v.trim().isEmpty()) {
                    if (sb.length() > 0) sb.append(',');
                    sb.append(v.trim());
                }
            }
            return sb.toString();
        } catch (Exception ignored) {
            return raw;
        }
    }

    private static Result parseResult(JSONObject res) {
        Result r = new Result();
        if (res == null) return r;
        List<Series> list = Repo.parseSeriesList(res.optJSONArray("items"));
        r.items.addAll(list);
        r.next = res.optInt("next", list.size());
        r.more = res.optBoolean("more", false);
        r.session = res.optString("session", "");
        Catalog.merge(list);
        return r;
    }
}
