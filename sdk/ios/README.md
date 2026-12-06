# LvguoCore iOS SDK 集成说明

iOS 平台禁止应用在运行时动态加载未经签名的 `.dylib` 热更新，因此 iOS 端通过 **静态库（`staticlib`）+ `XCFramework`** 集成 `lvguo-core` 的全部协议签名、流式 CENC 解密、弹幕聚合与账号能力。

## 1. 构建 `LvguoCore.xcframework`（需 macOS + Xcode）

在项目根目录执行：

```bash
./packaging/ios/build_xcframework.sh
```

脚本会编译以下架构并打包为 `out/ios/LvguoCore.xcframework`：
- 真机：`aarch64-apple-ios`
- 模拟器：`aarch64-apple-ios-sim` + `x86_64-apple-ios`（合并为 fat 静态库）

## 2. Xcode / SwiftUI 接入

1. 将生成的 `LvguoCore.xcframework` 拖入 Xcode 工程的 **Frameworks, Libraries, and Embedded Content**（选择 **Do Not Embed**，因为它是静态库）。
2. 如需直接引用裸 `.a` + 头文件而非 XCFramework，可将 `sdk/lvguo_core.h` 与 `sdk/ios/module.modulemap` 放到同一 `include/` 目录，并在 Xcode `SWIFT_INCLUDE_PATHS` 指向该目录。
3. 将 `sdk/ios/LvguoCore.swift` 加入工程。
4. 在 App 启动时初始化（注意传 `updateMode: "disabled"` 和沙盒可写目录）：

```swift
let supportDir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
let dataDir = supportDir.appendingPathComponent("lvguo", isDirectory: true)
try FileManager.default.createDirectory(at: dataDir, withIntermediateDirectories: true)

try LvguoCoreBridge.initCore(dataDir: dataDir.path, hostKind: "ios", updateMode: "disabled")
let httpInfo = try LvguoCoreBridge.startHttp(bindAddr: "127.0.0.1:0")
// 播放解密流可直接把 `mediaUrl` 交给 AVPlayer
```
