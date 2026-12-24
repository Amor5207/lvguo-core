package ink.pengfei.lvguo.feed;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;

import ink.pengfei.lvguo.net.Browse;
import ink.pengfei.lvguo.net.FeedApi;

/** 分类筛选结果分页取数：基于 landpage 合并分页器。 */
public final class CategoryFeedSource {
    private FeedChannel channel;
    private LandpageMergePager pager;
    private boolean queriesRefreshed;
    private boolean seedConsumed;

    public CategoryFeedSource(FeedChannel channel) {
        this.channel = channel;
        this.pager = channel != null && channel.seedPager != null ? channel.seedPager : newPager();
    }

    private LandpageMergePager newPager() {
        return new LandpageMergePager(channel.queries, channel.orient());
    }

    private void refreshHistoryQueriesIfNeeded() {
        if (queriesRefreshed) return;
        queriesRefreshed = true;
        if (channel == null || !channel.fromHistory) return;
        try {
            FeedChannel rebuilt = rebuild(channel);
            if (rebuilt == null || rebuilt.queries.isEmpty()) return;
            if (pager != null) pager.cancel();
            channel = rebuilt;
            pager = newPager();
            CategoryFeedHistory.touch(channel);
        } catch (Exception ignored) {}
    }

    /** 用当前账号的 landpage 选项重建历史快照查询，仍走同一个 CategoryQueryBuilder。 */
    private static FeedChannel rebuild(FeedChannel channel) throws Exception {
        CategoryFilterState state = channel.state.effective();
        List<String> genres = "all".equals(state.getGenre())
                ? Arrays.asList(CategoryQueryBuilder.GENRES_ALL)
                : Collections.singletonList(state.getGenre());
        Map<String, JSONObject> optionsByGenre = new LinkedHashMap<>();
        Map<String, Map<String, LandpageChannels.Resolved>> resolvedByGenre = new LinkedHashMap<>();
        for (String g : genres) {
            JSONObject opts = Browse.landpageOptions(g);
            optionsByGenre.put(g, opts);
            Map<String, LandpageChannels.Resolved> map = new LinkedHashMap<>();
            for (LandpageChannels.Resolved rc : LandpageChannels.resolveAll(opts)) {
                map.put(rc.channel.id, rc);
            }
            resolvedByGenre.put(g, map);
        }
        CategoryQueryBuilder.BuiltQuery built =
                CategoryQueryBuilder.build(state, optionsByGenre, resolvedByGenre);
        if (built.specs.isEmpty()) return null;
        return new FeedChannel(state, built.specs, built.label, built.filterLines, true);
    }

    public synchronized FeedApi.Result next() throws Exception {
        refreshHistoryQueriesIfNeeded();
        if (!seedConsumed) {
            seedConsumed = true;
            if (channel != null && !channel.seedItems.isEmpty()) {
                FeedApi.Result out = new FeedApi.Result();
                out.items.addAll(channel.seedItems);
                out.more = pager != null && pager.hasMorePending();
                out.session = "";
                return out;
            }
        }
        LandpageMergePager.PageResult page = pager.loadNextPage(18);
        FeedApi.Result out = new FeedApi.Result();
        out.items.addAll(page.items);
        out.more = page.more;
        out.session = "";
        return out;
    }

    public synchronized void reset() {
        if (pager != null) pager.cancel();
        seedConsumed = true;
        pager = newPager();
    }
}
