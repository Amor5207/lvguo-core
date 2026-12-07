# LvguoCore Android SDK（JNI 集成说明）

Android 端已将 JNI 导出符号（`core/src/jni_bridge.rs`）直接编入官方单文件核心动态库 `liblvguo_core.so`，第三方 Android / Kotlin / Jetpack Compose 客户端无需重新编写 C/C++ 胶水层。

## 1. 获取动态库与放置目录

从 [GitHub Releases (`core-v*`)](https://github.com/Amor5207/lvguo-core/releases) 下载：
- 64 位设备：`lvguo-core-android-arm64-v8a.so` → 重命名为 `app/src/main/jniLibs/arm64-v8a/liblvguo_core.so`
- 32 位设备：`lvguo-core-android-armeabi-v7a.so` → 重命名为 `app/src/main/jniLibs/armeabi-v7a/liblvguo_core.so`

## 2. 引入桥接类

将本目录下的 `CoreBridge.java` 复制到工程目录：
`app/src/main/java/ink/pengfei/lvguo/core/CoreBridge.java`

> **重要**：`CoreBridge` 的包名 `ink.pengfei.lvguo.core` 与类名不能改动，因为 `.so` 内的 JNI 符号按 `Java_ink_pengfei_lvguo_core_CoreBridge_native*` 导出。

## 3. Kotlin / Java 调用示例

```kotlin
// 1) 初始化核心（建议在后台线程执行）
CoreBridge.init(applicationContext, hostKind = "android", updateMode = "disabled")

// 2) 获取推荐流（全量 Action 与参数规范见 sdk/API_SPEC.md）
val res = CoreBridge.call("foryou", JSONObject().apply {
    put("channel", "16")
    put("offset", 0)
})
```
