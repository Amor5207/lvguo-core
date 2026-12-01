package ink.pengfei.lvguo.net;

import ink.pengfei.lvguo.model.Series;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 首字母 / 全拼搜索联想：红果官网公开联想接口（免签名、免登录）。
 *
 * <p>设计约束（见 docs/search-initials-research.md §13.12）：
 * <ul>
 *   <li>所有网络细节收在本类；接口若变更只改这一个文件；</li>
 *   <li>内存 LRU + 5xx/超时重试一次 + 连续失败熔断 60s，避免给上游添压力；</li>
 *   <li>只负责「取数据 + 解析」，线程与防抖由页面控制；</li>
 *   <li>接口返回 20 条混合结果：short_play_name 进剧集列表，其余进「相近词条」。</li>
 * </ul>
 */
public final class InitialSuggest {

    /** 一次联想的解析结果。 */
    public static final class Hit {
        public final List<Series> series = new ArrayList<>();
    }

    private static final String BASE = "https://hongguoduanju.com/incent_resource/suggestion";
    private static final String UA = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36";
    private static final int CONNECT_MS = 3000;
    private static final int READ_MS = 3000;
    private static final int MAX_QUERY = 32;
    private static final int FAIL_LIMIT = 3;
    private static final long COOLDOWN_MS = 60_000L;
    private static final int MAX_BODY = 2 * 1024 * 1024;

    private static final Map<String, Hit> CACHE = new LinkedHashMap<String, Hit>(32, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Hit> eldest) {
            return size() > 24;
        }
    };
    private static int failures;
    private static long cooldownUntil;

    private InitialSuggest() {
    }

    /** 是否处于熔断冷却期：UI 直接提示，不再发请求。 */
    public static synchronized boolean cooling() {
        return System.currentTimeMillis() < cooldownUntil;
    }

    /**
     * 归一化输入：去首尾空白、折叠连续空格、挡住空串/超长串。
     * 实测尾随空格会明显降低结果质量，所以这里统一清掉。
     */
    public static String normalize(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        boolean prevSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\u00b7') {   // 含键盘输入的「·」分隔符
                if (!prevSpace && sb.length() > 0) sb.append(' ');
                prevSpace = true;
                continue;
            }
            prevSpace = false;
            sb.append(c);
        }
        String q = sb.toString().trim();
        return q.length() > MAX_QUERY ? "" : q;
    }

    /** 取联想（阻塞，调用方负责放到 App.io()）。空查询直接返回空结果，不联网。 */
    public static Hit fetch(String raw) throws IOException {
        String q = normalize(raw);
        if (q.isEmpty()) return new Hit();
        synchronized (CACHE) {
            Hit cached = CACHE.get(q);
            if (cached != null) return cached;
        }
        if (cooling()) throw new IOException("联想服务暂不可用");
        try {
            Hit hit = request(q);
            synchronized (InitialSuggest.class) {
                failures = 0;
            }
            synchronized (CACHE) {
                CACHE.put(q, hit);
            }
            return hit;
        } catch (IOException error) {
            synchronized (InitialSuggest.class) {
                if (++failures >= FAIL_LIMIT) {
                    cooldownUntil = System.currentTimeMillis() + COOLDOWN_MS;
                }
            }
            throw error;
        }
    }

    private static Hit request(String q) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return once(q);
            } catch (IOException error) {
                last = error;
                if (attempt == 0) {
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        throw last == null ? new IOException("联想失败") : last;
    }

    private static Hit once(String q) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(BASE + "?app_id=8662&count=20&query=" + URLEncoder.encode(q, "UTF-8"));
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_MS);
            conn.setReadTimeout(READ_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            conn.setRequestProperty("Referer", "https://hongguoduanju.com/");
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("联想服务暂不可用（" + code + "）");
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream body = new ByteArrayOutputStream(16 * 1024);
            byte[] buffer = new byte[8 * 1024];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (body.size() + read > MAX_BODY) throw new IOException("联想响应过大");
                body.write(buffer, 0, read);
            }
            in.close();
            return parse(new JSONObject(new String(body.toByteArray(), "UTF-8")));
        } catch (org.json.JSONException error) {
            throw new IOException("联想响应格式异常", error);
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("联想请求失败", error);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static Hit parse(JSONObject data) {
        Hit hit = new Hit();
        JSONArray rows = data.optJSONArray("suggest_list");
        if (rows == null) return hit;
        Set<String> ids = new LinkedHashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            // 联想接口混排了剧名、书名(title)、搜索词(common_query) 等类型，只保留可播放的剧集
            if (!"short_play_name".equals(row.optString("word_type"))) continue;
            Series series = series(row.optJSONObject("video_data"));
            if (series != null && ids.add(series.seriesId)) hit.series.add(series);
        }
        return hit;
    }

    private static Series series(JSONObject video) {
        if (video == null) return null;
        String id = video.optString("series_id");
        String title = video.optString("series_title");
        if (id.isEmpty() || title.isEmpty()) return null;
        Series series = new Series();
        series.seriesId = id;
        series.title = title;
        series.cover = video.optString("series_cover");
        series.episodeCount = video.optInt("episode_cnt");
        series.intro = video.optString("series_intro");
        series.category = categories(video.optJSONArray("category_list"));
        series.firstVid = firstVid(video.optJSONArray("vid_list"));
        return series;
    }

    private static String firstVid(JSONArray list) {
        if (list == null || list.length() == 0) return "";
        return list.optString(0, "");
    }

    private static String categories(JSONArray list) {
        if (list == null || list.length() == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.length() && sb.length() < 24; i++) {
            JSONObject item = list.optJSONObject(i);
            String name = item == null ? "" : item.optString("name").trim();
            if (name.isEmpty()) continue;
            if (sb.length() > 0) sb.append('/');
            sb.append(name);
        }
        return sb.toString();
    }
}
