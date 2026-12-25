package ink.pengfei.lvguo.feed;

import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import ink.pengfei.lvguo.model.Series;
import ink.pengfei.lvguo.net.Browse;

/**
 * TV 分类页合并分页器：把频道的多个单值子句/多个 genre 并发请求，按轮询穿插合并并去重。
 * 每个查询独立维护 genre/cursor/session/more；Core 仍只负责单次 landpage.list 请求。
 */
public final class LandpageMergePager {
    private static final int MAX_ROUNDS = 4;
    private static final int MAX_CLAUSE_CONCURRENCY = 4;

    private static final ExecutorService CLAUSE_POOL = Executors.newFixedThreadPool(
            MAX_CLAUSE_CONCURRENCY,
            r -> {
                Thread t = new Thread(r, "landpage-clause");
                t.setDaemon(true);
                return t;
            });

    public static final class QuerySpec {
        public final String genre;
        public final JSONObject selected;

        public QuerySpec(String genre, JSONObject selected) {
            this.genre = genre == null || genre.isEmpty() ? "short_play" : genre;
            this.selected = selected == null ? new JSONObject() : selected;
        }
    }

    public static final class PageResult {
        public final List<Series> items;
        public final boolean more;

        PageResult(List<Series> items, boolean more) {
            this.items = items;
            this.more = more;
        }
    }

    private static final class ClauseState {
        final String genre;
        final JSONObject selected;
        int cursor;
        String session = "";
        boolean more = true;
        boolean failed;
        final ArrayDeque<Series> queue = new ArrayDeque<>();

        ClauseState(String genre, JSONObject selected) {
            this.genre = genre;
            this.selected = selected;
        }

        ClauseState(ClauseState other) {
            this.genre = other.genre;
            this.selected = other.selected;
            this.cursor = other.cursor;
            this.session = other.session;
            this.more = other.more;
            this.failed = other.failed;
            this.queue.addAll(other.queue);
        }
    }

    private final List<ClauseState> states = new ArrayList<>();
    private final Set<String> seen = new LinkedHashSet<>();
    private final String orient;
    private volatile boolean cancelled;

    public LandpageMergePager(List<QuerySpec> queries, String orient) {
        this.orient = orient == null || orient.isEmpty() ? "all" : orient;
        if (queries != null) {
            for (QuerySpec q : queries) {
                if (q == null) continue;
                states.add(new ClauseState(q.genre, q.selected));
            }
        }
    }

    public void cancel() {
        cancelled = true;
    }

    /** 复制当前分页状态，供分类刷剧从已加载位置继续翻页。 */
    public LandpageMergePager snapshot() {
        return new LandpageMergePager(this);
    }

    private LandpageMergePager(LandpageMergePager other) {
        this.orient = other.orient;
        for (ClauseState st : other.states) {
            states.add(new ClauseState(st));
        }
        seen.addAll(other.seen);
    }

    public boolean hasMorePending() {
        return hasMore();
    }

    public boolean isCancelled() {
        return cancelled;
    }

    private boolean accept(Series item) {
        if (item == null) return false;
        if ("vertical".equals(orient)) return item.vertical;
        if ("horizontal".equals(orient)) return !item.vertical;
        return true;
    }

    /** 同步加载一页；调用方放到 IO 线程执行。 */
    public PageResult loadNextPage(int pageSize) throws Exception {
        if (cancelled) return new PageResult(Collections.emptyList(), false);
        int want = Math.max(1, pageSize);
        List<Series> out = new ArrayList<>();
        drain(out, want);

        int rounds = 0;
        Exception lastError = null;
        Set<ClauseState> failedThisCall = new HashSet<>();
        while (!cancelled && out.size() < want && rounds < MAX_ROUNDS && hasMore()) {
            List<ClauseState> active = new ArrayList<>();
            for (ClauseState st : states) {
                if (st.more && st.queue.isEmpty() && !failedThisCall.contains(st)) {
                    active.add(st);
                }
            }
            if (active.isEmpty()) break;

            int remaining = want - out.size();
            int per = Math.max(4, (remaining + active.size() - 1) / active.size());
            per = Math.min(per, 18);

            Map<ClauseState, Future<Browse.Result>> futures = new LinkedHashMap<>();
            for (ClauseState st : active) {
                final ClauseState state = st;
                final int limit = per;
                futures.put(state, CLAUSE_POOL.submit(() -> {
                    if (cancelled) return null;
                    Browse.Result r = Browse.landpagePage(
                            state.genre, state.selected, state.cursor, state.session, null, limit);
                    return cancelled ? null : r;
                }));
            }

            boolean anySuccess = false;
            for (Map.Entry<ClauseState, Future<Browse.Result>> e : futures.entrySet()) {
                ClauseState st = e.getKey();
                try {
                    Browse.Result r = e.getValue().get();
                    if (cancelled) return new PageResult(Collections.emptyList(), false);
                    if (r == null) {
                        st.failed = true;
                        failedThisCall.add(st);
                        continue;
                    }
                    anySuccess = true;
                    st.failed = false;
                    st.cursor = r.next;
                    st.session = r.session == null ? "" : r.session;
                    st.more = r.more;
                    for (Series item : r.items) {
                        if (item == null || item.seriesId == null || item.seriesId.isEmpty()) continue;
                        if (!accept(item)) continue;
                        if (seen.add(item.seriesId)) st.queue.addLast(item);
                    }
                } catch (Exception ex) {
                    if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                    st.failed = true;
                    failedThisCall.add(st);
                    lastError = ex;
                }
            }

            if (cancelled) return new PageResult(Collections.emptyList(), false);
            drain(out, want);
            rounds++;
            if (out.size() >= want) break;
            if (!anySuccess) {
                if (out.isEmpty() && lastError != null) throw lastError;
                break;
            }
        }

        boolean more = hasMore();
        if (out.isEmpty() && lastError != null && more) throw lastError;
        return new PageResult(out, more);
    }

    private void drain(List<Series> out, int want) {
        boolean progressed = true;
        while (out.size() < want && progressed) {
            progressed = false;
            for (ClauseState st : states) {
                if (out.size() >= want) break;
                Series s = st.queue.pollFirst();
                if (s != null) {
                    out.add(s);
                    progressed = true;
                }
            }
        }
    }

    private boolean hasMore() {
        for (ClauseState st : states) {
            if (st.more || !st.queue.isEmpty()) return true;
        }
        return false;
    }
}
