package ink.pengfei.lvguo.feed;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ink.pengfei.lvguo.ui.IconView;
import ink.pengfei.lvguo.ui.Ui;
import ink.pengfei.lvguo.ui.widget.FocusScrollView;

/**
 * 刷剧侧边栏外壳与两套内容：标准刷剧（类型 / 播放单 / 换一批）和分类刷剧
 * （左：收藏 + 最近筛选历史；右：当前剧集列表，中间竖线分隔）。
 */
public final class FeedSidebar {
    public interface Listener {
        void onSelectType(String type);
        void onSelectPlaylist(String playlist);
        void onRefresh();
        void onClosed();
        void onSelectCategoryHistory(String key);
        void onSelectCategoryIndex(int index);
        void onLoadMore();
        void onToggleCategoryFavorite(String key);
    }

    private static final int WIDTH_DP = 150;
    private static final int FALLBACK_LEFT_DP = 28;
    private static final int CHIP_WIDTH_DP = 64;
    private static final int CHIP_HEIGHT_DP = 28;
    private static final int ITEM_GAP_DP = 2;
    private static final int GROUP_GAP_DP = 22;
    private static final int TOP_PAD_DP = 50;
    private static final int RADIUS_DP = 8;
    private static final int CATEGORY_HISTORY_W_DP = 240;
    private static final int CATEGORY_FEED_W_DP = 380;
    private static final int CATEGORY_DIVIDER_GAP_DP = 8;
    private static final int CATEGORY_ROW_H_DP = 36;
    private static final int CATEGORY_ROW_GAP_DP = 4;
    private static final int CATEGORY_STAR_W_DP = 26;
    private static final int CATEGORY_BOTTOM_INSET_DP = 200;
    private static final int COLOR_FOCUS_BG = 0xFFFFFFFF;
    private static final int COLOR_FOCUS_TEXT = 0xFF111113;
    private static final int COLOR_TEXT = 0xFFFFFFFF;
    private static final int COLOR_LABEL = 0x99FFFFFF;
    private static final int COLOR_DIVIDER = 0x33FFFFFF;
    private static final long HIDE_MS = 4500L;
    private static final long BLINK_MS = 600L;
    private static final float BLINK_ALPHA = 0.35f;

    private final Activity activity;
    private final FrameLayout root;
    private final int insertIndex;
    private final int contentLeftPx;
    private final Listener listener;
    private final String[][] types;
    private final String[][] playlists;
    private View layerAnchor;
    private boolean overlayAboveAnchor;

    private FrameLayout overlay;
    private LinearLayout content, standardContent, categoryContent;
    private CategoryScrollView historyScroll, feedScroll;
    private LinearLayout historyColumn, feedColumn;
    private final Map<String, TextView> typeButtons = new LinkedHashMap<>();
    private final Map<String, TextView> playlistButtons = new LinkedHashMap<>();
    private final List<View> navItems = new ArrayList<>();
    private View refreshButton, blinkTarget;
    private IconView refreshIcon;
    private ObjectAnimator blinkAnimator;
    private boolean loading, pendingRefresh, closing, categoryMode;
    private int animToken, loadToken = -1;
    private String activeType = "all", activePlaylist = "recommend";
    private final Runnable hideTask = () -> { if (isOpen()) close(); };

    private static final class CategoryRow {
        final HorizontalScrollView scroll;
        final TextView text;
        final TextView star;
        final View container;
        final String key;
        final int index;
        final boolean history;
        final boolean loadMore;
        final boolean favorite;
        boolean selected;
        ObjectAnimator scrollAnim;

        CategoryRow(HorizontalScrollView scroll, TextView text, TextView star, View container,
                    String key, int index, boolean history, boolean loadMore, boolean favorite) {
            this.scroll = scroll;
            this.text = text;
            this.star = star;
            this.container = container;
            this.key = key;
            this.index = index;
            this.history = history;
            this.loadMore = loadMore;
            this.favorite = favorite;
        }
    }

    private final List<CategoryRow> historyRows = new ArrayList<>();
    private final List<CategoryRow> feedRows = new ArrayList<>();
    private final List<String> renderedFeedTitles = new ArrayList<>();
    private String renderedHistorySig = "";
    private String renderedFeedSig = "";
    private String activeHistoryKey = "";
    private int currentFeedIndex = -1;
    private boolean categoryHasMore;
    private boolean lastFocusHistory;
    private String lastFocusKey = "";
    private int lastFocusIndex = -2;
    private boolean lastFocusLoadMore;
    private boolean lastFocusStar;
    private String pendingHistoryTextFocusKey = "";

    private static final class CategoryScrollView extends FocusScrollView {
        final int bottomInset;
        boolean suppressAutoScroll;

        CategoryScrollView(Context context, int bottomInset) {
            super(context);
            this.bottomInset = bottomInset;
        }

        @Override
        public void scrollFocusedChildIntoView(View focused) {
            if (suppressAutoScroll || focused == null) return;
            scrollRectIntoInsetView(focused);
        }

        @Override
        public boolean requestChildRectangleOnScreen(View child, Rect rectangle, boolean immediate) {
            if (suppressAutoScroll || child == null || rectangle == null) return false;
            Rect rect = new Rect(rectangle);
            offsetDescendantRectToMyCoords(child, rect);
            int delta = deltaForInset(rect);
            if (delta == 0) return false;
            if (immediate) scrollBy(0, delta);
            else smoothScrollBy(0, delta);
            return true;
        }

        private void scrollRectIntoInsetView(View focused) {
            Rect rect = new Rect(0, 0, focused.getWidth(), focused.getHeight());
            offsetDescendantRectToMyCoords(focused, rect);
            int delta = deltaForInset(rect);
            if (delta != 0) smoothScrollBy(0, delta);
        }

        private int deltaForInset(Rect rect) {
            int scrollY = getScrollY();
            int screenTop = scrollY;
            int screenBottom = scrollY + Math.max(0, getHeight() - bottomInset);
            if (rect.bottom > screenBottom && rect.top > screenTop) {
                return rect.bottom - screenBottom;
            }
            if (rect.top < screenTop && rect.bottom < screenBottom) {
                return rect.top - screenTop;
            }
            return 0;
        }
    }

    public FeedSidebar(Activity activity, FrameLayout root, int insertIndex, int contentLeftPx,
                       String[][] types, String[][] playlists, Listener listener) {
        this.activity = activity;
        this.root = root;
        this.insertIndex = insertIndex;
        this.contentLeftPx = contentLeftPx;
        this.types = types;
        this.playlists = playlists;
        this.listener = listener;
    }

    /** 设置侧边栏层级锚点：普通模式在锚点下方（底栏压住侧边栏），分类模式在锚点上方（侧边栏压住底栏）。 */
    public void setLayerAnchor(View anchor) {
        layerAnchor = anchor;
    }

    public void build() {
        overlay = new FrameLayout(activity);
        overlay.setVisibility(View.GONE);
        overlay.setAlpha(1f);
        closing = false;
        animToken++;
        overlay.setOnClickListener(v -> close());

        content = Ui.column(activity);
        content.setClickable(true);
        content.setFocusable(false);
        content.setBackground(sidebarGradient());
        content.setPadding(contentLeftPx, dp(TOP_PAD_DP), dp(12), dp(16));

        standardContent = Ui.column(activity);
        buildStandardContent();
        content.addView(standardContent, new LinearLayout.LayoutParams(-1, -2));

        categoryContent = Ui.row(activity);
        categoryContent.setVisibility(View.GONE);
        categoryContent.setGravity(Gravity.TOP);
        historyColumn = Ui.column(activity);
        feedColumn = Ui.column(activity);
        historyColumn.setPadding(0, 0, 0, dp(CATEGORY_BOTTOM_INSET_DP + 8));
        feedColumn.setPadding(0, 0, 0, dp(CATEGORY_BOTTOM_INSET_DP + 8));
        historyScroll = new CategoryScrollView(activity, dp(CATEGORY_BOTTOM_INSET_DP));
        configureCategoryScroll(historyScroll);
        historyScroll.addView(historyColumn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        feedScroll = new CategoryScrollView(activity, dp(CATEGORY_BOTTOM_INSET_DP));
        configureCategoryScroll(feedScroll);
        feedScroll.addView(feedColumn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        categoryContent.addView(historyScroll,
                new LinearLayout.LayoutParams(dp(CATEGORY_HISTORY_W_DP), ViewGroup.LayoutParams.MATCH_PARENT));
        View divider = new View(activity);
        divider.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT);
        dlp.leftMargin = dp(CATEGORY_DIVIDER_GAP_DP);
        dlp.rightMargin = dp(CATEGORY_DIVIDER_GAP_DP);
        categoryContent.addView(divider, dlp);
        categoryContent.addView(feedScroll,
                new LinearLayout.LayoutParams(dp(CATEGORY_FEED_W_DP), ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(categoryContent, new LinearLayout.LayoutParams(-1, -1));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(dp(WIDTH_DP), -1, Gravity.START | Gravity.TOP);
        overlay.addView(content, panelLp);
        root.addView(overlay, Math.max(0, insertIndex), new FrameLayout.LayoutParams(-1, -1));
        applyPaint();
    }

    private void configureCategoryScroll(CategoryScrollView sv) {
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setFocusable(false);
        sv.setClipToPadding(true);
        sv.setClipChildren(true);
    }

    private void buildStandardContent() {
        navItems.clear();
        typeButtons.clear();
        playlistButtons.clear();
        TextView heading = text("频道", 20, COLOR_TEXT, true);
        heading.setIncludeFontPadding(false);
        heading.setGravity(Gravity.CENTER);
        standardContent.addView(heading, new LinearLayout.LayoutParams(dp(CHIP_WIDTH_DP), -2));
        addLabel("体裁");
        for (String[] item : types) addOption(item[0], item[1], typeButtons, false);
        addLabel("播放单");
        for (String[] item : playlists) addOption(item[0], item[1], playlistButtons, true);
        addLabel("换一批");
        FrameLayout refresh = new FrameLayout(activity);
        refresh.setFocusable(true);
        refresh.setFocusableInTouchMode(true);
        refresh.setClickable(true);
        refresh.setContentDescription("换一批");
        if (Build.VERSION.SDK_INT >= 26) refresh.setDefaultFocusHighlightEnabled(false);
        refreshIcon = new IconView(activity, IconView.REFRESH, 20);
        refresh.addView(refreshIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        refresh.setOnFocusChangeListener((v, h) -> {
            paintRefresh();
            if (h) scheduleHide();
        });
        refresh.setOnClickListener(v -> {
            if (loading || closing) return;
            beginLoad(refreshButton, true);
            listener.onRefresh();
        });
        refreshButton = refresh;
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(dp(CHIP_WIDTH_DP), dp(CHIP_HEIGHT_DP));
        refreshLp.topMargin = dp(ITEM_GAP_DP);
        standardContent.addView(refresh, refreshLp);
        navItems.add(refresh);
    }

    private void addLabel(String label) {
        TextView view = text(label, 11, COLOR_LABEL, false);
        view.setIncludeFontPadding(false);
        view.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(CHIP_WIDTH_DP), -2);
        lp.topMargin = dp(GROUP_GAP_DP);
        standardContent.addView(view, lp);
    }

    private void addOption(final String id, String label, final Map<String, TextView> buttons, final boolean playlist) {
        TextView chip = sidebarChip(label);
        chip.setOnClickListener(v -> {
            if (loading || closing) return;
            if (playlist) {
                if (id.equals(activePlaylist)) { close(); return; }
                beginLoad(chip, false);
                listener.onSelectPlaylist(id);
                return;
            }
            if (id.equals(activeType)) { applyPaint(); scheduleHide(); return; }
            beginLoad(chip, false);
            listener.onSelectType(id);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(CHIP_WIDTH_DP), dp(CHIP_HEIGHT_DP));
        lp.topMargin = dp(ITEM_GAP_DP);
        standardContent.addView(chip, lp);
        buttons.put(id, chip);
        navItems.add(chip);
    }

    private TextView sidebarChip(String label) {
        TextView chip = text(label, 15, COLOR_TEXT, false);
        chip.setSingleLine(true);
        chip.setFocusable(true);
        chip.setFocusableInTouchMode(true);
        chip.setClickable(true);
        chip.setGravity(Gravity.CENTER);
        chip.setIncludeFontPadding(false);
        Ui.padding(chip, 4, 0, 4, 0);
        if (Build.VERSION.SDK_INT >= 26) chip.setDefaultFocusHighlightEnabled(false);
        chip.setOnFocusChangeListener((v, h) -> {
            applyPaint();
            if (h) scheduleHide();
        });
        return chip;
    }

    /** 标准刷剧模式。 */
    public void paint(boolean category, String type, String playlist, List<String> lines) {
        if (category) return;
        categoryMode = false;
        activeType = type == null ? "all" : type;
        activePlaylist = playlist == null ? "recommend" : playlist;
        applyPaint();
    }

    /** 分类刷剧模式：左列收藏 + 最近历史，右列当前剧集列表。 */
    public void paintCategory(List<CategoryFeedHistory.Record> favorites,
                              List<CategoryFeedHistory.Record> recent,
                              List<String> feedTitles, int currentIndex, String activeKey,
                              boolean hasMore) {
        categoryMode = true;
        activeHistoryKey = activeKey == null ? "" : activeKey;
        currentFeedIndex = currentIndex;
        categoryHasMore = hasMore;
        List<CategoryFeedHistory.Record> favs = favorites == null ? new ArrayList<>() : favorites;
        List<CategoryFeedHistory.Record> recs = recent == null ? new ArrayList<>() : recent;
        List<String> fs = feedTitles == null ? new ArrayList<>() : new ArrayList<>(feedTitles);

        StringBuilder hsig = new StringBuilder();
        for (CategoryFeedHistory.Record r : favs) {
            if (r == null) continue;
            hsig.append('F').append(r.key).append('\u0001').append(r.label).append('\u0002');
        }
        hsig.append('\u0003');
        for (CategoryFeedHistory.Record r : recs) {
            if (r == null) continue;
            hsig.append('R').append(r.key).append('\u0001').append(r.label).append('\u0002');
        }
        StringBuilder fsig = new StringBuilder();
        for (String t : fs) fsig.append(t == null ? "" : t).append('\u0002');
        fsig.append(hasMore ? "M" : "E");

        boolean historyChanged = !hsig.toString().equals(renderedHistorySig);
        boolean feedChanged = !fsig.toString().equals(renderedFeedSig);
        if (historyChanged) {
            int feedY = feedScroll.getScrollY();
            CategoryRow focusRow = focusedCategoryRow();
            boolean starFocus = focusRow != null && focusRow.star != null && focusRow.star.hasFocus();
            boolean forceText = isPendingHistoryTextFocus(focusRow);
            cancelRowAnimations();
            rebuildCategoryColumns(favs, recs, fs, hasMore);
            renderedHistorySig = hsig.toString();
            renderedFeedSig = fsig.toString();
            renderedFeedTitles.clear();
            renderedFeedTitles.addAll(fs);
            if (focusRow != null) restoreCategoryFocus(focusRow, starFocus && !forceText);
            if (forceText) pendingHistoryTextFocusKey = "";
            if (focusRow == null || focusRow.history) {
                feedScroll.post(() -> feedScroll.scrollTo(0, feedY));
            }
        } else if (feedChanged) {
            if (isAppendOnly(renderedFeedTitles, fs)) {
                appendFeedRows(fs, hasMore);
            } else {
                CategoryRow focusRow = focusedCategoryRow();
                boolean starFocus = focusRow != null && focusRow.star != null && focusRow.star.hasFocus();
                boolean forceText = isPendingHistoryTextFocus(focusRow);
                cancelRowAnimations();
                rebuildFeedColumn(fs, hasMore);
                renderedFeedSig = fsig.toString();
                renderedFeedTitles.clear();
                renderedFeedTitles.addAll(fs);
                if (focusRow != null) restoreCategoryFocus(focusRow, starFocus && !forceText);
                if (forceText) pendingHistoryTextFocusKey = "";
            }
        }
        paintCategoryRows();
        applyPaint();
    }

    private static boolean isAppendOnly(List<String> oldList, List<String> newList) {
        if (newList.size() < oldList.size()) return false;
        for (int i = 0; i < oldList.size(); i++) {
            String a = oldList.get(i) == null ? "" : oldList.get(i);
            String b = newList.get(i) == null ? "" : newList.get(i);
            if (!a.equals(b)) return false;
        }
        return true;
    }

    private void appendFeedRows(List<String> feedTitles, boolean hasMore) {
        int savedY = feedScroll.getScrollY();
        CategoryRow focusRow = focusedCategoryRow();
        boolean focusWasLoadMore = focusRow != null && focusRow.loadMore;
        int oldCount = renderedFeedTitles.size();
        removeLoadMoreRow();
        int newCount = feedTitles.size();
        CategoryRow firstNew = null;
        for (int i = oldCount; i < newCount; i++) {
            String title = feedTitles.get(i);
            if (title == null) title = "";
            CategoryRow row = addCategoryRow(feedColumn, false, false, false, null, i, title);
            feedRows.add(row);
            if (firstNew == null) firstNew = row;
        }
        if (hasMore) {
            feedRows.add(addCategoryRow(feedColumn, false, true, false, null, -2, "加载更多"));
        }
        renderedFeedTitles.clear();
        renderedFeedTitles.addAll(feedTitles);
        renderedFeedSig = feedSig(feedTitles, hasMore);
        if (focusWasLoadMore) {
            CategoryRow target = firstNew;
            if (target == null) {
                for (CategoryRow r : feedRows) if (!r.loadMore) target = r;
            }
            if (target == null && !feedRows.isEmpty()) target = feedRows.get(0);
            if (target != null) focusCategoryRow(target, false);
        }
        feedScroll.post(() -> feedScroll.scrollTo(0, savedY));
    }

    private String feedSig(List<String> titles, boolean hasMore) {
        StringBuilder fsig = new StringBuilder();
        for (String t : titles) fsig.append(t == null ? "" : t).append('\u0002');
        fsig.append(hasMore ? "M" : "E");
        return fsig.toString();
    }

    private void removeLoadMoreRow() {
        for (int i = feedRows.size() - 1; i >= 0; i--) {
            CategoryRow r = feedRows.get(i);
            if (!r.loadMore) continue;
            feedRows.remove(i);
            if (r.container != null) feedColumn.removeView(r.container);
            else feedColumn.removeView(r.scroll);
        }
    }

    private CategoryRow focusedCategoryRow() {
        for (CategoryRow r : historyRows) {
            if (r.text.hasFocus() || (r.star != null && r.star.hasFocus())) return r;
        }
        for (CategoryRow r : feedRows) if (r.text.hasFocus()) return r;
        return null;
    }

    private void rememberCategoryFocus(CategoryRow row, boolean star) {
        if (row == null) return;
        lastFocusHistory = row.history;
        lastFocusKey = row.key == null ? "" : row.key;
        lastFocusIndex = row.index;
        lastFocusLoadMore = row.loadMore;
        lastFocusStar = star;
    }

    private CategoryRow lastFocusedCategoryRow() {
        if (lastFocusHistory) {
            for (CategoryRow r : historyRows) {
                if (r.key != null && r.key.equals(lastFocusKey)) return r;
            }
            if (!historyRows.isEmpty()) return historyRows.get(0);
        } else {
            if (lastFocusLoadMore) {
                for (CategoryRow r : feedRows) if (r.loadMore) return r;
            }
            for (CategoryRow r : feedRows) {
                if (!r.loadMore && r.index == lastFocusIndex) return r;
            }
            if (!feedRows.isEmpty()) {
                int idx = lastFocusIndex < 0 ? 0 : Math.min(lastFocusIndex, feedRows.size() - 1);
                return feedRows.get(idx);
            }
            if (!historyRows.isEmpty()) return historyRows.get(0);
        }
        return null;
    }

    private void scrollFeedToCurrent() {
        if (!categoryMode || currentFeedIndex < 0) return;
        CategoryRow target = findFeedRow(currentFeedIndex);
        if (target == null) return;
        View rowView = target.container != null ? target.container : target.scroll;
        int rowTop = rowView.getTop();
        int viewport = Math.max(0, feedScroll.getHeight() - dp(CATEGORY_BOTTOM_INSET_DP));
        int desired = rowTop - Math.max(0, (viewport - rowView.getHeight()) / 3);
        int max = Math.max(0, feedColumn.getHeight() - feedScroll.getHeight());
        desired = Math.max(0, Math.min(max, desired));
        feedScroll.scrollTo(0, desired);
    }

    private void scrollHistoryToActive() {
        if (!categoryMode) return;
        CategoryRow target = findHistoryRow(activeHistoryKey);
        if (target == null) {
            for (CategoryRow row : historyRows) {
                if (row.selected) { target = row; break; }
            }
        }
        int viewport = Math.max(0, historyScroll.getHeight() - dp(CATEGORY_BOTTOM_INSET_DP));
        int max = Math.max(0, historyColumn.getHeight() - historyScroll.getHeight());
        int desired = 0;
        if (target != null && viewport > 0) {
            View rowView = target.container != null ? target.container : target.scroll;
            int rowTop = rowView.getTop();
            int rowBottom = rowTop + rowView.getHeight();
            if (rowBottom > viewport) desired = rowBottom - viewport;
            else if (rowTop < 0) desired = rowTop;
        }
        desired = Math.max(0, Math.min(max, desired));
        historyScroll.scrollTo(0, desired);
    }

    private void restoreCategoryFocus(CategoryRow old, boolean starFocus) {
        CategoryRow target = null;
        if (old.history) {
            for (CategoryRow r : historyRows) if (r.key.equals(old.key)) { target = r; break; }
            if (target == null && !historyRows.isEmpty()) target = historyRows.get(0);
        } else if (old.loadMore) {
            for (CategoryRow r : feedRows) if (r.loadMore) { target = r; break; }
            if (target == null && !feedRows.isEmpty()) target = feedRows.get(feedRows.size() - 1);
        } else {
            for (CategoryRow r : feedRows) if (!r.loadMore && r.index == old.index) { target = r; break; }
            if (target == null && !feedRows.isEmpty()) {
                target = feedRows.get(Math.max(0, Math.min(feedRows.size() - 1, old.index)));
            }
        }
        if (target != null) focusCategoryRow(target, starFocus);
    }

    private void rebuildCategoryColumns(List<CategoryFeedHistory.Record> favorites,
                                        List<CategoryFeedHistory.Record> recent,
                                        List<String> feedTitles, boolean hasMore) {
        historyColumn.removeAllViews();
        feedColumn.removeAllViews();
        historyRows.clear();
        feedRows.clear();
        for (CategoryFeedHistory.Record rec : favorites) {
            if (rec == null) continue;
            historyRows.add(addCategoryRow(historyColumn, true, false, true, rec.key, -1, rec.label));
        }
        if (!favorites.isEmpty() && !recent.isEmpty()) {
            View line = new View(activity);
            line.setBackgroundColor(COLOR_DIVIDER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            lp.topMargin = dp(6);
            lp.bottomMargin = dp(6);
            historyColumn.addView(line, lp);
        }
        for (CategoryFeedHistory.Record rec : recent) {
            if (rec == null) continue;
            historyRows.add(addCategoryRow(historyColumn, true, false, false, rec.key, -1, rec.label));
        }
        rebuildFeedColumn(feedTitles, hasMore);
    }

    private void rebuildFeedColumn(List<String> feedTitles, boolean hasMore) {
        feedColumn.removeAllViews();
        feedRows.clear();
        for (int i = 0; i < feedTitles.size(); i++) {
            String title = feedTitles.get(i);
            if (title == null) title = "";
            feedRows.add(addCategoryRow(feedColumn, false, false, false, null, i, title));
        }
        if (hasMore) {
            feedRows.add(addCategoryRow(feedColumn, false, true, false, null, -2, "加载更多"));
        }
    }

    private CategoryRow addCategoryRow(LinearLayout column, boolean history, boolean loadMore,
                                       boolean favorite, String key, int index, String label) {
        int maxTextWidth = dp(history ? CATEGORY_HISTORY_W_DP - CATEGORY_STAR_W_DP : CATEGORY_FEED_W_DP);
        // 聚焦会切换粗体，按粗体宽度预留行宽，避免加粗后轻微溢出触发横向滚动位移
        TextView measure = text(label, 15, COLOR_TEXT, true);
        int textWidth = (int) Math.ceil(measure.getPaint().measureText(label == null ? "" : label)) + dp(20) + dp(1);
        int rowWidth = Math.max(dp(24), Math.min(maxTextWidth, textWidth));

        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFocusable(false);
        scroll.setClipToPadding(true);
        scroll.setClipChildren(true);
        TextView tv = text(label, 15, COLOR_TEXT, false);
        tv.setSingleLine(true);
        tv.setHorizontallyScrolling(true);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        Ui.padding(tv, 10, 0, 10, 0);
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setClickable(true);
        tv.setId(View.generateViewId());
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        scroll.addView(tv, tlp);

        TextView star = null;
        LinearLayout container = null;
        if (history) {
            container = Ui.row(activity);
            container.setGravity(Gravity.CENTER_VERTICAL);
            star = text(favorite ? "★" : "☆", 18, COLOR_TEXT, false);
            star.setIncludeFontPadding(false);
            star.setGravity(Gravity.CENTER);
            star.setFocusable(true);
            star.setFocusableInTouchMode(true);
            star.setClickable(true);
            star.setId(View.generateViewId());
            if (Build.VERSION.SDK_INT >= 26) star.setDefaultFocusHighlightEnabled(false);
            container.addView(star, new LinearLayout.LayoutParams(dp(CATEGORY_STAR_W_DP), dp(CATEGORY_ROW_H_DP)));
            container.addView(scroll, new LinearLayout.LayoutParams(rowWidth, dp(CATEGORY_ROW_H_DP)));
        }

        final CategoryRow row = new CategoryRow(scroll, tv, star, container, key, index, history, loadMore, favorite);
        final LinearLayout rowContainer = container;
        tv.setOnFocusChangeListener((v, has) -> {
            paintCategoryRow(row);
            if (row.scrollAnim != null) {
                row.scrollAnim.cancel();
                row.scrollAnim = null;
            }
            if (has) {
                rememberCategoryFocus(row, false);
                scheduleHide();
                scroll.post(() -> {
                    if (!tv.hasFocus()) return;
                    int max = Math.max(0, tv.getWidth() - scroll.getWidth());
                    if (max <= dp(3)) {
                        scroll.scrollTo(0, 0);
                        return;
                    }
                    row.scrollAnim = ObjectAnimator.ofInt(scroll, "scrollX", 0, max);
                    row.scrollAnim.setDuration(Math.min(900, Math.max(320, max * 2)));
                    row.scrollAnim.start();
                });
            } else {
                scroll.scrollTo(0, 0);
            }
        });
        tv.setOnClickListener(v -> {
            if (closing) return;
            if (loadMore) {
                listener.onLoadMore();
                scheduleHide();
                return;
            }
            close();
            if (history) listener.onSelectCategoryHistory(key);
            else listener.onSelectCategoryIndex(index);
        });
        if (star != null) {
            star.setOnFocusChangeListener((v, has) -> {
                paintCategoryRow(row);
                if (has) {
                    rememberCategoryFocus(row, true);
                    scheduleHide();
                }
            });
            star.setOnClickListener(v -> {
                if (closing) return;
                pendingHistoryTextFocusKey = key == null ? "" : key;
                listener.onToggleCategoryFavorite(key);
                if (!pendingHistoryTextFocusKey.isEmpty()) {
                    focusHistoryText(pendingHistoryTextFocusKey);
                    pendingHistoryTextFocusKey = "";
                }
                scheduleHide();
            });
        }

        LinearLayout.LayoutParams lp;
        if (history) {
            lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(CATEGORY_ROW_H_DP));
            if (column.getChildCount() > 0) lp.topMargin = dp(CATEGORY_ROW_GAP_DP);
            column.addView(rowContainer, lp);
        } else {
            lp = new LinearLayout.LayoutParams(rowWidth, dp(CATEGORY_ROW_H_DP));
            if (column.getChildCount() > 0) lp.topMargin = dp(CATEGORY_ROW_GAP_DP);
            column.addView(scroll, lp);
        }
        return row;
    }

    private void cancelRowAnimations() {
        for (CategoryRow r : historyRows) if (r.scrollAnim != null) { r.scrollAnim.cancel(); r.scrollAnim = null; }
        for (CategoryRow r : feedRows) if (r.scrollAnim != null) { r.scrollAnim.cancel(); r.scrollAnim = null; }
    }

    private void resetCategoryRowScrolls() {
        cancelRowAnimations();
        for (CategoryRow r : historyRows) r.scroll.scrollTo(0, 0);
        for (CategoryRow r : feedRows) r.scroll.scrollTo(0, 0);
    }

    private void paintCategoryRows() {
        for (CategoryRow row : historyRows) {
            row.selected = row.key != null && row.key.equals(activeHistoryKey);
            paintCategoryRow(row);
        }
        for (CategoryRow row : feedRows) {
            row.selected = !row.loadMore && row.index == currentFeedIndex;
            paintCategoryRow(row);
        }
    }

    private void paintCategoryRow(CategoryRow row) {
        boolean textFocus = row.text.hasFocus();
        boolean starFocus = row.star != null && row.star.hasFocus();
        if (textFocus) {
            row.scroll.setBackground(Ui.round(activity, COLOR_FOCUS_BG, RADIUS_DP));
            row.text.setTextColor(COLOR_FOCUS_TEXT);
            row.text.setTypeface(null, Typeface.BOLD);
        } else {
            row.scroll.setBackground(null);
            row.text.setTextColor(row.selected ? Ui.PRIMARY : COLOR_TEXT);
            row.text.setTypeface(null, row.selected ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (row.star != null) {
            row.star.setText(row.favorite ? "★" : "☆");
            if (starFocus) {
                row.star.setBackground(Ui.round(activity, COLOR_FOCUS_BG, RADIUS_DP));
                row.star.setTextColor(COLOR_FOCUS_TEXT);
                row.star.setAlpha(1f);
            } else {
                row.star.setBackground(null);
                if (row.favorite) {
                    row.star.setTextColor(COLOR_TEXT);
                    row.star.setAlpha(1f);
                } else if (textFocus) {
                    row.star.setTextColor(COLOR_TEXT);
                    row.star.setAlpha(0.75f);
                } else {
                    row.star.setTextColor(COLOR_TEXT);
                    row.star.setAlpha(0f);
                }
            }
        }
    }

    private void focusCategoryRow(CategoryRow row, boolean focusStar) {
        if (row == null) return;
        View target = focusStar && row.star != null ? row.star : row.text;
        target.setFocusableInTouchMode(true);
        target.requestFocus();
        overlay.post(() -> {
            if (isOpen() && target.isAttachedToWindow()) target.requestFocus();
        });
    }

    private boolean isPendingHistoryTextFocus(CategoryRow row) {
        return row != null && row.history && !pendingHistoryTextFocusKey.isEmpty()
                && pendingHistoryTextFocusKey.equals(row.key);
    }

    private CategoryRow findHistoryRow(String key) {
        if (key == null) return null;
        for (CategoryRow r : historyRows) {
            if (r.key != null && r.key.equals(key)) return r;
        }
        return null;
    }

    private void focusHistoryText(String key) {
        CategoryRow row = findHistoryRow(key);
        if (row != null) focusCategoryRow(row, false);
    }

    private CategoryRow findFeedRow(int index) {
        if (index < 0) return null;
        for (CategoryRow r : feedRows) {
            if (!r.loadMore && r.index == index) return r;
        }
        return null;
    }

    private CategoryRow findCategoryRow(View view) {
        if (view == null) return null;
        for (CategoryRow r : historyRows) {
            if (r.text == view || (r.star != null && r.star == view)) return r;
        }
        for (CategoryRow r : feedRows) if (r.text == view) return r;
        return null;
    }

    private void applyPaint() {
        applyOverlayLayer();
        if (content != null) {
            ViewGroup.LayoutParams lp = content.getLayoutParams();
            int targetWidth = categoryMode ? categoryPanelWidth() : dp(WIDTH_DP);
            if (lp != null && lp.width != targetWidth) {
                lp.width = targetWidth;
                content.setLayoutParams(lp);
            }
        }
        if (standardContent != null) standardContent.setVisibility(categoryMode ? View.GONE : View.VISIBLE);
        if (categoryContent != null) categoryContent.setVisibility(categoryMode ? View.VISIBLE : View.GONE);
        for (Map.Entry<String, TextView> e : typeButtons.entrySet()) {
            paintButton(e.getValue(), !categoryMode && e.getKey().equals(activeType));
        }
        for (Map.Entry<String, TextView> e : playlistButtons.entrySet()) {
            paintButton(e.getValue(), !categoryMode && e.getKey().equals(activePlaylist));
        }
        paintRefresh();
    }

    private void applyOverlayLayer() {
        if (overlay == null || overlay.getParent() != root) return;
        boolean wantAbove = categoryMode;
        if (wantAbove == overlayAboveAnchor) return;
        View focused = overlay.findFocus();
        int visibility = overlay.getVisibility();
        ViewGroup.LayoutParams lp = overlay.getLayoutParams();
        root.removeView(overlay);
        int anchorIndex;
        if (layerAnchor != null && layerAnchor.getParent() == root) {
            anchorIndex = root.indexOfChild(layerAnchor);
        } else {
            anchorIndex = Math.min(Math.max(0, insertIndex), root.getChildCount());
        }
        int index = wantAbove ? anchorIndex + 1 : anchorIndex;
        index = Math.max(0, Math.min(index, root.getChildCount()));
        root.addView(overlay, index, lp != null ? lp : new FrameLayout.LayoutParams(-1, -1));
        overlay.setVisibility(visibility);
        overlayAboveAnchor = wantAbove;
        if (focused != null) {
            focused.requestFocus();
            overlay.post(() -> {
                if (isOpen() && focused.isAttachedToWindow()) focused.requestFocus();
            });
        }
    }

    private int categoryPanelWidth() {
        int inner = dp(CATEGORY_HISTORY_W_DP + CATEGORY_DIVIDER_GAP_DP * 2 + 1 + CATEGORY_FEED_W_DP + 12);
        int total = contentLeftPx + inner;
        int screen = activity.getResources().getDisplayMetrics().widthPixels;
        return Math.min(screen, total);
    }

    private void paintButton(TextView v, boolean selected) {
        if (v.hasFocus()) {
            v.setBackground(Ui.round(activity, COLOR_FOCUS_BG, RADIUS_DP));
            v.setTextColor(COLOR_FOCUS_TEXT);
            v.setTypeface(null, Typeface.BOLD);
        } else {
            v.setBackground(null);
            v.setTextColor(selected ? Ui.PRIMARY : COLOR_TEXT);
            v.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void paintRefresh() {
        if (refreshButton == null || refreshIcon == null) return;
        if (refreshButton.hasFocus()) {
            refreshButton.setBackground(Ui.round(activity, COLOR_FOCUS_BG, RADIUS_DP));
            refreshIcon.setColor(COLOR_FOCUS_TEXT);
        } else {
            refreshButton.setBackground(null);
            refreshIcon.setColor(COLOR_TEXT);
        }
    }

    private GradientDrawable sidebarGradient() {
        GradientDrawable gradient = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF2000000, 0xC2000000, 0x66000000, 0x00000000});
        gradient.setDither(true);
        return gradient;
    }

    public boolean isOpen() {
        return overlay != null && overlay.getVisibility() == View.VISIBLE && !closing;
    }

    public boolean isLoading() { return loading; }
    public boolean isClosing() { return closing; }

    public void open() {
        if (overlay == null || isOpen()) return;
        boolean reviving = overlay.getVisibility() == View.VISIBLE;
        cancelHide();
        stopBlink();
        closing = false;
        animToken++;
        applyPaint();
        overlay.animate().cancel();
        if (!reviving) overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(180).start();
        if (categoryMode) {
            CategoryRow current = findFeedRow(currentFeedIndex);
            if (current != null) focusCategoryRow(current, false);
            else if (!historyRows.isEmpty()) focusCategoryRow(historyRows.get(0), false);
            else if (!feedRows.isEmpty()) focusCategoryRow(feedRows.get(0), false);
            feedScroll.post(() -> {
                if (feedScroll.getHeight() <= 0) {
                    feedScroll.post(this::scrollFeedToCurrent);
                    return;
                }
                scrollFeedToCurrent();
            });
            historyScroll.post(() -> {
                if (historyScroll.getHeight() <= 0) {
                    historyScroll.post(this::scrollHistoryToActive);
                    return;
                }
                scrollHistoryToActive();
            });
        } else {
            TextView target = playlistButtons.get(activePlaylist) != null
                    ? playlistButtons.get(activePlaylist) : typeButtons.get(activeType);
            if (target != null) {
                target.setFocusableInTouchMode(true);
                target.requestFocus();
                overlay.post(() -> {
                    if (isOpen() && target.isAttachedToWindow()) target.requestFocus();
                });
            }
        }
        scheduleHide();
    }

    public void close() {
        if (!isOpen()) return;
        closing = true;
        cancelHide();
        stopBlink();
        loading = false;
        loadToken = -1;
        pendingRefresh = false;
        resetCategoryRowScrolls();
        applyPaint();
        int token = ++animToken;
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(180).withEndAction(() -> {
            if (token != animToken || !closing) return;
            closing = false;
            overlay.setVisibility(View.GONE);
            overlay.setAlpha(1f);
            root.requestFocus();
        }).start();
        listener.onClosed();
    }

    public void moveFocus(int delta) {
        if (categoryMode) {
            CategoryRow current = findCategoryRow(activity.getCurrentFocus());
            if (current == null) current = lastFocusedCategoryRow();
            if (current == null) {
                if (!historyRows.isEmpty()) focusCategoryRow(historyRows.get(0), false);
                else if (!feedRows.isEmpty()) focusCategoryRow(feedRows.get(0), false);
                return;
            }
            boolean onStar = current.star != null && current.star.hasFocus();
            List<CategoryRow> list = current.history ? historyRows : feedRows;
            if (list.isEmpty()) return;
            int idx = list.indexOf(current);
            if (idx < 0) idx = 0;
            else idx = Math.max(0, Math.min(list.size() - 1, idx + delta));
            CategoryRow target = list.get(idx);
            focusCategoryRow(target, onStar && target.star != null);
            return;
        }
        if (navItems.isEmpty()) return;
        View current = activity.getCurrentFocus();
        if (current == null) current = root.findFocus();
        int idx = navItems.indexOf(current);
        if (idx < 0) {
            View selected = playlistButtons.get(activePlaylist);
            idx = Math.max(0, navItems.indexOf(selected));
        } else idx += delta;
        idx = Math.max(0, Math.min(navItems.size() - 1, idx));
        View target = navItems.get(idx);
        if (target != null && target.isFocusable()) target.requestFocus();
        applyPaint();
    }

    public void moveHorizontal(int dir) {
        if (!categoryMode) return;
        CategoryRow current = findCategoryRow(activity.getCurrentFocus());
        if (current == null) current = lastFocusedCategoryRow();
        if (current == null) {
            if (!historyRows.isEmpty()) focusCategoryRow(historyRows.get(0), false);
            else if (!feedRows.isEmpty()) focusCategoryRow(feedRows.get(0), false);
            return;
        }
        boolean onStar = current.star != null && current.star.hasFocus();
        if (current.history) {
            if (onStar) {
                if (dir > 0) focusCategoryRow(current, false);
                return;
            }
            if (dir < 0) {
                if (current.star != null) focusCategoryRow(current, true);
                return;
            }
            if (feedRows.isEmpty()) return;
            CategoryRow target = findFeedRow(currentFeedIndex);
            if (target == null) {
                for (CategoryRow r : feedRows) if (!r.loadMore) { target = r; break; }
            }
            if (target == null) target = feedRows.get(0);
            focusCategoryRow(target, false);
        } else {
            if (dir >= 0) return;
            if (historyRows.isEmpty()) return;
            CategoryRow target = historyRows.get(0);
            for (CategoryRow r : historyRows) {
                if (r.selected) { target = r; break; }
            }
            focusCategoryRow(target, false);
        }
    }

    public void scheduleHide() {
        cancelHide();
        if (isOpen() && !loading) root.postDelayed(hideTask, HIDE_MS);
    }

    public void cancelHide() { root.removeCallbacks(hideTask); }

    public void noteLoadToken(int token) {
        if (loading && loadToken < 0) loadToken = token;
    }

    public boolean consumePendingRefresh() {
        boolean value = pendingRefresh;
        pendingRefresh = false;
        return value;
    }

    public void finishLoadFor(int token, boolean success) {
        if (!loading || loadToken != token) return;
        stopBlink();
        loading = false;
        loadToken = -1;
        pendingRefresh = false;
        applyPaint();
        if (success) close();
        else if (isOpen()) scheduleHide();
    }

    private void beginLoad(View target, boolean refresh) {
        loading = true;
        pendingRefresh = refresh;
        loadToken = -1;
        startBlink(target);
        cancelHide();
        paintRefresh();
    }

    private void startBlink(View target) {
        stopBlink();
        blinkTarget = target;
        if (target == null) return;
        target.setAlpha(1f);
        blinkAnimator = ObjectAnimator.ofFloat(target, "alpha", 1f, BLINK_ALPHA);
        blinkAnimator.setDuration(BLINK_MS);
        blinkAnimator.setRepeatCount(ValueAnimator.INFINITE);
        blinkAnimator.setRepeatMode(ValueAnimator.REVERSE);
        blinkAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        blinkAnimator.start();
    }

    private void stopBlink() {
        if (blinkAnimator != null) {
            blinkAnimator.cancel();
            blinkAnimator = null;
        }
        if (blinkTarget != null) {
            blinkTarget.setAlpha(1f);
            blinkTarget = null;
        }
    }

    /** 离开刷剧层时立即收起并清理状态，不走关闭动画。 */
    public void dismissImmediately() {
        stopBlink();
        loading = false;
        loadToken = -1;
        pendingRefresh = false;
        cancelHide();
        resetCategoryRowScrolls();
        closing = false;
        animToken++;
        if (overlay != null) {
            overlay.animate().cancel();
            overlay.setVisibility(View.GONE);
            overlay.setAlpha(1f);
        }
    }

    public void onDestroy() {
        cancelHide();
        stopBlink();
        resetCategoryRowScrolls();
        closing = false;
        animToken++;
        if (overlay != null) overlay.animate().cancel();
    }

    private TextView text(String label, int size, int color, boolean bold) {
        TextView v = new TextView(activity);
        v.setText(label == null ? "" : label);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Typeface.defaultFromStyle(bold ? Typeface.BOLD : Typeface.NORMAL));
        return v;
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
