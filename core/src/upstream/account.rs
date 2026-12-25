use crate::sign::passport::{protocol_random, sign_passport_request_version};
use crate::sign::{encode_params, md5_bytes, rand_f64, set_param, sign_v3, Params};
use crate::upstream::device::{
    do_request, img_url, is_digits, jnum, jstr, now_ms, nz, DeviceStore, HttpResp, UserJar,
    APP_HOST,
};
use chrono::{Datelike, FixedOffset, TimeZone, Timelike};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

pub const SUBSCRIBE_HOST: &str = "https://reading.snssdk.com";

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Profile {
    pub uid: String,
    pub name: String,
    pub avatar: String,
    pub cover: String,
    pub signature: String,
    pub vip: bool,
    pub watch_ms: i64,
    pub active_days: i32,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Entry {
    pub series_id: String,
    pub title: String,
    pub cover: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub vid: String,
    pub episode_index: i32,
    pub episode_count: i32,
    pub position_ms: i32,
    pub time: i64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Reservation {
    pub series_id: String,
    pub title: String,
    pub cover: String,
    pub online: bool,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub desc: String,
    pub episode_count: i32,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub publish_text: String,
    #[serde(default)]
    pub time: i64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LocalProgressRow {
    pub series_id: String,
    pub vid: String,
    pub index: i32,
    pub pos: i32,
    pub title: String,
    pub cover: String,
    pub episode_count: i32,
    pub ts: i64,
    #[serde(default)]
    pub dirty: bool,
    #[serde(default)]
    pub deleted: bool,
}

/// 本地加密库（`library.json`）持久化结构。
///
/// 兼容旧版顶层 `seriesId -> LocalProgressRow` 纯映射格式：
/// 读取时若发现 `history/favorites/reservations` 字段则按新结构解析，否则按旧结构迁移到 `history`。
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct LocalLibrary {
    #[serde(default)]
    version: u32,
    #[serde(default)]
    history: HashMap<String, LocalProgressRow>,
    #[serde(default)]
    favorites: Vec<Entry>,
    #[serde(default)]
    reservations: Vec<Reservation>,
}

fn parse_library_bytes(bytes: &[u8]) -> (LocalLibrary, bool) {
    let mut is_new = false;
    let mut lib = LocalLibrary::default();
    if let Ok(v) = serde_json::from_slice::<serde_json::Value>(bytes) {
        if let Some(obj) = v.as_object() {
            if obj.contains_key("history")
                || obj.contains_key("favorites")
                || obj.contains_key("reservations")
            {
                if let Ok(mut parsed) = serde_json::from_value::<LocalLibrary>(v.clone()) {
                    if parsed.version == 0 {
                        parsed.version = 2;
                    }
                    lib = parsed;
                    is_new = true;
                }
            }
        }
        if !is_new {
            if let Ok(rows) = serde_json::from_value::<HashMap<String, LocalProgressRow>>(v) {
                lib = LocalLibrary {
                    version: 2,
                    history: rows,
                    favorites: Vec::new(),
                    reservations: Vec::new(),
                };
            }
        }
    }
    (lib, is_new)
}

pub struct Account {
    pub http: Client,
    pub devices: Arc<DeviceStore>,
    pub user: Arc<UserJar>,
    lib_path: PathBuf,
    lib: Mutex<LocalLibrary>,
}

fn norm_ms(t: i64) -> i64 {
    if t > 0 && t < 100_000_000_000 {
        t * 1000
    } else {
        t
    }
}

impl Account {
    /// 创建账号通道，并从本地加载离线观看记录缓存。
    pub fn new(
        data_dir: &Path,
        http: Client,
        devices: Arc<DeviceStore>,
        user: Arc<UserJar>,
    ) -> Arc<Self> {
        let lib_path = data_dir.join("library.json");
        // 历史/进度/收藏/预约本地库加密落盘；旧明文与旧映射格式读取后下次写入自动迁移。
        let lib = crate::secret::read(&lib_path)
            .map(|b| parse_library_bytes(&b).0)
            .unwrap_or_default();
        Arc::new(Self {
            http,
            devices,
            user,
            lib_path,
            lib: Mutex::new(lib),
        })
    }

    pub async fn params(&self) -> Result<Params, String> {
        let dev = self.devices.get().await?;
        let profile = self.devices.profile();
        let mut p = vec![
            ("aid".into(), "8662".into()),
            ("app_name".into(), "novelread".into()),
            ("device_platform".into(), "android".into()),
            ("device_type".into(), profile.device_type.clone()),
            ("device_brand".into(), profile.device_brand.clone()),
            ("device_manufacturer".into(), profile.device_manufacturer.clone()),
            ("channel".into(), profile.channel.clone()),
            ("version_code".into(), profile.version_code.clone()),
            ("version_name".into(), profile.version_name.clone()),
            ("manifest_version_code".into(), profile.version_code.clone()),
            ("update_version_code".into(), profile.version_code.clone()),
            ("pv_player".into(), profile.version_code.clone()),
            ("os".into(), "android".into()),
            ("os_version".into(), profile.os_version.clone()),
            ("os_api".into(), profile.os_api.clone()),
            ("ac".into(), "wifi".into()),
            ("language".into(), "zh".into()),
            ("resolution".into(), profile.resolution.clone()),
            ("dpi".into(), profile.dpi.clone()),
            ("rom_version".into(), profile.rom_version.clone()),
            ("host_abi".into(), "arm64-v8a".into()),
            ("ssmix".into(), "a".into()),
            ("dragon_device_type".into(), "phone".into()),
            ("compliance_status".into(), "0".into()),
            ("need_personal_recommend".into(), "1".into()),
            ("player_so_load".into(), "1".into()),
            ("is_android_pad_screen".into(), "0".into()),
            ("device_id".into(), dev.id),
            ("iid".into(), dev.iid),
        ];
        if !dev.cdid.is_empty() {
            p.push(("cdid".into(), dev.cdid));
        }
        if !dev.openudid.is_empty() {
            p.push(("openudid".into(), dev.openudid));
        }
        if !dev.clientudid.is_empty() {
            p.push(("clientudid".into(), dev.clientudid));
        }
        Ok(p)
    }

    fn headers(&self) -> Vec<(String, String)> {
        vec![
            ("User-Agent".into(), self.devices.profile().ua.clone()),
            ("Accept".into(), "application/json; charset=utf-8".into()),
            ("Cookie".into(), self.user.cookie_string()),
        ]
    }

    fn parse(&self, r: &HttpResp) -> Result<serde_json::Value, String> {
        self.user.absorb(&r.cookies);
        let m = r
            .json()
            .map_err(|_| "服务器没有返回数据，请稍后重试".to_string())?;
        let mut code = jnum(&m["code"]) as i64;
        if code == 0 {
            code = jnum(&m["Code"]) as i64;
        }
        let in_obj = &m["data"];
        let mut name = jstr(&in_obj["name"]);
        if name.is_empty() {
            name = jstr(&in_obj["error_name"]);
        }
        if jstr(&m["message"]).contains("session_expired")
            || name.contains("session_expired")
            || code == 100004
        {
            return Err("SESSION_EXPIRED:登录已失效，请重新登录".into());
        }
        Ok(m)
    }

    pub async fn get(&self, path: &str, extra: &[(String, String)]) -> Result<serde_json::Value, String> {
        let mut q = self.params().await?;
        for (k, v) in extra {
            set_param(&mut q, k, v);
        }
        let u = format!("{APP_HOST}{path}?{}", encode_params(&q));
        let r = do_request(&self.http, "GET", &u, &self.headers(), None).await?;
        self.parse(&r)
    }

    pub async fn post(
        &self,
        path: &str,
        body: &serde_json::Value,
    ) -> Result<serde_json::Value, String> {
        let q = self.params().await?;
        let raw = serde_json::to_vec(body).map_err(|e| e.to_string())?;
        let mut h = self.headers();
        h.push(("x-ss-stub".into(), hex::encode_upper(md5_bytes(&raw))));
        h.push(("Content-Type".into(), "application/json; charset=UTF-8".into()));
        let u = format!("{APP_HOST}{path}?{}", encode_params(&q));
        let r = do_request(&self.http, "POST", &u, &h, Some(&raw)).await?;
        self.parse(&r)
    }

    pub async fn signed(
        &self,
        host: &str,
        path: &str,
        extra: &[(String, String)],
        body: Option<&serde_json::Value>,
    ) -> Result<serde_json::Value, String> {
        let mut q = self.params().await?;
        for (k, v) in extra {
            set_param(&mut q, k, v);
        }
        let raw = match body {
            Some(b) => Some(serde_json::to_vec(b).map_err(|e| e.to_string())?),
            None => None,
        };
        let dev = self.devices.get().await?;
        let profile = self.devices.profile();
        let version = q
            .iter()
            .find(|(k, _)| k == "version_name")
            .map(|(_, v)| v.as_str())
            .unwrap_or(&profile.version_name)
            .to_string();

        let base_url = format!("{host}{path}");
        let mut rng = rand_f64;
        let mut s = sign_v3(
            &base_url,
            &q,
            raw.as_deref(),
            &dev.id,
            &version,
            now_ms(),
            &mut rng,
        )?;

        for (k, v) in &mut s.headers {
            if k.eq_ignore_ascii_case("User-Agent") {
                *v = profile.ua.clone();
            }
        }
        let ck = self.user.cookie_string();
        if !ck.is_empty() {
            s.headers.push(("Cookie".into(), ck));
        }
        s.headers.push(("X-Xs-From-Web".into(), "0".into()));
        let method = if raw.is_some() { "POST" } else { "GET" };
        let r = do_request(&self.http, method, &s.url, &s.headers, raw.as_deref()).await?;
        self.parse(&r)
    }

    pub async fn profile(&self) -> Result<Profile, String> {
        let m = self.get("/reading/user/info/v1/", &[]).await?;
        let d = &m["data"];
        let uid = jstr(&d["biz_user_id"]);
        if !d.is_object() || uid.trim().is_empty() {
            return Err("SESSION_EXPIRED:登录已失效，请重新登录".into());
        }
        let avatar = img_url(&nz(jstr(&d["expand_avatar_url"]), jstr(&d["avatar_url"])));
        let cover = img_url(&jstr(&d["profile_cover_url"]));
        Ok(Profile {
            uid,
            name: jstr(&d["user_name"]),
            avatar,
            cover,
            signature: jstr(&d["description"]),
            vip: jstr(&d["vip_info"]["is_vip"]) == "1",
            watch_ms: jnum(&d["video_consume_duration"]) as i64,
            active_days: jnum(&d["active_day"]) as i32,
        })
    }

    pub async fn heartbeat(&self) -> Result<(), String> {
        let q = self.params().await?;
        let mut h = self.headers();
        h.push(("Content-Type".into(), "application/x-www-form-urlencoded".into()));
        let u = format!("{APP_HOST}/passport/token/beat/v2/?{}", encode_params(&q));
        let r = do_request(&self.http, "POST", &u, &h, Some(b"scene=normal")).await?;
        let _ = self.parse(&r)?;
        Ok(())
    }

    pub async fn logout_remote(&self) {
        if let Ok(q) = self.params().await {
            let body = b"{}";
            let mut h = self.headers();
            h.push(("Content-Type".into(), "application/json; charset=UTF-8".into()));
            h.push(("x-ss-stub".into(), hex::encode_upper(md5_bytes(body))));
            let u = format!("{APP_HOST}/passport/user/logout/?{}", encode_params(&q));
            let _ = do_request(&self.http, "POST", &u, &h, Some(body)).await;
        }
    }

    pub async fn history(&self, limit: usize) -> Result<Vec<Entry>, String> {
        let mut out = Vec::new();
        let mut offset = 0i64;
        while out.len() < limit {
            let m = self
                .get(
                    "/reading/bookapi/read_history/list/v1/",
                    &[
                        ("book_type".into(), "2".into()),
                        ("limit".into(), "500".into()),
                        ("last_min_read_timestamp_ms".into(), "0".into()),
                        ("offset".into(), offset.to_string()),
                        ("full_field".into(), "false".into()),
                        ("is_first_load".into(), "false".into()),
                        ("query_soft_deleted".into(), "false".into()),
                    ],
                )
                .await?;
            check_ok(&m, "读取观看历史")?;
            let blk = &m["data"];
            if !blk.is_object() || blk.get("has_more").is_none() {
                return Err("观看历史分页状态不完整，请重试".into());
            }
            if let Some(rows) = blk["data_list"].as_array() {
                for row in rows {
                    if row["is_delete"].as_bool() == Some(true) {
                        continue;
                    }
                    let mut sid = jstr(&row["book_id_str"]);
                    if sid.is_empty() || sid == "null" {
                        sid = jstr(&row["book_id"]);
                    }
                    if !is_digits(&sid) {
                        continue;
                    }
                    let ep_idx = (jnum(&row["vid_index"]) as i32 - 1).max(0);
                    let vid_n = jnum(&row["vid"]) as i64;
                    let vid = if vid_n > 0 { jstr(&row["vid"]) } else { String::new() };
                    out.push(Entry {
                        series_id: sid,
                        title: jstr(&row["book_name"]),
                        cover: img_url(&jstr(&row["thumb_url"])),
                        vid,
                        episode_index: ep_idx,
                        episode_count: jnum(&row["episode_cnt"]) as i32,
                        position_ms: jnum(&row["current_play_position"]) as i32,
                        time: norm_ms(jnum(&row["read_timestamp_ms"]) as i64),
                    });
                }
            }
            let more = blk["has_more"].as_bool() == Some(true);
            let next = jnum(&blk["next_offset"]) as i64;
            if !more {
                break;
            }
            if next <= offset {
                return Err("观看历史分页不完整，请重试".into());
            }
            offset = next;
        }
        out.sort_by_key(|a| std::cmp::Reverse(norm_ms(a.time)));
        out.truncate(limit);
        Ok(out)
    }

    pub async fn apply_progress(&self, list: &mut [Entry]) {
        let mut ids: Vec<i64> = Vec::new();
        let mut seen = HashSet::new();
        for e in list.iter() {
            if is_digits(&e.series_id) && seen.insert(e.series_id.clone()) {
                if let Ok(n) = e.series_id.parse::<i64>() {
                    ids.push(n);
                }
            }
        }
        for chunk in ids.chunks(50) {
            let body = serde_json::json!({ "book_ids": { "2": chunk } });
            let Ok(m) = self.post("/reading/bookapi/read_progress/get/v1/", &body).await else {
                return;
            };
            if check_ok(&m, "读取播放进度").is_err() {
                return;
            }
            let mut by: HashMap<String, &serde_json::Value> = HashMap::new();
            if let Some(arr) = m["video_data"].as_array() {
                for row in arr {
                    let sid = jstr(&row["series_id"]);
                    if !sid.is_empty() {
                        by.insert(sid, row);
                    }
                }
            }
            for item in list.iter_mut() {
                let Some(&row) = by.get(&item.series_id) else {
                    continue;
                };
                let idx = (jnum(&row["vid_index"]) as i32 - 1).max(0);
                let watched_at = norm_ms(jnum(&row["last_watch_time"]) as i64);
                let cur_time = norm_ms(item.time);
                if watched_at > 0 && cur_time > 0 && watched_at + 999 < cur_time {
                    continue;
                }
                if watched_at > cur_time {
                    item.time = watched_at;
                }
                item.episode_index = idx;
                item.position_ms = jnum(&row["current_play_time"]) as i32;
                let cnt = jnum(&row["episode_count"]) as i32;
                if cnt > 0 {
                    item.episode_count = cnt;
                }
                let v = jstr(&row["vid"]);
                if !v.is_empty() && v != "0" {
                    item.vid = v;
                }
            }
        }
    }

    pub async fn cloud_history(&self, limit: usize) -> Result<Vec<Entry>, String> {
        // 先将本地待上传进度与待删除记录刷到云端，确保各端读取一致
        self.flush_dirty_progress().await;
        let mut h = self.history(limit).await?;
        self.apply_progress(&mut h).await;
        h.sort_by_key(|a| std::cmp::Reverse(norm_ms(a.time)));
        // Reload disk state so writes from standalone player processes are visible.
        let local: Vec<LocalProgressRow> = {
            let mut g = self.lib.lock().unwrap();
            self.reload_lib_locked(&mut g);
            g.history.values().cloned().collect()
        };
        let mut by_id: HashMap<String, Entry> = h
            .into_iter()
            .map(|e| (e.series_id.clone(), e))
            .collect();
        for lr in local {
            if lr.deleted {
                if let Some(cur) = by_id.get(&lr.series_id) {
                    if norm_ms(lr.ts) >= norm_ms(cur.time) {
                        by_id.remove(&lr.series_id);
                    }
                }
                continue;
            }
            let replace = match by_id.get(&lr.series_id) {
                None => true,
                Some(cur) => norm_ms(lr.ts) >= norm_ms(cur.time),
            };
            if replace {
                let prev = by_id.get(&lr.series_id).cloned().unwrap_or_default();
                by_id.insert(
                    lr.series_id.clone(),
                    Entry {
                        series_id: lr.series_id,
                        title: nz(lr.title, prev.title),
                        cover: img_url(&nz(lr.cover, prev.cover)),
                        vid: lr.vid,
                        episode_index: lr.index,
                        episode_count: if lr.episode_count > 0 {
                            lr.episode_count
                        } else {
                            prev.episode_count
                        },
                        position_ms: lr.pos,
                        time: norm_ms(lr.ts),
                    },
                );
            }
        }
        let mut out: Vec<Entry> = by_id.into_values().collect();
        out.sort_by_key(|a| std::cmp::Reverse(norm_ms(a.time)));
        out.truncate(limit);
        Ok(out)
    }

    pub fn local_history(&self, limit: usize) -> Vec<Entry> {
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        let mut list: Vec<Entry> = g
            .history
            .values()
            .filter(|r| !r.deleted)
            .map(|r| Entry {
                series_id: r.series_id.clone(),
                title: r.title.clone(),
                cover: img_url(&r.cover),
                vid: r.vid.clone(),
                episode_index: r.index,
                episode_count: r.episode_count,
                position_ms: r.pos,
                time: norm_ms(r.ts),
            })
            .collect();
        list.sort_by_key(|a| std::cmp::Reverse(norm_ms(a.time)));
        list.truncate(limit);
        list
    }

    pub fn save_local_progress(&self, row: LocalProgressRow) {
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        g.history.insert(row.series_id.clone(), row);
        self.save_lib_locked(&g);
    }

    pub fn forget_local_history(&self, series_id: &str) -> i64 {
        let now = now_ms();
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        if let Some(r) = g.history.get_mut(series_id) {
            r.deleted = true;
            r.dirty = true;
            r.ts = now;
        } else {
            g.history.insert(
                series_id.to_string(),
                LocalProgressRow {
                    series_id: series_id.to_string(),
                    ts: now,
                    dirty: true,
                    deleted: true,
                    ..Default::default()
                },
            );
        }
        self.save_lib_locked(&g);
        now
    }

    fn reload_lib_locked(&self, lib: &mut LocalLibrary) {
        let Some(bytes) = crate::secret::read(&self.lib_path) else {
            return;
        };
        let (disk, is_new) = parse_library_bytes(&bytes);
        for (k, row) in disk.history {
            let take = match lib.history.get(&k) {
                None => true,
                Some(cur) => {
                    norm_ms(row.ts) > norm_ms(cur.ts)
                        || (norm_ms(row.ts) == norm_ms(cur.ts) && row.deleted && !cur.deleted)
                }
            };
            if take {
                lib.history.insert(k, row);
            }
        }
        if is_new {
            lib.version = disk.version.max(2);
            lib.favorites = disk.favorites;
            lib.reservations = disk.reservations;
        }
    }

    pub fn clear_local_library(&self) {
        let mut g = self.lib.lock().unwrap();
        g.history.clear();
        g.favorites.clear();
        g.reservations.clear();
        let _ = std::fs::remove_file(&self.lib_path);
    }

    fn save_lib_locked(&self, lib: &LocalLibrary) {
        let mut to_save = lib.clone();
        to_save.version = 2;
        if let Ok(json) = serde_json::to_vec(&to_save) {
            let _ = crate::secret::write(&self.lib_path, &json);
        }
    }

    // ---------------- 游客本地收藏 / 预约（复用加密 library.json） ----------------

    /// 读取本地收藏（游客或登录后尚未上传成功的待同步记录）。
    pub fn local_favorites(&self) -> Vec<Entry> {
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        let mut list = g.favorites.clone();
        list.sort_by_key(|a| std::cmp::Reverse(a.time));
        list
    }

    pub fn set_local_favorite(
        &self,
        series_id: &str,
        add: bool,
        title: &str,
        cover: &str,
    ) -> Result<(), String> {
        if !is_digits(series_id) {
            return Err("剧集编号无效".into());
        }
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        if add {
            let now = now_ms();
            if let Some(cur) = g.favorites.iter_mut().find(|f| f.series_id == series_id) {
                if !title.trim().is_empty() {
                    cur.title = title.trim().to_string();
                }
                if !cover.trim().is_empty() {
                    cur.cover = cover.trim().to_string();
                }
                cur.time = now;
            } else {
                g.favorites.push(Entry {
                    series_id: series_id.to_string(),
                    title: title.trim().to_string(),
                    cover: cover.trim().to_string(),
                    vid: String::new(),
                    episode_index: 0,
                    episode_count: 0,
                    position_ms: 0,
                    time: now,
                });
            }
        } else {
            g.favorites.retain(|f| f.series_id != series_id);
        }
        self.save_lib_locked(&g);
        Ok(())
    }

    pub fn remove_local_favorite(&self, series_id: &str) {
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        let before = g.favorites.len();
        g.favorites.retain(|f| f.series_id != series_id);
        if g.favorites.len() != before {
            self.save_lib_locked(&g);
        }
    }

    /// 读取本地预约；`online` 为 `None` 时不过滤在线/待上线。
    pub fn local_reservations(&self, online: Option<bool>) -> Vec<Reservation> {
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        let mut list: Vec<Reservation> = g
            .reservations
            .iter()
            .filter(|r| online.map(|on| r.online == on).unwrap_or(true))
            .cloned()
            .collect();
        list.sort_by_key(|r| std::cmp::Reverse(r.time));
        list
    }

    pub fn set_local_reservation(&self, rv: Reservation, add: bool) -> Result<(), String> {
        if !is_digits(&rv.series_id) {
            return Err("剧集编号无效".into());
        }
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        if add {
            let mut rv = rv;
            if rv.time <= 0 {
                rv.time = now_ms();
            }
            if let Some(cur) = g
                .reservations
                .iter_mut()
                .find(|r| r.series_id == rv.series_id)
            {
                *cur = rv;
            } else {
                g.reservations.push(rv);
            }
        } else {
            g.reservations.retain(|r| r.series_id != rv.series_id);
        }
        self.save_lib_locked(&g);
        Ok(())
    }

    pub fn remove_local_reservation(&self, series_id: &str) {
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        let before = g.reservations.len();
        g.reservations.retain(|r| r.series_id != series_id);
        if g.reservations.len() != before {
            self.save_lib_locked(&g);
        }
    }

    /// 用户从游客态登录时，把游客本地收藏/预约迁移到目标账号的本地待上传队列。
    /// 先写入目标库再清空游客库；不会触发任何网络请求。
    pub fn import_local_extras_from(&self, src: &Account) {
        if std::ptr::eq(self, src) {
            return;
        }
        let (favs, reservations) = {
            let mut slib = src.lib.lock().unwrap();
            src.reload_lib_locked(&mut slib);
            let favs = std::mem::take(&mut slib.favorites);
            let reservations = std::mem::take(&mut slib.reservations);
            if !favs.is_empty() || !reservations.is_empty() {
                src.save_lib_locked(&slib);
            }
            (favs, reservations)
        };
        if favs.is_empty() && reservations.is_empty() {
            return;
        }
        let mut lib = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut lib);
        for f in favs {
            if let Some(cur) = lib.favorites.iter_mut().find(|x| x.series_id == f.series_id) {
                if cur.title.is_empty() && !f.title.is_empty() {
                    cur.title = f.title;
                }
                if cur.cover.is_empty() && !f.cover.is_empty() {
                    cur.cover = f.cover;
                }
                cur.time = cur.time.max(f.time);
            } else {
                lib.favorites.push(f);
            }
        }
        for r in reservations {
            if let Some(cur) = lib.reservations.iter_mut().find(|x| x.series_id == r.series_id) {
                *cur = r;
            } else {
                lib.reservations.push(r);
            }
        }
        self.save_lib_locked(&lib);
    }

    /// 登录态下把本地待同步收藏/预约尝试合并上传云端；失败的保留在本地待后续重试。
    pub async fn upload_pending_local_extras(&self) {
        if !self.user.logged_in() {
            return;
        }
        let favs = self.local_favorites();
        for f in favs {
            let uploaded = matches!(
                tokio::time::timeout(
                    std::time::Duration::from_secs(8),
                    self.set_favorite(&f.series_id, true)
                )
                .await,
                Ok(Ok(()))
            );
            if uploaded {
                self.remove_local_favorite(&f.series_id);
            }
        }
        let reservations = self.local_reservations(None);
        for r in reservations {
            let uploaded = matches!(
                tokio::time::timeout(
                    std::time::Duration::from_secs(8),
                    self.set_reservation(&r.series_id, true)
                )
                .await,
                Ok(Ok(()))
            );
            if uploaded {
                self.remove_local_reservation(&r.series_id);
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn report_progress(
        &self,
        series_id: &str,
        vid: &str,
        index: i32,
        pos: i32,
        title: &str,
        cover: &str,
        episode_count: i32,
        upload_now: bool,
    ) -> Result<(), String> {
        if !is_digits(series_id) || !is_digits(vid) {
            return Err("参数无效".into());
        }
        let ts = now_ms();
        let row = LocalProgressRow {
            series_id: series_id.to_string(),
            vid: vid.to_string(),
            index: index.max(0),
            pos: pos.max(0),
            title: title.to_string(),
            cover: cover.to_string(),
            episode_count: episode_count.max(0),
            ts,
            dirty: true,
            deleted: false,
        };
        self.save_local_progress(row.clone());
        if upload_now && self.user.logged_in() {
            self.upload_progress_rows(std::slice::from_ref(&row)).await?;
            let mut g = self.lib.lock().unwrap();
            self.reload_lib_locked(&mut g);
            if let Some(cur) = g.history.get_mut(&row.series_id) {
                if cur.ts == row.ts {
                    cur.dirty = false;
                }
            }
            self.save_lib_locked(&g);
        }
        Ok(())
    }

    pub async fn flush_dirty_progress(&self) {
        if !self.user.logged_in() {
            return;
        }
        let (dirty_watch, dirty_del): (Vec<LocalProgressRow>, Vec<LocalProgressRow>) = {
            let mut g = self.lib.lock().unwrap();
            self.reload_lib_locked(&mut g);
            let mut w = Vec::new();
            let mut d = Vec::new();
            for r in g.history.values() {
                if !r.dirty {
                    continue;
                }
                if r.deleted {
                    d.push(r.clone());
                } else {
                    w.push(r.clone());
                }
            }
            (w, d)
        };
        if !dirty_watch.is_empty() && self.upload_progress_rows(&dirty_watch).await.is_ok() {
            self.clear_dirty_flags(&dirty_watch);
        }
        if !dirty_del.is_empty() && self.delete_history_rows(&dirty_del).await.is_ok() {
            self.clear_dirty_flags(&dirty_del);
        }
    }

    fn clear_dirty_flags(&self, rows: &[LocalProgressRow]) {
        let mut g = self.lib.lock().unwrap();
        self.reload_lib_locked(&mut g);
        for r in rows {
            if let Some(cur) = g.history.get_mut(&r.series_id) {
                if cur.ts == r.ts {
                    cur.dirty = false;
                }
            }
        }
        self.save_lib_locked(&g);
    }

    async fn upload_progress_rows(&self, rows: &[LocalProgressRow]) -> Result<(), String> {
        let mut books = Vec::new();
        let mut hist_list = Vec::new();
        for r in rows {
            if !is_digits(&r.series_id) || !is_digits(&r.vid) {
                continue;
            }
            let ep_num = r.index.max(0) + 1;
            books.push(serde_json::json!({
                "book_id": r.series_id, "book_type": 2, "item_id": r.vid, "read_timestamp_ms": r.ts, "current_play_time": r.pos.max(0),
                "player_cumulative_total_duration": 0, "vid_index": ep_num, "channel_id": 0, "cur_channel_id": 0,
                "page_index": 0, "page_progress_rate": 0.0, "paragraph_offset": 0, "progress_type": 0, "tone_id": 0,
                "check_timestamp": false, "is_listen_mode": false, "is_local_book": false, "listen_and_read": false,
            }));
            if let (Ok(sid), Ok(v)) = (r.series_id.parse::<i64>(), r.vid.parse::<i64>()) {
                hist_list.push(serde_json::json!({
                    "book_id": sid, "book_type": 2, "is_delete": false, "read_timestamp_ms": r.ts,
                    "update_timestamp_ms": r.ts, "recent_reads": 0, "tone_id": 0, "current_play_position": r.pos.max(0),
                    "player_accumulate_total_time": r.pos.max(0), "vid_index": ep_num, "vid": v, "episode_cnt": 0, "duration": 0,
                    "series_play_cnt": 0, "retain_video_play_time": 0, "digged_count": 0, "user_digg": false, "is_listen_mode": false,
                    "is_multi_season": 0, "season_index": 0, "chapter_index": 0, "is_interactive_game": false,
                    "origin_novel_book_id": 0, "meet_guide_comment_tag": false, "user_playlet_comment_flag": false, "use_soft_delete": false
                }));
            }
        }
        if !books.is_empty() {
            let m = self
                .post("/reading/bookapi/read_progress/upload/v1/", &serde_json::json!({ "books": books }))
                .await?;
            check_ok(&m, "同步播放进度")?;
        }
        if !hist_list.is_empty() {
            let m = self
                .account_post(
                    "/reading/bookapi/read_history/update/v1/",
                    &serde_json::json!({ "update_datas": hist_list }),
                )
                .await?;
            check_ok(&m, "上报观看历史")?;
            if m["data"]["update_fail_datas"].as_array().is_some_and(|a| !a.is_empty()) {
                return Err("观看历史被服务端拒绝".into());
            }
        }
        Ok(())
    }

    async fn delete_history_rows(&self, rows: &[LocalProgressRow]) -> Result<(), String> {
        let mut del_list = Vec::new();
        for r in rows {
            if let Ok(sid) = r.series_id.parse::<i64>() {
                let ts = if r.ts > 0 { r.ts } else { now_ms() };
                del_list.push(serde_json::json!({
                    "book_id": sid,
                    "book_type": 2,
                    "is_delete": true,
                    "use_soft_delete": false,
                    "update_timestamp_ms": ts,
                    "read_timestamp_ms": ts
                }));
            }
        }
        if del_list.is_empty() {
            return Ok(());
        }
        let m = self
            .account_post(
                "/reading/bookapi/read_history/update/v1/",
                &serde_json::json!({ "update_datas": del_list }),
            )
            .await?;
        check_ok(&m, "删除观看历史")?;
        if m["data"]["update_fail_datas"].as_array().is_some_and(|a| !a.is_empty()) {
            return Err("远端删除观看历史失败".into());
        }
        Ok(())
    }

    async fn account_post(
        &self,
        path: &str,
        body: &serde_json::Value,
    ) -> Result<serde_json::Value, String> {
        let dev = self.devices.get().await?;
        let profile = self.devices.profile();
        let raw = serde_json::to_vec(body).map_err(|e| e.to_string())?;
        let mut q = vec![
            ("ac".into(), "wifi".into()),
            ("aid".into(), "8662".into()),
            ("app_name".into(), "novelread".into()),
            ("channel".into(), profile.channel.clone()),
            ("device_brand".into(), profile.device_brand.clone()),
            ("device_id".into(), dev.id.clone()),
            ("device_platform".into(), "android".into()),
            ("device_manufacturer".into(), profile.device_manufacturer.clone()),
            ("device_type".into(), profile.device_type.clone()),
            ("dpi".into(), profile.dpi.clone()),
            ("iid".into(), dev.iid.clone()),
            ("language".into(), "zh".into()),
            ("manifest_version_code".into(), profile.version_code.clone()),
            ("os".into(), "android".into()),
            ("os_api".into(), profile.os_api.clone()),
            ("os_version".into(), profile.os_version.clone()),
            ("resolution".into(), profile.resolution.clone()),
            ("rom_version".into(), profile.rom_version.clone()),
            ("ssmix".into(), "a".into()),
            ("update_version_code".into(), profile.version_code.clone()),
            ("version_code".into(), profile.version_code.clone()),
            ("version_name".into(), profile.version_name.clone()),
        ];
        if !dev.cdid.is_empty() {
            q.push(("cdid".into(), dev.cdid.clone()));
        }
        if !dev.openudid.is_empty() {
            q.push(("openudid".into(), dev.openudid.clone()));
        }
        let stamp = now_ms();
        let (query, signed_hdrs) =
            sign_passport_request_version(&mut q, &raw, stamp, &dev.id, &profile.version_name)?;
        let mut h: Vec<(String, String)> = signed_hdrs.into_iter().collect();
        h.push(("User-Agent".into(), profile.ua.clone()));
        h.push(("Content-Type".into(), "application/json; charset=UTF-8".into()));
        h.push(("Accept".into(), "application/json; charset=utf-8".into()));
        h.push(("Passport-Sdk-Version".into(), "50561".into()));
        h.push(("X-SS-DP".into(), "8662".into()));
        h.push(("Cookie".into(), self.user.cookie_string()));
        h.push((
            "X-Reading-Request".into(),
            format!("{stamp}-{}", protocol_random() & 0x7fffffff),
        ));
        let u = format!("{APP_HOST}{path}?{query}");
        let r = do_request(&self.http, "POST", &u, &h, Some(&raw)).await?;
        if r.status < 200 || r.status >= 300 {
            return Err(format!("HTTP {}", r.status));
        }
        let m = r.json().map_err(|_| "空响应".to_string())?;
        let code = jnum(&m["code"]) as i64;
        if jstr(&m["message"]).contains("session_expired") || code == 100004 {
            return Err("SESSION_EXPIRED:登录已失效，请重新登录".into());
        }
        Ok(m)
    }

    pub async fn delete_history(&self, series_id: &str) -> Result<(), String> {
        if !is_digits(series_id) {
            return Err("参数无效".into());
        }
        let ts = self.forget_local_history(series_id);
        let row = LocalProgressRow {
            series_id: series_id.to_string(),
            ts,
            dirty: true,
            deleted: true,
            ..Default::default()
        };
        if !self.user.logged_in() {
            return Ok(());
        }
        self.delete_history_rows(std::slice::from_ref(&row)).await?;
        self.clear_dirty_flags(std::slice::from_ref(&row));
        Ok(())
    }

    pub async fn favorites(&self) -> Result<Vec<Entry>, String> {
        let m = self
            .get(
                "/reading/bookapi/bookshelf/video/info/v1/",
                &[("offset".into(), "0".into()), ("count".into(), "0".into())],
            )
            .await?;
        check_ok(&m, "读取收藏")?;
        let mut out = Vec::new();
        if let Some(arr) = m["data"]["video_shelf_info"].as_array() {
            for row in arr {
                let v = if row["video_data"].is_object() {
                    &row["video_data"]
                } else {
                    row
                };
                let sid = nz(
                    jstr(&v["series_id"]),
                    nz(jstr(&row["series_id"]), jstr(&row["book_id"])),
                );
                if !is_digits(&sid) {
                    continue;
                }
                let mut t = jnum(&row["collect_time"]) as i64;
                if t > 0 && t < 10_000_000_000 {
                    t *= 1000;
                }
                let ep_idx = (jnum(&v["vid_index"]) as i32 - 1).max(0);
                let vid = if jnum(&v["vid"]) > 0.0 {
                    jstr(&v["vid"])
                } else {
                    String::new()
                };
                out.push(Entry {
                    series_id: sid,
                    title: nz(jstr(&row["series_title"]), jstr(&v["title"])),
                    cover: img_url(&nz(
                        jstr(&row["series_cover_url"]),
                        nz(
                            jstr(&v["cover_url"]),
                            nz(jstr(&v["cover"]), jstr(&v["thumb_url"])),
                        ),
                    )),
                    vid,
                    episode_index: ep_idx,
                    episode_count: jnum(&v["episode_cnt"]) as i32,
                    position_ms: 0,
                    time: t,
                });
            }
        }
        out.sort_by_key(|a| std::cmp::Reverse(a.time));
        self.apply_progress(&mut out).await;
        Ok(out)
    }

    pub async fn set_favorite(&self, series_id: &str, add: bool) -> Result<(), String> {
        if !is_digits(series_id) {
            return Err("剧集编号无效".into());
        }
        let ts = now_ms();
        let op = if add { 0 } else { 1 };
        let body = serde_json::json!({
            "book_id_list": [series_id], "is_cancelled": false, "modify_time": [ts],
            "update_bookshelf_video_list": [{
                "book_id": series_id, "book_type": 2, "group_name": "",
                "modify_time": ts, "video_shelf_operate_type": op
            }],
        });
        let m = self
            .signed(
                APP_HOST,
                "/reading/bookapi/bookshelf/video/update/v1/",
                &[],
                Some(&body),
            )
            .await?;
        let what = if add { "加入收藏" } else { "取消收藏" };
        check_ok(&m, what)?;
        for i in 0..3 {
            if i > 0 {
                tokio::time::sleep(std::time::Duration::from_secs(1)).await;
            }
            if let Ok(fav) = self.favorites().await {
                let found = fav.iter().any(|f| f.series_id == series_id);
                if found == add {
                    return Ok(());
                }
            }
        }
        Err("云端收藏状态未确认，请重试".into())
    }

    pub async fn reservations(&self, online: bool) -> Result<Vec<Reservation>, String> {
        let q = vec![
            ("offset".into(), "0".into()),
            ("limit".into(), "50".into()),
            ("is_online".into(), online.to_string()),
            ("tab_type".into(), "13".into()),
            ("session_id".into(), String::new()),
            ("subscribe_order_type".into(), "0".into()),
            ("swipe_type".into(), "0".into()),
            ("need_calendar_schema".into(), "false".into()),
            ("subscribe_offset".into(), "0".into()),
        ];
        let m = self
            .signed(SUBSCRIBE_HOST, "/reading/user/subscribe/list/v1/", &q, None)
            .await?;
        check_ok(&m, "读取预约")?;
        let mut out = Vec::new();
        if let Some(arr) = m["data"]["subscribe_items"].as_array() {
            for row in arr {
                let sd = &row["subscribe_data"];
                let on = row["is_online"].as_bool().unwrap_or(online);
                let id = if on {
                    nz(jstr(&sd["series_id"]), jstr(&row["item_id"]))
                } else {
                    nz(jstr(&row["item_id"]), jstr(&sd["series_id"]))
                };
                if !is_digits(&id) {
                    continue;
                }
                let mut t = jnum(&row["expected_publish_time"]) as i64;
                if t == 0 {
                    t = jnum(&row["schedule_publish_time"]) as i64;
                }
                if t > 0 && t < 10_000_000_000 {
                    t *= 1000;
                }
                out.push(Reservation {
                    series_id: id,
                    title: nz(
                        jstr(&sd["title"]),
                        nz(jstr(&row["name"]), jstr(&row["title"])),
                    ),
                    cover: img_url(&nz(jstr(&sd["cover"]), jstr(&row["cover"]))),
                    online: on,
                    desc: nz(jstr(&sd["video_desc"]), jstr(&row["item_desc"])),
                    episode_count: jnum(&sd["episode_cnt"]) as i32,
                    publish_text: publish_label(t, &jstr(&row["expected_rec_text"])),
                    time: t,
                });
            }
        }
        Ok(out)
    }

    pub async fn set_reservation(&self, series_id: &str, add: bool) -> Result<(), String> {
        if !is_digits(series_id) {
            return Err("剧集编号无效".into());
        }
        let (op, what) = if add { (1, "预约") } else { (2, "取消预约") };
        let body = serde_json::json!({
            "item_id": series_id, "item_type": 1, "op_type": op, "item_id_str": series_id
        });
        let m = self
            .signed(
                SUBSCRIBE_HOST,
                "/reading/bookapi/search/uncover_subscribe/v1/",
                &[],
                Some(&body),
            )
            .await?;
        check_ok(&m, what)
    }
}

pub fn check_ok(m: &serde_json::Value, what: &str) -> Result<(), String> {
    let mut code = jnum(&m["code"]) as i64;
    if code == 0 {
        code = jnum(&m["Code"]) as i64;
    }
    if code != 0 {
        let mut msg = jstr(&m["message"]);
        if !msg.is_empty() && !msg.eq_ignore_ascii_case("success") {
            let truncated: String = msg.chars().take(30).collect();
            msg = format!("：{truncated}");
        } else {
            msg.clear();
        }
        return Err(format!("{what}未完成（{code}）{msg}"));
    }
    Ok(())
}

fn publish_label(ms: i64, text: &str) -> String {
    if ms > 0 {
        let zone = FixedOffset::east_opt(8 * 3600).unwrap();
        if let Some(dt) = zone.timestamp_millis_opt(ms).single() {
            let mut s = format!("{}月{}日", dt.month(), dt.day());
            if dt.hour() != 0 || dt.minute() != 0 {
                s.push_str(&format!(" {:02}:{:02}", dt.hour(), dt.minute()));
            }
            return format!("{s} 上线");
        }
    }
    let t = text.trim();
    if t.chars().any(|c| c.is_ascii_digit()) {
        t.to_string()
    } else {
        String::new()
    }
}


#[cfg(test)]
mod local_library_tests {
    use super::*;
    use crate::upstream::device::{build_http_client, DeviceStore, UserJar};

    fn temp_dir(tag: &str) -> PathBuf {
        let p = std::env::temp_dir().join(format!(
            "lvguo_account_local_{}_{}",
            tag,
            uuid::Uuid::new_v4().simple()
        ));
        let _ = std::fs::create_dir_all(&p);
        p
    }

    fn make_account(dir: &Path) -> Arc<Account> {
        let http = build_http_client(10);
        let devices = Arc::new(DeviceStore::new(dir, http.clone()));
        let user = Arc::new(UserJar::new(dir));
        Account::new(dir, http, devices, user)
    }

    #[test]
    fn old_history_only_library_is_readable_and_migrates_to_extended_format() {
        let dir = temp_dir("oldformat");
        let mut old: HashMap<String, LocalProgressRow> = HashMap::new();
        old.insert(
            "1001".to_string(),
            LocalProgressRow {
                series_id: "1001".into(),
                vid: "9001".into(),
                index: 2,
                pos: 12345,
                title: "旧剧".into(),
                cover: "https://example.com/c.jpg".into(),
                episode_count: 10,
                ts: now_ms(),
                dirty: false,
                deleted: false,
            },
        );
        let raw = serde_json::to_vec(&old).unwrap();
        assert!(crate::secret::write(&dir.join("library.json"), &raw));
        assert!(std::fs::read(dir.join("library.json")).unwrap().starts_with(b"LVG1:"));

        let acct = make_account(&dir);
        let hist = acct.local_history(10);
        assert_eq!(hist.len(), 1);
        assert_eq!(hist[0].series_id, "1001");
        assert!(acct.local_favorites().is_empty());

        // 新增收藏后写回新结构：旧历史仍保留且文件仍为密文
        acct.set_local_favorite("2002", true, "新收藏", "https://example.com/f.jpg")
            .unwrap();
        let disk = std::fs::read(dir.join("library.json")).unwrap();
        assert!(disk.starts_with(b"LVG1:"));
        assert!(!String::from_utf8_lossy(&disk).contains("2002"));

        // 重新加载后新旧字段都在
        let acct2 = make_account(&dir);
        assert_eq!(acct2.local_history(10).len(), 1);
        assert_eq!(acct2.local_favorites().len(), 1);
        assert_eq!(acct2.local_favorites()[0].series_id, "2002");

        // 旧明文映射格式（未加密）也可读取并在写入后加密
        let dir2 = temp_dir("plainold");
        std::fs::write(dir2.join("library.json"), &raw).unwrap();
        let acct_plain = make_account(&dir2);
        assert_eq!(acct_plain.local_history(10).len(), 1);
        acct_plain.remove_local_favorite("nope");
        acct_plain
            .set_local_favorite("3003", true, "新收藏", "")
            .unwrap();
        assert!(std::fs::read(dir2.join("library.json")).unwrap().starts_with(b"LVG1:"));
        let _ = std::fs::remove_dir_all(&dir);
        let _ = std::fs::remove_dir_all(&dir2);
    }

    #[test]
    fn guest_favorites_and_reservations_add_list_remove_encrypted() {
        let dir = temp_dir("guest");
        let acct = make_account(&dir);
        assert!(acct.set_local_favorite("bad", true, "", "").is_err());
        acct.set_local_favorite("1001", true, "剧A", "https://example.com/a.jpg")
            .unwrap();
        acct.set_local_favorite("1002", true, "剧B", "")
            .unwrap();
        // 重复添加更新标题与时间，不重复
        acct.set_local_favorite("1001", true, "剧A改", "")
            .unwrap();
        let favs = acct.local_favorites();
        assert_eq!(favs.len(), 2);
        assert_eq!(favs.iter().find(|f| f.series_id == "1001").unwrap().title, "剧A改");
        acct.set_local_favorite("1002", false, "", "").unwrap();
        assert_eq!(acct.local_favorites().len(), 1);
        acct.remove_local_favorite("1001");
        assert!(acct.local_favorites().is_empty());

        let rv = Reservation {
            series_id: "5001".into(),
            title: "待上线".into(),
            cover: "https://example.com/r.jpg".into(),
            online: false,
            desc: "desc".into(),
            episode_count: 0,
            publish_text: "12月31日 上线".into(),
            time: 0,
        };
        acct.set_local_reservation(rv.clone(), true).unwrap();
        assert_eq!(acct.local_reservations(Some(false)).len(), 1);
        assert!(acct.local_reservations(Some(true)).is_empty());
        assert_eq!(acct.local_reservations(None).len(), 1);
        let stored = &acct.local_reservations(None)[0];
        assert!(stored.time > 0);
        acct.set_local_reservation(rv, false).unwrap();
        assert!(acct.local_reservations(None).is_empty());

        let disk = std::fs::read(dir.join("library.json")).unwrap();
        assert!(disk.starts_with(b"LVG1:"));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn import_local_extras_moves_guest_entries_into_target_account() {
        let guest_dir = temp_dir("guest-src");
        let target_dir = temp_dir("target");
        let guest = make_account(&guest_dir);
        let target = make_account(&target_dir);
        guest
            .set_local_favorite("1001", true, "游客收藏", "https://example.com/a.jpg")
            .unwrap();
        guest
            .set_local_reservation(
                Reservation {
                    series_id: "5001".into(),
                    title: "游客预约".into(),
                    online: false,
                    ..Default::default()
                },
                true,
            )
            .unwrap();

        target.import_local_extras_from(&guest);
        assert!(guest.local_favorites().is_empty());
        assert!(guest.local_reservations(None).is_empty());
        assert_eq!(target.local_favorites().len(), 1);
        assert_eq!(target.local_favorites()[0].series_id, "1001");
        assert_eq!(target.local_reservations(None).len(), 1);
        assert_eq!(target.local_reservations(None)[0].series_id, "5001");

        // 重新加载目标库仍可读到迁移后的待上传记录
        let reloaded = make_account(&target_dir);
        assert_eq!(reloaded.local_favorites().len(), 1);
        assert_eq!(reloaded.local_reservations(Some(false)).len(), 1);

        // 未登录时尝试上传应保持本地记录不变
        let rt = tokio::runtime::Runtime::new().unwrap();
        rt.block_on(async {
            reloaded.upload_pending_local_extras().await;
        });
        assert_eq!(reloaded.local_favorites().len(), 1);
        assert_eq!(reloaded.local_reservations(None).len(), 1);

        let _ = std::fs::remove_dir_all(&guest_dir);
        let _ = std::fs::remove_dir_all(&target_dir);
    }
}
