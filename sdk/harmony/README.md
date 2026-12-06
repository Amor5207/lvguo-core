# LvguoCore HarmonyOS NEXT（鸿蒙原生 ArkTS NAPI）集成说明

鸿蒙 HarmonyOS NEXT（API 12+）原生应用使用 ArkTS，并通过 **NAPI C++ 桥接库** 调用 `liblvguo_core.so` 的标准 C-ABI。无需修改 Rust 核心代码或引入额外宏 crate。

## 1. 交叉编译 OHOS 架构的 `liblvguo_core.so`

准备 OpenHarmony SDK Native 工具链后，设置 `OHOS_NDK_HOME` 并运行：

```bash
export OHOS_NDK_HOME=/path/to/ohos-sdk/linux/native
./packaging/harmony/build_ohos.sh
```

脚本会在 `out/harmony/` 生成：
- `out/harmony/arm64-v8a/liblvguo_core.so`
- `out/harmony/x86_64/liblvguo_core.so`（模拟器）

## 2. 放入 DevEco Studio 工程

1. 将对应架构的 `liblvguo_core.so` 复制到 `entry/libs/<abi>/liblvguo_core.so`。
2. 将 `sdk/lvguo_core.h` 复制到 `entry/src/main/cpp/include/lvguo_core.h`。
3. 将 `sdk/harmony/lvguo_core_napi.cpp` 与 `sdk/harmony/CMakeLists.txt` 放入 `entry/src/main/cpp/`。
4. 将 `sdk/harmony/index.d.ts` 放入 `entry/src/main/cpp/types/liblvguo_core_napi/index.d.ts`。

## 3. ArkTS 调用示例

```ts
import lvguoCore from 'liblvguo_core_napi.so';

const dataDir = getContext(this).filesDir + '/lvguo';
const initRes = JSON.parse(lvguoCore.init(JSON.stringify({
  dataDir,
  hostKind: 'harmony',
  updateMode: 'disabled',
  lowMemory: true,
})));

const httpRes = JSON.parse(lvguoCore.startHttp('127.0.0.1:0'));
const dmRes = JSON.parse(await lvguoCore.call('danmaku', JSON.stringify({
  id: '7703596559572667454',
  vid: '7703596567181151256',
  all: true,
})));
```
