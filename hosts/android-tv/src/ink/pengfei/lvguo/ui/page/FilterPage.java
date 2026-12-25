package ink.pengfei.lvguo.ui.page;
import android.view.*;
import android.widget.*;
import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.model.Series;
import ink.pengfei.lvguo.net.*;
import ink.pengfei.lvguo.ui.*;
import ink.pengfei.lvguo.ui.widget.CardActions;
import ink.pengfei.lvguo.ui.widget.CardGrid;
import ink.pengfei.lvguo.ui.widget.FocusScrollView;
import org.json.*;
import java.util.*;

/** 榜单页：体裁 + 榜单页签 + 分类榜单内容。 */
public final class FilterPage extends Page {
    private ScrollView scroll;
    private LinearLayout groups;
    private CardGrid grid;
    private TextView status, more;
    private View first;
    private String board = Repo.BOARD_RECOMMEND;
    private String session = UUID.randomUUID().toString();
    private int cursor, generation, nav;
    private boolean loading, started, hasMore = true;
    private final Set<String> seen = new HashSet<>();
    private final Map<TextView, String[]> chips = new LinkedHashMap<>();
    private JSONObject categoryOptions;
    private String contentType = "all";
    private int emptyPages;
    private boolean refocusType;

    @Override public boolean onBack() {
        if (scroll != null && scroll.getScrollY() > 0) {
            if (first != null) first.requestFocus();
            scroll.post(() -> scroll.smoothScrollTo(0, 0));
            return true;
        }
        return false;
    }

    @Override protected View build() {
        scroll = new FocusScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFocusable(false);
        LinearLayout col = Ui.column(ctx);
        Ui.padding(col, 48, 24, 48, 32);
        scroll.addView(col);

        LinearLayout header = Ui.row(ctx);
        TextView heading = Ui.text(ctx, "榜单", 26, Ui.TEXT, true);
        header.addView(heading, Ui.lp(-2, -2));
        LinearLayout.LayoutParams hl = Ui.lp(-1, -2);
        hl.bottomMargin = Ui.dp(ctx, 6);
        col.addView(header, hl);

        groups = Ui.column(ctx);
        groups.setClipChildren(false);
        groups.setClipToPadding(false);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.addView(groups, Ui.lp(-1, -2));
        addGroup("榜单", new String[]{"推荐", "热播", "新剧"},
                new String[]{Repo.BOARD_RECOMMEND, Repo.BOARD_HOT, Repo.BOARD_NEW}, true);
        groups.addView(new ink.pengfei.lvguo.ui.widget.SkeletonView(ctx,
                ink.pengfei.lvguo.ui.widget.SkeletonView.FILTERS, 4, 0, 4), Ui.lp(-1, -2));

        status = Ui.text(ctx, "", 13, Ui.TEXT_3, false);
        Ui.padding(status, 0, 16, 0, 16);
        col.addView(status);

        grid = new CardGrid(ctx, Ui.GRID_CARD_W, Ui.GRID_CARD_H, 18);
        grid.setLeftAligned(true);
        grid.setOnPick(host::openDetail);
        grid.setOnBindCard((card, s) -> {
            card.setOnHighlighted(() -> ink.pengfei.lvguo.media.PlaybackWarmup.schedule(s.seriesId));
            CardActions.playAndReview(host, card, s);
        });
        LinearLayout.LayoutParams gridLp = Ui.lp(-1, -2);
        gridLp.topMargin = Ui.dp(ctx, 18);
        col.addView(grid, gridLp);

        more = Ui.action(ctx, "继续加载", -1, false);
        more.setFocusable(false);
        more.setVisibility(View.GONE);
        grid.setOnNearEnd(this::load);
        more.setOnClickListener(v -> {
            if (categoryOptions == null) loadCategoryOptions();
            else load();
        });
        col.addView(more, Ui.lp(-1, Ui.dp(ctx, 46)));
        scroll.getViewTreeObserver().addOnScrollChangedListener(this::requestMoreIfNear);
        return scroll;
    }

    private void addGroup(String label, String[] names, String[] ids, boolean boards) {
        if ("画风".equals(label) || "剧集画风".equals(label)) return;
        if (!boards && !"体裁".equals(label) && !Arrays.asList(ids).contains("")) {
            String[] allNames = new String[names.length + 1];
            String[] allIds = new String[ids.length + 1];
            allNames[0] = "全部";
            allIds[0] = "";
            System.arraycopy(names, 0, allNames, 1, names.length);
            System.arraycopy(ids, 0, allIds, 1, ids.length);
            names = allNames;
            ids = allIds;
        }
        LinearLayout line = Ui.row(ctx);
        boolean bare = boards || "体裁".equals(label);
        TextView title = Ui.text(ctx, bare ? "" : label, 15, Ui.TEXT_3, false);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(title, Ui.lp(Ui.dp(ctx, bare ? 0 : 52), Ui.dp(ctx, boards ? 44 : 36)));

        HorizontalScrollView strip = new HorizontalScrollView(ctx);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setHorizontalFadingEdgeEnabled(false);
        strip.setOverScrollMode(View.OVER_SCROLL_NEVER);
        strip.setFocusable(false);
        LinearLayout row = Ui.row(ctx);
        Ui.padding(row, boards ? 0 : 4, boards ? 6 : 1, 8, boards ? 6 : 1);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        strip.setClipChildren(false);
        strip.setClipToPadding(false);
        strip.addView(row);
        line.addView(strip, Ui.lp(0, -2, 1));
        LinearLayout.LayoutParams lineLp = Ui.lp(-1, -2);
        lineLp.bottomMargin = Ui.dp(ctx, boards ? 10 : 0);
        if (boards) lineLp.leftMargin = -Ui.dp(ctx, 14);
        else if ("体裁".equals(label)) {
            lineLp.leftMargin = -Ui.dp(ctx, 14);
            lineLp.bottomMargin = Ui.dp(ctx, 4);
        }
        groups.addView(line, lineLp);

        for (int n = 0; n < names.length; n++) {
            final String id = ids[n];
            TextView chip = Ui.text(ctx, !boards && id.isEmpty() ? "全部" : names[n],
                    boards ? 18 : 15, Ui.TEXT_2, false);
            chip.setSingleLine(true);
            chip.setFocusable(true);
            chip.setId(View.generateViewId());
            Ui.padding(chip, boards ? 14 : 10, 0, boards ? 14 : 10, 0);
            chip.setIncludeFontPadding(false);
            chip.setMinHeight(0);
            chip.setGravity(Gravity.CENTER);
            chip.setLineSpacing(0, 1f);
            chips.put(chip, new String[]{boards ? "board" : "filter", id, label});
            chip.setOnFocusChangeListener((v, has) -> {
                paint();
                if (has) {
                    strip.post(() -> strip.smoothScrollTo(
                            Math.max(0, chip.getLeft() - (strip.getWidth() - chip.getWidth()) / 2), 0));
                    if (groups.indexOfChild(line) == 0)
                        scroll.postDelayed(() -> {
                            if (chip.hasFocus()) scroll.smoothScrollTo(0, 0);
                        }, 120);
                }
            });
            chip.setOnClickListener(v -> {
                if (id.equals("体裁".equals(label) ? contentType : board)) return;
                if ("体裁".equals(label)) {
                    contentType = id;
                    board = "";
                    refocusType = true;
                    paint();
                    loadCategoryOptions();
                    return;
                }
                groups.setFocusableInTouchMode(true);
                groups.requestFocus();
                board = id;
                configure();
                groups.post(() -> {
                    for (Map.Entry<TextView, String[]> entry : chips.entrySet()) {
                        String[] tag = entry.getValue();
                        if ("board".equals(tag[0]) && id.equals(tag[1])) {
                            entry.getKey().requestFocus();
                            groups.setFocusableInTouchMode(false);
                            groups.setFocusable(false);
                            break;
                        }
                    }
                });
                paint();
                reset();
                row.post(() -> {
                    View next = row.getChildAt(row.indexOfChild(chip) + 1);
                    int right = next == null ? chip.getRight() : next.getRight();
                    int left = strip.getScrollX();
                    int margin = Ui.dp(ctx, 8);
                    if (chip.getLeft() < left + margin)
                        strip.smoothScrollTo(Math.max(0, chip.getLeft() - margin), 0);
                    else if (right > left + strip.getWidth() - margin)
                        strip.smoothScrollTo(Math.max(0, right - strip.getWidth() + margin), 0);
                });
            });
            LinearLayout.LayoutParams lp = Ui.lp(-2, Ui.dp(ctx, boards ? 44 : 32));
            lp.rightMargin = Ui.dp(ctx, boards ? 14 : 4);
            row.addView(chip, lp);
            if (first == null) first = chip;
            if (id.equals(boards ? board : contentType))
                strip.post(() -> strip.smoothScrollTo(
                        Math.max(0, chip.getLeft() - (strip.getWidth() - chip.getWidth()) / 2), 0));
        }
        paint();
    }

    private void paint() {
        for (Map.Entry<TextView, String[]> e : chips.entrySet()) {
            TextView v = e.getKey();
            String[] tag = e.getValue();
            boolean selected = tag[1].equals("体裁".equals(tag[2]) ? contentType : board);
            boolean focus = v.hasFocus();
            boolean isBoard = "board".equals(tag[0]);
            if (focus) {
                v.setBackground(Ui.pill(ctx, Ui.FOCUS_FILL));
                v.setTextColor(Ui.ON_FOCUS);
            } else if (selected && isBoard) {
                v.setBackground(underline());
                v.setTextColor(Ui.TEXT);
            } else if (selected) {
                v.setBackground(Ui.pill(ctx, Ui.TINT_PRIMARY));
                v.setTextColor(Ui.ACCENT_TEXT);
            } else {
                v.setBackground(null);
                v.setTextColor(Ui.TEXT_2);
            }
            v.setTypeface(null, focus || selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            v.setPaintFlags(v.getPaintFlags() & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        }
    }

    private android.graphics.drawable.Drawable underline() {
        android.graphics.drawable.GradientDrawable bar = new android.graphics.drawable.GradientDrawable();
        bar.setColor(Ui.PRIMARY);
        bar.setCornerRadius(Ui.dp(ctx, 2));
        android.graphics.drawable.LayerDrawable d =
                new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{bar});
        d.setLayerGravity(0, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        d.setLayerWidth(0, Ui.dp(ctx, 22));
        d.setLayerHeight(0, Ui.dp(ctx, 3));
        d.setLayerInsetBottom(0, Ui.dp(ctx, 2));
        return d;
    }

    private void loadCategoryOptions() {
        final String wanted = contentType;
        final int token = ++generation;
        loading = false;
        App.io().execute(() -> {
            try {
                JSONObject data = Browse.categoryOptions(wanted);
                host.runOnUiThread(() -> {
                    if (token != generation || !wanted.equals(contentType)) return;
                    categoryOptions = data;
                    configure();
                    reset();
                });
            } catch (Exception e) {
                host.runOnUiThread(() -> {
                    if (token != generation) return;
                    status.setText("分类加载失败");
                    status.setVisibility(View.VISIBLE);
                    more.setText("重试");
                    more.setVisibility(View.VISIBLE);
                    more.setFocusable(true);
                });
            }
        });
    }

    private void configure() {
        if (categoryOptions == null) return;
        try {
            groups.removeAllViews();
            chips.clear();
            first = null;
            JSONArray types = categoryOptions.getJSONArray("types");
            JSONArray boards = categoryOptions.getJSONArray("boards");
            if (!"all".equals(contentType)) {
                JSONArray kept = new JSONArray();
                for (int n = 0; n < boards.length(); n++) {
                    String id = boards.getJSONObject(n).optString("id");
                    if (!id.endsWith("_hot_sc") && !id.endsWith("_hot_rank")) kept.put(boards.getJSONObject(n));
                }
                if (kept.length() > 0) boards = kept;
            }
            boolean hasCurrent = false;
            for (int n = 0; n < boards.length(); n++)
                if (board.equals(boards.getJSONObject(n).optString("id"))) hasCurrent = true;
            if (!hasCurrent && boards.length() > 0) board = boards.getJSONObject(0).getString("id");
            if (types.length() > 1) addJsonGroup("体裁", types, false);
            addJsonGroup("榜单", boards, true);
            if (nav != 0) bindNav(nav);
            if (refocusType) {
                refocusType = false;
                for (Map.Entry<TextView, String[]> entry : chips.entrySet()) {
                    String[] tag = entry.getValue();
                    if ("体裁".equals(tag[2]) && contentType.equals(tag[1])) {
                        final TextView chip = entry.getKey();
                        chip.post(chip::requestFocus);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private void addJsonGroup(String name, JSONArray items, boolean boards) throws JSONException {
        String[] names = new String[items.length()];
        String[] ids = new String[items.length()];
        for (int n = 0; n < items.length(); n++) {
            JSONObject item = items.getJSONObject(n);
            names[n] = item.getString("label");
            ids[n] = item.getString("id");
        }
        addGroup(name, names, ids, boards);
    }

    private void reset() {
        emptyPages = 0;
        generation++;
        cursor = 0;
        session = UUID.randomUUID().toString();
        loading = false;
        hasMore = true;
        seen.clear();
        grid.setData(null);
        grid.showLoading();
        load();
    }

    private void requestMoreIfNear() {
        if (scroll.isShown() && started && !loading && hasMore && emptyPages < 3
                && ((View) scroll.getChildAt(0)).getHeight() - scroll.getScrollY() - scroll.getHeight()
                < Math.max(scroll.getHeight(), Ui.dp(ctx, 650))) load();
    }

    private void load() {
        if (loading || !hasMore) return;
        loading = true;
        final int token = generation, offset = cursor;
        final String b = board, s = session, t = contentType;
        status.setText("");
        status.setVisibility(View.GONE);
        more.setText("•••");
        grid.showTailLoading();
        App.io().execute(() -> {
            try {
                Browse.Result result = Browse.categoryPage(t, b, new JSONObject(), offset, s);
                host.runOnUiThread(() -> {
                    if (token != generation) return;
                    loading = false;
                    cursor = result.next;
                    session = result.session;
                    hasMore = result.more;
                    List<Series> add = new ArrayList<>();
                    for (Series item : result.items) if (seen.add(item.seriesId)) add.add(item);
                    grid.append(add);
                    grid.setLeftNavId(nav);
                    emptyPages = add.isEmpty() ? emptyPages + 1 : 0;
                    boolean emptyDone = seen.isEmpty() && !hasMore;
                    status.setText(emptyDone ? "暂无相关短剧" : "");
                    status.setVisibility(emptyDone ? View.VISIBLE : View.GONE);
                    more.setText(hasMore ? "加载更多" : "没有更多了");
                    more.setVisibility(View.GONE);
                    scroll.post(this::requestMoreIfNear);
                });
            } catch (Exception error) {
                host.runOnUiThread(() -> {
                    if (token != generation) return;
                    loading = false;
                    grid.finishLoading();
                    status.setVisibility(View.VISIBLE);
                    status.setText("加载失败");
                    more.setText("重试");
                    more.setVisibility(View.VISIBLE);
                    more.setFocusable(true);
                });
            }
        });
    }

    @Override public void onShow() {
        if (!started) {
            started = true;
            grid.showLoading();
            loadCategoryOptions();
        }
    }

    @Override public void focusFirst() {
        if (first != null) first.requestFocus();
    }

    @Override public void bindNav(int id) {
        nav = id;
        if (first != null) first.setNextFocusLeftId(id);
        grid.setLeftNavId(id);
    }
}
