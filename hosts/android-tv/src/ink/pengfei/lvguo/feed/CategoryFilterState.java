package ink.pengfei.lvguo.feed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 分类页与分类刷剧共用的筛选状态。
 *
 * 设置（内容模式 + 行开关）持久化；当前选值由页面/刷剧快照持有。
 * 关闭的行在 normalize() 后一定是第一项（全部/默认），不会进入查询。
 */
public final class CategoryFilterState {
    public enum ContentMode {
        CURATED("精选题材"),
        DETAILED("精细主题/设定/背景");

        public final String label;

        ContentMode(String label) {
            this.label = label;
        }
    }

    public static final String[] TOGGLE_GROUPS = {
            "genre", "orient", "sort", "status", "gender", "days"
    };
    private static final String[] COMMON_FILTERS = {"sort", "status", "gender", "days"};
    private static final String[] DETAIL_FILTERS = {"theme", "setting", "background"};

    private ContentMode contentMode = ContentMode.CURATED;
    private final Set<String> disabled = new HashSet<>();
    private String genre = "all";
    private String orient = "all";
    private String channelId = "";
    private final Map<String, String> selected = new LinkedHashMap<>();

    public ContentMode getContentMode() {
        return contentMode;
    }

    public void setContentMode(ContentMode mode) {
        ContentMode next = mode == null ? ContentMode.CURATED : mode;
        if (next != contentMode) {
            contentMode = next;
            if (contentMode == ContentMode.CURATED) {
                for (String key : DETAIL_FILTERS) selected.remove(key);
            } else {
                channelId = "";
            }
        }
        normalize();
    }

    public String getGenre() {
        return genre == null || genre.isEmpty() ? "all" : genre;
    }

    public void setGenre(String value) {
        genre = value == null || value.isEmpty() ? "all" : value;
    }

    public String getOrient() {
        return orient == null || orient.isEmpty() ? "all" : orient;
    }

    public void setOrient(String value) {
        orient = value == null || value.isEmpty() ? "all" : value;
    }

    public String getChannelId() {
        return channelId == null ? "" : channelId;
    }

    public void setChannelId(String value) {
        channelId = value == null ? "" : value;
    }

    public String getSelected(String key) {
        String value = selected.get(key);
        return value == null ? "" : value;
    }

    public void select(String key, String label) {
        if (key == null || key.isEmpty()) return;
        if (label == null || label.isEmpty()) {
            selected.remove(key);
        } else {
            selected.put(key, label);
        }
    }

    public Map<String, String> selectedLabels() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : selected.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    public boolean isEnabled(String group) {
        return isToggleGroup(group) && !disabled.contains(group);
    }

    public int enabledCount() {
        int count = 0;
        for (String group : TOGGLE_GROUPS) {
            if (isEnabled(group)) count++;
        }
        return count;
    }

    public void setEnabled(String group, boolean on) {
        if (!isToggleGroup(group)) return;
        if (on) {
            disabled.remove(group);
        } else {
            disabled.add(group);
            if ("genre".equals(group)) genre = "all";
            else if ("orient".equals(group)) orient = "all";
            else selected.remove(group);
        }
        normalize();
    }

    /** 关闭的行回到第一项，内容模式不兼容的选值一并清理。 */
    public void normalize() {
        if (genre == null || genre.isEmpty()) genre = "all";
        if (orient == null || orient.isEmpty()) orient = "all";
        if (channelId == null) channelId = "";
        if (!isEnabled("genre")) genre = "all";
        if (!isEnabled("orient")) orient = "all";
        for (String key : COMMON_FILTERS) {
            if (!isEnabled(key)) selected.remove(key);
        }
        if (contentMode == ContentMode.CURATED) {
            for (String key : DETAIL_FILTERS) selected.remove(key);
        } else {
            channelId = "";
        }
        Iterator<Map.Entry<String, String>> it = selected.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            if (e.getKey() == null || e.getKey().isEmpty() || e.getValue() == null || e.getValue().isEmpty()) {
                it.remove();
            }
        }
    }

    public CategoryFilterState copy() {
        CategoryFilterState out = new CategoryFilterState();
        out.contentMode = contentMode;
        out.disabled.addAll(disabled);
        out.genre = genre;
        out.orient = orient;
        out.channelId = channelId;
        out.selected.putAll(selected);
        return out;
    }

    /** 查询前使用：任何调用方都拿不到关闭行/不兼容内容模式里的旧值。 */
    public CategoryFilterState effective() {
        CategoryFilterState out = copy();
        out.normalize();
        return out;
    }

    public String contentModeLabel() {
        return contentMode == null ? ContentMode.CURATED.label : contentMode.label;
    }

    public JSONObject toSettingsJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("contentMode", contentMode == ContentMode.DETAILED ? "detailed" : "curated");
            JSONArray off = new JSONArray();
            for (String group : TOGGLE_GROUPS) {
                if (disabled.contains(group)) off.put(group);
            }
            out.put("disabled", off);
        } catch (Exception ignored) {}
        return out;
    }

    public static CategoryFilterState fromSettingsJson(JSONObject json) {
        CategoryFilterState out = new CategoryFilterState();
        if (json != null) {
            String mode = json.optString("contentMode", "curated");
            out.contentMode = "detailed".equals(mode) ? ContentMode.DETAILED : ContentMode.CURATED;
            JSONArray off = json.optJSONArray("disabled");
            for (int i = 0; off != null && i < off.length(); i++) {
                String group = off.optString(i, "");
                if (isToggleGroup(group)) out.disabled.add(group);
            }
        }
        out.normalize();
        return out;
    }

    /** 分类刷剧/历史快照：只保留生效内容模式与生效选值。 */
    public JSONObject toSnapshotJson() {
        CategoryFilterState s = effective();
        JSONObject out = new JSONObject();
        try {
            out.put("contentMode", s.contentMode == ContentMode.DETAILED ? "detailed" : "curated");
            out.put("genre", s.genre);
            out.put("orient", s.orient);
            out.put("channel", s.channelId);
            JSONObject sel = new JSONObject();
            for (Map.Entry<String, String> e : s.selected.entrySet()) {
                sel.put(e.getKey(), e.getValue());
            }
            out.put("selected", sel);
        } catch (Exception ignored) {}
        return out;
    }

    public static CategoryFilterState fromSnapshotJson(JSONObject json) {
        CategoryFilterState out = new CategoryFilterState();
        if (json != null) {
            String mode = json.optString("contentMode", "curated");
            out.contentMode = "detailed".equals(mode) ? ContentMode.DETAILED : ContentMode.CURATED;
            out.genre = json.optString("genre", "all");
            out.orient = json.optString("orient", "all");
            out.channelId = json.optString("channel", "");
            JSONObject sel = json.optJSONObject("selected");
            if (sel != null) {
                Iterator<String> it = sel.keys();
                while (it.hasNext()) {
                    String key = it.next();
                    String value = sel.optString(key, "");
                    if (!value.isEmpty()) out.selected.put(key, value);
                }
            }
        }
        out.normalize();
        return out;
    }

    private static boolean isToggleGroup(String group) {
        return group != null && Arrays.asList(TOGGLE_GROUPS).contains(group);
    }
}
