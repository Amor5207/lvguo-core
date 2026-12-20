package ink.pengfei.lvguo.net;

import ink.pengfei.lvguo.core.CoreBridge;
import ink.pengfei.lvguo.model.Series;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 刷剧统一取数入口：来源映射、混榜、循环与去重由 Core feed.page 负责。 */
public final class FeedApi {
    private FeedApi() {}

    public static final class Result {
        public final List<Series> items = new ArrayList<>();
        public String session = "";
        public boolean more = true;
    }

    public static Result page(String session, String type, String playlist,
                              String filterIds, List<String> cooledIds, List<String> avoidIds,
                              int limit) throws Exception {
        JSONObject params = new JSONObject()
                .put("session", session == null ? "" : session)
                .put("type", type == null || type.isEmpty() ? "all" : type)
                .put("playlist", playlist == null || playlist.isEmpty() ? "recommend" : playlist)
                .put("limit", Math.max(1, Math.min(30, limit)));
        if (filterIds != null && !filterIds.isEmpty()) params.put("filterIds", filterIds);
        putIds(params, "cooledIds", cooledIds);
        putIds(params, "avoidIds", avoidIds);

        JSONObject res = CoreBridge.call("feed.page", params);
        Result out = new Result();
        out.session = res.optString("session", "");
        out.more = res.optBoolean("more", true);
        out.items.addAll(Repo.parseSeriesList(res.optJSONArray("items")));
        return out;
    }

    private static void putIds(JSONObject params, String key, List<String> ids) throws Exception {
        if (ids == null || ids.isEmpty()) return;
        JSONArray arr = new JSONArray();
        for (String id : ids) {
            if (id != null && !id.isEmpty()) arr.put(id);
        }
        if (arr.length() > 0) params.put(key, arr);
    }
}
