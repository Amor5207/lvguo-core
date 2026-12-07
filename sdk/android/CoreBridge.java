package ink.pengfei.lvguo.core;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;

/**
 * 第三方 Android 客户端接入 {@code liblvguo_core.so} 的零依赖参考 JNI 桥接类。
 *
 * 注意：包名 {@code ink.pengfei.lvguo.core} 与类名 {@code CoreBridge} 不可修改，
 * 否则无法匹配 Rust 动态库导出的 JNI 符号。
 */
public final class CoreBridge {
    public static final int EXPECTED_ABI_VERSION = 1;

    private static volatile boolean libraryLoaded;
    private static volatile boolean initialized;
    private static volatile String version = "";
    private static volatile String target = "";
    private static volatile String mediaBaseUrl = "";

    private CoreBridge() {}

    public static native int nativeAbiVersion();
    public static native String nativeVersion();
    public static native String nativeInit(String configJson);
    public static native String nativeCall(String action, String paramsJson);
    public static native void nativeShutdown();

    /** 从指定路径加载热更新后的动态库（需在 {@link #init} 之前调用）。 */
    public static synchronized void loadFromPath(String soPath) {
        if (libraryLoaded) return;
        System.load(soPath);
        libraryLoaded = true;
    }

    /** 加载 APK 内置的 {@code jniLibs/<abi>/liblvguo_core.so}。 */
    public static synchronized void loadBundled() {
        if (libraryLoaded) return;
        System.loadLibrary("lvguo_core");
        libraryLoaded = true;
    }

    /** 初始化核心运行时（只需调用一次；{@code updateMode} 建议传 {@code "disabled"} 或按需启用）。 */
    public static synchronized void init(Context ctx, String hostKind, String updateMode) throws IOException {
        if (initialized) return;
        loadBundled();

        int abi = nativeAbiVersion();
        if (abi != EXPECTED_ABI_VERSION) {
            throw new IOException("Core ABI 不匹配: got=" + abi + " expected=" + EXPECTED_ABI_VERSION);
        }

        JSONObject cfg = new JSONObject();
        try {
            cfg.put("dataDir", ctx.getFilesDir().getAbsolutePath());
            cfg.put("hostKind", (hostKind == null || hostKind.isEmpty()) ? "android" : hostKind);
            cfg.put("lowMemory", true);
            if (updateMode != null && !updateMode.isEmpty()) {
                cfg.put("updateMode", updateMode);
            }
        } catch (Exception e) {
            throw new IOException("构造初始化配置失败: " + e.getMessage(), e);
        }

        String raw = nativeInit(cfg.toString());
        try {
            JSONObject resp = new JSONObject(raw == null ? "{}" : raw);
            if (!resp.optBoolean("ok", false)) {
                throw new IOException(resp.optString("error", "Core 初始化失败"));
            }
            JSONObject data = resp.optJSONObject("data");
            if (data != null) {
                version = data.optString("version", "");
                target = data.optString("target", "");
                mediaBaseUrl = data.optString("mediaBaseUrl", "");
            }
            initialized = true;
        } catch (IOException io) {
            throw io;
        } catch (Exception e) {
            throw new IOException("解析 nativeInit 响应失败: " + e.getMessage(), e);
        }
    }

    /** 调用 Core Action 并返回解包后的 {@code data} 对象。 */
    public static JSONObject call(String action, JSONObject params) throws IOException {
        if (!initialized) {
            throw new IOException("核心尚未初始化");
        }
        String raw = nativeCall(action, params == null ? "{}" : params.toString());
        if (raw == null || raw.isEmpty()) {
            throw new IOException("核心返回空响应");
        }
        try {
            JSONObject resp = new JSONObject(raw);
            if (!resp.optBoolean("ok", false)) {
                throw new IOException(resp.optString("error", "核心调用失败"));
            }
            JSONObject data = resp.optJSONObject("data");
            return data != null ? data : new JSONObject();
        } catch (IOException io) {
            throw io;
        } catch (Exception e) {
            throw new IOException("核心响应解析失败: " + e.getMessage(), e);
        }
    }

    public static String version() { return version; }
    public static String target() { return target; }
    public static String mediaBaseUrl() { return mediaBaseUrl; }

    public static synchronized void shutdown() {
        if (!initialized) return;
        nativeShutdown();
        initialized = false;
    }
}
