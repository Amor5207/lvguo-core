package ink.pengfei.lvguo.feed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import ink.pengfei.lvguo.model.Series;

/** 分类刷剧频道：保存归一化筛选快照，不感知筛选设置开关。 */
public final class FeedChannel {
    public final CategoryFilterState state;
    public final List<LandpageMergePager.QuerySpec> queries;
    public final String label;
    public final List<String> filterLines;
    public final String historyKey;
    public final boolean fromHistory;
    /** 从分类页一键刷剧时带入的当前已加载列表和后续分页器快照，仅内存使用，不写入历史。 */
    public final List<Series> seedItems = new ArrayList<>();
    public LandpageMergePager seedPager;

    public FeedChannel(CategoryFilterState state, List<LandpageMergePager.QuerySpec> queries,
                       String label, List<String> filterLines) {
        this(state, queries, label, filterLines, false);
    }

    FeedChannel(CategoryFilterState state, List<LandpageMergePager.QuerySpec> queries,
                String label, List<String> filterLines, boolean fromHistory) {
        this.state = state == null ? new CategoryFilterState().effective() : state.effective();
        this.queries = queries == null ? new ArrayList<>() : new ArrayList<>(queries);
        this.label = label == null || label.isEmpty() ? "全部分类" : label;
        List<String> lines = new ArrayList<>();
        if (filterLines != null) {
            for (String line : filterLines) {
                if (line != null && !line.isEmpty()) lines.add(line);
            }
        }
        if (lines.isEmpty()) lines.add(this.label);
        this.filterLines = lines;
        this.historyKey = buildHistoryKey();
        this.fromHistory = fromHistory;
    }

    public String orient() {
        return state.getOrient();
    }

    /** 历史去重只看侧边栏展示的参数；状态/时间不参与 key。 */
    private String buildHistoryKey() {
        StringBuilder sb = new StringBuilder();
        sb.append(state.getContentMode().name())
                .append('|').append(state.getGenre())
                .append('|').append(state.getOrient())
                .append('|').append(state.getChannelId());
        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> e : state.selectedLabels().entrySet()) {
            if ("days".equals(e.getKey()) || "status".equals(e.getKey())) continue;
            if (e.getValue() != null && !e.getValue().isEmpty()) sorted.put(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            sb.append('|').append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    public JSONObject toHistoryJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("key", historyKey);
            o.put("state", state.toSnapshotJson());
            o.put("label", label);
            JSONArray qs = new JSONArray();
            for (LandpageMergePager.QuerySpec q : queries) {
                if (q == null) continue;
                JSONObject qo = new JSONObject();
                qo.put("genre", q.genre);
                qo.put("selected", q.selected);
                qs.put(qo);
            }
            o.put("queries", qs);
            JSONArray arr = new JSONArray();
            for (String line : filterLines) arr.put(line);
            o.put("lines", arr);
            o.put("updatedAt", System.currentTimeMillis());
        } catch (Exception ignored) {}
        return o;
    }

    public static FeedChannel fromHistoryJson(JSONObject o) {
        if (o == null) return null;
        try {
            JSONArray qs = o.optJSONArray("queries");
            if (qs == null || qs.length() == 0) return null;
            JSONObject stateJson = o.optJSONObject("state");
            if (stateJson == null) return null;
            List<LandpageMergePager.QuerySpec> queries = new ArrayList<>();
            for (int i = 0; i < qs.length(); i++) {
                JSONObject qo = qs.optJSONObject(i);
                if (qo == null) continue;
                String g = qo.optString("genre", "short_play");
                JSONObject sel = qo.optJSONObject("selected");
                queries.add(new LandpageMergePager.QuerySpec(g, sel == null ? new JSONObject() : sel));
            }
            if (queries.isEmpty()) return null;
            List<String> lines = new ArrayList<>();
            JSONArray arr = o.optJSONArray("lines");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                String line = arr.optString(i, "");
                if (!line.isEmpty()) lines.add(line);
            }
            return new FeedChannel(
                    CategoryFilterState.fromSnapshotJson(stateJson),
                    queries,
                    o.optString("label", ""),
                    lines,
                    true);
        } catch (Exception e) {
            return null;
        }
    }
}
