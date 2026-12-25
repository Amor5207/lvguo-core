package ink.pengfei.lvguo.net;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.core.CoreBridge;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * TV 端账号会话视图（状态由单一 {@code liblvguo_core.so} 托管，Java 层仅保留内存镜像与 UI 监听）。
 */
public final class Session {
    private Session() {}

    /** Core 的固定游客槽位：本机未登录态，独立本地库，不保存登录凭据。 */
    public static final String GUEST_ACCOUNT_ID = "guest";

    private static final String KEY_PROFILE = "acct_profile";
    private static final String KEY_LOGGED_IN = "acct_logged_in";
    private static final String KEY_EXPIRED = "acct_expired";
    private static final String KEY_ACCOUNT_ID = "acct_id";

    private static volatile boolean loggedIn;
    private static volatile int daysLeft = 90;
    private static volatile long generation = 1L;
    private static volatile String activeAccountId = "default";
    private static Profile profile;
    private static final List<Runnable> listeners = new ArrayList<>();

    static {
        try {
            if (App.prefs() != null) {
                loggedIn = App.prefs().getBoolean(KEY_LOGGED_IN, false);
                activeAccountId = App.prefs().getString(KEY_ACCOUNT_ID, "default");
                ink.pengfei.lvguo.store.Store.switchAccount(activeAccountId);
            }
        } catch (Throwable ignored) {}
    }

    public static long generation() { return generation; }

    public static synchronized String activeAccountId() {
        return activeAccountId == null ? "" : activeAccountId;
    }

    /** 已保存账号摘要（用于多账号切换弹窗）。 */
    public static final class SavedAccount {
        public String id = "", uid = "", name = "", avatar = "";
        public boolean vip;
        public boolean active;
        public long updatedAt;

        public String displayName() {
            if (name != null && !name.isEmpty()) return name;
            if (uid != null && !uid.isEmpty()) return "用户 " + uid;
            return "红果用户";
        }

        static SavedAccount from(JSONObject o) {
            SavedAccount a = new SavedAccount();
            if (o == null) return a;
            a.id = o.optString("id");
            a.uid = o.optString("uid");
            a.name = o.optString("name");
            a.avatar = o.optString("avatar");
            a.vip = o.optBoolean("vip");
            a.active = o.optBoolean("active");
            a.updatedAt = o.optLong("updatedAt");
            return a;
        }
    }

    /** 账号资料实体。 */
    public static final class Profile {
        public String uid = "", name = "", avatar = "", cover = "", coverColor = "", signature = "";
        public boolean vip;
        public long vipExpire;
        public int gender;
        public long watchMs;
        public int activeDays;

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("uid", uid).put("name", name).put("avatar", avatar)
                        .put("cover", cover).put("coverColor", coverColor)
                        .put("signature", signature).put("vip", vip)
                        .put("vipExpire", vipExpire).put("gender", gender)
                        .put("watchMs", watchMs).put("activeDays", activeDays);
            } catch (Exception ignored) {}
            return o;
        }

        public static Profile from(JSONObject o) {
            Profile p = new Profile();
            if (o == null) return p;
            p.uid = o.optString("uid");
            p.name = o.optString("name");
            p.avatar = o.optString("avatar");
            p.cover = o.optString("cover");
            p.coverColor = o.optString("coverColor");
            p.signature = o.optString("signature");
            p.vip = o.optBoolean("vip");
            p.vipExpire = o.optLong("vipExpire");
            p.gender = o.optInt("gender");
            p.watchMs = o.optLong("watchMs");
            p.activeDays = o.optInt("activeDays");
            return p;
        }
    }

    public static synchronized boolean loggedIn() { return loggedIn; }

    /** 当前是否停留在本机游客槽位。 */
    public static synchronized boolean isGuest() {
        return !loggedIn && GUEST_ACCOUNT_ID.equals(activeAccountId);
    }

    public static synchronized String cookieHeader() { return loggedIn ? "managed-by-core=1" : ""; }

    public static synchronized boolean wasExpired() {
        return App.prefs().getBoolean(KEY_EXPIRED, false);
    }

    public static synchronized int daysLeft() { return daysLeft; }

    public static synchronized Profile profile() {
        if (profile != null) return profile;
        try {
            profile = Profile.from(new JSONObject(App.prefs().getString(KEY_PROFILE, "{}")));
        } catch (Exception e) {
            profile = new Profile();
        }
        return profile;
    }

    public static synchronized void setProfile(Profile p) {
        profile = p == null ? new Profile() : p;
        App.prefs().edit().putString(KEY_PROFILE, profile.toJson().toString()).apply();
    }

    /** 由 Core 登录动作成功后调用：从核心同步最新账号资料并通知界面刷新。 */
    public static void markLoggedInFromCore() {
        boolean prev;
        synchronized (Session.class) {
            prev = loggedIn;
            loggedIn = true;
            generation++;
        }
        App.prefs().edit().putBoolean(KEY_LOGGED_IN, true).putBoolean(KEY_EXPIRED, false).apply();
        refreshFromCore();
        if (!prev) notifyListeners();
    }

    /** 从 Core 拉取并同步当前登录态与个人资料。 */
    public static void refreshFromCore() {
        JSONObject data = CoreBridge.callQuiet("me", null);
        if (data == null) return;
        applyCoreState(data, true);
    }

    private static void applyCoreState(JSONObject data, boolean allowNotify) {
        if (data == null) return;
        boolean nowLogged = data.optBoolean("loggedIn", false);
        int dl = data.optInt("daysLeft", 90);
        String newAcctId = data.optString("accountId", "");
        Profile pf = Profile.from(data.optJSONObject("profile"));
        boolean changed;
        boolean acctChanged;
        synchronized (Session.class) {
            String prevAcct = activeAccountId == null ? "" : activeAccountId;
            String prevUid = profile == null ? "" : (profile.uid == null ? "" : profile.uid);
            acctChanged = !newAcctId.equals(prevAcct);
            changed = (loggedIn != nowLogged) || acctChanged
                    || (nowLogged && !pf.uid.isEmpty() && !pf.uid.equals(prevUid));
            loggedIn = nowLogged;
            daysLeft = dl;
            activeAccountId = newAcctId;
            if (nowLogged && (!pf.name.isEmpty() || !pf.uid.isEmpty())) {
                profile = pf;
            } else if (!nowLogged) {
                profile = new Profile();
            }
            if (changed) generation++;
        }
        if (acctChanged) {
            ink.pengfei.lvguo.store.Store.switchAccount(newAcctId);
        }
        App.prefs().edit()
                .putBoolean(KEY_LOGGED_IN, nowLogged)
                .putBoolean(KEY_EXPIRED, false)
                .putString(KEY_ACCOUNT_ID, newAcctId)
                .putString(KEY_PROFILE, profile().toJson().toString())
                .apply();
        if (changed && allowNotify) notifyListeners();
    }

    /** 列出已保存的全部账号。 */
    public static List<SavedAccount> listAccounts() {
        List<SavedAccount> out = new ArrayList<>();
        JSONObject data = CoreBridge.callQuiet("accounts.list", null);
        if (data == null) return out;
        org.json.JSONArray arr = data.optJSONArray("accounts");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) out.add(SavedAccount.from(o));
        }
        return out;
    }

    /** 切换到指定已保存账号，或传 "guest" 切到本机游客态（不清除任何已保存账号）。 */
    public static boolean switchAccount(String accountId) {
        if (accountId == null || accountId.isEmpty()) return false;
        try {
            JSONObject data = CoreBridge.callQuiet("accounts.switch", new JSONObject().put("accountId", accountId));
            if (data == null) return false;
            JSONObject me = data.optJSONObject("me");
            applyCoreState(me != null ? me : data, false);
            App.prefs().edit().putBoolean(KEY_EXPIRED, false).apply();
            notifyListeners();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 移除一个已保存账号（若为当前账号则同时退出到游客态）。 */
    public static boolean removeAccount(String accountId) {
        if (accountId == null || accountId.isEmpty()) return false;
        try {
            boolean wasActive = accountId.equals(activeAccountId());
            JSONObject data = CoreBridge.callQuiet("accounts.remove", new JSONObject().put("accountId", accountId));
            if (data == null || !(data.optBoolean("ok", false) || data.optBoolean("removed", false))) return false;
            if (wasActive) {
                ink.pengfei.lvguo.store.Store.clearAccountData();
            } else {
                ink.pengfei.lvguo.store.Store.deleteAccountData(accountId);
            }
            ink.pengfei.lvguo.store.AccountScopedPrefs.deleteAccount(accountId);
            JSONObject me = data.optJSONObject("me");
            if (me != null) {
                applyCoreState(me, false);
            } else if (wasActive) {
                synchronized (Session.class) {
                    loggedIn = false;
                    activeAccountId = "";
                    profile = new Profile();
                    generation++;
                }
                App.prefs().edit()
                        .putBoolean(KEY_LOGGED_IN, false)
                        .putBoolean(KEY_EXPIRED, false)
                        .putString(KEY_ACCOUNT_ID, "")
                        .remove(KEY_PROFILE)
                        .apply();
            }
            notifyListeners();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void begin(Map<String, String> unused) {
        markLoggedInFromCore();
    }

    public static void expire() {
        synchronized (Session.class) {
            loggedIn = false;
            generation++;
        }
        App.prefs().edit().putBoolean(KEY_LOGGED_IN, false).putBoolean(KEY_EXPIRED, true).apply();
        notifyListeners();
    }

    public static void logout() {
        if (!loggedIn) return;
        CoreBridge.callQuiet("logout", null);
        synchronized (Session.class) {
            loggedIn = false;
            activeAccountId = "";
            profile = new Profile();
            generation++;
        }
        App.prefs().edit()
                .putBoolean(KEY_LOGGED_IN, false)
                .putBoolean(KEY_EXPIRED, false)
                .putString(KEY_ACCOUNT_ID, "")
                .remove(KEY_PROFILE)
                .apply();
        ink.pengfei.lvguo.store.Store.clearAccountData();
        JSONObject me = CoreBridge.callQuiet("me", null);
        if (me != null) applyCoreState(me, false);
        notifyListeners();
    }

    public static void listen(Runnable r) {
        synchronized (listeners) { if (!listeners.contains(r)) listeners.add(r); }
    }

    public static void unlisten(Runnable r) {
        synchronized (listeners) { listeners.remove(r); }
    }

    private static void notifyListeners() {
        List<Runnable> copy;
        synchronized (listeners) { copy = new ArrayList<>(listeners); }
        for (Runnable r : copy) {
            try { r.run(); } catch (RuntimeException ignored) {}
        }
    }
}
