package ink.pengfei.lvguo.ui.page;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.feed.CategoryFilterState;
import ink.pengfei.lvguo.feed.CategoryQueryBuilder;
import ink.pengfei.lvguo.feed.CategorySettingsStore;
import ink.pengfei.lvguo.feed.FeedChannel;
import ink.pengfei.lvguo.feed.LandpageChannels;
import ink.pengfei.lvguo.feed.LandpageMergePager;
import ink.pengfei.lvguo.model.Series;
import ink.pengfei.lvguo.net.Browse;
import ink.pengfei.lvguo.ui.Page;
import ink.pengfei.lvguo.ui.Ui;
import ink.pengfei.lvguo.ui.widget.CardActions;
import ink.pengfei.lvguo.ui.widget.CardGrid;
import ink.pengfei.lvguo.ui.widget.FlowLayout;
import ink.pengfei.lvguo.ui.widget.FocusScrollView;
import ink.pengfei.lvguo.ui.widget.SkeletonView;

/** 分类页：基于 Core landpage.options / landpage.list（landpage/v）。 */
public final class CategoryPage extends Page {
    private ScrollView scroll;
    private LinearLayout groups;
    private CardGrid grid;
    private TextView status, more, feedBtn, settingsBtn;
    private View first;

    private CategoryFilterState state = new CategoryFilterState();
    private JSONObject options;
    private String optionsGenre = "all";
    private final Map<String, JSONObject> optionsByGenre = new LinkedHashMap<>();
    private final Map<String, Map<String, LandpageChannels.Resolved>> resolvedByGenre = new LinkedHashMap<>();
    private final Map<TextView, String[]> chips = new LinkedHashMap<>();
    private final List<FilterBlock> filterBlocks = new ArrayList<>();

    private static final class FilterBlock {
        final List<TextView> chips;
        final FlowLayout flow;

        FilterBlock(List<TextView> chips, FlowLayout flow) {
            this.chips = chips;
            this.flow = flow;
        }
    }

    private LandpageMergePager pager;
    private int generation, nav, emptyPages, shownCount;
    private boolean loading, started, hasMore = true;
    private final List<Series> loadedItems = new ArrayList<>();

    private static final String[] GENRES_ALL = {"comic_series", "ai_series", "short_play"};
    private static final String[][] GENRE_ITEMS = {
            {"all", "全部"},
            {"comic_series", "漫剧"},
            {"ai_series", "AI剧"},
            {"short_play", "真人剧"}
    };
    private static final String[][] ORIENT_ITEMS = {
            {"all", "全部"},
            {"horizontal", "横屏"},
            {"vertical", "竖屏"}
    };
    private static final String[] OFFICIAL_THEMES = {
            "战争", "家庭", "剧情", "恐怖", "动作", "爱情", "悬疑", "成长", "传奇", "冒险",
            "魔幻", "家族", "萌宝", "志怪", "古装", "玄幻", "奇幻", "年代", "都市", "青春",
            "喜剧", "科幻", "灾难", "综艺", "反转", "惊悚"
    };
    private static final String[] OFFICIAL_SETTINGS = {
            "大女主", "团宠", "直爽女主", "大男主", "强强联合", "商界精英", "亲缘纠葛", "神女",
            "忠诚男主", "天之骄子", "热血硬汉", "群像", "大叔", "美强惨", "小人物", "反套路主角",
            "市井英雄", "商界女王", "常胜", "深藏不露", "传奇身份", "无敌强者", "业界精英", "医生",
            "法医", "律师", "特工", "黑客", "厨师", "厨娘", "拳击手", "主播", "落魄女主",
            "血脉错位", "侠客", "剑客", "刺客杀手", "武林高手", "少帅"
    };
    private static final String[] OFFICIAL_BACKGROUNDS = {
            "现代", "乡村", "民国", "方言", "游戏世界", "古代", "未来", "架空", "校园", "职场",
            "商界", "异界", "江湖", "世家", "星光", "星际", "荒岛"
    };

    @Override
    public boolean onBack() {
        if (scroll != null && scroll.getScrollY() > 0) {
            if (first != null) first.requestFocus();
            scroll.post(() -> scroll.smoothScrollTo(0, 0));
            return true;
        }
        return false;
    }

    @Override
    protected View build() {
        state = CategorySettingsStore.load();
        state.normalize();
        scroll = new FocusScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFocusable(false);
        LinearLayout col = Ui.column(ctx);
        Ui.padding(col, 48, 24, 48, 32);
        scroll.addView(col);

        LinearLayout header = Ui.row(ctx);
        TextView heading = Ui.text(ctx, "分类", 26, Ui.TEXT, true);
        header.addView(heading, Ui.lp(-2, -2));
        header.addView(Ui.spacer(ctx), Ui.lp(0, 1, 1f));
        feedBtn = topButton("一键刷剧", ink.pengfei.lvguo.ui.IconView.PLAY, v -> openCategoryFeed());
        header.addView(feedBtn, Ui.lp(-2, -2));
        settingsBtn = topButton("筛选设置", ink.pengfei.lvguo.ui.IconView.SETTING, v -> openCategorySettings(v));
        LinearLayout.LayoutParams slp = Ui.lp(-2, -2);
        slp.leftMargin = Ui.dp(ctx, 8);
        header.addView(settingsBtn, slp);
        LinearLayout.LayoutParams hl = Ui.lp(-1, -2);
        hl.bottomMargin = Ui.dp(ctx, 10);
        col.addView(header, hl);

        groups = Ui.column(ctx);
        groups.setClipChildren(false);
        groups.setClipToPadding(false);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.addView(groups, Ui.lp(-1, -2));
        groups.addView(new SkeletonView(ctx, SkeletonView.FILTERS, 4, 0, 4), Ui.lp(-1, -2));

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
            if (options == null) loadOptions();
            else load();
        });
        col.addView(more, Ui.lp(-1, Ui.dp(ctx, 46)));

        scroll.getViewTreeObserver().addOnScrollChangedListener(this::requestMoreIfNear);
        return scroll;
    }

    private TextView topButton(String text, int icon, View.OnClickListener click) {
        TextView b = Ui.action(ctx, text, icon, false);
        b.setId(View.generateViewId());
        b.setBackground(Ui.pill(ctx, Ui.SURFACE));
        b.setOnFocusChangeListener((v, f) -> {
            Ui.buttonState(b, f, false);
            if (!f) b.setBackground(Ui.pill(ctx, Ui.SURFACE));
        });
        b.setOnClickListener(click);
        return b;
    }

    private void openCategorySettings(View anchor) {
        CategorySettingsDialog.open(host, anchor, state, () -> {
            state.normalize();
            if (!optionsGenre.equals(state.getGenre())) {
                loadOptions();
            } else {
                configure();
                reset();
            }
        });
    }

    private void loadOptions() {
        final String want = state.getGenre();
        final int token = ++generation;
        if (pager != null) pager.cancel();
        loading = false;
        App.io().execute(() -> {
            try {
                final List<String> genres = "all".equals(want)
                        ? Arrays.asList(GENRES_ALL) : Collections.singletonList(want);
                final Map<String, JSONObject> rawByGenre = new LinkedHashMap<>();
                final List<JSONObject> rawList = new ArrayList<>();
                for (String g : genres) {
                    JSONObject o = Browse.landpageOptions(g);
                    rawByGenre.put(g, o);
                    rawList.add(o);
                }
                final JSONObject merged = mergeOptions(rawList);
                final Map<String, Map<String, LandpageChannels.Resolved>> resolved = new LinkedHashMap<>();
                for (String g : genres) {
                    Map<String, LandpageChannels.Resolved> map = new LinkedHashMap<>();
                    for (LandpageChannels.Resolved rc : LandpageChannels.resolveAll(rawByGenre.get(g))) {
                        map.put(rc.channel.id, rc);
                    }
                    resolved.put(g, map);
                }
                host.runOnUiThread(() -> {
                    if (token != generation || !want.equals(state.getGenre())) return;
                    options = merged;
                    optionsGenre = want;
                    optionsByGenre.clear();
                    optionsByGenre.putAll(rawByGenre);
                    resolvedByGenre.clear();
                    resolvedByGenre.putAll(resolved);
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

    private static JSONObject mergeOptions(List<JSONObject> list) {
        LinkedHashMap<String, GroupAcc> groups = new LinkedHashMap<>();
        for (JSONObject opts : list) {
            if (opts == null) continue;
            JSONArray gs = opts.optJSONArray("groups");
            for (int i = 0; gs != null && i < gs.length(); i++) {
                JSONObject g = gs.optJSONObject(i);
                if (g == null) continue;
                String key = g.optString("key", "");
                if (key.isEmpty()) continue;
                GroupAcc acc = groups.get(key);
                if (acc == null) {
                    acc = new GroupAcc(key, g.optString("label", ""));
                    groups.put(key, acc);
                }
                JSONArray optsArr = g.optJSONArray("options");
                for (int j = 0; optsArr != null && j < optsArr.length(); j++) {
                    JSONObject o = optsArr.optJSONObject(j);
                    if (o == null) continue;
                    String label = o.optString("label", "");
                    if (label.isEmpty() || acc.seen.contains(label)) continue;
                    acc.seen.add(label);
                    String id = o.optString("id", "");
                    if (id.isEmpty()) acc.options.add(new Opt("", "全部"));
                    else acc.options.add(new Opt(label, label));
                }
            }
        }
        JSONObject out = new JSONObject();
        JSONArray outGroups = new JSONArray();
        try {
            JSONArray genres = new JSONArray();
            for (String[] item : GENRE_ITEMS) {
                if ("all".equals(item[0])) continue;
                genres.put(new JSONObject().put("id", item[0]).put("label", item[1]));
            }
            out.put("genres", genres);
            for (GroupAcc acc : groups.values()) {
                String emptyLabel = "全部";
                boolean hasEmpty = false;
                for (Opt o : acc.options) if (o.id.isEmpty()) { hasEmpty = true; break; }
                if (!hasEmpty) acc.options.add(0, new Opt("", emptyLabel));
                List<Opt> visible = visibleOptions(acc.key, acc.options);
                JSONArray opts = new JSONArray();
                for (Opt o : visible) {
                    opts.put(new JSONObject().put("id", o.id).put("label", o.label));
                }
                outGroups.put(new JSONObject().put("key", acc.key).put("label", acc.label).put("options", opts));
            }
            out.put("groups", outGroups);
        } catch (Exception ignored) {}
        return out;
    }

    /** 精细主题/设定/背景只展示官方主题/设定/背景列表；原始 options 仍保留给精选题材频道解析。 */
    private static List<Opt> visibleOptions(String key, List<Opt> all) {
        String[] official = null;
        if ("theme".equals(key)) official = OFFICIAL_THEMES;
        else if ("setting".equals(key)) official = OFFICIAL_SETTINGS;
        else if ("background".equals(key)) official = OFFICIAL_BACKGROUNDS;
        if (official == null) return all;
        Map<String, Opt> byLabel = new HashMap<>();
        Opt empty = null;
        for (Opt o : all) {
            if (o.id.isEmpty()) empty = o;
            else byLabel.put(o.label, o);
        }
        List<Opt> out = new ArrayList<>();
        out.add(empty == null ? new Opt("", "全部") : empty);
        for (String label : official) {
            Opt o = byLabel.get(label);
            if (o != null) out.add(o);
        }
        return out;
    }

    private static final class GroupAcc {
        final String key, label;
        final List<Opt> options = new ArrayList<>();
        final Set<String> seen = new HashSet<>();

        GroupAcc(String key, String label) {
            this.key = key;
            this.label = label;
        }
    }

    private static final class Opt {
        final String id, label;

        Opt(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private void configure() {
        String focusKind = null, focusKey = null, focusId = null;
        View focused = host == null ? null : host.getCurrentFocus();
        if (focused != null) {
            for (Map.Entry<TextView, String[]> entry : chips.entrySet()) {
                if (entry.getKey() != focused) continue;
                String[] tag = entry.getValue();
                if (tag != null && tag.length >= 3) {
                    focusKind = tag[0];
                    focusKey = tag[1];
                    focusId = tag[2];
                }
                break;
            }
        }
        groups.removeAllViews();
        chips.clear();
        filterBlocks.clear();
        first = null;
        if (options == null) return;

        JSONObject groupByKey = new JSONObject();
        JSONArray gs = options.optJSONArray("groups");
        for (int i = 0; gs != null && i < gs.length(); i++) {
            JSONObject g = gs.optJSONObject(i);
            if (g == null) continue;
            try {
                groupByKey.put(g.optString("key", ""), g);
            } catch (Exception ignored) {}
        }

        // 体裁（含全部）
        if (state.isEnabled("genre")) {
            List<String[]> genreItems = new ArrayList<>();
            for (String[] item : GENRE_ITEMS) {
                genreItems.add(new String[]{"genre", "genre", item[0], item[1]});
            }
            addRow("体裁", genreItems);
        }

        // 画幅（真人剧/全部体裁都保留）
        if (state.isEnabled("orient")) {
            List<String[]> orientItems = new ArrayList<>();
            for (String[] item : ORIENT_ITEMS) {
                orientItems.add(new String[]{"orient", "orient", item[0], item[1]});
            }
            addRow("画幅", orientItems);
        }

        if (state.getContentMode() == CategoryFilterState.ContentMode.DETAILED) {
            addFilterGroup("主题", "theme", groupByKey.optJSONObject("theme"));
            addFilterGroup("设定", "setting", groupByKey.optJSONObject("setting"));
            addFilterGroup("背景", "background", groupByKey.optJSONObject("background"));
        } else {
            String[] categories = {"题材向", "人设向", "场景向"};
            List<String[]> items = new ArrayList<>();
            items.add(new String[]{"channel", "channel", "", "全部"});
            for (String category : categories) {
                for (LandpageChannels.Channel channel : LandpageChannels.all()) {
                    if (!category.equals(channel.category)) continue;
                    if (!channelAvailable(channel.id)) continue;
                    items.add(new String[]{"channel", "channel", channel.id, channel.label});
                }
            }
            addWrappingRow("选题", items);
        }
        if (state.isEnabled("sort")) addFilterGroup("推荐", "sort", groupByKey.optJSONObject("sort"));
        if (state.isEnabled("status")) addFilterGroup("状态", "status", groupByKey.optJSONObject("status"));
        if (state.isEnabled("gender")) addFilterGroup("受众", "gender", groupByKey.optJSONObject("gender"));
        if (state.isEnabled("days")) addFilterGroup("时间", "days", groupByKey.optJSONObject("days"));
        paint();
        if (nav != 0) bindNav(nav);
        bindFilterNavigation();
        groups.post(this::bindFilterNavigation);
        if (focusKind != null) {
            TextView target = findChip(focusKind, focusKey, focusId);
            if (target == null) target = findFirstChip(focusKind, focusKey);
            if (target != null && target.isAttachedToWindow()) target.requestFocus();
        }
    }

    private TextView findChip(String kind, String key, String id) {
        for (Map.Entry<TextView, String[]> e : chips.entrySet()) {
            String[] tag = e.getValue();
            if (tag == null || tag.length < 3) continue;
            if (kind.equals(tag[0]) && key.equals(tag[1]) && id.equals(tag[2])) return e.getKey();
        }
        return null;
    }

    private TextView findFirstChip(String kind, String key) {
        for (Map.Entry<TextView, String[]> e : chips.entrySet()) {
            String[] tag = e.getValue();
            if (tag == null || tag.length < 3) continue;
            if (kind.equals(tag[0]) && key.equals(tag[1])) return e.getKey();
        }
        return null;
    }

    private boolean channelAvailable(String id) {
        for (Map<String, LandpageChannels.Resolved> map : resolvedByGenre.values()) {
            if (map.containsKey(id)) return true;
        }
        return false;
    }

    private String effectiveChannel() {
        String channel = state.getChannelId();
        if (channel.isEmpty()) return "";
        return channelAvailable(channel) ? channel : "";
    }

    private void addFilterGroup(String title, String key, JSONObject group) {
        if (group == null) return;
        JSONArray opts = group.optJSONArray("options");
        if (opts == null) return;
        List<String[]> items = new ArrayList<>();
        for (int i = 0; i < opts.length(); i++) {
            JSONObject o = opts.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            String label = o.optString("label", "");
            items.add(new String[]{"filter", key, id, label});
        }
        if (items.isEmpty()) return;
        addRow(title, items);
    }

    private void addRow(String label, List<String[]> items) {
        if (items.isEmpty()) return;
        LinearLayout line = Ui.row(ctx);
        TextView title = Ui.text(ctx, label, 15, Ui.TEXT_3, false);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(title, Ui.lp(Ui.dp(ctx, 52), Ui.dp(ctx, 36)));

        HorizontalScrollView strip = new HorizontalScrollView(ctx);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setHorizontalFadingEdgeEnabled(false);
        strip.setOverScrollMode(View.OVER_SCROLL_NEVER);
        strip.setFocusable(false);
        LinearLayout row = Ui.row(ctx);
        Ui.padding(row, 4, 1, 8, 1);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        strip.setClipChildren(false);
        strip.setClipToPadding(false);
        strip.addView(row);
        line.addView(strip, Ui.lp(0, -2, 1));
        groups.addView(line, Ui.lp(-1, -2));

        List<TextView> rowChips = new ArrayList<>();
        for (String[] item : items) {
            TextView chip = createChip(item, strip);
            LinearLayout.LayoutParams lp = Ui.lp(-2, Ui.dp(ctx, 32));
            lp.rightMargin = Ui.dp(ctx, 4);
            row.addView(chip, lp);
            rowChips.add(chip);
        }
        filterBlocks.add(new FilterBlock(rowChips, null));
    }

    private void addWrappingRow(String label, List<String[]> items) {
        if (items.isEmpty()) return;
        LinearLayout line = Ui.row(ctx);
        line.setGravity(Gravity.TOP);
        TextView title = Ui.text(ctx, label, 15, Ui.TEXT_3, false);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(title, Ui.lp(Ui.dp(ctx, 52), Ui.dp(ctx, 36)));

        FlowLayout flow = new FlowLayout(ctx);
        Ui.padding(flow, 4, 1, 0, 1);
        line.addView(flow, Ui.lp(0, -2, 1));
        groups.addView(line, Ui.lp(-1, -2));

        List<TextView> rowChips = new ArrayList<>();
        for (String[] item : items) {
            TextView chip = createChip(item, null);
            ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 32));
            lp.rightMargin = Ui.dp(ctx, 4);
            lp.bottomMargin = Ui.dp(ctx, 4);
            flow.addView(chip, lp);
            rowChips.add(chip);
        }
        filterBlocks.add(new FilterBlock(rowChips, flow));
        flow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> bindFilterNavigation());
    }

    private TextView createChip(final String[] item, HorizontalScrollView strip) {
        final String kind = item[0], key = item[1], id = item[2], text = item[3];
        TextView chip = Ui.text(ctx, text, 15, Ui.TEXT_2, false);
        chip.setSingleLine(true);
        chip.setFocusable(true);
        chip.setId(View.generateViewId());
        Ui.padding(chip, 10, 0, 10, 0);
        chip.setIncludeFontPadding(false);
        chip.setMinHeight(0);
        chip.setGravity(Gravity.CENTER);
        chip.setLineSpacing(0, 1f);
        chips.put(chip, new String[]{kind, key, id});
        chip.setOnFocusChangeListener((v, has) -> {
            paint();
            if (has && strip != null) {
                strip.post(() -> strip.smoothScrollTo(
                        Math.max(0, chip.getLeft() - (strip.getWidth() - chip.getWidth()) / 2), 0));
            }
        });
        chip.setOnClickListener(v -> onChipClick(kind, key, id));
        if (first == null) first = chip;
        return chip;
    }

    private void bindFilterNavigation() {
        int firstId = first != null ? first.getId() : View.NO_ID;
        if (feedBtn != null) {
            feedBtn.setNextFocusLeftId(firstId);
            feedBtn.setNextFocusDownId(firstId);
        }
        if (settingsBtn != null) {
            settingsBtn.setNextFocusDownId(firstId);
        }
        for (FilterBlock block : filterBlocks) {
            if (block.flow == null || block.chips.isEmpty()) continue;
            for (int i = 0; i < block.chips.size(); i++) {
                TextView chip = block.chips.get(i);
                if (i > 0) chip.setNextFocusLeftId(block.chips.get(i - 1).getId());
                if (i + 1 < block.chips.size()) chip.setNextFocusRightId(block.chips.get(i + 1).getId());
            }
        }
        List<List<TextView>> visualRows = new ArrayList<>();
        for (FilterBlock block : filterBlocks) {
            if (block.flow == null || block.chips.isEmpty()) {
                if (!block.chips.isEmpty()) visualRows.add(block.chips);
                continue;
            }
            List<TextView> line = new ArrayList<>();
            int lineTop = Integer.MIN_VALUE;
            for (TextView chip : block.chips) {
                int top = chip.getTop();
                if (!line.isEmpty() && Math.abs(top - lineTop) > 1) {
                    visualRows.add(line);
                    line = new ArrayList<>();
                    lineTop = top;
                } else if (line.isEmpty()) {
                    lineTop = top;
                }
                line.add(chip);
            }
            if (!line.isEmpty()) visualRows.add(line);
        }
        for (int r = 0; r < visualRows.size(); r++) {
            List<TextView> row = visualRows.get(r);
            List<TextView> prev = r > 0 ? visualRows.get(r - 1) : null;
            List<TextView> next = r + 1 < visualRows.size() ? visualRows.get(r + 1) : null;
            for (int c = 0; c < row.size(); c++) {
                TextView chip = row.get(c);
                if (prev != null) {
                    chip.setNextFocusUpId(nearestChip(chip, prev, c).getId());
                } else if (feedBtn != null) {
                    chip.setNextFocusUpId(feedBtn.getId());
                } else if (settingsBtn != null) {
                    chip.setNextFocusUpId(settingsBtn.getId());
                }
                if (next != null) {
                    chip.setNextFocusDownId(nearestChip(chip, next, c).getId());
                }
            }
        }
    }

    private static TextView nearestChip(TextView from, List<TextView> row, int fallbackIndex) {
        if (row.isEmpty()) return from;
        if (from.getWidth() <= 0 || row.get(0).getWidth() <= 0) {
            return row.get(Math.min(fallbackIndex, row.size() - 1));
        }
        int[] loc = new int[2];
        from.getLocationInWindow(loc);
        float fromX = loc[0] + from.getWidth() / 2f;
        TextView best = row.get(0);
        best.getLocationInWindow(loc);
        float bestDist = Math.abs(loc[0] + best.getWidth() / 2f - fromX);
        for (int i = 1; i < row.size(); i++) {
            TextView candidate = row.get(i);
            candidate.getLocationInWindow(loc);
            float dist = Math.abs(loc[0] + candidate.getWidth() / 2f - fromX);
            if (dist < bestDist) {
                best = candidate;
                bestDist = dist;
            }
        }
        return best;
    }

    private void onChipClick(String kind, String key, String id) {
        if ("genre".equals(kind)) {
            if (id.equals(state.getGenre())) return;
            state.setGenre(id);
            paint();
            loadOptions();
            return;
        }
        if ("orient".equals(kind)) {
            if (id.equals(state.getOrient())) return;
            state.setOrient(id);
            paint();
            reset();
            return;
        }
        if ("channel".equals(kind)) {
            if (id.equals(state.getChannelId())) return;
            state.setChannelId(id);
            paint();
            reset();
            return;
        }
        if (id.equals(state.getSelected(key))) return;
        state.select(key, id);
        paint();
        reset();
    }

    private void paint() {
        for (Map.Entry<TextView, String[]> e : chips.entrySet()) {
            TextView v = e.getKey();
            String[] tag = e.getValue();
            String kind = tag[0], key = tag[1], id = tag[2];
            boolean sel;
            if ("genre".equals(kind)) sel = id.equals(state.getGenre());
            else if ("orient".equals(kind)) sel = id.equals(state.getOrient());
            else if ("channel".equals(kind)) {
                String eff = effectiveChannel();
                sel = id.isEmpty() ? eff.isEmpty() : id.equals(eff);
            } else {
                String cur = state.getSelected(key);
                sel = id.isEmpty() ? cur.isEmpty() : id.equals(cur);
            }
            boolean focus = v.hasFocus();
            if (focus) {
                v.setBackground(Ui.pill(ctx, Ui.FOCUS_FILL));
                v.setTextColor(Ui.ON_FOCUS);
            } else if (sel) {
                v.setBackground(Ui.pill(ctx, Ui.TINT_PRIMARY));
                v.setTextColor(Ui.ACCENT_TEXT);
            } else {
                v.setBackground(null);
                v.setTextColor(Ui.TEXT_2);
            }
            v.setTypeface(null, focus || sel ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    private LandpageMergePager createPager() {
        CategoryQueryBuilder.BuiltQuery built =
                CategoryQueryBuilder.build(state, optionsByGenre, resolvedByGenre);
        return new LandpageMergePager(built.specs, state.getOrient());
    }

    private void openCategoryFeed() {
        if (options == null) {
            host.toast("分类加载中，请稍候");
            return;
        }
        CategoryQueryBuilder.BuiltQuery built =
                CategoryQueryBuilder.build(state, optionsByGenre, resolvedByGenre);
        FeedChannel channel = new FeedChannel(
                state.effective(), built.specs, built.label, built.filterLines);
        if (!loadedItems.isEmpty()) {
            channel.seedItems.addAll(loadedItems);
            if (!loading && pager != null) channel.seedPager = pager.snapshot();
        }
        host.openCategoryFeed(channel);
    }

    private void reset() {
        emptyPages = 0;
        shownCount = 0;
        loadedItems.clear();
        generation++;
        if (pager != null) pager.cancel();
        pager = createPager();
        loading = false;
        hasMore = true;
        grid.setData(null);
        grid.showLoading();
        load();
    }

    private void requestMoreIfNear() {
        if (scroll.isShown() && started && !loading && hasMore && emptyPages < 3
                && ((View) scroll.getChildAt(0)).getHeight() - scroll.getScrollY() - scroll.getHeight() < Math.max(scroll.getHeight(), Ui.dp(ctx, 650))) {
            load();
        }
    }

    private void load() {
        if (loading || !hasMore || pager == null) return;
        loading = true;
        final int token = generation;
        final LandpageMergePager p = pager;
        status.setText("");
        status.setVisibility(View.GONE);
        more.setText("•••");
        grid.showTailLoading();
        App.io().execute(() -> {
            try {
                LandpageMergePager.PageResult result = p.loadNextPage(18);
                host.runOnUiThread(() -> {
                    if (token != generation || p != pager) return;
                    loading = false;
                    hasMore = result.more;
                    List<Series> add = result.items;
                    grid.append(add);
                    loadedItems.addAll(add);
                    grid.setLeftNavId(nav);
                    shownCount += add.size();
                    emptyPages = add.isEmpty() ? emptyPages + 1 : 0;
                    boolean emptyDone = shownCount == 0 && !hasMore;
                    status.setText(emptyDone ? "暂无相关短剧" : "");
                    status.setVisibility(emptyDone ? View.VISIBLE : View.GONE);
                    more.setText(hasMore ? "加载更多" : "没有更多了");
                    more.setVisibility(View.GONE);
                    scroll.post(this::requestMoreIfNear);
                });
            } catch (Exception error) {
                host.runOnUiThread(() -> {
                    if (token != generation || p != pager) return;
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

    @Override
    public void onShow() {
        if (!started) {
            started = true;
            grid.showLoading();
            loadOptions();
        }
    }

    @Override
    public void focusFirst() {
        if (first != null) first.requestFocus();
    }

    @Override
    public void bindNav(int id) {
        nav = id;
        if (first != null) first.setNextFocusLeftId(id);
        grid.setLeftNavId(id);
    }
}
