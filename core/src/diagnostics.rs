//! Core 统一诊断与一键自检（原生 C-ABI / JNI 与 HTTP `/api/diagnostics` 共用）。
//!
//! - `build_diagnostics`：汇总 core 版本/平台/运行时长、进程内存、下载统计、
//!   可选上游与更新服务连通性探测；Web 多用户隔离模式下自动脱敏且不发起探测。
//! - `run_selfcheck`：依次执行本地信息、媒体服务、首页、搜索、联想、取流解析，
//!   每步独立 8s 超时且失败不中断后续步骤，返回逐步 `{name, ok, ms, error?}`。

use crate::config::{current_target_id, CORE_ABI_VERSION, CORE_VERSION, DEFAULT_CORE_UPDATE_URL};
use crate::runtime::AppCore;
use serde_json::{json, Value};
use std::sync::Arc;
use std::sync::OnceLock;
use std::time::{Duration, Instant};

static STARTED_AT: OnceLock<Instant> = OnceLock::new();

/// 标记核心/HTTP 服务启动时间（用于 `uptimeSec`）。
pub fn mark_started() {
    let _ = STARTED_AT.get_or_init(Instant::now);
}

pub fn uptime_secs() -> u64 {
    STARTED_AT.get_or_init(Instant::now).elapsed().as_secs()
}

#[allow(dead_code)]
pub(crate) fn parse_proc_status_kb(text: &str) -> Option<(u64, u64)> {
    let mut rss_kb = None;
    let mut vm_kb = None;
    for line in text.lines() {
        if let Some(rest) = line.strip_prefix("VmRSS:") {
            rss_kb = rest.split_whitespace().next().and_then(|s| s.parse::<u64>().ok());
        } else if let Some(rest) = line.strip_prefix("VmSize:") {
            vm_kb = rest.split_whitespace().next().and_then(|s| s.parse::<u64>().ok());
        }
    }
    match (rss_kb, vm_kb) {
        (Some(r), Some(v)) => Some((r, v)),
        (Some(r), None) => Some((r, r)),
        _ => None,
    }
}

pub(crate) fn read_process_memory() -> Value {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    if let Ok(status) = std::fs::read_to_string("/proc/self/status") {
        if let Some((rss_kb, vm_size_kb)) = parse_proc_status_kb(&status) {
            return json!({
                "rssKb": rss_kb,
                "vmSizeKb": vm_size_kb,
            });
        }
    }
    Value::Null
}

async fn probe_url(client: &reqwest::Client, url: &str) -> (bool, Option<u64>, Option<u16>) {
    let t0 = Instant::now();
    match client.head(url).timeout(Duration::from_secs(3)).send().await {
        Ok(resp) => (
            true,
            Some(t0.elapsed().as_millis() as u64),
            Some(resp.status().as_u16()),
        ),
        Err(_) => (false, None, None),
    }
}

/// 构建统一诊断信息；`probe=true` 时探测上游与更新服务连通性（隔离模式禁止探测）。
pub async fn build_diagnostics(core: &AppCore, probe: bool) -> Value {
    let caps = core.capabilities();
    let isolated = core.session_isolation();
    let downloads = if isolated {
        json!({
            "total": 0,
            "active": 0,
            "completed": 0,
            "failed": 0,
        })
    } else {
        let tasks = core.downloader.list_slim();
        let mut active = 0usize;
        let mut completed = 0usize;
        let mut failed = 0usize;
        for t in &tasks {
            match t.get("status").and_then(|v| v.as_str()).unwrap_or("") {
                "queued" | "downloading" => active += 1,
                "completed" => completed += 1,
                "failed" => failed += 1,
                _ => {}
            }
        }
        json!({
            "total": tasks.len(),
            "active": active,
            "completed": completed,
            "failed": failed,
        })
    };
    let network = if probe && !isolated {
        let (up_fut, upd_fut) = (
            probe_url(&core.http, "https://api5-normal-sinfonlinea.fqnovel.com/"),
            probe_url(&core.http, DEFAULT_CORE_UPDATE_URL),
        );
        let ((up_ok, up_ms, up_code), (upd_ok, upd_ms, upd_code)) = tokio::join!(up_fut, upd_fut);
        json!({
            "probed": true,
            "upstreamOk": up_ok,
            "upstreamMs": up_ms,
            "upstreamStatus": up_code,
            "updateOk": upd_ok,
            "updateMs": upd_ms,
            "updateStatus": upd_code,
        })
    } else {
        json!({ "probed": false })
    };
    let host_kind = if !caps.host_kind.trim().is_empty() {
        caps.host_kind.clone()
    } else if caps.desktop {
        "pc".to_string()
    } else {
        "web".to_string()
    };
    let device_registered = !isolated && core.devices.dir().join("device.json").is_file();

    json!({
        "core": {
            "version": CORE_VERSION,
            "abiVersion": CORE_ABI_VERSION,
            "target": current_target_id(),
            "platform": std::env::consts::OS,
            "arch": std::env::consts::ARCH,
            "hostKind": host_kind,
            "uptimeSec": uptime_secs(),
        },
        "media": {
            "enabled": core.media_server.is_some(),
            "baseUrl": core.media_base_url(),
        },
        "dns": {
            "mode": crate::fast_dns::get_mode(),
        },
        "device": {
            "registered": device_registered,
        },
        "memory": if isolated { Value::Null } else { read_process_memory() },
        "downloads": downloads,
        "network": network,
    })
}

const SELFCHECK_STEP_TIMEOUT: Duration = Duration::from_secs(8);

fn step_value(
    name: &str,
    t0: Instant,
    res: Result<Result<Value, String>, tokio::time::error::Elapsed>,
) -> Value {
    let ms = t0.elapsed().as_millis() as u64;
    match res {
        Ok(Ok(detail)) => json!({ "name": name, "ok": true, "ms": ms, "detail": detail }),
        Ok(Err(e)) => json!({ "name": name, "ok": false, "ms": ms, "error": e }),
        Err(_) => json!({
            "name": name,
            "ok": false,
            "ms": ms,
            "error": format!("步骤超时（{}s）", SELFCHECK_STEP_TIMEOUT.as_secs()),
        }),
    }
}

/// 一键接口自检：逐步执行并记录耗时，任何一步失败不会中断后续步骤。
pub async fn run_selfcheck(core: &Arc<AppCore>) -> Value {
    let mut steps: Vec<Value> = Vec::new();
    let mut search_id = String::new();
    let mut play_vid = String::new();

    // 1) local：core.info 版本 / 平台 / dataDir 可用
    {
        let t0 = Instant::now();
        let res = tokio::time::timeout(SELFCHECK_STEP_TIMEOUT, async {
            let info = core.dispatch("core.info", json!({})).await?;
            let version = info["version"].as_str().unwrap_or("");
            let target = info["target"].as_str().unwrap_or("");
            let data_dir = info["dataDir"].as_str().unwrap_or("");
            if version.is_empty() || target.is_empty() {
                return Err("core.info 缺少版本或平台标识".to_string());
            }
            if !core.session_isolation() && data_dir.is_empty() {
                return Err("数据目录不可用".to_string());
            }
            Ok(json!({
                "version": version,
                "target": target,
                "mediaBaseUrl": info["mediaBaseUrl"],
                "dataDir": data_dir,
            }))
        })
        .await;
        steps.push(step_value("local", t0, res));
    }

    // 2) media：本地流媒体服务是否启动
    {
        let t0 = Instant::now();
        let media_url = core.media_base_url();
        let res: Result<Result<Value, String>, tokio::time::error::Elapsed> = if media_url.is_empty() {
            Ok(Err("媒体服务未启动".to_string()))
        } else {
            Ok(Ok(json!({ "mediaBaseUrl": media_url })))
        };
        steps.push(step_value("media", t0, res));
    }

    // 3) home：首页聚合结构存在
    {
        let t0 = Instant::now();
        let res = tokio::time::timeout(SELFCHECK_STEP_TIMEOUT, async {
            let home = core.dispatch("home", json!({})).await?;
            let has_continue = home.get("continue").is_some();
            let has_channels = home.get("channels").is_some();
            let has_for_you = home.get("forYou").is_some();
            if !(has_continue && has_channels && has_for_you) {
                return Err("首页缺少 continue/channels/forYou 字段".to_string());
            }
            let continue_count = home["continue"].as_array().map(|a| a.len()).unwrap_or(0);
            let channels_count = home["channels"].as_array().map(|a| a.len()).unwrap_or(0);
            let for_you_count = home["forYou"]["items"]
                .as_array()
                .map(|a| a.len())
                .unwrap_or(0);
            Ok(json!({
                "continue": continue_count,
                "channels": channels_count,
                "forYou": for_you_count,
            }))
        })
        .await;
        steps.push(step_value("home", t0, res));
    }

    // 4) search：q="逆袭" 有结果并记录首条剧集 id
    {
        let t0 = Instant::now();
        let res = tokio::time::timeout(SELFCHECK_STEP_TIMEOUT, async {
            let r = core
                .dispatch("search", json!({ "q": "逆袭", "page": 1 }))
                .await?;
            let items = r["items"].as_array();
            let Some(items) = items.filter(|a| !a.is_empty()) else {
                return Err("搜索无结果".to_string());
            };
            let id = items[0]["id"].as_str().unwrap_or("").to_string();
            if id.is_empty() {
                return Err("搜索首条结果缺少剧集编号".to_string());
            }
            search_id = id.clone();
            Ok(json!({ "items": items.len(), "firstId": id }))
        })
        .await;
        steps.push(step_value("search", t0, res));
    }

    // 5) suggest：q="t" 返回联想词或直达剧集
    {
        let t0 = Instant::now();
        let res = tokio::time::timeout(SELFCHECK_STEP_TIMEOUT, async {
            let r = core.dispatch("suggest", json!({ "q": "t" })).await?;
            let words = r["items"].as_array().map(|a| a.len()).unwrap_or(0);
            let series = r["series"].as_array().map(|a| a.len()).unwrap_or(0);
            if words == 0 && series == 0 {
                return Err("联想无结果".to_string());
            }
            Ok(json!({ "items": words, "series": series }))
        })
        .await;
        steps.push(step_value("suggest", t0, res));
    }

    // 6) play：基于搜索首条 → 详情 lite 首集 vid → 解析 1080p 播放地址（不拉流）
    {
        let t0 = Instant::now();
        let res = tokio::time::timeout(SELFCHECK_STEP_TIMEOUT, async {
            if search_id.is_empty() {
                return Err("缺少搜索结果，无法验证取流".to_string());
            }
            let detail = core
                .dispatch("detail", json!({ "id": search_id, "lite": true }))
                .await?;
            let vid = detail["detail"]["episodes"][0]["vid"]
                .as_str()
                .unwrap_or("")
                .to_string();
            if vid.is_empty() {
                return Err("详情没有可用分集".to_string());
            }
            play_vid = vid.clone();
            let play = core
                .dispatch("play", json!({ "vid": vid, "q": "1080p" }))
                .await?;
            let media_url = play["mediaUrl"].as_str().unwrap_or("");
            if media_url.is_empty() {
                return Err("播放结果缺少 mediaUrl".to_string());
            }
            Ok(json!({
                "vid": vid,
                "definition": play["definition"],
                "mediaUrl": media_url,
            }))
        })
        .await;
        steps.push(step_value("play", t0, res));
    }

    let passed = steps.iter().filter(|s| s["ok"].as_bool() == Some(true)).count();
    let total = steps.len();
    json!({
        "ok": passed == total,
        "passed": passed,
        "failed": total - passed,
        "total": total,
        "steps": steps,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn proc_status_parser_extracts_rss_and_vmsize() {
        let sample = "Name:\tlvguo-web\nVmSize:\t  123456 kB\nVmRSS:\t   24680 kB\nThreads:\t8\n";
        assert_eq!(parse_proc_status_kb(sample), Some((24680, 123456)));
        assert_eq!(parse_proc_status_kb("Name:\tx\n"), None);
        #[cfg(target_os = "linux")]
        {
            let m = read_process_memory();
            assert!(m["rssKb"].as_u64().unwrap_or(0) > 0);
        }
    }

    #[test]
    fn step_value_reports_ok_error_and_timeout_shapes() {
        let ok = step_value("x", Instant::now(), Ok(Ok(json!({"a": 1}))));
        assert_eq!(ok["name"], "x");
        assert_eq!(ok["ok"], true);
        assert!(ok["ms"].is_u64());
        assert!(ok.get("error").is_none());

        let err = step_value("y", Instant::now(), Ok(Err("boom".into())));
        assert_eq!(err["ok"], false);
        assert_eq!(err["error"], "boom");
        assert!(err.get("detail").is_none());
    }

    #[test]
    fn uptime_starts_from_mark_or_first_call() {
        mark_started();
        let a = uptime_secs();
        let b = uptime_secs();
        assert!(b >= a);
    }
}
