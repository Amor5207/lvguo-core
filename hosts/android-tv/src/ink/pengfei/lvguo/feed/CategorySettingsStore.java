package ink.pengfei.lvguo.feed;

import org.json.JSONObject;

import ink.pengfei.lvguo.App;

/** 筛选设置的持久化：只保存内容模式与 6 个行开关，不保存页面当前选值。 */
public final class CategorySettingsStore {
    private static final String PREFS_KEY = "tv_category_filter_settings_v1";

    private CategorySettingsStore() {}

    public static CategoryFilterState load() {
        try {
            String raw = App.prefs().getString(PREFS_KEY, "");
            if (raw != null && !raw.isEmpty()) {
                return CategoryFilterState.fromSettingsJson(new JSONObject(raw));
            }
        } catch (Exception ignored) {}
        return defaultState();
    }

    private static CategoryFilterState defaultState() {
        CategoryFilterState state = new CategoryFilterState();
        state.setEnabled("gender", false);
        state.setEnabled("days", false);
        return state;
    }

    public static void save(CategoryFilterState state) {
        if (state == null) return;
        try {
            App.prefs().edit().putString(PREFS_KEY, state.toSettingsJson().toString()).apply();
        } catch (Exception ignored) {}
    }
}
