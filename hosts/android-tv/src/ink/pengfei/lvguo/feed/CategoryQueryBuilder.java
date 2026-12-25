package ink.pengfei.lvguo.feed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** 分类页、分类刷剧、历史重建共用的 landpage 查询构建器。 */
public final class CategoryQueryBuilder {
    public static final String[] GENRES_ALL = {"comic_series", "ai_series", "short_play"};
    private static final String[] COMMON_FILTERS = {"sort", "status", "gender", "days"};
    private static final String[] DETAIL_FILTERS = {"theme", "setting", "background"};

    private CategoryQueryBuilder() {}

    public static final class BuiltQuery {
        public final List<LandpageMergePager.QuerySpec> specs;
        public final String label;
        public final List<String> filterLines;

        BuiltQuery(List<LandpageMergePager.QuerySpec> specs, String label) {
            this.specs = specs == null ? new ArrayList<>() : specs;
            this.label = label == null || label.isEmpty() ? "全部分类" : label;
            this.filterLines = Collections.singletonList(this.label);
        }
    }

    public static BuiltQuery build(
            CategoryFilterState rawState,
            Map<String, JSONObject> optionsByGenre,
            Map<String, Map<String, LandpageChannels.Resolved>> resolvedByGenre) {
        CategoryFilterState state = effectiveState(rawState, resolvedByGenre);
        List<LandpageMergePager.QuerySpec> specs = buildSpecs(state, optionsByGenre, resolvedByGenre);
        return new BuiltQuery(specs, buildDisplayLabel(state));
    }

    private static List<LandpageMergePager.QuerySpec> buildSpecs(
            CategoryFilterState state,
            Map<String, JSONObject> optionsByGenre,
            Map<String, Map<String, LandpageChannels.Resolved>> resolvedByGenre) {
        List<LandpageMergePager.QuerySpec> specs = new ArrayList<>();
        if (state == null) return specs;
        CategoryFilterState s = effectiveState(state, resolvedByGenre);
        List<String> genres = genresFor(s);
        if (s.getContentMode() == CategoryFilterState.ContentMode.CURATED) {
            buildCurated(s, genres, optionsByGenre, resolvedByGenre, specs);
        } else {
            buildDetailed(s, genres, optionsByGenre, specs);
        }
        return specs;
    }

    private static CategoryFilterState effectiveState(
            CategoryFilterState rawState,
            Map<String, Map<String, LandpageChannels.Resolved>> resolvedByGenre) {
        CategoryFilterState state = rawState == null
                ? new CategoryFilterState().effective() : rawState.effective();
        if (state.getContentMode() == CategoryFilterState.ContentMode.CURATED) {
            String channelId = state.getChannelId();
            if (!channelId.isEmpty() && !channelAvailable(channelId, genresFor(state), resolvedByGenre)) {
                state.setChannelId("");
            }
        }
        return state;
    }

    private static List<String> genresFor(CategoryFilterState state) {
        String safeGenre = state.getGenre();
        return "all".equals(safeGenre)
                ? Arrays.asList(GENRES_ALL) : Collections.singletonList(safeGenre);
    }

    private static boolean channelAvailable(
            String channelId,
            List<String> genres,
            Map<String, Map<String, LandpageChannels.Resolved>> resolvedByGenre) {
        if (resolvedByGenre == null) return false;
        for (String g : genres) {
            Map<String, LandpageChannels.Resolved> map = resolvedByGenre.get(g);
            if (map != null && map.containsKey(channelId)) return true;
        }
        return false;
    }

    private static void buildCurated(
            CategoryFilterState state,
            List<String> genres,
            Map<String, JSONObject> optionsByGenre,
            Map<String, Map<String, LandpageChannels.Resolved>> resolvedByGenre,
            List<LandpageMergePager.QuerySpec> specs) {
        String channelId = state.getChannelId();
        for (String g : genres) {
            JSONObject opts = optionsByGenre == null ? null : optionsByGenre.get(g);
            Map<String, Map<String, String>> maps = labelMaps(opts);
            JSONObject common = commonSelection(state, opts, maps);
            if (!channelId.isEmpty()) {
                Map<String, LandpageChannels.Resolved> resolved =
                        resolvedByGenre == null ? null : resolvedByGenre.get(g);
                LandpageChannels.Resolved rc = resolved == null ? null : resolved.get(channelId);
                if (rc != null && !rc.queries.isEmpty()) {
                    for (JSONObject q : rc.queries) {
                        specs.add(new LandpageMergePager.QuerySpec(g, copyInto(q, common)));
                    }
                }
                continue;
            }
            specs.add(new LandpageMergePager.QuerySpec(g, common));
        }
    }

    private static void buildDetailed(
            CategoryFilterState state,
            List<String> genres,
            Map<String, JSONObject> optionsByGenre,
            List<LandpageMergePager.QuerySpec> specs) {
        boolean allGenres = "all".equals(state.getGenre());
        for (String g : genres) {
            JSONObject opts = optionsByGenre == null ? null : optionsByGenre.get(g);
            Map<String, Map<String, String>> maps = labelMaps(opts);
            JSONObject sel = commonSelection(state, opts, maps);
            boolean missing = false;
            for (String key : DETAIL_FILTERS) {
                String label = state.getSelected(key);
                if (label.isEmpty()) continue;
                if (!hasGroup(opts, key)) {
                    if (allGenres) {
                        missing = true;
                        break;
                    }
                    continue;
                }
                Map<String, String> byLabel = maps.get(key);
                String id = byLabel == null ? null : byLabel.get(label);
                if (id == null || id.isEmpty()) {
                    if (allGenres) {
                        missing = true;
                        break;
                    }
                    continue;
                }
                try {
                    sel.put(key, id);
                } catch (Exception ignored) {}
            }
            if (!missing) specs.add(new LandpageMergePager.QuerySpec(g, sel));
        }
    }

    private static JSONObject commonSelection(
            CategoryFilterState state,
            JSONObject opts,
            Map<String, Map<String, String>> maps) {
        JSONObject out = new JSONObject();
        for (String key : COMMON_FILTERS) {
            String label = state.getSelected(key);
            if (label.isEmpty()) continue;
            if (!hasGroup(opts, key)) continue;
            Map<String, String> byLabel = maps.get(key);
            String id = byLabel == null ? null : byLabel.get(label);
            if (id == null || id.isEmpty()) continue;
            try {
                out.put(key, id);
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static String buildDisplayLabel(CategoryFilterState rawState) {
        CategoryFilterState state = rawState == null
                ? new CategoryFilterState().effective() : rawState.effective();
        List<String> segments = new ArrayList<>();
        List<String> content = new ArrayList<>();
        if (state.getContentMode() == CategoryFilterState.ContentMode.CURATED) {
            String channelId = state.getChannelId();
            if (!channelId.isEmpty()) {
                for (LandpageChannels.Channel channel : LandpageChannels.all()) {
                    if (channel.id.equals(channelId)) {
                        content.add(channel.label);
                        break;
                    }
                }
            }
        } else {
            for (String key : DETAIL_FILTERS) addSelectedValue(content, state, key);
        }
        if (!content.isEmpty()) segments.add(joinLines(content, "/"));
        if (!"all".equals(state.getGenre())) {
            String gl = genreLabel(state.getGenre());
            if (!"全部".equals(gl)) segments.add(gl);
        }
        addSelectedValue(segments, state, "sort");
        addSelectedValue(segments, state, "gender");
        String label = joinLines(segments, " · ");
        return label.isEmpty() ? "全部分类" : label;
    }

    private static void addSelectedValue(List<String> values, CategoryFilterState state, String key) {
        String value = state.getSelected(key);
        if (value == null || value.isEmpty() || "全部".equals(value) || "默认".equals(value)) return;
        values.add(value);
    }

    private static String genreLabel(String value) {
        if ("short_play".equals(value)) return "真人剧";
        if ("comic_series".equals(value)) return "漫剧";
        if ("ai_series".equals(value)) return "AI剧";
        return "全部";
    }

    private static String joinLines(List<String> lines, String separator) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (line == null || line.isEmpty()) continue;
            if (sb.length() > 0) sb.append(separator);
            sb.append(line);
        }
        return sb.toString();
    }

    private static Map<String, Map<String, String>> labelMaps(JSONObject opts) {
        Map<String, Map<String, String>> maps = new HashMap<>();
        JSONArray gs = opts == null ? null : opts.optJSONArray("groups");
        for (int i = 0; gs != null && i < gs.length(); i++) {
            JSONObject g = gs.optJSONObject(i);
            if (g == null) continue;
            String key = g.optString("key", "");
            Map<String, String> byLabel = maps.get(key);
            if (byLabel == null) {
                byLabel = new HashMap<>();
                maps.put(key, byLabel);
            }
            JSONArray arr = g.optJSONArray("options");
            for (int j = 0; arr != null && j < arr.length(); j++) {
                JSONObject o = arr.optJSONObject(j);
                if (o == null) continue;
                String label = o.optString("label", "");
                String id = o.optString("id", "");
                if (!label.isEmpty() && !id.isEmpty()) byLabel.put(label, id);
            }
        }
        return maps;
    }

    private static boolean hasGroup(JSONObject opts, String key) {
        JSONArray gs = opts == null ? null : opts.optJSONArray("groups");
        for (int i = 0; gs != null && i < gs.length(); i++) {
            JSONObject g = gs.optJSONObject(i);
            if (g != null && key.equals(g.optString("key", ""))) return true;
        }
        return false;
    }

    private static JSONObject copyInto(JSONObject base, JSONObject extra) {
        JSONObject out = new JSONObject();
        copyKeys(out, base);
        copyKeys(out, extra);
        return out;
    }

    private static void copyKeys(JSONObject dst, JSONObject src) {
        if (dst == null || src == null) return;
        Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String key = it.next();
            Object value = src.opt(key);
            if (value == null || value == JSONObject.NULL) continue;
            try {
                dst.put(key, value);
            } catch (Exception ignored) {}
        }
    }
}
