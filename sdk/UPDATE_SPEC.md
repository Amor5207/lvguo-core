# 绿果 Core 单文件热更新规范（UPDATE_SPEC v1）

`lvguo-core` 采用**插槽式更新渠道 + 单文件热替换**机制。任何个人或团队均可通过接入本规范搭建完全独立的自建更新服务，实现脱离官方更新源的自主分发。

---

## 一、核心原则（严格单文件）

1. **只更新单个核心动态库二进制文件**：
   - Windows: `lvguo_core.dll`
   - Linux / Android: `liblvguo_core.so`
   - macOS: `liblvguo_core.dylib`
   热更新目录（`<dataDir>/core_hot/`）**只允许下载和落盘上述唯一目标二进制文件**，**绝对不下载、不依赖也不生成任何外部 JSON/DEX 策略配置**。
2. **插槽式三档更新渠道**：
   - `default`：使用内置默认官方更新源；
   - `custom`：接入任意自建 Manifest JSON URL；
   - `disabled`：纯离线独立模式，不发起任何更新检查网络请求。
3. **完整性与架构安全校验**：
   - 下载完成后先核对字节长度与 **SHA-256** 摘要；
   - 校验目标平台二进制魔数（ELF `0x7F 'E' 'L' 'F'` / PE `'M' 'Z'` / Mach-O `0xFEEDFACF` 等）；
   - 校验证书与 `abiVersion` 一致后通过临时文件原子重命名替换 `<dataDir>/core_hot/<filename>`。
4. **防崩回退保护**：
   - 各端宿主加载热更包前写入瞬态 `.attempt` 标记并在 `lvguo_init` / `nativeInit` 成功后立即删除；
   - 若连续两次启动未健康完成初始化，宿主自动清理问题热更文件并无缝回退到内置基线版本。
5. **以版本较新者为准**：
   - 宿主加载 `core_hot/` 前先读取热更库与包内基线库的 `lvguo_core_version`；只有热更版本**严格高于**基线版本时才使用热更库；
   - 热更版本等于或低于基线版本时，宿主清理旧热更文件并直接加载包内基线，避免旧热更 core 长期覆盖新客户端自带的 core。
   - Android 端从 APK `assets/core_version.txt` 读取基线版本；热更下载完成后由宿主写入 `core_hot/version.txt`。缺少版本记录的热更文件视为不可信，按旧版清理。

---

## 二、支持的平台标识（`target`）

| `target` | 平台与架构 | 核心产物文件名 |
| --- | --- | --- |
| `android-arm64-v8a` | Android / TV 64 位 | `liblvguo_core.so` |
| `android-armeabi-v7a` | Android / TV 32 位 | `liblvguo_core.so` |
| `windows-x86_64` | Windows 64 位 | `lvguo_core.dll` |
| `windows-x86` | Windows 32 位（兼容老系统） | `lvguo_core.dll` |
| `linux-x86_64` | Linux x86_64 | `liblvguo_core.so` |
| `linux-x86` | Linux i686 32 位 | `liblvguo_core.so` |
| `linux-aarch64` | Linux ARM64 | `liblvguo_core.so` |
| `linux-armv7` | Linux ARMv7 32 位 | `liblvguo_core.so` |
| `macos-aarch64` | macOS Apple Silicon | `liblvguo_core.dylib` |
| `macos-x86_64` | macOS Intel | `liblvguo_core.dylib` |

---

## 三、请求与响应协议

### 1. 检查更新请求

Core 会向更新渠道 URL 发起 `HTTP GET` 请求（`Timeout: 15s`），并自动附加以下查询参数：

```text
GET <channel_url>?target=<target>&version=<current_version>&abiVersion=<abi_version>
```

示例：

```text
GET https://example.com/lvguo/core-manifest.json?target=android-armeabi-v7a&version=1.0.0&abiVersion=1
```

### 2. Manifest JSON 响应格式

服务端可返回按当前 `target` 定制的 `artifact`（推荐，响应体积更小），也可返回包含全部平台的 `artifacts` 映射表，两者 Core 均兼容解析：

```json
{
  "schema": 1,
  "abiVersion": 1,
  "version": "1.1.0",
  "notes": "修复播放签名参数，优化缓冲速度",
  "publishedAt": "2026-11-26T12:00:00Z",
  "update": true,
  "artifact": {
    "filename": "liblvguo_core.so",
    "url": "https://cdn.example.com/lvguo-core/1.1.0/android-armeabi-v7a/liblvguo_core.so",
    "sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
    "size": 2948120
  }
}
```

兼容静态 CDN 多端总表格式（例如直接将单个静态 `manifest.json` 托管在 GitHub Pages / OSS / Nginx）：

```json
{
  "schema": 1,
  "abiVersion": 1,
  "version": "1.1.0",
  "notes": "1.1.0 更新说明",
  "artifacts": {
    "windows-x86_64": {
      "filename": "lvguo_core.dll",
      "url": "https://cdn.example.com/1.1.0/windows-x86_64/lvguo_core.dll",
      "sha256": "...",
      "size": 4512000
    },
    "linux-x86_64": {
      "filename": "liblvguo_core.so",
      "url": "https://cdn.example.com/1.1.0/linux-x86_64/liblvguo_core.so",
      "sha256": "...",
      "size": 5210000
    }
  }
}
```

### 字段校验规则

- `abiVersion`：必须等于当前宿主支持的 ABI 版本（当前为 `1`）。若不一致，Core 将拒绝下载热更，避免跨 ABI 破坏二进制兼容；
- `version`：采用点分语义版本号比较（如 `1.1.0 > 1.0.0`）；若服务端下发 `update: false`，则不下载；
- `sha256`：必填 64 位十六进制 SHA-256 校验和（大小写不敏感）；
- `url`：仅允许合法 `http://` 或 `https://` 二进制直链，限制单包最大 `128 MiB`。

---

## 四、宿主客户端更新（`app.update.*`）

宿主客户端安装包（EXE / DMG / AppImage / APK 等）沿用同一更新服务基址的 `/api/v1/desktop/check` 检查接口，Core 负责查询、下载、续传、完整性校验与状态持久化。

### 1. 检查更新（`app.update.check`）

请求：

```text
GET <appUpdateUrl>?version=<current_version>&os=<windows|macos|linux>&arch=<x86_64|x86|aarch64|armv7>
```

响应 JSON 在原有字段基础上支持可选完整性与签名字段：

```json
{
  "hasUpdate": true,
  "latestVersion": "4.0.1",
  "notes": "修复问题",
  "releaseUrl": "https://example.com/releases/4.0.1",
  "downloadUrl": "https://cdn.example.com/releases/LvguoPC-Setup-4.0.1.exe",
  "assetName": "LvguoPC-Setup-4.0.1.exe",
  "assetSize": 52428800,
  "sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
  "signature": "可选签名文本"
}
```

- `sha256`：可选；仅当为 64 位十六进制字符串时写入 `AppUpdateCheckResult.sha256`（否则置空）。
- `signature`：可选；Core 原样透传到 `AppUpdateCheckResult.signature`，由宿主按自身公钥/签名规范校验。
- 若返回同时包含 `downloadUrl` 与有效 `sha256`，Core 会记住该 `(downloadUrl, sha256)` 组合；随后 `app.update.download` 未显式传 `sha256` 且 URL 一致时复用该摘要校验。

### 2. 下载安装包（`app.update.download`）

参数：`url`（必填）、`assetName`（可选，仅保留 `[A-Za-z0-9._-]`）、`sha256`（可选，64 位十六进制，缺省时复用最近一次 check 的同 URL 摘要）。

流程与续传行为：

1. 目标文件写入 `<dataDir>/updates/<安全文件名>`，下载过程使用临时文件 `<安全文件名>.part`；
2. 若 `.part` 已存在且长度 > 0，则发送 `Range: bytes=<已下载字节>-` 请求续传：
   - 服务器返回 `206 Partial Content`：校验 `Content-Range` 的起始偏移与本地 `.part` 长度一致后追加写入；若范围不匹配自动回退为无 Range 全量重新下载；
   - 服务器返回 `200 OK`（不支持 Range 或忽略 Range）：截断并从 0 重新写入；
   - 其他状态码报错，保留 `.part` 以便后续继续续传；
3. 单包上限 `512 MiB`，超限删除 `.part` 并报错；下载完成后总大小 `< 1 KiB` 视为残缺并删除 `.part`；
4. 若 `sha256` 非空：对 `.part` 计算 SHA-256 并比对（大小写不敏感）：
   - 匹配：继续落盘；
   - 不匹配：**删除 `.part` 并报错，绝不覆盖已存在的旧安装包**；
5. 校验通过后删除旧目标（如存在）并将 `.part` 原子改名落地；Unix 下 `.AppImage/.sh/.run` 赋予可执行权限；
6. 响应包含 `{ok, path, fileName, size, sha256, resumed}`（未提供校验摘要时 `sha256` 为空字符串）。

### 3. 下载/校验状态（`app.update.status`）

状态持久化在 `<dataDir>/updates/app_update_status.json`，可通过 Action `app.update.status` 或 `GET /api/app/update/status` 查询：

```json
{
  "status": "downloading",
  "progress": 42.5,
  "downloadedBytes": 22282650,
  "totalBytes": 52428800,
  "path": "<dataDir>/updates/LvguoPC-Setup-4.0.1.exe",
  "fileName": "LvguoPC-Setup-4.0.1.exe",
  "url": "https://cdn.example.com/releases/LvguoPC-Setup-4.0.1.exe",
  "sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
  "error": "",
  "updatedAt": 1790000000
}
```

- `status`：`idle`（无记录）/ `downloading` / `completed` / `failed`；
- `progress`：0–100 百分比（总量未知时为 0）；
- 下载过程中约每 250ms 更新一次进度；校验失败时 `status=failed` 且 `error` 包含失败原因；
- Web 多用户隔离模式下 `app.update.status` 与 `GET /api/app/update/status` 均返回 `403 Forbidden`。
