package ink.pengfei.lvguo.net;

import ink.pengfei.lvguo.model.Series;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 快搜联想主备：先用 pr/tv-keyboard 分支的官网联想，不足或失败时用当前 app 签名联想补齐。
 *
 * <p>只服务快搜页，不影响系统键盘搜索页；调用方负责放到后台线程。
 */
public final class FastSearchSuggest {

    /** 官网联想少于这个条数就触发兜底。 */
    private static final int MIN_PRIMARY = 6;
    private static final int MAX_RESULTS = 20;

    private FastSearchSuggest() {
    }

    public static List<Series> fetch(String query) {
        List<Series> out = new ArrayList<>();
        boolean primaryOk = false;
        try {
            WebSuggest.Hit hit = WebSuggest.fetch(query);
            if (hit != null && hit.series != null) {
                out.addAll(hit.series);
                primaryOk = true;
            }
        } catch (Exception ignored) {
        }

        if (primaryOk && out.size() >= MIN_PRIMARY) return trim(out);

        try {
            OnlineSearch.SuggestResult fallback = OnlineSearch.suggestRich(query);
            if (fallback != null && fallback.series != null) {
                Set<String> seen = new LinkedHashSet<>();
                for (Series s : out) {
                    if (s != null && s.seriesId != null) seen.add(s.seriesId);
                }
                for (Series s : fallback.series) {
                    if (s == null || s.seriesId == null) continue;
                    if (seen.add(s.seriesId)) out.add(s);
                }
            }
        } catch (Exception ignored) {
        }
        return trim(out);
    }

    private static List<Series> trim(List<Series> in) {
        if (in.size() <= MAX_RESULTS) return in;
        return new ArrayList<>(in.subList(0, MAX_RESULTS));
    }
}
