package ink.pengfei.lvguo.feed;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.store.AccountScopedPrefs;

/** 最近分类刷剧筛选记录与收藏（按当前账号隔离；收藏最多 10 个，最近历史 10 条）。 */
public final class CategoryFeedHistory {
    private static final String PREFS_KEY = "tv_category_feed_recent_v2";
    private static final String LEGACY_PREFS_KEY = "tv_category_feed_recent_v1";
    private static final int MAX_RECORDS = 10;
    private static final int MAX_FAVORITES = 10;
    private static volatile boolean legacyCleared = false;

    public static final int FAV_MISSING = 0;
    public static final int FAV_ADDED = 1;
    public static final int FAV_REMOVED = 2;
    public static final int FAV_FULL = 3;

    public static final class Record {
        public final String key;
        public final String label;
        public final boolean favorite;

        Record(String key, String label, boolean favorite) {
            this.key = key == null ? "" : key;
            this.label = label == null || label.isEmpty() ? "全部分类" : label;
            this.favorite = favorite;
        }
    }

    private CategoryFeedHistory() {}

    /** 升级清理：删除所有账号旧版分类刷剧收藏/历史。 */
    public static void clearLegacyRecords() {
        ensureLegacyCleared();
    }

    private static void ensureLegacyCleared() {
        if (legacyCleared) return;
        synchronized (CategoryFeedHistory.class) {
            if (legacyCleared) return;
            try {
                SharedPreferences prefs = App.prefs();
                SharedPreferences.Editor editor = null;
                String prefix = LEGACY_PREFS_KEY + ":";
                for (String key : prefs.getAll().keySet()) {
                    if (key == null) continue;
                    if (key.equals(LEGACY_PREFS_KEY) || key.startsWith(prefix)) {
                        if (editor == null) editor = prefs.edit();
                        editor.remove(key);
                    }
                }
                if (editor != null) editor.apply();
            } catch (Throwable ignored) {}
            legacyCleared = true;
        }
    }

    private static JSONArray load() {
        ensureLegacyCleared();
        try {
            String raw = AccountScopedPrefs.getString(PREFS_KEY, "[]");
            if (raw == null || raw.isEmpty()) return new JSONArray();
            return new JSONArray(raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static void save(JSONArray arr) {
        try {
            AccountScopedPrefs.putString(PREFS_KEY, arr.toString());
        } catch (Exception ignored) {}
    }

    private static String displayLabel(JSONObject o) {
        JSONObject stateJson = o == null ? null : o.optJSONObject("state");
        if (stateJson == null) return "全部分类";
        String computed = CategoryQueryBuilder.buildDisplayLabel(
                CategoryFilterState.fromSnapshotJson(stateJson));
        return computed == null || computed.isEmpty() ? "全部分类" : computed;
    }

    private static boolean usable(JSONObject o) {
        if (o == null) return false;
        if (o.optJSONObject("state") == null) return false;
        JSONArray qs = o.optJSONArray("queries");
        return qs != null && qs.length() > 0;
    }

    /** 收藏列表，最新收藏在前。 */
    public static List<Record> listFavorites() {
        List<JSONObject> list = new ArrayList<>();
        JSONArray arr = load();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (!usable(o) || !o.optBoolean("favorite", false)) continue;
            list.add(o);
        }
        Collections.sort(list, (a, b) -> Long.compare(
                b.optLong("favoritedAt", 0L), a.optLong("favoritedAt", 0L)));
        List<Record> out = new ArrayList<>();
        for (JSONObject o : list) {
            if (out.size() >= MAX_FAVORITES) break;
            out.add(new Record(o.optString("key", ""), displayLabel(o), true));
        }
        return out;
    }

    /** 最近历史（不含收藏），最新使用在前。 */
    public static List<Record> listRecent() {
        List<JSONObject> list = new ArrayList<>();
        JSONArray arr = load();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (!usable(o) || o.optBoolean("favorite", false)) continue;
            list.add(o);
        }
        Collections.sort(list, (a, b) -> Long.compare(
                b.optLong("updatedAt", 0L), a.optLong("updatedAt", 0L)));
        List<Record> out = new ArrayList<>();
        for (JSONObject o : list) {
            if (out.size() >= MAX_RECORDS) break;
            out.add(new Record(o.optString("key", ""), displayLabel(o), false));
        }
        return out;
    }

    public static FeedChannel findChannel(String key) {
        if (key == null || key.isEmpty()) return null;
        JSONArray arr = load();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || !key.equals(o.optString("key", ""))) continue;
            return FeedChannel.fromHistoryJson(o);
        }
        return null;
    }

    /** 进入/点击某套筛选时更新记录：同 key 复用并移到最前，保留收藏状态。 */
    public static void touch(FeedChannel channel) {
        if (channel == null) return;
        JSONArray arr = load();
        JSONObject existing = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && channel.historyKey.equals(o.optString("key", ""))) {
                existing = o;
                break;
            }
        }
        JSONObject fresh = channel.toHistoryJson();
        try {
            if (existing != null) {
                fresh.put("favorite", existing.optBoolean("favorite", false));
                fresh.put("favoritedAt", existing.optLong("favoritedAt", 0L));
            } else {
                fresh.put("favorite", false);
                fresh.put("favoritedAt", 0L);
            }
            fresh.put("updatedAt", System.currentTimeMillis());
        } catch (Exception ignored) {}

        JSONArray out = new JSONArray();
        out.put(fresh);
        int recentKept = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (!usable(o)) continue;
            if (channel.historyKey.equals(o.optString("key", ""))) continue;
            boolean fav = o.optBoolean("favorite", false);
            if (!fav) {
                if (recentKept >= MAX_RECORDS) continue;
                recentKept++;
            }
            out.put(o);
        }
        save(out);
    }

    public static int toggleFavorite(String key) {
        if (key == null || key.isEmpty()) return FAV_MISSING;
        JSONArray arr = load();
        int favorites = 0;
        int target = -1;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (!usable(o)) continue;
            if (o.optBoolean("favorite", false)) favorites++;
            if (key.equals(o.optString("key", ""))) target = i;
        }
        if (target < 0) return FAV_MISSING;
        JSONObject o = arr.optJSONObject(target);
        if (o == null) return FAV_MISSING;
        try {
            if (o.optBoolean("favorite", false)) {
                o.put("favorite", false);
                o.put("favoritedAt", 0L);
                o.put("updatedAt", System.currentTimeMillis());
                arr.put(target, o);
                save(arr);
                return FAV_REMOVED;
            }
            if (favorites >= MAX_FAVORITES) return FAV_FULL;
            long now = System.currentTimeMillis();
            o.put("favorite", true);
            o.put("favoritedAt", now);
            o.put("updatedAt", now);
            arr.put(target, o);
            save(arr);
            return FAV_ADDED;
        } catch (Exception e) {
            return FAV_MISSING;
        }
    }
}
