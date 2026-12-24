package ink.pengfei.lvguo.store;

import android.content.SharedPreferences;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.net.Session;

/** 按当前账号隔离的本地 SharedPreferences 键值工具。 */
public final class AccountScopedPrefs {
    private AccountScopedPrefs() {}

    public static String normalizeAccountId(String id) {
        if (id == null) return "default";
        String trimmed = id.trim();
        if (trimmed.isEmpty() || "default".equals(trimmed)) return "default";
        return trimmed.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    public static String currentAccountId() {
        return normalizeAccountId(Session.activeAccountId());
    }

    public static String key(String baseKey, String accountId) {
        String base = baseKey == null ? "" : baseKey;
        return base + ":" + normalizeAccountId(accountId);
    }

    public static String key(String baseKey) {
        return key(baseKey, currentAccountId());
    }

    public static String getString(String baseKey, String defValue) {
        try {
            migrateLegacy(baseKey);
            String value = App.prefs().getString(key(baseKey), defValue);
            return value == null ? defValue : value;
        } catch (Throwable ignored) {
            return defValue;
        }
    }

    public static void putString(String baseKey, String value) {
        try {
            migrateLegacy(baseKey);
            App.prefs().edit().putString(key(baseKey), value).apply();
        } catch (Throwable ignored) {}
    }

    public static void remove(String baseKey) {
        try {
            App.prefs().edit().remove(key(baseKey)).apply();
        } catch (Throwable ignored) {}
    }

    /** 旧版本全局 key 一次性迁移到当前账号；已有账号专属数据时不覆盖。 */
    public static void migrateLegacy(String baseKey) {
        if (baseKey == null || baseKey.isEmpty()) return;
        try {
            SharedPreferences prefs = App.prefs();
            if (!prefs.contains(baseKey)) return;
            String scoped = key(baseKey);
            if (baseKey.equals(scoped)) return;
            SharedPreferences.Editor editor = prefs.edit();
            if (!prefs.contains(scoped)) {
                String legacy = prefs.getString(baseKey, null);
                if (legacy != null) editor.putString(scoped, legacy);
            }
            editor.remove(baseKey).apply();
        } catch (Throwable ignored) {}
    }

    /** 移除账号时清理所有按账号后缀存储的配置。 */
    public static void deleteAccount(String accountId) {
        try {
            String suffix = ":" + normalizeAccountId(accountId);
            SharedPreferences prefs = App.prefs();
            SharedPreferences.Editor editor = null;
            for (String k : prefs.getAll().keySet()) {
                if (k != null && k.endsWith(suffix)) {
                    if (editor == null) editor = prefs.edit();
                    editor.remove(k);
                }
            }
            if (editor != null) editor.apply();
        } catch (Throwable ignored) {}
    }
}
