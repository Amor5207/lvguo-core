use aes::cipher::{KeyIvInit, StreamCipher};
use aes::Aes128;

type Aes128Ctr = ctr::Ctr128BE<Aes128>;

#[inline]
fn u32_be(d: &[u8], o: usize) -> u32 {
    u32::from_be_bytes([d[o], d[o + 1], d[o + 2], d[o + 3]])
}

#[inline]
fn u64_be(d: &[u8], o: usize) -> u64 {
    u64::from_be_bytes([
        d[o],
        d[o + 1],
        d[o + 2],
        d[o + 3],
        d[o + 4],
        d[o + 5],
        d[o + 6],
        d[o + 7],
    ])
}

#[inline]
const fn tag(s: &[u8; 4]) -> u32 {
    u32::from_be_bytes(*s)
}

const T_MOOV: u32 = tag(b"moov");
const T_TRAK: u32 = tag(b"trak");
const T_MDIA: u32 = tag(b"mdia");
const T_MINF: u32 = tag(b"minf");
const T_STBL: u32 = tag(b"stbl");
const T_STSD: u32 = tag(b"stsd");
const T_STSZ: u32 = tag(b"stsz");
const T_STCO: u32 = tag(b"stco");
const T_CO64: u32 = tag(b"co64");
const T_STSC: u32 = tag(b"stsc");
const T_SENC: u32 = tag(b"senc");
const T_SAIZ: u32 = tag(b"saiz");
const T_SAIO: u32 = tag(b"saio");
const T_SGPD: u32 = tag(b"sgpd");
const T_SBGP: u32 = tag(b"sbgp");
const T_SINF: u32 = tag(b"sinf");
const T_FRMA: u32 = tag(b"frma");
const T_HVCC: u32 = tag(b"hvcC");
const T_FREE: u32 = tag(b"free");
const T_MP4A: u32 = tag(b"mp4a");

fn is_visual(t: u32) -> bool {
    matches!(
        &t.to_be_bytes(),
        b"encv" | b"avc1" | b"avc3" | b"hvc1" | b"hev1" | b"bvc2" | b"av01" | b"dvh1"
    )
}

fn is_audio(t: u32) -> bool {
    matches!(&t.to_be_bytes(), b"enca" | b"mp4a" | b"ac-3" | b"ec-3")
}

#[derive(Clone, Copy)]
struct BoxRef {
    start: usize,
    pay_start: usize,
    end: usize,
    typ: u32,
}

fn boxes(d: &[u8], start: usize, end: usize) -> Vec<BoxRef> {
    let mut out = Vec::new();
    let mut i = start;
    while i + 8 <= end {
        let mut size = u32_be(d, i) as usize;
        let mut hdr = 8usize;
        if size == 1 {
            if i + 16 > end {
                break;
            }
            let s64 = u64_be(d, i + 8);
            if s64 > (end - i) as u64 {
                break;
            }
            size = s64 as usize;
            hdr = 16;
        } else if size == 0 {
            size = end - i;
        }
        if size < hdr || i + size > end {
            break;
        }
        out.push(BoxRef {
            start: i,
            pay_start: i + hdr,
            end: i + size,
            typ: u32_be(d, i + 4),
        });
        i += size;
    }
    out
}

fn find_box(d: &[u8], start: usize, end: usize, t: u32) -> Option<BoxRef> {
    boxes(d, start, end).into_iter().find(|b| b.typ == t)
}

/// 上游不少片源把 HEVC 的 general_level_idc 写成 186（Level 6.2），
/// 与 540P/1080P 的实际画面完全不符。按等级过滤解码能力的播放器
/// （Android Media3 等）会判定 NO_EXCEEDS_CAPABILITIES 而拒绝起播，
/// 因此按分辨率重算一个可信等级，同时修正 hvcC 与内嵌 SPS。
fn hevc_level_idc_for(width: u64, height: u64) -> u8 {
    // (level_idc, MaxLumaPs, MaxLumaSr)；按 60fps 估算，宁高不低。
    const LEVELS: &[(u8, u64, u64)] = &[
        (30, 36_864, 552_960),
        (60, 122_880, 3_686_400),
        (63, 245_760, 7_372_800),
        (90, 552_960, 16_588_800),
        (93, 983_040, 33_177_600),
        (120, 2_228_224, 66_846_720),
        (123, 2_228_224, 133_693_440),
        (150, 8_912_896, 267_386_880),
        (153, 8_912_896, 534_773_760),
        (156, 8_912_896, 1_069_547_520),
        (180, 35_651_584, 1_069_547_520),
        (183, 35_651_584, 2_139_095_040),
        (186, 35_651_584, 4_278_190_080),
    ];
    let luma_ps = width.saturating_mul(height);
    let luma_sr = luma_ps.saturating_mul(60);
    for &(idc, max_ps, max_sr) in LEVELS {
        if luma_ps <= max_ps && luma_sr <= max_sr {
            return idc;
        }
    }
    186
}

/// hvcC 内嵌参数集的 general_level_idc（相对 NAL 头之后的 RBSP 偏移）：
/// VPS 为 2 字节层信息 + 2 字节 0xFFFF 保留 + profile_tier_level，等级在第 15 字节；
/// SPS 为 1 字节层信息 + profile_tier_level，等级在第 12 字节。
/// 扫描时需跳过防竞争字节 0x000003。VPS 与 SPS 的 profile_tier_level 必须一致，
/// 只改 SPS 会让严格校验的解码器在 configure 阶段直接拒绝初始化。
/// 对单个 HEVC NAL 单元原地修正 RBSP `general_level_idc`（跳过 0x000003 防竞争字节）。
/// 目标等级均 >= 30，替换单字节既不会触发防竞争转义也不会改变 NAL/Sample 长度。
fn patch_nal_rbsp_level(nal: &mut [u8], target: usize, level: u8) {
    if nal.len() <= 2 {
        return;
    }
    let mut i = 2usize;
    let mut rbsp = 0usize;
    while i < nal.len() {
        if rbsp == target {
            nal[i] = level;
            return;
        }
        if i + 2 < nal.len() && nal[i] == 0 && nal[i + 1] == 0 && nal[i + 2] == 3 {
            i += 3;
            rbsp += 2;
            continue;
        }
        i += 1;
        rbsp += 1;
    }
}

/// 扫描解密后的 HEVC 样本头部，原地同步修正带内（in-band）VPS/SPS 参数集等级，
/// 确保 `moov/hvcC` 与 `mdat` 码流内参数集等级在所有平台上完全一致。
fn patch_inband_hevc_sample(sample: &mut [u8], nal_len_size: usize, level: u8) {
    if !(1..=4).contains(&nal_len_size) {
        return;
    }
    let mut pos = 0usize;
    while pos + nal_len_size <= sample.len() {
        let mut nal_len = 0usize;
        for &b in &sample[pos..pos + nal_len_size] {
            nal_len = (nal_len << 8) | (b as usize);
        }
        let nal_start = pos + nal_len_size;
        if nal_len == 0 || nal_len > sample.len() - nal_start {
            break;
        }
        let nal_end = nal_start + nal_len;
        if nal_len > 2 {
            let nal_type = (sample[nal_start] >> 1) & 0x3F;
            if nal_type < 32 {
                // 参数集始终位于 VCL 图像切片 NAL 之前；遇到首条视频切片即可停止扫描。
                break;
            }
            match nal_type {
                32 => patch_nal_rbsp_level(&mut sample[nal_start..nal_end], 15, level),
                33 => patch_nal_rbsp_level(&mut sample[nal_start..nal_end], 12, level),
                _ => {}
            }
        }
        pos = nal_end;
    }
}

fn patch_parameter_set_level(d: &mut [u8], hvcc: BoxRef, level: u8) {
    let p = hvcc.pay_start;
    if p + 23 > hvcc.end {
        return;
    }
    let arrays = d[p + 22] as usize;
    let mut at = p + 23;
    for _ in 0..arrays {
        if at + 3 > hvcc.end {
            return;
        }
        let target = match d[at] & 0x3f {
            32 => Some(15usize),
            33 => Some(12usize),
            _ => None,
        };
        let count = u16::from_be_bytes([d[at + 1], d[at + 2]]) as usize;
        at += 3;
        for _ in 0..count {
            if at + 2 > hvcc.end {
                return;
            }
            let len = u16::from_be_bytes([d[at], d[at + 1]]) as usize;
            at += 2;
            if at + len > hvcc.end {
                return;
            }
            if let Some(target) = target {
                patch_nal_rbsp_level(&mut d[at..at + len], target, level);
            }
            at += len;
        }
    }
}

fn patch_hevc_level(d: &mut [u8]) -> Option<(usize, u8)> {
    let top = find_box(d, 0, d.len(), T_MOOV)?;
    let mut patched: Option<(usize, u8)> = None;
    for trak in boxes(d, top.pay_start, top.end) {
        if trak.typ != T_TRAK {
            continue;
        }
        let Some(mdia) = find_box(d, trak.pay_start, trak.end, T_MDIA) else {
            continue;
        };
        let Some(minf) = find_box(d, mdia.pay_start, mdia.end, T_MINF) else {
            continue;
        };
        let Some(stbl) = find_box(d, minf.pay_start, minf.end, T_STBL) else {
            continue;
        };
        let Some(stsd) = find_box(d, stbl.pay_start, stbl.end, T_STSD) else {
            continue;
        };
        for entry in boxes(d, stsd.pay_start.saturating_add(8), stsd.end) {
            // VisualSampleEntry 固定 78 字节（8 字节 SampleEntry + 70 字节扩展），
            // 之后才是 hvcC 等子盒子；宽高在 payload +24/+26。
            if !is_visual(entry.typ) || entry.pay_start + 78 > entry.end {
                continue;
            }
            let width =
                u16::from_be_bytes([d[entry.pay_start + 24], d[entry.pay_start + 25]]) as u64;
            let height =
                u16::from_be_bytes([d[entry.pay_start + 26], d[entry.pay_start + 27]]) as u64;
            if width == 0 || height == 0 {
                continue;
            }
            let Some(hvcc) = find_box(d, entry.pay_start + 78, entry.end, T_HVCC) else {
                continue;
            };
            if hvcc.pay_start + 23 > hvcc.end {
                continue;
            }
            let declared = d[hvcc.pay_start + 12];
            let target = hevc_level_idc_for(width, height);
            if declared <= target {
                continue;
            }
            d[hvcc.pay_start + 12] = target;
            patch_parameter_set_level(d, hvcc, target);
            let nal_len_size = ((d[hvcc.pay_start + 21] & 0x03) as usize) + 1;
            patched = Some((nal_len_size, target));
        }
    }
    patched
}

struct Trak {
    sizes: Vec<usize>,
    chunks: Vec<i64>,
    stsc: Vec<[usize; 3]>,
    ivs: Vec<Vec<u8>>,
    subs: Vec<Vec<usize>>,
    stbl: BoxRef,
    has_hvcc: bool,
}

impl Trak {
    fn sample_offsets(&self) -> Vec<i64> {
        let mut offs = Vec::new();
        let mut si = 0usize;
        for (ci, &chunk_off) in self.chunks.iter().enumerate() {
            let mut spc: isize = -1;
            for e in &self.stsc {
                if ci + 1 >= e[0] {
                    spc = e[1] as isize;
                }
            }
            if spc < 0 {
                break;
            }
            let mut off = chunk_off;
            for _ in 0..(spc as usize) {
                if si >= self.sizes.len() {
                    break;
                }
                offs.push(off);
                off += self.sizes[si] as i64;
                si += 1;
            }
        }
        offs
    }
}

fn parse_trak(d: &[u8], tr: BoxRef) -> Option<Trak> {
    let mdia = find_box(d, tr.pay_start, tr.end, T_MDIA)?;
    let minf = find_box(d, mdia.pay_start, mdia.end, T_MINF)?;
    let stbl = find_box(d, minf.pay_start, minf.end, T_STBL)?;
    let has_hvcc = find_box(d, stbl.pay_start, stbl.end, T_STSD)
        .map(|stsd| {
            boxes(d, stsd.pay_start.saturating_add(8), stsd.end).into_iter().any(|e| {
                is_visual(e.typ)
                    && e.pay_start + 78 <= e.end
                    && find_box(d, e.pay_start + 78, e.end, T_HVCC).is_some()
            })
        })
        .unwrap_or(false);
    let stsz = find_box(d, stbl.pay_start, stbl.end, T_STSZ)?;
    if stsz.pay_start + 12 > stsz.end {
        return None;
    }
    let fixed = u32_be(d, stsz.pay_start + 4) as usize;
    let n = u32_be(d, stsz.pay_start + 8) as usize;
    let mut sizes = Vec::with_capacity(n);
    for i in 0..n {
        if fixed > 0 {
            sizes.push(fixed);
        } else {
            let off = stsz.pay_start + 12 + i * 4;
            if off + 4 > stsz.end {
                return None;
            }
            sizes.push(u32_be(d, off) as usize);
        }
    }

    let (stco, co64) = match find_box(d, stbl.pay_start, stbl.end, T_STCO) {
        Some(b) => (b, false),
        None => (find_box(d, stbl.pay_start, stbl.end, T_CO64)?, true),
    };
    if stco.pay_start + 8 > stco.end {
        return None;
    }
    let nc = u32_be(d, stco.pay_start + 4) as usize;
    let mut chunks = Vec::with_capacity(nc);
    for i in 0..nc {
        if co64 {
            let off = stco.pay_start + 8 + i * 8;
            if off + 8 > stco.end {
                return None;
            }
            chunks.push(u64_be(d, off) as i64);
        } else {
            let off = stco.pay_start + 8 + i * 4;
            if off + 4 > stco.end {
                return None;
            }
            chunks.push(u32_be(d, off) as i64);
        }
    }

    let stsc_box = find_box(d, stbl.pay_start, stbl.end, T_STSC)?;
    if stsc_box.pay_start + 8 > stsc_box.end {
        return None;
    }
    let ne = u32_be(d, stsc_box.pay_start + 4) as usize;
    let mut stsc = Vec::with_capacity(ne);
    for i in 0..ne {
        let o = stsc_box.pay_start + 8 + i * 12;
        if o + 12 > stsc_box.end {
            return None;
        }
        stsc.push([
            u32_be(d, o) as usize,
            u32_be(d, o + 4) as usize,
            u32_be(d, o + 8) as usize,
        ]);
    }

    let mut ivs = Vec::new();
    let mut subs = Vec::new();
    if let Some(senc) = find_box(d, stbl.pay_start, stbl.end, T_SENC) {
        if senc.pay_start + 8 <= senc.end {
            let vf = u32_be(d, senc.pay_start);
            let mut iv_size = (vf & 0xFF) as usize;
            if iv_size == 0 {
                iv_size = 8;
            }
            let cnt = u32_be(d, senc.pay_start + 4) as usize;
            let mut off = senc.pay_start + 8;
            for _ in 0..cnt {
                if off + iv_size > senc.end {
                    return None;
                }
                ivs.push(d[off..off + iv_size].to_vec());
                off += iv_size;
                if (vf & 2) != 0 {
                    if off + 2 > senc.end {
                        return None;
                    }
                    let sn = u16::from_be_bytes([d[off], d[off + 1]]) as usize;
                    off += 2;
                    let mut lst = Vec::with_capacity(sn * 2);
                    for _ in 0..sn {
                        if off + 6 > senc.end {
                            return None;
                        }
                        lst.push(u16::from_be_bytes([d[off], d[off + 1]]) as usize);
                        lst.push(u32_be(d, off + 2) as usize);
                        off += 6;
                    }
                    subs.push(lst);
                } else {
                    subs.push(Vec::new());
                }
            }
        }
    }

    Some(Trak {
        sizes,
        chunks,
        stsc,
        ivs,
        subs,
        stbl,
        has_hvcc,
    })
}

fn set_type(d: &mut [u8], at: usize, t: u32) {
    d[at + 4..at + 8].copy_from_slice(&t.to_be_bytes());
}

fn find_deep_sinf(d: &[u8], e: BoxRef) -> Option<BoxRef> {
    let limit = (e.pay_start + 140).min(e.end.saturating_sub(8));
    for o in e.pay_start..limit {
        let sz = u32_be(d, o) as usize;
        if sz < 8 || sz > e.end - o {
            continue;
        }
        let ok_tag = (4..8).all(|k| d[o + k] >= 32 && d[o + k] < 127);
        if !ok_tag {
            continue;
        }
        for b in boxes(d, o, e.end) {
            if b.typ == T_SINF {
                return Some(b);
            }
        }
        return None;
    }
    None
}

fn patch_stbl(d: &mut [u8], stbl: BoxRef) {
    let children = boxes(d, stbl.pay_start, stbl.end);
    for b in children {
        match b.typ {
            T_SENC | T_SAIZ | T_SAIO | T_SGPD | T_SBGP => set_type(d, b.start, T_FREE),
            T_STSD => {
                let entries = boxes(d, b.pay_start + 8, b.end);
                for e in entries {
                    let mut real = 0u32;
                    if is_visual(e.typ) {
                        if let Some(sinf) = find_deep_sinf(d, e) {
                            if let Some(frma) = find_box(d, sinf.pay_start, sinf.end, T_FRMA) {
                                real = u32_be(d, frma.pay_start);
                            }
                            set_type(d, sinf.start, T_FREE);
                        }
                    } else if is_audio(e.typ) {
                        if let Some(sinf) = find_deep_sinf(d, e) {
                            real = T_MP4A;
                            set_type(d, sinf.start, T_FREE);
                        }
                    }
                    if real != 0 {
                        set_type(d, e.start, real);
                    }
                }
            }
            _ => {}
        }
    }
}

pub fn decrypt_mp4(data: &mut [u8], key: &[u8; 16]) -> Result<(), String> {
    let moov = boxes(data, 0, data.len())
        .into_iter()
        .find(|b| b.typ == T_MOOV)
        .ok_or_else(|| "缺少视频索引".to_string())?;

    let mut traks = Vec::new();
    for b in boxes(data, moov.pay_start, moov.end) {
        if b.typ == T_TRAK {
            if let Some(t) = parse_trak(data, b) {
                traks.push(t);
            }
        }
    }
    if traks.is_empty() {
        return Err("视频索引不完整".to_string());
    }

    for t in &traks {
        if t.ivs.is_empty() {
            continue;
        }
        let offs = t.sample_offsets();
        let n = offs.len().min(t.ivs.len()).min(t.sizes.len());
        for k in 0..n {
            let off = offs[k];
            let size = t.sizes[k];
            if off < 0 || (off as usize) + size > data.len() {
                return Err("视频样本越界".to_string());
            }
            let off = off as usize;
            let mut iv = [0u8; 16];
            let iv_src = &t.ivs[k];
            let copy_len = iv_src.len().min(8);
            iv[..copy_len].copy_from_slice(&iv_src[..copy_len]);

            let sub = t.subs.get(k).filter(|s| !s.is_empty());
            if sub.is_none() {
                let mut cipher = Aes128Ctr::new(key.into(), &iv.into());
                cipher.apply_keystream(&mut data[off..off + size]);
                continue;
            }
            let sub = sub.unwrap();
            let mut ks = vec![0u8; size];
            let mut cipher = Aes128Ctr::new(key.into(), &iv.into());
            cipher.apply_keystream(&mut ks);
            let mut pos = 0usize;
            let mut i = 0usize;
            while i + 1 < sub.len() {
                pos += sub[i];
                let enc_len = sub[i + 1];
                if pos + enc_len > size {
                    return Err("视频子样本越界".to_string());
                }
                for j in 0..enc_len {
                    data[off + pos + j] ^= ks[pos + j];
                }
                pos += enc_len;
                i += 2;
            }
        }
    }

    for t in &traks {
        patch_stbl(data, t.stbl);
    }
    if let Some((nal_len_size, level)) = patch_hevc_level(data) {
        for t in &traks {
            if !t.has_hvcc {
                continue;
            }
            let offs = t.sample_offsets();
            let n = offs.len().min(t.sizes.len());
            for k in 0..n {
                let off = offs[k];
                let size = t.sizes[k];
                if off >= 0 && (off as usize) + size <= data.len() {
                    let s = off as usize;
                    patch_inband_hevc_sample(&mut data[s..s + size], nal_len_size, level);
                }
            }
        }
    }
    Ok(())
}

#[derive(Clone)]
struct Sample {
    off: i64,
    size: usize,
    iv: Vec<u8>,
    subs: Vec<usize>,
    is_hevc: bool,
}

pub struct CencIndex {
    moov: Vec<u8>,
    offset: i64,
    key: [u8; 16],
    samples: Vec<Sample>,
    hevc_patch: Option<(usize, u8)>,
}

impl CencIndex {
    pub fn new(moov: &[u8], offset: i64, key: &[u8; 16]) -> Result<Self, String> {
        let mut data = moov.to_vec();
        let top = find_box(&data, 0, data.len(), T_MOOV)
            .ok_or_else(|| "缺少视频索引".to_string())?;
        let mut samples = Vec::new();
        let mut tracks = 0usize;
        let mut stbls = Vec::new();

        for b in boxes(&data, top.pay_start, top.end) {
            if b.typ != T_TRAK {
                continue;
            }
            let Some(t) = parse_trak(&data, b) else {
                continue;
            };
            tracks += 1;
            let offsets = t.sample_offsets();
            if !t.ivs.is_empty() && t.ivs.len() != offsets.len() {
                return Err("视频加密样本索引不完整".to_string());
            }
            for (i, iv) in t.ivs.iter().enumerate() {
                if i >= offsets.len() {
                    return Err("视频样本越界".to_string());
                }
                let subs = t.subs.get(i).cloned().unwrap_or_default();
                samples.push(Sample {
                    off: offsets[i],
                    size: t.sizes[i],
                    iv: iv.clone(),
                    subs,
                    is_hevc: t.has_hvcc,
                });
            }
            stbls.push(t.stbl);
        }

        if tracks == 0 || samples.is_empty() {
            return Err("缺少加密视频样本".to_string());
        }
        for stbl in stbls {
            patch_stbl(&mut data, stbl);
        }
        let hevc_patch = patch_hevc_level(&mut data);
        samples.sort_by_key(|s| s.off);
        Ok(Self {
            moov: data,
            offset,
            key: *key,
            samples,
            hevc_patch,
        })
    }

    pub fn transform(&self, data: &mut [u8], offset: i64) -> Result<(), String> {
        let end = offset + data.len() as i64;
        let mut at = self
            .samples
            .partition_point(|s| s.off + s.size as i64 <= offset);
        while at < self.samples.len() {
            let s = &self.samples[at];
            if s.off >= end {
                break;
            }
            if s.subs.is_empty() {
                self.crypt(data, offset, s, 0, s.size);
            } else {
                let mut pos = 0usize;
                let mut j = 0usize;
                while j + 1 < s.subs.len() {
                    let clear = s.subs[j];
                    let encrypted = s.subs[j + 1];
                    if clear > s.size.saturating_sub(pos)
                        || encrypted > s.size.saturating_sub(pos + clear)
                    {
                        return Err("视频子样本越界".to_string());
                    }
                    pos += clear;
                    self.crypt(data, offset, s, pos, encrypted);
                    pos += encrypted;
                    j += 2;
                }
            }
            if let Some((nal_len_size, level)) = self.hevc_patch {
                if s.is_hevc && s.off >= offset {
                    let rel_start = (s.off - offset) as usize;
                    let rel_end = ((s.off + s.size as i64).min(end) - offset) as usize;
                    if rel_start < rel_end && rel_end <= data.len() {
                        patch_inband_hevc_sample(&mut data[rel_start..rel_end], nal_len_size, level);
                    }
                }
            }
            at += 1;
        }
        let a = offset.max(self.offset);
        let b = end.min(self.offset + self.moov.len() as i64);
        if a < b {
            let dst_s = (a - offset) as usize;
            let dst_e = (b - offset) as usize;
            let src_s = (a - self.offset) as usize;
            let src_e = (b - self.offset) as usize;
            data[dst_s..dst_e].copy_from_slice(&self.moov[src_s..src_e]);
        }
        Ok(())
    }

    fn crypt(&self, data: &mut [u8], offset: i64, s: &Sample, start: usize, size: usize) {
        let a = offset.max(s.off + start as i64);
        let b = (offset + data.len() as i64).min(s.off + (start + size) as i64);
        if a >= b {
            return;
        }
        let skip = (a - s.off) as u64;
        let mut iv = [0u8; 16];
        let copy_len = s.iv.len().min(8);
        iv[..copy_len].copy_from_slice(&s.iv[..copy_len]);
        let mut carry = skip / 16;
        for i in (0..16).rev() {
            if carry == 0 {
                break;
            }
            let v = (iv[i] as u64) + (carry & 255);
            iv[i] = v as u8;
            carry = (carry >> 8) + (v >> 8);
        }
        let mut cipher = Aes128Ctr::new(&self.key.into(), &iv.into());
        let mut prefix = vec![0u8; (skip % 16) as usize];
        if !prefix.is_empty() {
            cipher.apply_keystream(&mut prefix);
        }
        let s_idx = (a - offset) as usize;
        let e_idx = (b - offset) as usize;
        cipher.apply_keystream(&mut data[s_idx..e_idx]);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn bx(t: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut v = Vec::with_capacity(8 + payload.len());
        v.extend_from_slice(&((8 + payload.len()) as u32).to_be_bytes());
        v.extend_from_slice(t);
        v.extend_from_slice(payload);
        v
    }

    #[test]
    fn hevc_level_matches_resolution() {
        assert_eq!(hevc_level_idc_for(1922, 1080), 123);
        assert_eq!(hevc_level_idc_for(962, 540), 93);
        assert_eq!(hevc_level_idc_for(3840, 2160), 153);
    }

    #[test]
    fn patches_bogus_hevc_level() {
        // 最小 SPS：NAL 头 2 字节 + RBSP 13 字节（level 在 RBSP 第 13 字节）。
        let mut sps = vec![
            0x42, 0x01, 0x01, 0x01, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xBA,
        ];
        // 最小 VPS：NAL 头 + 2 字节层信息 + 2 字节 0xFFFF + profile_tier_level（等级偏移 15）。
        let mut vps = vec![
            0x40, 0x01, 0x0c, 0x01, 0xff, 0xff, 0x01, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xBA,
        ];
        let mut hvcc_payload = vec![0u8; 23];
        hvcc_payload[0] = 1;
        hvcc_payload[1] = 1;
        hvcc_payload[12] = 0xBA;
        hvcc_payload[22] = 2; // VPS + SPS 两个数组
        hvcc_payload.push(0x20); // nal_unit_type = 32 (VPS)
        hvcc_payload.extend_from_slice(&(1u16).to_be_bytes());
        hvcc_payload.extend_from_slice(&(vps.len() as u16).to_be_bytes());
        hvcc_payload.append(&mut vps);
        hvcc_payload.push(0x21); // nal_unit_type = 33 (SPS)
        hvcc_payload.extend_from_slice(&(1u16).to_be_bytes());
        hvcc_payload.extend_from_slice(&(sps.len() as u16).to_be_bytes());
        hvcc_payload.append(&mut sps);
        let hvcc = bx(b"hvcC", &hvcc_payload);

        let mut entry_payload = vec![0u8; 78];
        entry_payload[24..26].copy_from_slice(&1922u16.to_be_bytes());
        entry_payload[26..28].copy_from_slice(&1080u16.to_be_bytes());
        entry_payload.extend_from_slice(&hvcc);
        let entry = bx(b"hvc1", &entry_payload);

        let mut stsd_payload = vec![0u8; 8];
        stsd_payload[7] = 1;
        stsd_payload.extend_from_slice(&entry);
        let stsd = bx(b"stsd", &stsd_payload);
        let stbl = bx(b"stbl", &stsd);
        let minf = bx(b"minf", &stbl);
        let mdia = bx(b"mdia", &minf);
        let trak = bx(b"trak", &mdia);
        let mut moov = bx(b"moov", &trak);

        patch_hevc_level(&mut moov);
        let hv = moov.windows(4).position(|w| w == b"hvcC").unwrap();
        assert_eq!(moov[hv + 4 + 12], 123);
        // VPS 里也必须同步，否则参数集等级不一致会让解码器拒绝初始化。
        let vps_at = moov
            .windows(6)
            .position(|w| w == b"\x40\x01\x0c\x01\xff\xff")
            .unwrap();
        assert_eq!(moov[vps_at + 2 + 15], 123);
        assert_eq!(moov[moov.len() - 1], 123);
    }

    #[test]
    fn patches_hvcc_and_inband_sps_consistently() {
        let sps_init = vec![
            0x42, 0x01, 0x01, 0x01, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xBA,
        ];
        let vps_init = vec![
            0x40, 0x01, 0x0c, 0x01, 0xff, 0xff, 0x01, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xBA,
        ];
        let mut hvcc_payload = vec![0u8; 23];
        hvcc_payload[0] = 1;
        hvcc_payload[1] = 1;
        hvcc_payload[12] = 0xBA;
        hvcc_payload[21] = 0x03; // lengthSizeMinusOne = 3 -> 4-byte NAL length prefix
        hvcc_payload[22] = 2;
        hvcc_payload.push(0x20);
        hvcc_payload.extend_from_slice(&(1u16).to_be_bytes());
        hvcc_payload.extend_from_slice(&(vps_init.len() as u16).to_be_bytes());
        hvcc_payload.extend_from_slice(&vps_init);
        hvcc_payload.push(0x21);
        hvcc_payload.extend_from_slice(&(1u16).to_be_bytes());
        hvcc_payload.extend_from_slice(&(sps_init.len() as u16).to_be_bytes());
        hvcc_payload.extend_from_slice(&sps_init);
        let hvcc = bx(b"hvcC", &hvcc_payload);

        let mut entry_payload = vec![0u8; 78];
        entry_payload[24..26].copy_from_slice(&1920u16.to_be_bytes());
        entry_payload[26..28].copy_from_slice(&1080u16.to_be_bytes());
        entry_payload.extend_from_slice(&hvcc);
        let entry = bx(b"hvc1", &entry_payload);

        let mut stsd_payload = vec![0u8; 8];
        stsd_payload[7] = 1;
        stsd_payload.extend_from_slice(&entry);
        let stsd = bx(b"stsd", &stsd_payload);
        let stbl = bx(b"stbl", &stsd);
        let minf = bx(b"minf", &stbl);
        let mdia = bx(b"mdia", &minf);
        let trak = bx(b"trak", &mdia);
        let mut moov = bx(b"moov", &trak);

        let (nal_len_size, level) = patch_hevc_level(&mut moov).expect("should patch");
        assert_eq!(nal_len_size, 4);
        assert_eq!(level, 123);

        // Construct an in-band mdat sample: length-prefixed VPS + SPS + IDR VCL NAL
        let mut sample = Vec::new();
        sample.extend_from_slice(&(vps_init.len() as u32).to_be_bytes());
        sample.extend_from_slice(&vps_init);
        sample.extend_from_slice(&(sps_init.len() as u32).to_be_bytes());
        sample.extend_from_slice(&sps_init);
        let vcl = vec![0x26, 0x01, 0xAA, 0xBB]; // nal_type = 19 (IDR_W_RADL)
        sample.extend_from_slice(&(vcl.len() as u32).to_be_bytes());
        sample.extend_from_slice(&vcl);
        let orig_len = sample.len();

        patch_inband_hevc_sample(&mut sample, nal_len_size, level);
        assert_eq!(sample.len(), orig_len);
        // Check in-band VPS & SPS level bytes match moov/hvcC (123) and VCL payload untouched
        assert_eq!(sample[4 + vps_init.len() - 1], 123);
        assert_eq!(sample[4 + vps_init.len() + 4 + sps_init.len() - 1], 123);
        assert_eq!(&sample[sample.len() - 4..], &vcl[..]);
    }
}
