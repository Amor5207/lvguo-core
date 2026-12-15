package ink.pengfei.lvguo.update;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** 交给系统安装器安装。优先直接调起系统「安装包安装器」Activity，失败再走 PackageInstaller 会话。 */
final class UpdateInstaller {
    private static final String MIME_APK = "application/vnd.android.package-archive";
    private static final String P_PENDING_PATH = "update_pending_apk";
    private static final String P_PENDING_AT = "update_pending_at";
    private static final long PENDING_TTL_MS = 10 * 60_000L;
    private UpdateInstaller() {}

    /** 已经把用户带去开权限、回来后要继续安装的 apk（内存 + SharedPreferences 持久化防进程重启丢失）。 */
    static volatile File pending;

    static void savePending(File apk) {
        pending = apk;
        try {
            ink.pengfei.lvguo.App.prefs().edit()
                    .putString(P_PENDING_PATH, apk == null ? null : apk.getAbsolutePath())
                    .putLong(P_PENDING_AT, apk == null ? 0L : System.currentTimeMillis())
                    .commit();
        } catch (Throwable ignored) {}
    }

    static File peekPending() {
        if (pending != null) return pending;
        try {
            android.content.SharedPreferences sp = ink.pengfei.lvguo.App.prefs();
            String path = sp.getString(P_PENDING_PATH, null);
            long at = sp.getLong(P_PENDING_AT, 0L);
            if (path == null || path.isEmpty() || System.currentTimeMillis() - at > PENDING_TTL_MS) {
                if (path != null) clearPending();
                return null;
            }
            File f = new File(path);
            if (!f.isFile()) { clearPending(); return null; }
            pending = f;
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static void clearPending() {
        pending = null;
        try {
            ink.pengfei.lvguo.App.prefs().edit()
                    .remove(P_PENDING_PATH)
                    .remove(P_PENDING_AT)
                    .commit();
        } catch (Throwable ignored) {}
    }

    /** @return 是否已成功把安装交给系统（确认界面由系统安装器负责） */
    static boolean install(Activity a, File apk) {
        if (systemInstall(a, apk)) return true;
        return sessionInstall(a, apk);
    }

    /**
     * 首选：直接拉起系统安装器 Activity。
     * 小米/红米电视上 PackageInstaller 会话经常「提交成功但没有任何确认界面」，
     * 所以先交给系统安装器；Android 6 用外部私有目录的 file://，
     * 避免部分 ROM 的安装器不认第三方 content:// 地址。
     */
    static boolean systemInstall(Activity a, File apk) {
        try {
            if (apk == null || !apk.isFile() || apk.length() <= 0) return false;
            if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
                // 先同步落盘待安装路径：Android 8-15 切换「允许未知来源」会杀掉并重启进程，必须用 commit() 防丢失
                savePending(apk);
                Intent perm = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName()));
                if (startDirect(a, perm)
                        || startDirect(a, new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))) {
                    Toast.makeText(a, "请允许安装未知应用，开启后返回将自动继续安装", Toast.LENGTH_LONG).show();
                    return true;
                }
                clearPending();
                // 仅当电视/盒子 ROM 彻底裁剪了未知来源设置页时，才回退到 ACTION_VIEW 让系统自行引导授权
            }
            clearPending();
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK;
            // Android 6 (API 23) 原生安装器不识别 content://，必须优先走外部私有目录 file://
            if (Build.VERSION.SDK_INT < 24) {
                File shared = publishToExternal(a, apk);
                if (shared != null && startIfHandled(a, new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(Uri.fromFile(shared), MIME_APK).addFlags(flags))) return true;
            }
            // Android 7+ 使用 FileProvider + ACTION_VIEW 调系统安装器
            Uri content = UpdateFileProvider.uriFor(a, apk);
            Intent viewIntent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(content, MIME_APK).addFlags(flags);
            try {
                viewIntent.setClipData(android.content.ClipData.newRawUri("apk", content));
            } catch (Throwable ignored) {}
            if (startIfHandled(a, viewIntent)) return true;
            if (startIfHandled(a, new Intent(Intent.ACTION_INSTALL_PACKAGE).setData(content)
                    .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true).addFlags(flags))) return true;
            return false;
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean startDirect(Activity a, Intent intent) {
        try {
            a.startActivity(intent);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * 直接 try/catch 启动，不依赖 resolveActivity()：
     * Android 11+ (targetSdk>=30) 未声明 <queries> 时 resolveActivity 会误判为 null，
     * 导致跳过未知来源设置页和系统安装器、误走后台 PackageInstaller。
     */
    private static boolean startIfHandled(Activity a, Intent intent) {
        return startDirect(a, intent);
    }

    /** Android 6 把安装包复制到外部私有目录，系统安装器才能直接按 file:// 读取。 */
    private static File publishToExternal(Activity a, File apk) {
        try {
            File dir = a.getExternalFilesDir("updates");
            if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) return null;
            File out = new File(dir, apk.getName());
            if (out.isFile() && out.length() == apk.length()) return out;
            try (InputStream in = new FileInputStream(apk);
                 OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            return out;
        } catch (Throwable e) {
            return null;
        }
    }

    /** 兜底：PackageInstaller 会话安装（设备没有可用的安装器 Activity 时，应在后台线程调用）。 */
    static boolean sessionInstall(Activity a, File apk) {
        try {
            if (apk == null || !apk.isFile() || apk.length() <= 0) return false;
            PackageInstaller pi = a.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            try { params.setAppPackageName(a.getPackageName()); } catch (Throwable ignored) {}
            int sessionId = pi.createSession(params);
            PackageInstaller.Session session = pi.openSession(sessionId);
            try {
                try (InputStream in = new FileInputStream(apk);
                     OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                }
                Intent cb = new Intent(a.getApplicationContext(), UpdateInstallReceiver.class);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent intent = PendingIntent.getBroadcast(a.getApplicationContext(), sessionId, cb, flags);
                session.commit(intent.getIntentSender());
                return true;
            } catch (Throwable inner) {
                try { session.abandon(); } catch (Throwable ignored) {}
                throw inner;
            } finally {
                try { session.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable e) {
            return false;
        }
    }
}
