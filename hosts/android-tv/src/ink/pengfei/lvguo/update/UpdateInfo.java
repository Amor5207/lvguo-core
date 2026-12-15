package ink.pengfei.lvguo.update;

import org.json.JSONObject;

/** 服务端返回的一个可用新版本。 */
final class UpdateInfo {
    final String versionName, url, sha256, notes, kind;
    final int versionCode, lastFullVersionCode, minVersionCode;
    final long size;
    final boolean force;

    UpdateInfo(JSONObject j) {
        this(j, 0);
    }

    UpdateInfo(JSONObject j, int currentVersionCode) {
        versionName = j.isNull("versionName") ? "" : j.optString("versionName", "").trim();
        versionCode = j.optInt("versionCode");
        url = j.isNull("url") ? "" : j.optString("url", "").trim();
        sha256 = (j.isNull("sha256") ? "" : j.optString("sha256", "")).trim().toLowerCase(java.util.Locale.US);
        notes = j.isNull("notes") ? "" : j.optString("notes", "");
        size = j.optLong("size");
        minVersionCode = j.optInt("minVersionCode", 0);
        force = j.optBoolean("force", false)
                || (minVersionCode > 0 && currentVersionCode > 0 && currentVersionCode < minVersionCode);
        String rawKind = j.isNull("kind") ? "full" : j.optString("kind", "full");
        int lastFull = j.optInt("lastFullVersionCode", "full".equals(rawKind) ? versionCode : 0);
        lastFullVersionCode = lastFull;
        // 强制更新或当前旧版本与最新版本之间存在未安装的 full 重要更新时，必须按 full 弹窗提示
        if (force || ("signature".equals(rawKind) && currentVersionCode > 0 && lastFull > currentVersionCode)) {
            kind = "full";
        } else {
            kind = rawKind;
        }
    }

    /** 只更新了签名播放模块：已能热更新，不打扰用户，只在关于页展示。 */
    boolean quiet() { return !force && "signature".equals(kind); }

    /** 字段齐全、下载地址是 https 且 sha256 为合法 64 位十六进制串，才认为可信。 */
    boolean valid() {
        return versionCode > 0
                && !versionName.isEmpty()
                && url.startsWith("https://")
                && sha256.matches("^[0-9a-f]{64}$")
                && size > 0;
    }

    String fileName() { return "update-" + versionCode + ".apk"; }
}
