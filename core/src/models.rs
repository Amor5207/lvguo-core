//! 核心层共享数据模型（下载任务、下载设置、能力开关）。

use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::path::PathBuf;

/// 下载任务状态枚举。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum TaskStatus {
    Queued,
    Downloading,
    Paused,
    Completed,
    Failed,
    Canceled,
}

/// 分片下载进度状态，用于断点续传。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ChunkState {
    pub index: usize,
    pub start: u64,
    pub end: u64,
    pub downloaded: u64,
}

/// 单个剧集的离线下载任务。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadTask {
    pub id: String,
    pub series_id: String,
    pub series_title: String,
    #[serde(default)]
    pub cover: String,
    pub vid: String,
    pub episode_index: i32,
    #[serde(default)]
    pub episode_title: String,
    pub definition: String,
    pub total_bytes: u64,
    pub downloaded_bytes: u64,
    pub speed_bytes_per_sec: u64,
    #[serde(default)]
    pub chunks: Vec<ChunkState>,
    pub status: TaskStatus,
    pub save_path: String,
    #[serde(default)]
    pub part_path: String,
    #[serde(default)]
    pub error: String,
    pub created_at: DateTime<Utc>,
    pub updated_at: DateTime<Utc>,
    #[serde(default)]
    pub etag: String,
    #[serde(default)]
    pub encrypted: bool,
    #[serde(default)]
    pub spade_a: String,
}

/// 多线程下载器设置。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadSettings {
    #[serde(default)]
    pub download_dir: String,
    #[serde(default = "default_max_concurrent")]
    pub max_concurrent: usize,
    #[serde(default = "default_threads_per_task")]
    pub threads_per_task: usize,
    #[serde(default)]
    pub speed_limit_kbps: u32,
    #[serde(default = "default_quality")]
    pub preferred_quality: String,
    #[serde(default = "default_retry_count")]
    pub auto_retry_count: usize,
    #[serde(default = "default_true")]
    pub create_series_subdir: bool,
    #[serde(default = "default_true")]
    pub notify_on_complete: bool,
    #[serde(default = "default_true")]
    pub auto_resume_on_start: bool,
    /// 仅 Wi-Fi 下载（仅持久化配置，由宿主感知网络并调用暂停/恢复）。
    #[serde(default)]
    pub wifi_only: bool,
    /// 下载存储配额（MB）；0 表示不限制，最大 1_048_576 MB。
    #[serde(default)]
    pub storage_quota_mb: u64,
}

pub const MAX_STORAGE_QUOTA_MB: u64 = 1_048_576;

fn default_max_concurrent() -> usize {
    2
}
fn default_threads_per_task() -> usize {
    4
}
fn default_quality() -> String {
    "1080p".to_string()
}
fn default_retry_count() -> usize {
    3
}
fn default_true() -> bool {
    true
}

impl DownloadSettings {
    /// 生成基于当前数据目录的默认下载设置。
    pub fn default_for(data_dir: &std::path::Path) -> Self {
        let dl_dir = dirs::download_dir()
            .map(|p| p.join("Lvguo"))
            .unwrap_or_else(|| PathBuf::from(data_dir).join("downloads"));
        Self {
            download_dir: dl_dir.to_string_lossy().to_string(),
            max_concurrent: 2,
            threads_per_task: 4,
            speed_limit_kbps: 0,
            preferred_quality: "1080p".to_string(),
            auto_retry_count: 3,
            create_series_subdir: true,
            notify_on_complete: true,
            auto_resume_on_start: true,
            wifi_only: false,
            storage_quota_mb: 0,
        }
    }

    /// 规范化并发数与线程数，避免资源过载或空路径。
    pub fn normalize(&mut self, data_dir: &std::path::Path) {
        let def = Self::default_for(data_dir);
        if self.download_dir.trim().is_empty() {
            self.download_dir = def.download_dir;
        }
        self.max_concurrent = self.max_concurrent.clamp(1, 4);
        self.threads_per_task = self.threads_per_task.clamp(1, 8);
        if self.preferred_quality.trim().is_empty() {
            self.preferred_quality = def.preferred_quality;
        }
        self.auto_retry_count = self.auto_retry_count.min(10);
        self.storage_quota_mb = self.storage_quota_mb.min(MAX_STORAGE_QUOTA_MB);
    }
}

/// 添加单集下载任务请求参数。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AddDownloadRequest {
    #[serde(default)]
    pub series_id: String,
    #[serde(default)]
    pub series_title: String,
    #[serde(default)]
    pub cover: String,
    pub vid: String,
    #[serde(default = "default_ep_index")]
    pub episode_index: i32,
    #[serde(default)]
    pub episode_title: String,
    #[serde(default, alias = "quality")]
    pub definition: String,
}

fn default_ep_index() -> i32 {
    1
}

/// 下载控制动作参数。
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadActionRequest {
    pub action: String,
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub remove_file: bool,
}

/// 宿主注入给 Web 前端的运行能力开关，决定是否展示 PC 高级功能。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct HostCapabilities {
    /// 是否为桌面客户端宿主。
    #[serde(default)]
    pub desktop: bool,
    /// 是否启用多线程离线下载与本地播放。
    #[serde(default)]
    pub download: bool,
    /// 是否启用原生 GPU 播放器（mpv）。
    #[serde(default)]
    pub native_player: bool,
    /// 是否支持 GPU 超分着色器（CAS / FSR）。
    #[serde(default)]
    pub gpu_shaders: bool,
    /// 是否支持独立桌面播放窗体。
    #[serde(default)]
    pub standalone_player: bool,
    /// 是否由前端绘制无边框自定义标题栏（最小化 / 最大化 / 关闭 / 拖拽）。
    #[serde(default)]
    pub custom_titlebar: bool,
    /// 是否开放单文件核心热更新渠道设置。
    #[serde(default)]
    pub core_update: bool,
    /// 当前前端/宿主发行版本。
    #[serde(default)]
    pub app_version: String,
    /// 当前核心版本。
    #[serde(default)]
    pub core_version: String,
    /// 当前核心目标架构标识。
    #[serde(default)]
    pub target: String,
    /// 宿主形态标识（pc / web / android-tv / android-phone / android-tablet / android-car）。
    #[serde(default)]
    pub host_kind: String,
    /// 设备形态（tv / phone / tablet / car / desktop / web）。
    #[serde(default)]
    pub form_factor: String,
    /// 主要输入方式（remote / pointer / touch / mouse_keyboard）。
    #[serde(default)]
    pub input_mode: String,
    /// 是否支持多窗口（分屏 / 自由窗口）。
    #[serde(default)]
    pub multi_window: bool,
    /// 是否支持画中画。
    #[serde(default)]
    pub picture_in_picture: bool,
    /// 是否低内存设备 / 低内存运行档。
    #[serde(default)]
    pub low_memory: bool,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn host_capabilities_defaults_from_empty_object() {
        let caps: HostCapabilities = serde_json::from_str("{}").unwrap();
        assert!(!caps.desktop);
        assert!(!caps.download);
        assert!(!caps.native_player);
        assert!(!caps.core_update);
        assert!(caps.app_version.is_empty());
        assert!(caps.host_kind.is_empty());
        assert!(caps.form_factor.is_empty());
        assert!(caps.input_mode.is_empty());
        assert!(!caps.multi_window);
        assert!(!caps.picture_in_picture);
        assert!(!caps.low_memory);
        let v = serde_json::to_value(&caps).unwrap();
        assert_eq!(v["hostKind"], "");
        assert_eq!(v["formFactor"], "");
        assert_eq!(v["inputMode"], "");
        assert_eq!(v["multiWindow"], false);
        assert_eq!(v["pictureInPicture"], false);
        assert_eq!(v["lowMemory"], false);
    }

    #[test]
    fn host_capabilities_parses_camel_case_v2_fields() {
        let raw = r#"{
            "desktop": true,
            "download": true,
            "nativePlayer": false,
            "gpuShaders": true,
            "standalonePlayer": true,
            "customTitlebar": true,
            "coreUpdate": true,
            "appVersion": "4.0.0",
            "coreVersion": "1.5.0",
            "target": "windows-x86_64",
            "hostKind": "pc",
            "formFactor": "desktop",
            "inputMode": "mouse_keyboard",
            "multiWindow": true,
            "pictureInPicture": false,
            "lowMemory": true
        }"#;
        let caps: HostCapabilities = serde_json::from_str(raw).unwrap();
        assert_eq!(caps.host_kind, "pc");
        assert_eq!(caps.form_factor, "desktop");
        assert_eq!(caps.input_mode, "mouse_keyboard");
        assert!(caps.multi_window);
        assert!(!caps.picture_in_picture);
        assert!(caps.low_memory);
        assert_eq!(caps.app_version, "4.0.0");
        assert_eq!(caps.target, "windows-x86_64");
    }

    #[test]
    fn download_settings_defaults_and_normalize_new_fields() {
        let dir = std::env::temp_dir();
        let def = DownloadSettings::default_for(&dir);
        assert!(!def.wifi_only);
        assert_eq!(def.storage_quota_mb, 0);

        let parsed: DownloadSettings = serde_json::from_str("{}").unwrap();
        assert!(!parsed.wifi_only);
        assert_eq!(parsed.storage_quota_mb, 0);
        assert_eq!(parsed.max_concurrent, 2);

        let mut s: DownloadSettings =
            serde_json::from_str(r#"{"wifiOnly":true,"storageQuotaMb":99999999}"#).unwrap();
        assert!(s.wifi_only);
        s.normalize(&dir);
        assert!(s.wifi_only);
        assert_eq!(s.storage_quota_mb, MAX_STORAGE_QUOTA_MB);
        let v = serde_json::to_value(&s).unwrap();
        assert_eq!(v["wifiOnly"], true);
        assert_eq!(v["storageQuotaMb"], MAX_STORAGE_QUOTA_MB);

        let mut zero: DownloadSettings =
            serde_json::from_str(r#"{"storageQuotaMb":0}"#).unwrap();
        zero.normalize(&dir);
        assert_eq!(zero.storage_quota_mb, 0);
    }
}
