//! 插槽式单文件 Core 自更新模块。
//!
//! 设计原则：
//! 1. **只更新单个 core 动态库文件**：下载校验仅针对当前平台对应的唯一 `.so` / `.dll` / `.dylib`，
//!    不下载也不生成任何外置配置文件（例如 JSON 策略或 DEX 模块）。
//! 2. **插槽式渠道切换**：通过 `UpdateProvider` 抽象提供三档策略：
//!    - `default`：接入官方更新服务；
//!    - `custom`：接入任意符合 `sdk/UPDATE_SPEC.md` 规范的自建更新清单 URL；
//!    - `disabled`：完全关闭更新检查，不发起任何外部请求，纯离线独立运行。
//! 3. **安全落地校验**：SHA-256 校验 + 二进制魔数校验（ELF / PE / Mach-O）+ 原子替换，
//!    防止残包或错误架构包破坏启动。

use crate::config::{
    core_library_filename, current_target_id, UpdateChannelMode, CORE_ABI_VERSION, CORE_VERSION,
    DEFAULT_APP_UPDATE_URL, DEFAULT_CORE_UPDATE_URL,
};
use crate::upstream::device::now_secs;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::future::Future;
use std::path::{Path, PathBuf};
use std::pin::Pin;
use std::sync::{Arc, Mutex};
use std::time::Duration;

/// 热更目录名（位于 data_dir 下，仅存放单个最新 core 二进制文件与瞬态加载保护标记）。
pub const CORE_HOT_DIR: &str = "core_hot";

/// Windows 上正在运行的 DLL 无法被覆盖，热更新先落到 *.next.*，由宿主下次启动前替换。
fn staged_next_path(hot: &Path) -> PathBuf {
    let stem = hot.file_stem().and_then(|s| s.to_str()).unwrap_or("lvguo_core");
    let ext = hot.extension().and_then(|s| s.to_str()).unwrap_or("");
    let name = if ext.is_empty() {
        format!("{stem}.next")
    } else {
        format!("{stem}.next.{ext}")
    };
    hot.with_file_name(name)
}

/// 单个平台的 Core 产物描述。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CoreArtifactInfo {
    #[serde(default)]
    pub filename: String,
    pub url: String,
    pub sha256: String,
    #[serde(default)]
    pub size: u64,
}

/// 公开更新清单结构（官方接口与第三方自建更新源共用同一协议）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CoreManifest {
    #[serde(default = "default_schema")]
    pub schema: i32,
    #[serde(default = "default_abi")]
    pub abi_version: u32,
    pub version: String,
    #[serde(default)]
    pub notes: String,
    #[serde(default)]
    pub published_at: String,
    #[serde(default)]
    pub update: Option<bool>,
    #[serde(default)]
    pub artifact: Option<CoreArtifactInfo>,
    #[serde(default)]
    pub artifacts: HashMap<String, CoreArtifactInfo>,
}

fn default_schema() -> i32 {
    1
}
fn default_abi() -> u32 {
    CORE_ABI_VERSION
}

/// 热更新运行状态快照（供各端设置页读取展示）。
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CoreUpdateStatus {
    pub mode: UpdateChannelMode,
    pub custom_url: String,
    pub default_url: String,
    pub effective_url: String,
    pub current_version: String,
    pub abi_version: u32,
    pub target: String,
    pub filename: String,
    pub hot_path: String,
    pub staged_exists: bool,
    pub staged_version: String,
    pub latest_version: String,
    pub latest_notes: String,
    pub update_available: bool,
    pub restart_required: bool,
    pub last_check_at: i64,
    pub last_error: String,
}

/// 客户端软件更新检查结果（供 Web/PC 及自定义宿主检查软件本身升级）。
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct AppUpdateCheckResult {
    pub ok: bool,
    pub disabled: bool,
    pub has_update: bool,
    pub current_version: String,
    pub latest_version: String,
    pub notes: String,
    pub release_url: String,
    pub download_url: String,
    pub asset_name: String,
    pub asset_size: u64,
    /// 安装包 SHA-256（64 位十六进制小写；服务端未提供或格式非法时为空）。
    pub sha256: String,
    /// 可选安装包签名（透传给宿主做签名校验，Core 不验证）。
    pub signature: String,
}

/// 客户端安装包下载/校验状态（持久化于 `<dataDir>/updates/app_update_status.json`）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AppUpdateStatus {
    /// idle | downloading | completed | failed
    #[serde(default)]
    pub status: String,
    /// 下载进度百分比（0..=100；总量未知时为 0）。
    #[serde(default)]
    pub progress: f64,
    #[serde(default)]
    pub downloaded_bytes: u64,
    #[serde(default)]
    pub total_bytes: u64,
    #[serde(default)]
    pub path: String,
    #[serde(default)]
    pub file_name: String,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub sha256: String,
    #[serde(default)]
    pub error: String,
    #[serde(default)]
    pub updated_at: i64,
}

impl Default for AppUpdateStatus {
    fn default() -> Self {
        Self {
            status: "idle".to_string(),
            progress: 0.0,
            downloaded_bytes: 0,
            total_bytes: 0,
            path: String::new(),
            file_name: String::new(),
            url: String::new(),
            sha256: String::new(),
            error: String::new(),
            updated_at: 0,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct ChannelPrefs {
    mode: UpdateChannelMode,
    #[serde(default)]
    custom_url: String,
}

impl Default for ChannelPrefs {
    fn default() -> Self {
        Self {
            mode: UpdateChannelMode::Default,
            custom_url: String::new(),
        }
    }
}

/// 更新源插槽抽象：任何自定义更新器只需实现该接口即可替换默认更新源。
pub trait UpdateProvider: Send + Sync {
    fn mode(&self) -> UpdateChannelMode;
    fn effective_url(&self) -> String;
    fn fetch_manifest<'a>(
        &'a self,
        http: &'a Client,
        target: &'a str,
        current_version: &'a str,
        abi_version: u32,
    ) -> Pin<Box<dyn Future<Output = Result<Option<CoreManifest>, String>> + Send + 'a>>;
}

/// 标准 HTTP 清单更新源（服务于官方源与自建 JSON 源）。
pub struct HttpManifestProvider {
    mode: UpdateChannelMode,
    base_url: String,
}

impl HttpManifestProvider {
    pub fn new(mode: UpdateChannelMode, base_url: String) -> Self {
        Self { mode, base_url }
    }
}

impl UpdateProvider for HttpManifestProvider {
    fn mode(&self) -> UpdateChannelMode {
        self.mode
    }

    fn effective_url(&self) -> String {
        self.base_url.clone()
    }

    fn fetch_manifest<'a>(
        &'a self,
        http: &'a Client,
        target: &'a str,
        current_version: &'a str,
        abi_version: u32,
    ) -> Pin<Box<dyn Future<Output = Result<Option<CoreManifest>, String>> + Send + 'a>> {
        Box::pin(async move {
            let trimmed = self.base_url.trim();
            if trimmed.is_empty() {
                return Ok(None);
            }
            let sep = if trimmed.contains('?') { '&' } else { '?' };
            let url = format!(
                "{trimmed}{sep}target={}&version={}&abiVersion={abi_version}",
                url::form_urlencoded::byte_serialize(target.as_bytes()).collect::<String>(),
                url::form_urlencoded::byte_serialize(current_version.as_bytes()).collect::<String>(),
            );
            let resp = http
                .get(&url)
                .timeout(Duration::from_secs(15))
                .send()
                .await
                .map_err(|e| format!("检查更新失败: {e}"))?;
            if !resp.status().is_success() {
                return Err(format!("更新服务返回异常状态: HTTP {}", resp.status()));
            }
            let bytes = resp.bytes().await.map_err(|e| format!("读取更新清单失败: {e}"))?;
            if bytes.len() > 256 * 1024 {
                return Err("更新清单体积超出限制".into());
            }
            let manifest: CoreManifest =
                serde_json::from_slice(&bytes).map_err(|e| format!("解析更新清单失败: {e}"))?;
            Ok(Some(manifest))
        })
    }
}

/// 离线独立模式插槽：不发起任何网络更新请求。
pub struct DisabledUpdateProvider;

impl UpdateProvider for DisabledUpdateProvider {
    fn mode(&self) -> UpdateChannelMode {
        UpdateChannelMode::Disabled
    }

    fn effective_url(&self) -> String {
        String::new()
    }

    fn fetch_manifest<'a>(
        &'a self,
        _http: &'a Client,
        _target: &'a str,
        _current_version: &'a str,
        _abi_version: u32,
    ) -> Pin<Box<dyn Future<Output = Result<Option<CoreManifest>, String>> + Send + 'a>> {
        Box::pin(async { Ok(None) })
    }
}

struct UpdaterState {
    prefs: ChannelPrefs,
    latest_version: String,
    latest_notes: String,
    staged_version: String,
    restart_required: bool,
    last_check_at: i64,
    last_error: String,
}

/// Core 单文件自更新管理器。
pub struct CoreUpdater {
    data_dir: PathBuf,
    http: Client,
    prefs_path: PathBuf,
    state: Mutex<UpdaterState>,
    check_lock: tokio::sync::Mutex<()>,
    /// 最近一次 app.update.check 得到的 (download_url, sha256)，供下载未显式传 sha256 时复用。
    last_app_artifact: Mutex<(String, String)>,
}

impl CoreUpdater {
    /// 创建更新管理器；若初始化参数显式指定了更新模式，则优先生效。
    pub fn new(
        data_dir: &Path,
        http: Client,
        init_mode: Option<UpdateChannelMode>,
        init_custom_url: &str,
    ) -> Arc<Self> {
        let prefs_path = data_dir.join("core_channel.json");
        let mut prefs = std::fs::read_to_string(&prefs_path)
            .ok()
            .and_then(|s| serde_json::from_str::<ChannelPrefs>(&s).ok())
            .unwrap_or_default();
        if let Some(m) = init_mode {
            prefs.mode = m;
        }
        if !init_custom_url.trim().is_empty() {
            prefs.custom_url = init_custom_url.trim().to_string();
        }
        Arc::new(Self {
            data_dir: data_dir.to_path_buf(),
            http,
            prefs_path,
            state: Mutex::new(UpdaterState {
                prefs,
                latest_version: String::new(),
                latest_notes: String::new(),
                staged_version: String::new(),
                restart_required: false,
                last_check_at: 0,
                last_error: String::new(),
            }),
            check_lock: tokio::sync::Mutex::new(()),
            last_app_artifact: Mutex::new((String::new(), String::new())),
        })
    }

    /// 构造当前生效的更新源插槽实现。
    pub fn active_provider(&self) -> Box<dyn UpdateProvider> {
        let prefs = self.state.lock().unwrap_or_else(|e| e.into_inner()).prefs.clone();
        match prefs.mode {
            UpdateChannelMode::Default => Box::new(HttpManifestProvider::new(
                UpdateChannelMode::Default,
                DEFAULT_CORE_UPDATE_URL.to_string(),
            )),
            UpdateChannelMode::Custom => {
                if valid_update_url(&prefs.custom_url) {
                    Box::new(HttpManifestProvider::new(
                        UpdateChannelMode::Custom,
                        prefs.custom_url,
                    ))
                } else {
                    Box::new(DisabledUpdateProvider)
                }
            }
            UpdateChannelMode::Disabled => Box::new(DisabledUpdateProvider),
        }
    }

    /// 单文件热更新目标落盘路径（`<data_dir>/core_hot/<core_filename>`）。
    pub fn hot_library_path(&self) -> PathBuf {
        self.data_dir
            .join(CORE_HOT_DIR)
            .join(core_library_filename())
    }

    pub fn current_mode(&self) -> UpdateChannelMode {
        self.state
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .prefs
            .mode
    }

    /// 仅更新已保存的 custom_url（不改变当前更新渠道模式），用于离线模式下同步自建地址。
    pub fn set_custom_url_keep_mode(&self, custom_url: &str) -> Result<(), String> {
        let u = custom_url.trim().to_string();
        if !u.is_empty() && !valid_update_url(&u) {
            return Err("自建更新地址必须为合法的公网 http/https URL".into());
        }
        let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
        st.prefs.custom_url = u;
        st.last_error.clear();
        let serialized = serde_json::to_string_pretty(&st.prefs).map_err(|e| e.to_string())?;
        let tmp = self.prefs_path.with_extension("tmp");
        std::fs::write(&tmp, serialized).map_err(|e| e.to_string())?;
        let _ = std::fs::rename(&tmp, &self.prefs_path);
        Ok(())
    }

    /// 切换更新渠道模式与自建更新 URL，并持久化渠道偏好。
    pub fn set_channel(
        &self,
        mode: UpdateChannelMode,
        custom_url: Option<&str>,
    ) -> Result<CoreUpdateStatus, String> {
        let clean_url = custom_url.map(|s| s.trim().to_string());
        {
            let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
            if mode == UpdateChannelMode::Custom {
                let effective = match clean_url.as_deref() {
                    Some(u) => u,
                    None => st.prefs.custom_url.trim(),
                };
                // 允许旧 PC 宿主先以空 URL 切换到 Custom 模式展开输入框；非空时仍严格校验公网 URL
                if !effective.is_empty() && !valid_update_url(effective) {
                    return Err("自建更新地址必须为合法的公网 http/https URL".into());
                }
            } else if let Some(u) = clean_url.as_deref() {
                if !u.is_empty() && !valid_update_url(u) {
                    return Err("自建更新地址必须为合法的公网 http/https URL".into());
                }
            }
            st.prefs.mode = mode;
            if let Some(u) = clean_url {
                st.prefs.custom_url = u;
            }
            st.last_error.clear();
            let serialized = serde_json::to_string_pretty(&st.prefs).map_err(|e| e.to_string())?;
            let tmp = self.prefs_path.with_extension("tmp");
            std::fs::write(&tmp, serialized).map_err(|e| e.to_string())?;
            let _ = std::fs::rename(&tmp, &self.prefs_path);
        }
        Ok(self.status())
    }

    /// 清理已下载的热更 core 文件，下次启动自动回到宿主内置基线库。
    pub fn rollback_hot_core(&self) -> CoreUpdateStatus {
        let hot = self.hot_library_path();
        let _ = std::fs::remove_file(&hot);
        let _ = std::fs::remove_file(hot.with_extension("attempt"));
        {
            let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
            st.staged_version.clear();
            st.restart_required = false;
            st.last_error.clear();
        }
        self.status()
    }

    /// 在后台启动一次性自检（不阻塞宿主启动首帧）。
    pub fn start_background(self: &Arc<Self>, rt: &tokio::runtime::Handle) {
        let this = self.clone();
        rt.spawn(async move {
            tokio::time::sleep(Duration::from_secs(2)).await;
            let _ = this.check_and_download(true).await;
        });
    }

    /// 检查更新；当 `auto_download = true` 且发现兼容 ABI 的新版时自动下载单个 core 文件。
    pub async fn check_and_download(&self, auto_download: bool) -> Result<CoreUpdateStatus, String> {
        let _guard = self.check_lock.lock().await;
        let provider = self.active_provider();
        if provider.mode() == UpdateChannelMode::Disabled {
            return Ok(self.status());
        }
        if provider.effective_url().is_empty() {
            let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
            st.last_error = "自定义更新源地址未配置或无效".into();
            return Err(st.last_error.clone());
        }

        let target = current_target_id();
        let manifest_opt = match provider
            .fetch_manifest(&self.http, target, CORE_VERSION, CORE_ABI_VERSION)
            .await
        {
            Ok(m) => m,
            Err(e) => {
                let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
                st.last_check_at = now_secs();
                st.last_error = e.clone();
                return Err(e);
            }
        };

        let Some(manifest) = manifest_opt else {
            return Ok(self.status());
        };

        // 严格校验 ABI 兼容性，避免主版本号不匹配导致宿主符号缺失崩溃
        if manifest.abi_version != CORE_ABI_VERSION {
            let msg = format!(
                "远端核心 ABI v{} 与当前宿主期待 ABI v{} 不兼容，请升级宿主安装包",
                manifest.abi_version, CORE_ABI_VERSION
            );
            let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
            st.last_check_at = now_secs();
            st.latest_version = manifest.version;
            st.latest_notes = manifest.notes;
            st.last_error = msg.clone();
            return Err(msg);
        }

        let artifact = manifest
            .artifact
            .clone()
            .or_else(|| manifest.artifacts.get(target).cloned());

        let newer = is_newer_version(&manifest.version, CORE_VERSION)
            && manifest.update.unwrap_or(true);
        let already_staged = {
            let st = self.state.lock().unwrap_or_else(|e| e.into_inner());
            !st.staged_version.is_empty() && !is_newer_version(&manifest.version, &st.staged_version)
        };

        {
            let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
            st.last_check_at = now_secs();
            st.latest_version = manifest.version.clone();
            st.latest_notes = manifest.notes.clone();
            st.last_error.clear();
        }

        if auto_download && newer && !already_staged {
            if let Some(art) = artifact {
                if let Err(e) = self.download_single_core(&manifest.version, &art).await {
                    let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
                    st.last_error = e.clone();
                    return Err(e);
                }
            }
        }

        Ok(self.status())
    }

    async fn download_single_core(
        &self,
        next_version: &str,
        art: &CoreArtifactInfo,
    ) -> Result<(), String> {
        if !valid_update_url(&art.url) {
            return Err("核心下载地址协议无效".into());
        }
        let expected_sha = art.sha256.trim().to_ascii_lowercase();
        if expected_sha.len() != 64 || !expected_sha.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Err("核心产物 SHA-256 校验摘要格式无效".into());
        }

        let resp = self
            .http
            .get(&art.url)
            .timeout(Duration::from_secs(60))
            .send()
            .await
            .map_err(|e| format!("下载核心更新失败: {e}"))?;
        if !resp.status().is_success() {
            return Err(format!("下载核心失败: HTTP {}", resp.status()));
        }
        let bytes = resp.bytes().await.map_err(|e| format!("读取核心文件失败: {e}"))?;
        if bytes.len() < 4096 || bytes.len() > 64 * 1024 * 1024 {
            return Err("下载的核心文件大小异常".into());
        }
        if art.size > 0 && bytes.len() as u64 != art.size {
            return Err("下载的核心文件字节数不匹配".into());
        }
        if !verify_binary_magic(&bytes) {
            return Err("下载的文件不是当前平台合法的动态库格式".into());
        }

        let actual_sha = hex::encode(Sha256::digest(&bytes));
        if actual_sha != expected_sha {
            return Err(format!(
                "核心文件 SHA-256 校验失败（期望 {expected_sha}，实际 {actual_sha}）"
            ));
        }

        let hot_path = self.hot_library_path();
        if let Some(parent) = hot_path.parent() {
            std::fs::create_dir_all(parent).map_err(|e| format!("创建热更目录失败: {e}"))?;
        }
        #[cfg(windows)]
        let target_path = if hot_path.is_file() { staged_next_path(&hot_path) } else { hot_path.clone() };
        #[cfg(not(windows))]
        let target_path = hot_path.clone();
        let part = target_path.with_extension("part");
        std::fs::write(&part, &bytes).map_err(|e| format!("写入核心文件失败: {e}"))?;

        // Android 14+ 要求动态加载的原生库为只读，否则可能被系统拒绝加载
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = std::fs::set_permissions(&part, std::fs::Permissions::from_mode(0o444));
            if target_path.exists() {
                let _ = std::fs::set_permissions(&target_path, std::fs::Permissions::from_mode(0o644));
            }
        }
        std::fs::rename(&part, &target_path).map_err(|e| format!("切换核心文件失败: {e}"))?;
        let _ = std::fs::remove_file(target_path.with_extension("attempt"));

        let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
        st.staged_version = next_version.to_string();
        st.restart_required = true;
        st.last_error.clear();
        Ok(())
    }

    /// 返回当前更新状态快照。
    pub fn status(&self) -> CoreUpdateStatus {
        let provider = self.active_provider();
        let st = self.state.lock().unwrap_or_else(|e| e.into_inner());
        let hot = self.hot_library_path();
        let staged_exists = hot.is_file() || staged_next_path(&hot).is_file();
        let update_available = !st.latest_version.is_empty()
            && is_newer_version(&st.latest_version, CORE_VERSION);
        CoreUpdateStatus {
            mode: st.prefs.mode,
            custom_url: st.prefs.custom_url.clone(),
            default_url: DEFAULT_CORE_UPDATE_URL.to_string(),
            effective_url: provider.effective_url(),
            current_version: CORE_VERSION.to_string(),
            abi_version: CORE_ABI_VERSION,
            target: current_target_id().to_string(),
            filename: core_library_filename().to_string(),
            hot_path: hot.to_string_lossy().to_string(),
            staged_exists,
            staged_version: st.staged_version.clone(),
            latest_version: st.latest_version.clone(),
            latest_notes: st.latest_notes.clone(),
            update_available,
            restart_required: st.restart_required,
            last_check_at: st.last_check_at,
            last_error: st.last_error.clone(),
        }
    }

    /// 检查宿主软件本身（EXE/AppImage/DMG）是否有新版本发布；禁用更新通道时纯离线返回。
    pub async fn check_app_update(
        &self,
        app_version: &str,
        app_update_url: &str,
    ) -> Result<AppUpdateCheckResult, String> {
        let cur_ver = if app_version.trim().is_empty() {
            CORE_VERSION
        } else {
            app_version.trim()
        };
        if self.active_provider().mode() == UpdateChannelMode::Disabled {
            return Ok(AppUpdateCheckResult {
                ok: true,
                disabled: true,
                has_update: false,
                current_version: cur_ver.to_string(),
                latest_version: String::new(),
                notes: String::new(),
                release_url: String::new(),
                download_url: String::new(),
                asset_name: String::new(),
                asset_size: 0,
                sha256: String::new(),
                signature: String::new(),
            });
        }
        let custom_app_base = {
            let st = self.state.lock().unwrap_or_else(|e| e.into_inner());
            if st.prefs.mode == UpdateChannelMode::Custom {
                let raw = st.prefs.custom_url.trim();
                if let Ok(u) = reqwest::Url::parse(raw) {
                    if !u.path().ends_with(".json") {
                        let host = u.host_str().unwrap_or_default();
                        let authority = match u.port() {
                            Some(p) => format!("{host}:{p}"),
                            None => host.to_string(),
                        };
                        Some(format!("{}://{}/api/v1/desktop/check", u.scheme(), authority))
                    } else {
                        None
                    }
                } else {
                    None
                }
            } else {
                None
            }
        };
        let base = if !app_update_url.trim().is_empty() {
            app_update_url.trim().to_string()
        } else if let Some(derived) = custom_app_base {
            derived
        } else {
            DEFAULT_APP_UPDATE_URL.to_string()
        };
        if !crate::config::is_safe_public_http_url(&base) {
            return Err("软件更新地址必须为合法的公网 http/https URL".into());
        }
        let os_key = match std::env::consts::OS {
            "windows" => "windows",
            "macos" => "macos",
            _ => "linux",
        };
        let arch_key = match std::env::consts::ARCH {
            "x86_64" => "x86_64",
            "x86" => "x86",
            "aarch64" => "aarch64",
            "arm" => "armv7",
            other => other,
        };
        let sep = if base.contains('?') { '&' } else { '?' };
        let url = format!(
            "{base}{sep}version={}&os={os_key}&arch={arch_key}",
            url::form_urlencoded::byte_serialize(cur_ver.as_bytes()).collect::<String>()
        );
        let resp = self
            .http
            .get(&url)
            .timeout(Duration::from_secs(15))
            .send()
            .await
            .map_err(|e| format!("检查软件更新失败: {e}"))?;
        if !resp.status().is_success() {
            return Err(format!("软件更新服务返回异常状态: HTTP {}", resp.status()));
        }
        let v: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| format!("解析软件更新响应失败: {e}"))?;
        let latest = v["latestVersion"].as_str().unwrap_or("").to_string();
        let has_update = v["hasUpdate"]
            .as_bool()
            .unwrap_or_else(|| !latest.is_empty() && is_newer_version(&latest, cur_ver));
        let download_url = v["downloadUrl"].as_str().unwrap_or("").trim().to_string();
        let sha256 = normalize_optional_sha256(v.get("sha256"));
        let signature = v["signature"].as_str().unwrap_or("").trim().to_string();
        if !download_url.is_empty() && !sha256.is_empty() {
            if let Ok(mut g) = self.last_app_artifact.lock() {
                *g = (download_url.clone(), sha256.clone());
            }
        }
        Ok(AppUpdateCheckResult {
            ok: true,
            disabled: false,
            has_update,
            current_version: cur_ver.to_string(),
            latest_version: latest,
            notes: v["notes"].as_str().unwrap_or("").to_string(),
            release_url: v["releaseUrl"].as_str().unwrap_or("").to_string(),
            download_url,
            asset_name: v["assetName"].as_str().unwrap_or("").to_string(),
            asset_size: v["assetSize"].as_u64().unwrap_or(0),
            sha256,
            signature,
        })
    }

    fn app_status_path(&self) -> PathBuf {
        self.data_dir.join("updates").join("app_update_status.json")
    }

    /// 读取最近一次宿主安装包下载/校验状态（持久化文件缺失时返回 `idle`）。
    pub fn app_update_status(&self) -> AppUpdateStatus {
        let mut st: AppUpdateStatus = std::fs::read(self.app_status_path())
            .ok()
            .and_then(|b| serde_json::from_slice::<AppUpdateStatus>(&b).ok())
            .unwrap_or_default();
        if st.status.trim().is_empty() {
            st.status = "idle".to_string();
        }
        st
    }

    fn write_app_update_status(&self, st: &AppUpdateStatus) {
        let dir = self.data_dir.join("updates");
        if std::fs::create_dir_all(&dir).is_err() {
            return;
        }
        if let Ok(bytes) = serde_json::to_vec_pretty(st) {
            let _ = std::fs::write(self.app_status_path(), bytes);
        }
    }

    /// 下载新版客户端安装程序到 `<data_dir>/updates/<fileName>`（兼容旧签名，不强制校验 SHA-256）。
    pub async fn download_app_installer(
        &self,
        url: &str,
        asset_name: &str,
    ) -> Result<serde_json::Value, String> {
        self.download_app_installer_with_sha256(url, asset_name, "").await
    }

    /// 下载新版客户端安装程序：支持 `.part` + HTTP Range 续传，
    /// `sha256` 非空（或复用最近一次 check 的 sha256）时校验完整性，失败删除临时文件并保留旧包。
    pub async fn download_app_installer_with_sha256(
        &self,
        url: &str,
        asset_name: &str,
        sha256: &str,
    ) -> Result<serde_json::Value, String> {
        let url = url.trim();
        if !crate::config::is_safe_public_http_url(url) {
            return Err("无效的安装包下载地址".into());
        }
        let raw_name = if !asset_name.trim().is_empty() {
            asset_name.trim().to_string()
        } else {
            reqwest::Url::parse(url)
                .ok()
                .and_then(|u| u.path_segments().and_then(|mut s| s.next_back()).map(|s| s.to_string()))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| {
                    if cfg!(target_os = "windows") {
                        "lvguo-pc-setup.exe".into()
                    } else if cfg!(target_os = "macos") {
                        "lvguo-pc.dmg".into()
                    } else {
                        "lvguo-pc-update".into()
                    }
                })
        };
        let safe_name: String = raw_name
            .chars()
            .map(|c| {
                if c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_') {
                    c
                } else {
                    '_'
                }
            })
            .collect();
        let safe_name = safe_name.trim_start_matches('.').to_string();
        if safe_name.is_empty() {
            return Err("安装包文件名无效".into());
        }

        let mut expected_sha = sha256.trim().to_ascii_lowercase();
        if expected_sha.is_empty() {
            if let Ok(g) = self.last_app_artifact.lock() {
                if g.0 == url && !g.1.is_empty() {
                    expected_sha = g.1.clone();
                }
            }
        }
        if !expected_sha.is_empty() && !is_valid_sha256_hex(&expected_sha) {
            return Err("sha256 摘要格式无效（需 64 位十六进制）".into());
        }

        let updates_dir = self.data_dir.join("updates");
        std::fs::create_dir_all(&updates_dir)
            .map_err(|e| format!("创建更新目录失败: {e}"))?;
        let final_path = updates_dir.join(&safe_name);
        let part_path = updates_dir.join(format!("{safe_name}.part"));
        self.perform_app_download(url, &safe_name, &final_path, &part_path, &expected_sha)
            .await
    }

    async fn perform_app_download(
        &self,
        url: &str,
        safe_name: &str,
        final_path: &Path,
        part_path: &Path,
        expected_sha: &str,
    ) -> Result<serde_json::Value, String> {
        let existing = std::fs::metadata(part_path)
            .map(|m| m.len())
            .ok()
            .filter(|n| *n > 0)
            .unwrap_or(0);
        let downloading = AppUpdateStatus {
            status: "downloading".into(),
            progress: 0.0,
            downloaded_bytes: existing,
            total_bytes: 0,
            path: final_path.to_string_lossy().to_string(),
            file_name: safe_name.to_string(),
            url: url.to_string(),
            sha256: expected_sha.to_string(),
            error: String::new(),
            updated_at: now_secs(),
        };
        self.write_app_update_status(&downloading);

        match self
            .stream_app_installer(url, safe_name, final_path, part_path, expected_sha)
            .await
        {
            Ok(out) => {
                let canonical = final_path
                    .canonicalize()
                    .unwrap_or_else(|_| final_path.to_path_buf());
                let done = AppUpdateStatus {
                    status: "completed".into(),
                    progress: 100.0,
                    downloaded_bytes: out.total,
                    total_bytes: out.total,
                    path: canonical.to_string_lossy().to_string(),
                    file_name: safe_name.to_string(),
                    url: url.to_string(),
                    sha256: out.sha256.clone(),
                    error: String::new(),
                    updated_at: now_secs(),
                };
                self.write_app_update_status(&done);
                Ok(serde_json::json!({
                    "ok": true,
                    "path": canonical.to_string_lossy().to_string(),
                    "fileName": safe_name,
                    "size": out.total,
                    "sha256": out.sha256,
                    "resumed": out.resumed,
                }))
            }
            Err(e) => {
                let downloaded = std::fs::metadata(part_path).map(|m| m.len()).unwrap_or(0);
                let failed = AppUpdateStatus {
                    status: "failed".into(),
                    progress: 0.0,
                    downloaded_bytes: downloaded,
                    total_bytes: 0,
                    path: final_path.to_string_lossy().to_string(),
                    file_name: safe_name.to_string(),
                    url: url.to_string(),
                    sha256: expected_sha.to_string(),
                    error: e.clone(),
                    updated_at: now_secs(),
                };
                self.write_app_update_status(&failed);
                Err(e)
            }
        }
    }

    async fn stream_app_installer(
        &self,
        url: &str,
        safe_name: &str,
        final_path: &Path,
        part_path: &Path,
        expected_sha: &str,
    ) -> Result<AppDownloadOutcome, String> {
        let existing_len = std::fs::metadata(part_path).map(|m| m.len()).unwrap_or(0);
        let mut use_range = existing_len > 0;
        let mut resp = loop {
            let mut req = self.http.get(url).timeout(Duration::from_secs(300));
            if use_range {
                req = req.header("Range", format!("bytes={existing_len}-"));
            }
            let r = req
                .send()
                .await
                .map_err(|e| format!("下载安装包失败: {e}"))?;
            let status = r.status().as_u16();
            if status == 206 {
                let cr = r
                    .headers()
                    .get("content-range")
                    .and_then(|v| v.to_str().ok())
                    .and_then(parse_content_range);
                match cr {
                    Some((start, _)) if start == existing_len || !use_range => break r,
                    Some(_) if use_range => {
                        // 续传范围不匹配：回退为无 Range 全量重下，避免拼接出损坏文件
                        use_range = false;
                        continue;
                    }
                    Some(_) => {
                        return Err("下载安装包失败（续传响应范围异常）".into());
                    }
                    None => {
                        return Err("下载安装包失败（续传响应缺少有效 Content-Range）".into())
                    }
                }
            } else if status == 200 {
                break r;
            } else if status == 416 && use_range {
                // 续传范围越界（例如 .part 已完整）：回退为无 Range 全量重下
                use_range = false;
                continue;
            } else {
                return Err(format!("下载安装包失败（HTTP {status}）"));
            }
        };
        let status = resp.status().as_u16();
        let append = status == 206 && use_range && existing_len > 0;
        let range_total = resp
            .headers()
            .get("content-range")
            .and_then(|v| v.to_str().ok())
            .and_then(parse_content_range)
            .and_then(|(_, t)| t);
        let content_length = resp.content_length();
        let total_known = range_total.or(if status == 200 { content_length } else { None });
        let max_size = 512u64 * 1024 * 1024;
        if let Some(t) = total_known {
            if t > max_size {
                return Err("安装包体积超出限制".into());
            }
        }

        let mut file = if append {
            std::fs::OpenOptions::new()
                .append(true)
                .open(part_path)
                .map_err(|e| format!("打开临时安装包失败: {e}"))?
        } else {
            std::fs::File::create(part_path)
                .map_err(|e| format!("创建临时安装包失败: {e}"))?
        };
        let mut total: u64 = if append { existing_len } else { 0 };
        let mut last_status_at = std::time::Instant::now();
        use std::io::Write;
        while let Some(chunk) = resp
            .chunk()
            .await
            .map_err(|e| format!("读取安装包数据失败: {e}"))?
        {
            file.write_all(&chunk)
                .map_err(|e| format!("写入安装包失败: {e}"))?;
            total += chunk.len() as u64;
            if total > max_size {
                drop(file);
                let _ = std::fs::remove_file(part_path);
                return Err("安装包体积超出限制".into());
            }
            if last_status_at.elapsed() >= Duration::from_millis(250) {
                last_status_at = std::time::Instant::now();
                let progress = total_known
                    .filter(|t| *t > 0)
                    .map(|t| ((total as f64 / t as f64) * 100.0).min(99.9))
                    .unwrap_or(0.0);
                let st = AppUpdateStatus {
                    status: "downloading".into(),
                    progress,
                    downloaded_bytes: total,
                    total_bytes: total_known.unwrap_or(0),
                    path: final_path.to_string_lossy().to_string(),
                    file_name: safe_name.to_string(),
                    url: url.to_string(),
                    sha256: expected_sha.to_string(),
                    error: String::new(),
                    updated_at: now_secs(),
                };
                self.write_app_update_status(&st);
            }
        }
        file.flush().map_err(|e| format!("保存安装包失败: {e}"))?;
        drop(file);
        if total < 1024 {
            let _ = std::fs::remove_file(part_path);
            return Err("下载的安装包文件不完整".into());
        }

        let mut verified_sha = String::new();
        if !expected_sha.is_empty() {
            let actual = sha256_file(part_path)?;
            if !actual.eq_ignore_ascii_case(expected_sha) {
                // 校验失败：删除临时文件，绝不覆盖旧安装包
                let _ = std::fs::remove_file(part_path);
                return Err(format!(
                    "安装包 SHA-256 校验失败（期望 {expected_sha}，实际 {actual}）"
                ));
            }
            verified_sha = actual;
        }

        if final_path.exists() {
            let _ = std::fs::remove_file(final_path);
        }
        std::fs::rename(part_path, final_path)
            .map_err(|e| format!("保存安装包失败: {e}"))?;

        #[cfg(unix)]
        {
            let lower = safe_name.to_ascii_lowercase();
            if lower.ends_with(".appimage") || lower.ends_with(".sh") || lower.ends_with(".run") {
                use std::os::unix::fs::PermissionsExt;
                if let Ok(meta) = std::fs::metadata(final_path) {
                    let mut perm = meta.permissions();
                    perm.set_mode(0o755);
                    let _ = std::fs::set_permissions(final_path, perm);
                }
            }
        }

        Ok(AppDownloadOutcome {
            total,
            sha256: verified_sha,
            resumed: append,
        })
    }
}

struct AppDownloadOutcome {
    total: u64,
    sha256: String,
    resumed: bool,
}

fn is_valid_sha256_hex(s: &str) -> bool {
    s.len() == 64 && s.bytes().all(|b| b.is_ascii_hexdigit())
}

fn normalize_optional_sha256(v: Option<&serde_json::Value>) -> String {
    let raw = v
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .to_ascii_lowercase();
    if is_valid_sha256_hex(&raw) {
        raw
    } else {
        String::new()
    }
}

/// 解析 `Content-Range: bytes <start>-<end>/<total|*>`。
fn parse_content_range(header: &str) -> Option<(u64, Option<u64>)> {
    let rest = header.trim().strip_prefix("bytes ")?;
    let (range, total_s) = rest.split_once('/')?;
    let (start_s, _end_s) = range.split_once('-')?;
    let start = start_s.trim().parse::<u64>().ok()?;
    let total_s = total_s.trim();
    let total = if total_s == "*" {
        None
    } else {
        Some(total_s.parse::<u64>().ok()?)
    };
    Some((start, total))
}

fn sha256_file(path: &Path) -> Result<String, String> {
    use std::io::Read;
    let mut f = std::fs::File::open(path).map_err(|e| format!("读取临时安装包失败: {e}"))?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = f
            .read(&mut buf)
            .map_err(|e| format!("读取临时安装包失败: {e}"))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hex::encode(hasher.finalize()))
}

fn valid_update_url(raw: &str) -> bool {
    crate::config::is_safe_public_http_url(raw)
}

fn verify_binary_magic(bytes: &[u8]) -> bool {
    if bytes.len() < 4 {
        return false;
    }
    #[cfg(target_os = "windows")]
    {
        bytes[0] == b'M' && bytes[1] == b'Z'
    }
    #[cfg(target_os = "macos")]
    {
        let magic = u32::from_be_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]);
        matches!(
            magic,
            0xFEED_FACE | 0xCEFA_EDFE | 0xFEED_FACF | 0xCFFA_EDFE | 0xCAFE_BABE | 0xBEBA_FECA
        )
    }
    #[cfg(not(any(target_os = "windows", target_os = "macos")))]
    {
        bytes[0..4] == [0x7F, b'E', b'L', b'F']
    }
}

/// 语义化版本号对比：判断 `candidate` 是否严格高于 `current`。
pub fn is_newer_version(candidate: &str, current: &str) -> bool {
    let parse = |s: &str| -> Vec<u64> {
        s.trim()
            .trim_start_matches(['v', 'V'])
            .split(['-', '+'])
            .next()
            .unwrap_or("")
            .split('.')
            .filter_map(|p| p.parse::<u64>().ok())
            .collect()
    };
    let a = parse(candidate);
    let b = parse(current);
    if a.is_empty() || b.is_empty() {
        return false;
    }
    let len = a.len().max(b.len());
    for i in 0..len {
        let av = *a.get(i).unwrap_or(&0);
        let bv = *b.get(i).unwrap_or(&0);
        if av != bv {
            return av > bv;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn version_compare_works() {
        assert!(is_newer_version("1.0.1", "1.0.0"));
        assert!(is_newer_version("v1.1.0", "1.0.9"));
        assert!(!is_newer_version("1.0.0", "1.0.0"));
        assert!(!is_newer_version("0.9.9", "1.0.0"));
    }

    #[test]
    fn channel_state_machine_compat_ssrf_and_disabled() {
        let dir = std::env::temp_dir().join(format!(
            "lvguo_updater_test_{}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let http = Client::new();
        let upd = CoreUpdater::new(&dir, http, None, "");

        // 1. 兼容旧 PC 前端两步式切换：允许 Custom + 空 URL 展开输入框
        let st = upd.set_channel(UpdateChannelMode::Custom, Some("")).unwrap();
        assert_eq!(st.mode, UpdateChannelMode::Custom);
        assert!(st.custom_url.is_empty());

        // 2. 拦截内网 SSRF 地址
        assert!(upd
            .set_channel(UpdateChannelMode::Custom, Some("http://127.0.0.1/check"))
            .is_err());

        // 3. Disabled 离线模式下同步 custom_url 不切回联网态
        upd.set_channel(UpdateChannelMode::Disabled, None).unwrap();
        assert_eq!(upd.current_mode(), UpdateChannelMode::Disabled);
        upd.set_custom_url_keep_mode("https://example.com:8443/api/v1/core/check")
            .unwrap();
        assert_eq!(upd.current_mode(), UpdateChannelMode::Disabled);

        // 4. 切回 Custom 时自动沿用已保存的合法地址
        let st2 = upd.set_channel(UpdateChannelMode::Custom, None).unwrap();
        assert_eq!(st2.mode, UpdateChannelMode::Custom);
        assert_eq!(st2.custom_url, "https://example.com:8443/api/v1/core/check");

        let _ = std::fs::remove_dir_all(&dir);
    }
}

#[cfg(test)]
mod app_update_tests {
    use super::*;
    use std::sync::Arc;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    fn temp_dir(tag: &str) -> PathBuf {
        let p = std::env::temp_dir().join(format!(
            "lvguo_updater_app_{}_{}",
            tag,
            uuid::Uuid::new_v4().simple()
        ));
        let _ = std::fs::create_dir_all(&p);
        p
    }

    async fn spawn_download_server(
        payload: Arc<Vec<u8>>,
        support_range: bool,
    ) -> (String, tokio::task::JoinHandle<()>) {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let handle = tokio::spawn(async move {
            loop {
                let Ok((mut sock, _)) = listener.accept().await else {
                    break;
                };
                let data = payload.clone();
                tokio::spawn(async move {
                    let mut buf = vec![0u8; 4096];
                    let n = sock.read(&mut buf).await.unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]).to_ascii_lowercase();
                    let start = req.lines().find_map(|l| {
                        l.strip_prefix("range: bytes=")
                            .and_then(|v| v.trim().strip_suffix('-'))
                            .and_then(|s| s.parse::<usize>().ok())
                    });
                    if support_range {
                        if let Some(s) = start.filter(|s| *s < data.len()) {
                            let slice = &data[s..];
                            let hdr = format!(
                                "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {}-{}/{}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                                s,
                                data.len() - 1,
                                data.len(),
                                slice.len()
                            );
                            let _ = sock.write_all(hdr.as_bytes()).await;
                            let _ = sock.write_all(slice).await;
                            return;
                        }
                    }
                    let hdr = format!(
                        "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                        data.len()
                    );
                    let _ = sock.write_all(hdr.as_bytes()).await;
                    let _ = sock.write_all(&data).await;
                });
            }
        });
        (format!("http://{addr}/setup.exe"), handle)
    }

    fn sample_payload() -> Vec<u8> {
        (0..8192usize).map(|i| ((i * 37 + 11) % 251) as u8).collect()
    }

    #[test]
    fn content_range_and_sha_helpers() {
        assert_eq!(parse_content_range("bytes 100-199/1000"), Some((100, Some(1000))));
        assert_eq!(parse_content_range("bytes 0-0/*"), Some((0, None)));
        assert_eq!(parse_content_range("invalid"), None);
        let good = "a".repeat(64);
        assert!(is_valid_sha256_hex(&good));
        assert!(!is_valid_sha256_hex("abc"));
        assert!(!is_valid_sha256_hex(&format!("{good}0")));
        let mut upper = String::from("ABCDEF");
        upper.push_str(&"0".repeat(58));
        let v = serde_json::json!({ "sha256": upper });
        assert_eq!(normalize_optional_sha256(v.get("sha256")).len(), 64);
        assert!(normalize_optional_sha256(Some(&serde_json::json!("not-hex"))).is_empty());
        assert!(normalize_optional_sha256(None).is_empty());
    }

    #[test]
    fn app_update_status_defaults_and_roundtrip() {
        let dir = temp_dir("status");
        let upd = CoreUpdater::new(&dir, Client::new(), None, "");
        let idle = upd.app_update_status();
        assert_eq!(idle.status, "idle");
        assert!(idle.path.is_empty());

        let st = AppUpdateStatus {
            status: "completed".into(),
            progress: 100.0,
            downloaded_bytes: 2048,
            total_bytes: 2048,
            path: "/tmp/setup.exe".into(),
            file_name: "setup.exe".into(),
            url: "https://example.com/setup.exe".into(),
            sha256: "b".repeat(64),
            error: String::new(),
            updated_at: 123456,
        };
        upd.write_app_update_status(&st);
        let got = upd.app_update_status();
        assert_eq!(got.status, "completed");
        assert_eq!(got.progress, 100.0);
        assert_eq!(got.path, "/tmp/setup.exe");
        assert_eq!(got.sha256, "b".repeat(64));
        assert!(dir.join("updates").join("app_update_status.json").is_file());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 2)]
    async fn app_download_resumes_part_and_verifies_sha() {
        let payload = sample_payload();
        let sha = hex::encode(Sha256::digest(&payload));
        let (url, handle) = spawn_download_server(Arc::new(payload.clone()), true).await;
        let dir = temp_dir("resume");
        let updates = dir.join("updates");
        std::fs::create_dir_all(&updates).unwrap();
        let final_path = updates.join("setup.exe");
        let part_path = updates.join("setup.exe.part");
        std::fs::write(&part_path, &payload[..2048]).unwrap();

        let upd = CoreUpdater::new(&dir, Client::new(), None, "");
        let out = upd
            .perform_app_download(&url, "setup.exe", &final_path, &part_path, &sha)
            .await
            .unwrap();
        assert_eq!(out["size"].as_u64(), Some(payload.len() as u64));
        assert_eq!(out["resumed"].as_bool(), Some(true));
        assert_eq!(out["sha256"].as_str(), Some(sha.as_str()));
        assert_eq!(std::fs::read(&final_path).unwrap(), payload);
        assert!(!part_path.exists());
        let st = upd.app_update_status();
        assert_eq!(st.status, "completed");
        assert_eq!(st.progress, 100.0);
        assert_eq!(st.sha256, sha);
        handle.abort();
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 2)]
    async fn app_download_restarts_fresh_when_range_unsupported() {
        let payload = sample_payload();
        let sha = hex::encode(Sha256::digest(&payload));
        let (url, handle) = spawn_download_server(Arc::new(payload.clone()), false).await;
        let dir = temp_dir("norange");
        let updates = dir.join("updates");
        std::fs::create_dir_all(&updates).unwrap();
        let final_path = updates.join("setup.exe");
        let part_path = updates.join("setup.exe.part");
        std::fs::write(&part_path, &payload[..2048]).unwrap();
        let upd = CoreUpdater::new(&dir, Client::new(), None, "");
        let out = upd
            .perform_app_download(&url, "setup.exe", &final_path, &part_path, &sha)
            .await
            .unwrap();
        assert_eq!(out["resumed"].as_bool(), Some(false));
        assert_eq!(std::fs::read(&final_path).unwrap(), payload);
        handle.abort();
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 2)]
    async fn app_download_sha_mismatch_removes_part_and_keeps_old_package() {
        let payload = sample_payload();
        let wrong_sha = "0".repeat(64);
        let (url, handle) = spawn_download_server(Arc::new(payload.clone()), true).await;
        let dir = temp_dir("badsha");
        let updates = dir.join("updates");
        std::fs::create_dir_all(&updates).unwrap();
        let final_path = updates.join("setup.exe");
        let part_path = updates.join("setup.exe.part");
        std::fs::write(&final_path, b"old-installer").unwrap();
        std::fs::write(&part_path, &payload[..1024]).unwrap();

        let upd = CoreUpdater::new(&dir, Client::new(), None, "");
        let err = upd
            .perform_app_download(&url, "setup.exe", &final_path, &part_path, &wrong_sha)
            .await
            .unwrap_err();
        assert!(err.contains("SHA-256"), "unexpected err: {err}");
        assert_eq!(std::fs::read(&final_path).unwrap(), b"old-installer");
        assert!(!part_path.exists());
        let st = upd.app_update_status();
        assert_eq!(st.status, "failed");
        assert!(st.error.contains("SHA-256"));
        handle.abort();
        let _ = std::fs::remove_dir_all(&dir);
    }
}
