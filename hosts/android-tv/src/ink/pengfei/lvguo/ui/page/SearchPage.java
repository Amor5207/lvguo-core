package ink.pengfei.lvguo.ui.page;

import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.model.Series;
import ink.pengfei.lvguo.net.InitialSuggest;
import ink.pengfei.lvguo.net.Catalog;
import ink.pengfei.lvguo.net.Browse;
import ink.pengfei.lvguo.net.OnlineSearch;
import ink.pengfei.lvguo.net.Repo;
import ink.pengfei.lvguo.ui.IconView;
import ink.pengfei.lvguo.ui.Page;
import ink.pengfei.lvguo.ui.Ui;
import ink.pengfei.lvguo.ui.widget.CardGrid;
import ink.pengfei.lvguo.ui.widget.FocusScrollView;
import ink.pengfei.lvguo.ui.widget.LetterKeyboard;
import ink.pengfei.lvguo.ui.widget.PosterCard;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Native TV search with server pagination and preserved results while returning from details. */
public class SearchPage extends Page {

    /** 快搜键盘：候选卡片尺寸（封面宽高，标题行高由 PosterCard 决定）。 */
    private static final int CARD_W_DP = 96;
    private static final int CARD_H_DP = 120;
    private static final int CARD_GAP_DP = 8;
    private static final int MAX_CARD_COLS = 10;
    private static final int CARD_TOTAL_H_DP = CARD_H_DP + 31;   // 封面 + 1 行标题(24) + 间距(7)
    private static final int SUGGEST_DELAY_MS = 160;
    /** 记住上次使用的键盘模式：首次启动默认快搜键盘。 */
    private static final String PREF_FAST_KB = "search_fast_kb";

    private static final String[] FALLBACK_HOT = {
            "总裁", "都市", "甜宠", "逆袭", "战神", "古装", "悬疑", "重生",
            "穿越", "闪婚", "萌宝", "大女主", "职场", "家庭", "喜剧", "年代", "马甲", "神医", "亲情", "青梅竹马", "赘婿", "仙侠", "破镜重圆", "打脸虐渣"};

    private ScrollView mScroll;
    private EditText mInput;
    private TextView mHotRotate;
    private CardGrid mGrid;
    private TextView mResultTitle, mHint, searchMore;
    private int searchPage=1, searchTotal;
    private boolean searchBusy, searchHasMore, searchFailed;
    private final List<Series> searchItems=new ArrayList<>();
    private final java.util.Set<String> searchIds=new java.util.HashSet<>();
    private LinearLayout mHotHost, mHotHead;
    private CardGrid mHotGrid;
    private LinearLayout mResultBox;

    private boolean mFastOn = true;             // 快搜键盘是否激活（启动时从偏好读取）
    private boolean mSuppress;                  // 切换模式时回填文本，不触发联想
    private String mFastQuery = "", mImeQuery = "";
    private TextView mGo, mFastBtn;
    private LinearLayout mKbRow, mPanel;
    private android.widget.GridLayout mCardGrid;
    private ViewTreeObserver.OnPreDrawListener mCardPreDraw;
    private TextView mPanelTitle, mPanelNote;
    private LetterKeyboard mKeyboard;
    private int mFastSuggestGen;
    private boolean mFastSuggestBusy;
    private String mPendingQuery = "";
    private Runnable mFastSuggestTask;
    private final List<Series> mHotPicks = new ArrayList<>();

    private String mQuery = "";
    private int searchGeneration;
    private int mNavId;
    private List<Series> mAll;
    private boolean mHotLoaded;
    private LinearLayout mSuggest, mHistoryHead;
    private android.widget.HorizontalScrollView mHistoryRow;
    private int suggestSeq;
    private int imeRequest;
    private final Runnable suggestTask = () -> runSuggest();
    private String pendingSuggest = "";
    private int hotOffset;
    private List<String> hotWords=new ArrayList<>();
    private final java.util.Map<String,Series> hotSeries=new java.util.LinkedHashMap<>();

    @Override
    protected View build() {
        FrameLayout root = new FrameLayout(ctx);
        View pageShade=new View(ctx);
        pageShade.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Ui.alpha(Ui.BG,0xF4),Ui.alpha(Ui.BG,0xFA),Ui.BG}));   // 搜索页用干净纯色底，不透出背后的模糊剧照
        root.addView(pageShade,new FrameLayout.LayoutParams(-1,-1));

        mScroll = new FocusScrollView(ctx);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setFillViewport(true);
        mScroll.setClipChildren(false);

        LinearLayout col = Ui.column(ctx);
        // 右侧留给手机扫码卡片
        col.setPadding(Ui.dp(ctx, 48), Ui.dp(ctx, 28), Ui.dp(ctx, 48), Ui.dp(ctx, 40));
        col.setClipChildren(false);
        col.setClipToPadding(false);
        mScroll.addView(col, new FrameLayout.LayoutParams(-1, -2));
        root.addView(mScroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header=Ui.row(ctx);
        LinearLayout titles=Ui.column(ctx);
        titles.addView(Ui.text(ctx,"搜索",26,Ui.TEXT,true),Ui.lp(-1,-2));
        TextView sub=Ui.text(ctx,"",13,Ui.TEXT_4,false);
        LinearLayout.LayoutParams subLp=Ui.lp(-1,-2);subLp.topMargin=Ui.dp(ctx,8);sub.setVisibility(View.GONE);titles.addView(sub,subLp);
        header.addView(titles,Ui.lp(0,-2,1));
        header.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(header,Ui.lp(-1,-2));

        // ---- 搜索框
        LinearLayout box = Ui.row(ctx);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Ui.roundStroke(ctx, Ui.SURFACE, 14, Ui.SEPARATOR, 1f));
        box.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 9), Ui.dp(ctx, 10), Ui.dp(ctx, 9));
        IconView mag = new IconView(ctx, IconView.SEARCH, 20);
        mag.setColor(Ui.TEXT_3);
        box.addView(mag);
        mInput = new EditText(ctx);
        mInput.setFocusable(true);
        mInput.setFocusableInTouchMode(true);
        mInput.setShowSoftInputOnFocus(true);
        mInput.setSingleLine(true);
        mInput.setTextSize(17);
        mInput.setTextColor(Ui.TEXT);
        mInput.setHintTextColor(Ui.TEXT_4);
        mInput.setHint("输入剧名…");
        // 普通文本输入，并提示输入法优先用简体中文（拼音）键盘；不能强制，但主流电视输入法都会遵循
        mInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_NORMAL);
        if (android.os.Build.VERSION.SDK_INT >= 24) mInput.setImeHintLocales(new android.os.LocaleList(java.util.Locale.SIMPLIFIED_CHINESE));
        mInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        mInput.setBackgroundColor(Color.TRANSPARENT);
        mInput.setPadding(0,0,0,0);
        mInput.setText(mQuery);
        mInput.setSelectAllOnFocus(false);
        LinearLayout.LayoutParams inLp = Ui.lp(0, -2, 1f);
        inLp.leftMargin = Ui.dp(ctx, 14);
        box.addView(mInput, inLp);
        // 搜索键与输入框融为一体：静止是淡色胶囊，聚焦才实心高亮（不再用整块亮绿）
        mGo = Ui.text(ctx, "搜索", 15, Ui.TEXT, false);
        mGo.setGravity(Gravity.CENTER);
        mGo.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 8), Ui.dp(ctx, 20), Ui.dp(ctx, 8));
        mGo.setFocusable(true);
        Ui.tile(mGo, false, false, 100);
        mGo.setOnFocusChangeListener((v,focus)->Ui.tile(mGo,focus,false,100));
        mGo.setOnClickListener(v->doSearch(mInput.getText().toString()));
        box.addView(mGo);
        // 搜索框 + 「用手机输入」并排一行
        LinearLayout searchRow = Ui.row(ctx);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.addView(box, Ui.lp(0, -2, 1f));
        mFastBtn = Ui.action(ctx, "快搜键盘", IconView.KEYBOARD, false);
        mFastBtn.setContentDescription("快搜键盘");
        mFastBtn.setOnClickListener(v -> setFastMode(!mFastOn, true));
        mFastBtn.setOnFocusChangeListener((v, focused) -> Ui.buttonState(mFastBtn, focused, mFastOn));
        LinearLayout.LayoutParams fastLp = Ui.lp(-2, Ui.dp(ctx, 50));
        fastLp.leftMargin = Ui.dp(ctx, 10);
        searchRow.addView(mFastBtn, fastLp);
        TextView phone = Ui.action(ctx, "用手机输入", IconView.PHONE, false);
        phone.setOnClickListener(v -> ink.pengfei.lvguo.remote.Pairing.showSearch(host));
        LinearLayout.LayoutParams phLp = Ui.lp(-2, Ui.dp(ctx, 50)); phLp.leftMargin = Ui.dp(ctx, 14);
        searchRow.addView(phone, phLp);
        LinearLayout.LayoutParams boxLp = Ui.lp(-1, -2);
        boxLp.topMargin = Ui.dp(ctx, 18);
        col.addView(searchRow, boxLp);

        // ---- 快搜键盘 + 右侧候选（这套区域只在快搜模式存在）
        mKbRow = Ui.row(ctx);
        mKbRow.setGravity(Gravity.TOP);
        mKbRow.setClipChildren(false);
        mKeyboard = new LetterKeyboard(ctx);
        mKbRow.addView(mKeyboard, Ui.lp(Ui.dp(ctx, LetterKeyboard.WIDTH_DP), Ui.dp(ctx, LetterKeyboard.HEIGHT_DP)));

        mPanel = Ui.column(ctx);
        mPanel.setClipChildren(false);
        LinearLayout.LayoutParams panelLp = Ui.lp(0, -2, 1f);
        panelLp.leftMargin = Ui.dp(ctx, 20);
        mKbRow.addView(mPanel, panelLp);

        mPanelTitle = Ui.text(ctx, "热搜榜", 16, Ui.TEXT, true);
        mPanel.addView(mPanelTitle, Ui.lp(-1, -2));

        // 网格直接放在页面流里（与系统键盘的搜索结果一致），整页滚动，不做面板内滚动
        mCardGrid = new android.widget.GridLayout(ctx);
        LinearLayout.LayoutParams cardGridLp = Ui.lp(-1, -2);
        cardGridLp.topMargin = Ui.dp(ctx, 6);
        mPanel.addView(mCardGrid, cardGridLp);

        // 只在无结果/失败时显示一句提示
        mPanelNote = Ui.text(ctx, "", 13, Ui.TEXT_3, false);
        mPanelNote.setVisibility(View.GONE);
        LinearLayout.LayoutParams noteLp = Ui.lp(-1, -2);
        noteLp.topMargin = Ui.dp(ctx, 4);
        mPanel.addView(mPanelNote, noteLp);

        LinearLayout.LayoutParams kbRowLp = Ui.lp(-1, -2);
        kbRowLp.topMargin = Ui.dp(ctx, 30);
        col.addView(mKbRow, kbRowLp);

        mKeyboard.setListener(new LetterKeyboard.Listener() {
            @Override public void onChar(char c) { typeChar(c); }
            @Override public void onBackspace() { backspace(); }
            @Override public void onClear() {
                mInput.setText("");
                mKeyboard.focusLetterM();   // 清空后焦点回到 M
            }
        });


        mInput.setOnFocusChangeListener((v, has) -> {
            Ui.focus(v);
            box.setBackground(Ui.roundStroke(ctx, has ? Ui.SURFACE_2 : Ui.SURFACE, 14,
                    has ? Ui.FOCUS_RING : Ui.SEPARATOR, has ? 2.5f : 1f));
        });
        box.setOnClickListener(v -> focusSearchInput());
        mInput.setOnClickListener(v -> focusSearchInput());
        mInput.setOnEditorActionListener((v,action,event)->{
            if(action==EditorInfo.IME_ACTION_SEARCH || event!=null && event.getKeyCode()==KeyEvent.KEYCODE_ENTER){
                doSearch(mInput.getText().toString());return true;
            }
            return false;
        });

        // ---- 输入联想（输入时出现在搜索框下方，盖住历史与热搜）
        mSuggest = Ui.column(ctx);
        mSuggest.setVisibility(View.GONE);
        LinearLayout.LayoutParams sgLp = Ui.lp(-1, -2); sgLp.topMargin = Ui.dp(ctx, 14);
        col.addView(mSuggest, sgLp);
        mInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                if (mSuppress) return;
                // 拼音还在组字（没上屏）时不去联想，等选完汉字再查
                if (android.view.inputmethod.BaseInputConnection.getComposingSpanStart(e) >= 0) return;
                if (mFastOn) {
                    mFastQuery = e.toString();
                    scheduleFastSuggest(e.toString());
                } else {
                    mImeQuery = e.toString();
                    scheduleSuggest(e.toString().trim());
                    renderHomeSections();
                }
                syncGoState();
            }
        });

        // ---- 搜索历史
        mHistoryHead = Ui.row(ctx);
        mHistoryHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView hh = Ui.text(ctx, "搜索历史", 18, Ui.TEXT, true);
        LinearLayout.LayoutParams hhl = Ui.lp(-2, -2);
        mHistoryHead.addView(hh, hhl);
        mHistoryHead.addView(new View(ctx), Ui.lp(0, 1, 1));
        TextView clearHist = Ui.action(ctx, "清除", IconView.TRASH, false);
        clearHist.setOnClickListener(v -> { App.prefs().edit().remove("search_history").apply(); renderHistory(); focusSearchInput(); });
        mHistoryHead.addView(clearHist, Ui.lp(-2, Ui.dp(ctx, 40)));
        LinearLayout.LayoutParams hisLp = Ui.lp(-1, -2); hisLp.topMargin = Ui.dp(ctx, 30);
        col.addView(mHistoryHead, hisLp);
        mHistoryRow = new android.widget.HorizontalScrollView(ctx);
        mHistoryRow.setHorizontalScrollBarEnabled(false);
        mHistoryRow.setClipChildren(false); mHistoryRow.setClipToPadding(false);
        LinearLayout.LayoutParams hrLp = Ui.lp(-1, -2); hrLp.topMargin = Ui.dp(ctx, 12);
        col.addView(mHistoryRow, hrLp);
        renderHistory();

        // ---- 热搜
        LinearLayout hotHead = Ui.row(ctx);
        hotHead.setGravity(Gravity.CENTER_VERTICAL);
        mHotHead = hotHead;
        LinearLayout.LayoutParams hhLp = Ui.lp(-1, -2);
        hhLp.topMargin = Ui.dp(ctx, 34);
        View ac = new View(ctx);
        ac.setVisibility(View.GONE);  // 分区标题统一不加色条
        hotHead.addView(ac, Ui.lp(0, 0));
        TextView ht = Ui.text(ctx, "热搜榜", 18, Ui.TEXT, true);
        LinearLayout.LayoutParams htLp = Ui.lp(-2, -2);   // 与下方词条左边对齐
        hotHead.addView(ht, htLp);
        hotHead.addView(new View(ctx),Ui.lp(0,1,1));
        TextView rotate=Ui.action(ctx,"换一批",IconView.REFRESH,false);
        mHotRotate=rotate;rotate.setEnabled(false);
        rotate.setOnClickListener(v->{hotOffset=hotWords.isEmpty()?0:(hotOffset+12)%hotWords.size();renderHot();});
        rotate.setVisibility(View.GONE);   // 改成排名海报后不再需要「换一批」
        hotHead.addView(rotate,Ui.lp(-2,Ui.dp(ctx,40)));
        col.addView(hotHead, hhLp);

        mHotHost = Ui.column(ctx);
        mHotHost.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        Ui.padding(mHotHost,0,0,0,0);
        LinearLayout.LayoutParams hotLp = Ui.lp(-1, -2);
        hotLp.topMargin = Ui.dp(ctx, 14);
        col.addView(mHotHost, hotLp);
        // 热搜榜：排名海报（TOP1-3 金色角标），点卡直接进详情；接口失败时才回退到文字热词
        mHotGrid = new CardGrid(ctx, Ui.GRID_CARD_W, Ui.GRID_CARD_H, 12);
        mHotGrid.setLeftAligned(true);
        mHotGrid.setOnPick(s -> host.openDetail(s));
        LinearLayout.LayoutParams hgLp = Ui.lp(-1, -2); hgLp.topMargin = Ui.dp(ctx, 14);
        col.addView(mHotGrid, hgLp);
        mHotGrid.setVisibility(View.GONE);
        showHotLoading();

        // ---- 结果
        mResultBox = Ui.column(ctx);
        LinearLayout.LayoutParams rbLp = Ui.lp(-1, -2);
        rbLp.topMargin = Ui.dp(ctx, 34);
        col.addView(mResultBox, rbLp);
        mResultBox.setVisibility(View.GONE);

        mResultTitle = Ui.text(ctx, "热门短剧", 18, Ui.TEXT, true);
        mResultBox.addView(mResultTitle, Ui.lp(-1, -2));

        mHint = Ui.text(ctx, "", 13, Ui.TEXT_4, false);
        LinearLayout.LayoutParams hintLp = Ui.lp(-1, -2);
        hintLp.topMargin = Ui.dp(ctx, 8);
        hintLp.bottomMargin = Ui.dp(ctx, 16);
        mResultBox.addView(mHint, hintLp);

        mGrid = new CardGrid(ctx, Ui.GRID_CARD_W, Ui.GRID_CARD_H, 12);
        mGrid.setLeftAligned(true);
        mGrid.setOnPick(s -> host.openDetail(s));
        mResultBox.addView(mGrid, Ui.lp(-1, -2));
        searchMore=Ui.action(ctx,"加载更多搜索结果",-1,false);searchMore.setFocusable(false);
        mGrid.setOnNearEnd(this::loadSearchPage);
        searchMore.setOnClickListener(v->loadSearchPage());
        LinearLayout.LayoutParams moreLp=Ui.lp(-1,Ui.dp(ctx,46));moreLp.topMargin=Ui.dp(ctx,18);
        mResultBox.addView(searchMore,moreLp);
        mScroll.getViewTreeObserver().addOnScrollChangedListener(()->{
            if(mScroll.isShown() && searchHasMore && !searchBusy && !searchFailed && ((View)mScroll.getChildAt(0)).getHeight()-mScroll.getScrollY()-mScroll.getHeight()<Ui.dp(ctx,400))loadSearchPage();
        });

        applyFastModeUi();
        renderFastPanel();
        syncGoState();
        return root;
    }

    // ------------------------------------------------------------ 输入

    private void focusSearchInput() {
        if(mInput==null)return;
        final int request=++imeRequest;
        mInput.requestFocus();
        mInput.post(()->showSearchImeWhenReady(request,0));
    }

    /** Wait for the cached tab/window to become the active IME target before asking for the keyboard. */
    private void showSearchImeWhenReady(int request,int attempt) {
        if(mInput==null || request!=imeRequest || !mInput.isShown())return;
        if(!mInput.hasFocus())mInput.requestFocus();
        if(!mInput.isAttachedToWindow() || !mInput.hasWindowFocus()) {
            if(attempt<12)mInput.postDelayed(()->showSearchImeWhenReady(request,attempt+1),50);
            return;
        }
        if(android.os.Build.VERSION.SDK_INT>=30) {
            android.view.WindowInsetsController controller=mInput.getWindowInsetsController();
            if(controller!=null) {
                controller.show(android.view.WindowInsets.Type.ime());
                return;
            }
        }
        android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)
                ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if(im!=null)im.showSoftInput(mInput,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }

    // ------------------------------------------------------------ 搜索

    // ------------------------------------------------------------ 搜索历史 / 联想

    private static List<String> history() {
        List<String> out = new ArrayList<>();
        try { org.json.JSONArray a = new org.json.JSONArray(App.prefs().getString("search_history", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i)); } catch (Exception ignored) { }
        return out;
    }
    private static void remember(String q) {
        List<String> h = history(); h.remove(q); h.add(0, q);
        while (h.size() > 12) h.remove(h.size() - 1);
        App.prefs().edit().putString("search_history", new org.json.JSONArray(h).toString()).apply();
    }

    private TextView chip(String text, View.OnClickListener click) {
        TextView c = Ui.text(ctx, text, 15, Ui.TEXT, false);
        c.setGravity(Gravity.CENTER); c.setSingleLine(true);
        c.setPadding(Ui.dp(ctx, 16), 0, Ui.dp(ctx, 16), 0);
        c.setFocusable(true);
        Ui.tile(c, false, false, 100);
        c.setOnFocusChangeListener((v, f) -> Ui.tile(c, f, false, 100));
        c.setOnClickListener(click);
        return c;
    }

    private void renderHistory() {
        if (mHistoryRow == null) return;
        List<String> h = history();
        LinearLayout row = Ui.row(ctx);
        row.setClipChildren(false); row.setClipToPadding(false);
        for (final String w : h) {
            TextView c = chip(w, v -> { mInput.setText(w); doSearch(w); });
            c.setId(View.generateViewId());
            if (w.equals(h.get(h.size() - 1))) c.setNextFocusRightId(c.getId());   // 最后一个历史词右键停住
            LinearLayout.LayoutParams lp = Ui.lp(-2, Ui.dp(ctx, 38)); lp.rightMargin = Ui.dp(ctx, 10);
            row.addView(c, lp);
        }
        mHistoryRow.removeAllViews();
        mHistoryRow.addView(row);
        boolean show = !h.isEmpty() && mSuggest.getVisibility() != View.VISIBLE && (mResultBox == null || mResultBox.getVisibility() != View.VISIBLE);
        mHistoryHead.setVisibility(show ? View.VISIBLE : View.GONE);
        mHistoryRow.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** 输入停顿 250ms 后取联想：先列匹配的历史，再列官方联想词。 */
    private void scheduleSuggest(String q) {
        pendingSuggest = q;
        mSuggest.removeCallbacks(suggestTask);
        if (q.isEmpty() || q.equals(mQuery)) { showSuggest(null, q); return; }
        mSuggest.postDelayed(suggestTask, 250);
    }
    private void runSuggest() {
        final String q = pendingSuggest; final int seq = ++suggestSeq;
        App.io().execute(() -> {
            List<String> words = new ArrayList<>();
            try { words = ink.pengfei.lvguo.net.OnlineSearch.suggest(q); } catch (Exception ignored) { }
            final List<String> got = words;
            host.runOnUiThread(() -> { if (seq == suggestSeq && q.equals(pendingSuggest)) showSuggest(got, q); });
        });
    }
    private void showSuggest(List<String> words, String q) {
        mSuggest.removeAllViews();
        if (words == null || q.isEmpty()) {
            mSuggest.setVisibility(View.GONE);
            if (mResultBox.getVisibility() != View.VISIBLE) { setHotVisible(true); }
            renderHistory();
            return;
        }
        List<String[]> rows = new ArrayList<>();
        for (String h : history()) if (h.contains(q) && !h.equals(q) && rows.size() < 3) rows.add(new String[]{h, "1"});
        for (String w : words) { boolean dup = false; for (String[] r : rows) if (r[0].equals(w)) dup = true; if (!dup && rows.size() < 8) rows.add(new String[]{w, "0"}); }
        if (rows.isEmpty()) { showSuggest(null, ""); return; }
        for (final String[] r : rows) {
            LinearLayout line = Ui.row(ctx);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setFocusable(true);
            Ui.padding(line, 16, 0, 16, 0);
            IconView ic = new IconView(ctx, "1".equals(r[1]) ? IconView.HISTORY : IconView.SEARCH, 18);
            line.addView(ic, Ui.lp(Ui.dp(ctx, 18), Ui.dp(ctx, 18)));
            android.text.SpannableString sp = new android.text.SpannableString(r[0]);
            int at = r[0].indexOf(q);
            if (at >= 0) sp.setSpan(new android.text.style.ForegroundColorSpan(Ui.ACCENT_TEXT), at, at + q.length(), 0);
            TextView t = Ui.text(ctx, "", 16, "1".equals(r[1]) ? Ui.TEXT_2 : Ui.TEXT, false);
            t.setText(sp); t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tl = Ui.lp(0, -2, 1); tl.leftMargin = Ui.dp(ctx, 14);
            line.addView(t, tl);
            line.setOnFocusChangeListener((v, f) -> {
                line.setBackground(f ? Ui.round(ctx, Ui.FOCUS_FILL, 12) : null);
                int c = f ? Ui.ON_FOCUS : "1".equals(r[1]) ? Ui.TEXT_2 : Ui.TEXT;
                t.setTextColor(c); ic.setColor(f ? Ui.ON_FOCUS : Ui.TEXT_3);
                if (f && at >= 0) { android.text.SpannableString plain = new android.text.SpannableString(r[0]); t.setText(plain); }
                else if (!f) t.setText(sp);
            });
            ic.setColor(Ui.TEXT_3);
            line.setOnClickListener(v -> { mInput.setText(r[0]); doSearch(r[0]); });
            LinearLayout.LayoutParams ll = Ui.lp(-1, Ui.dp(ctx, 48)); ll.bottomMargin = Ui.dp(ctx, 2);
            mSuggest.addView(line, ll);
        }
        mSuggest.setVisibility(View.VISIBLE);
        mHistoryHead.setVisibility(View.GONE); mHistoryRow.setVisibility(View.GONE);
        setHotVisible(false);
    }

    private void doSearch(String q) {
        if (mFastOn) return;   // 快搜模式下不走中文搜索
        android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)
                ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if(im!=null)im.hideSoftInputFromWindow(mInput.getWindowToken(),0);
        mQuery = q == null ? "" : q.trim();
        if (mSuggest != null) { mSuggest.removeCallbacks(suggestTask); suggestSeq++; mSuggest.removeAllViews(); mSuggest.setVisibility(View.GONE); }
        if (!mQuery.isEmpty()) remember(mQuery);
        if (mQuery.isEmpty()) {
            searchGeneration++;searchHasMore=false;searchBusy=false;searchFailed=false;
            searchPage=1;searchTotal=0;searchItems.clear();searchIds.clear();
            mInput.setText("");
            mInput.setHint("输入剧名…");
            mResultBox.setVisibility(View.GONE);
            mGrid.setData(null);
            setHotVisible(true);renderHistory();
            searchMore.setVisibility(View.GONE);mHint.setText("");
            mScroll.smoothScrollTo(0,0);
            return;
        }
        mInput.setText(mQuery);
        mInput.setSelection(mInput.length());
        mInput.setHint("输入剧名…");
        mInput.clearFocus();
        searchGeneration++;searchPage=1;searchTotal=0;searchBusy=false;searchHasMore=true;searchItems.clear();searchIds.clear();
        setHotVisible(false);
        if (mHistoryHead != null) { mHistoryHead.setVisibility(View.GONE); mHistoryRow.setVisibility(View.GONE); }
        mScroll.smoothScrollTo(0,0);
        mResultBox.setVisibility(View.VISIBLE);mResultTitle.setText("搜索结果");mGrid.setData(null);mGrid.showLoading();
        loadSearchPage();
    }
    private void loadSearchPage(){
        if(searchBusy || !searchHasMore || mQuery.isEmpty())return;
        searchBusy=true;searchFailed=false;final int generation=searchGeneration,page=searchPage;final String query=mQuery;
        searchMore.setVisibility(View.GONE);
        if(searchItems.isEmpty())mHint.setText("正在搜索「"+query+"」…");
        App.io().execute(()->{try{
            OnlineSearch.Page found=OnlineSearch.page(query,page);
            host.runOnUiThread(()->{
                if(generation!=searchGeneration)return;
                searchBusy=false;searchPage=found.number+1;searchTotal=found.total;searchHasMore=found.more;
                List<Series> added=new ArrayList<>();for(Series item:found.items)if(searchIds.add(item.seriesId)){searchItems.add(item);added.add(item);}
                if(page==1)mGrid.setData(searchItems);else mGrid.append(added);
                mHint.setText(searchItems.isEmpty()?"没有找到相关短剧":"共 "+Math.max(searchTotal,searchItems.size())+" 部");
                searchMore.setVisibility(View.GONE);
            });
        }catch(Exception error){host.runOnUiThread(()->{
            if(generation!=searchGeneration)return;searchBusy=false;searchFailed=true;mGrid.finishLoading();
            mHint.setText(error.getMessage());searchMore.setVisibility(View.VISIBLE);searchMore.setFocusable(true);searchMore.setEnabled(true);searchMore.setText("重试加载搜索结果");
        });}});
    }

    private List<Series> topN(List<Series> src, int n) {
        if (src == null) return new ArrayList<>();
        return src.size() <= n ? src : new ArrayList<>(src.subList(0, n));
    }

    // ------------------------------------------------------------ 热搜

    private boolean hotShown = true;
    private boolean hotVisible() { return hotShown; }
    /** 热搜区整体显隐：有排名海报就显示海报网格，否则显示文字热词（或加载骨架）。 */
    private void setHotVisible(boolean show) {
        hotShown = show;
        mHotHead.setVisibility(show ? View.VISIBLE : View.GONE);
        boolean grid = mHotGrid != null && mHotGrid.count() > 0;
        if (mHotGrid != null) mHotGrid.setVisibility(show && grid ? View.VISIBLE : View.GONE);
        mHotHost.setVisibility(show && !grid ? View.VISIBLE : View.GONE);
    }

    private List<String> defaultHot() {
        List<String> l = new ArrayList<>();
        for (String s : FALLBACK_HOT) l.add(s);
        return l;
    }

    private void loadHot() {
        if(mHotLoaded)return;mHotLoaded=true;
        App.io().execute(()->{
            List<Series> picks=new ArrayList<>();
            try{picks=Repo.rank("ranklist_hot_search_sc",null,24);}catch(Exception ignored){}
            final List<Series> result=picks;
            host.runOnUiThread(()->{
                hotSeries.clear();java.util.LinkedHashSet<String> words=new java.util.LinkedHashSet<>();
                for(Series item:result)if(item.title!=null && !item.title.isEmpty()){
                    hotSeries.put(item.title,item);words.add(item.title);
                }
                hotOffset=0;
                List<Series> ranked=new ArrayList<>();
                for(Series item:result){if(item.title==null||item.title.isEmpty())continue;item.rank=ranked.size()+1;item.showRank=true;ranked.add(item);if(ranked.size()>=12)break;}
                if(!ranked.isEmpty()){
                    hotWords=new ArrayList<>(words);
                    mHotHost.removeAllViews();mHotHost.setVisibility(View.GONE);
                    mHotGrid.setData(ranked);mHotGrid.setVisibility(hotVisible()?View.VISIBLE:View.GONE);
                    mHotPicks.clear(); mHotPicks.addAll(ranked);
                    if (mFastOn) renderFastPanel();
                    if(mNavId!=0)mHotGrid.setLeftNavId(mNavId);
                    return;
                }
                mHotGrid.finishLoading();mHotGrid.setVisibility(View.GONE);mHotHost.setVisibility(hotShown?View.VISIBLE:View.GONE);   // 接口失败：回退文字热词
                if(words.isEmpty()){
                    mHotHost.removeAllViews();
                    TextView retry=Ui.action(ctx,"热搜暂未加载，点击重试",IconView.REFRESH,false);
                    retry.setOnClickListener(v->{mHotLoaded=false;showHotLoading();loadHot();});
                    mHotHost.addView(retry,Ui.lp(-2,Ui.dp(ctx,44)));
                }else fillHot(new ArrayList<>(words));
            });
        });
    }
    private void fillHot(List<String> words){hotWords=new ArrayList<>(words);mHotRotate.setEnabled(!hotWords.isEmpty());renderHot();}
    private void showHotLoading(){
        // 热搜榜是海报网格，加载中也用海报骨架
        mHotHost.removeAllViews();mHotHost.setVisibility(View.GONE);
        mHotGrid.setVisibility(hotShown?View.VISIBLE:View.GONE);mHotGrid.showLoading();
    }
    private void renderHot(){
        mHotHost.removeAllViews();
        int columns=ctx.getResources().getConfiguration().screenWidthDp>=1100?4:3;
        int count=Math.min(12,hotWords.size());LinearLayout row=null;
        for(int i=0;i<count;i++){
            if(i%columns==0){row=Ui.row(ctx);LinearLayout.LayoutParams rlp=Ui.lp(-1,-2);rlp.bottomMargin=Ui.dp(ctx,10);mHotHost.addView(row,rlp);}
            final String word=hotWords.get((hotOffset+i)%hotWords.size());
            final Series pick=hotSeries.get(word);
            TextView chip=Ui.text(ctx,word,14,Ui.TEXT_2,false);
            chip.setSingleLine(true);chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setGravity(Gravity.CENTER_VERTICAL);chip.setFocusable(true);chip.setContentDescription(word);
            Ui.tile(chip,false,false,14);
            Ui.padding(chip,16,10,16,10);
            chip.setOnFocusChangeListener((v,has)->Ui.tile((TextView)v,has,false,14));
            chip.setOnClickListener(v->{if(pick!=null)host.openDetail(pick);else doSearch(word);});
            LinearLayout.LayoutParams lp=Ui.lp(0,Ui.dp(ctx,44),1);
            chip.setId(View.generateViewId());if(i%columns==columns-1||i==count-1)chip.setNextFocusRightId(chip.getId());   // 行尾右键停住
            if(i%columns!=0)lp.leftMargin=Ui.dp(ctx,10);row.addView(chip,lp);
        }
        if(row!=null)for(int i=count%columns;i>0 && i<columns;i++){
            LinearLayout.LayoutParams lp=Ui.lp(0,1,1);lp.leftMargin=Ui.dp(ctx,10);row.addView(new View(ctx),lp);
        }
    }

    // ------------------------------------------------------------ 快搜键盘

    private void setFastMode(boolean on, boolean moveFocus) {
        if (mFastOn == on) {
            applyFastModeUi();
            if (moveFocus && on) focusEntryKey();
            return;
        }
        // 保存当前模式的输入，回填另一套的输入（两套内容不交叉）
        if (mFastOn) mFastQuery = mInput.getText().toString();
        else mImeQuery = mInput.getText().toString();
        mFastOn = on;
        App.prefs().edit().putBoolean(PREF_FAST_KB, on).apply();   // 记住这次的选择
        mSuppress = true;
        mInput.setText(on ? mFastQuery : mImeQuery);
        mInput.setSelection(mInput.length());
        mSuppress = false;
        hideIme();
        applyFastModeUi();
        syncGoState();
        if (on) {
            if (InitialSuggest.normalize(mInput.getText().toString()).isEmpty()) renderFastPanel();
            else scheduleFastSuggest(mInput.getText().toString());
            if (moveFocus) focusEntryKey();
        } else {
            renderHomeSections();
            if (moveFocus) focusSearchInput();
        }
    }

    /** 进入快搜模式时的落点：没有延续的搜索内容 → M；有内容 → A，方便继续输入。 */
    private void focusEntryKey() {
        if (mKeyboard == null) return;
        if (InitialSuggest.normalize(mInput.getText().toString()).isEmpty()) mKeyboard.focusLetterM();
        else {
            View first = mKeyboard.firstKey();
            if (first != null) first.requestFocus();
        }
    }

    private void applyFastModeUi() {
        mKbRow.setVisibility(mFastOn ? View.VISIBLE : View.GONE);
        mInput.setFocusable(!mFastOn);
        mInput.setFocusableInTouchMode(!mFastOn);
        mInput.setShowSoftInputOnFocus(!mFastOn);
        if (mFastBtn != null) Ui.buttonState(mFastBtn, mFastBtn.hasFocus(), mFastOn);
        mInput.setHint(mFastOn ? "输入剧名首字母或拼音，如csba" : "输入剧名或首字母，例如 bylxr");
        if (mKeyboard != null) mKeyboard.bindExits(mFastBtn != null ? mFastBtn.getId() : 0, mNavId);
        if (mFastOn) {
            // 快搜模式：页面自带的历史/热搜/结果区都不显示，内容只在右侧面板里
            mHistoryHead.setVisibility(View.GONE);
            mHistoryRow.setVisibility(View.GONE);
            mHotHead.setVisibility(View.GONE);
            mHotHost.setVisibility(View.GONE);
            mHotGrid.setVisibility(View.GONE);
            mResultBox.setVisibility(View.GONE);
            mCardGrid.removeAllViews();
        }
    }

    /** 系统键盘模式下的页面区块：历史 + 热搜（结果页显示时让位）。 */
    private void renderHomeSections() {
        if (mFastOn) return;
        boolean results = mResultBox != null && mResultBox.getVisibility() == View.VISIBLE;
        boolean empty = mInput.getText().toString().trim().isEmpty();
        boolean show = !results && empty;
        renderHistory();
        mHistoryHead.setVisibility(show && !history().isEmpty() ? View.VISIBLE : View.GONE);
        mHistoryRow.setVisibility(show && !history().isEmpty() ? View.VISIBLE : View.GONE);
        mHotHead.setVisibility(show ? View.VISIBLE : View.GONE);
        boolean grid = mHotGrid != null && mHotGrid.count() > 0;
        mHotGrid.setVisibility(show && grid ? View.VISIBLE : View.GONE);
        mHotHost.setVisibility(show && !grid ? View.VISIBLE : View.GONE);
    }

    private void typeChar(char c) {
        if (mInput.length() >= 32) return;
        android.text.Editable text = mInput.getText();
        int start = mInput.getSelectionStart(), end = mInput.getSelectionEnd();
        if (start < 0) start = text.length();
        if (end < 0) end = start;
        if (start > end) { int swap = start; start = end; end = swap; }
        text.replace(start, end, String.valueOf(c));
        mInput.setSelection(start + 1);
    }

    private void backspace() {
        android.text.Editable text = mInput.getText();
        int start = mInput.getSelectionStart(), end = mInput.getSelectionEnd();
        if (start < 0) return;
        if (start != end) text.delete(Math.min(start, end), Math.max(start, end));
        else if (start > 0) text.delete(start - 1, start);
        // 删到没有内容时，焦点回 M
        if (mFastOn && mInput.getText().toString().trim().isEmpty()) mKeyboard.focusLetterM();
    }

    private void hideIme() {
        if (mInput == null) return;
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(mInput.getWindowToken(), 0);
    }

    /** 快搜模式输入框只读，「搜索」按钮天然不可用；系统键盘模式下中文查询才可用。 */
    private void syncGoState() {
        if (mGo == null || mInput == null) return;
        String text = mInput.getText().toString().trim();
        boolean usable = !mFastOn && containsCjk(text);
        mGo.setEnabled(usable);
        mGo.setFocusable(usable);
        mGo.setAlpha(usable ? 1f : 0.35f);
    }

    private static boolean containsCjk(CharSequence text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) return true;
        }
        return false;
    }

    // ------------------------------------------------------------ 快搜候选

    private void scheduleFastSuggest(String raw) {
        if (mInput == null) return;
        if (mFastSuggestTask != null) mInput.removeCallbacks(mFastSuggestTask);
        final String q = InitialSuggest.normalize(raw);
        if (q.isEmpty()) {
            mFastSuggestGen++;
            mPendingQuery = "";
            renderFastPanel();
            return;
        }
        final int gen = ++mFastSuggestGen;
        mFastSuggestTask = () -> runFastSuggest(q, gen);
        mInput.postDelayed(mFastSuggestTask, SUGGEST_DELAY_MS);
    }

    private void runFastSuggest(final String q, final int gen) {
        if (!mFastOn || mKbRow == null || mKbRow.getVisibility() != View.VISIBLE) return;
        if (mFastSuggestBusy) { mPendingQuery = q; return; }
        mFastSuggestBusy = true;
        App.io().execute(() -> {
            InitialSuggest.Hit hit = null;
            String error = null;
            try {
                hit = InitialSuggest.fetch(q);
            } catch (Exception failure) {
                error = failure.getMessage() == null ? "联想失败" : failure.getMessage();
            }
            final InitialSuggest.Hit result = hit;
            final String message = error;
            host.runOnUiThread(() -> {
                mFastSuggestBusy = false;
                if (gen == mFastSuggestGen) renderCandidates(result, message);
                if (!mPendingQuery.isEmpty()) {
                    String next = mPendingQuery;
                    mPendingQuery = "";
                    scheduleFastSuggest(next);
                }
            });
        });
    }

    /** 没输入 → 热搜榜；输入中 → 搜索结果。条目全部铺出。 */
    private void renderFastPanel() {
        if (mCardGrid == null || !mFastOn) return;
        String q = InitialSuggest.normalize(mInput.getText().toString());
        if (!q.isEmpty()) return;   // 有输入时由联想结果负责渲染
        mPanelTitle.setText("热搜榜");
        fillCards(mHotPicks, "热搜加载中…");
    }

    private void renderCandidates(InitialSuggest.Hit hit, String error) {
        if (mCardGrid == null || !mFastOn) return;
        mPanelTitle.setText("搜索结果");
        if (error != null) {
            fillCards(new ArrayList<Series>(), InitialSuggest.cooling() ? "联想暂不可用" : "联想失败，换个字母试试");
            return;
        }
        if (hit == null || hit.series.isEmpty()) {
            fillCards(new ArrayList<Series>(), "没有匹配的剧，换几个字母试试");
            return;
        }
        fillCards(hit.series, "");
    }

    /**
     * 按面板实际宽度算列数，铺满全部条目（与 CardGrid 同一套算法思路）：
     * 1280dp 电视约 7 列，960dp 窄屏自动降到 4 列。
     */
    private void fillCards(List<Series> list, String emptyText) {
        int columns = cardColumns();
        // 先清空再设列数：GridLayout 在子视图列索引超过新列数时会抛 IllegalArgumentException
        mCardGrid.removeAllViews();
        mCardGrid.setColumnCount(columns);
        for (int i = 0; i < list.size(); i++) {
            final Series series = list.get(i);
            PosterCard card = new PosterCard(ctx, series, CARD_W_DP, CARD_H_DP);
            card.setOnClickListener(v -> host.openDetail(series));
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams(
                    android.widget.GridLayout.spec(i / columns),
                    android.widget.GridLayout.spec(i % columns));
            // PosterCard 内部有 2dp 内边距，格子要给「卡片宽 + 4」，否则右边会被裁掉一条
            lp.width = Ui.dp(ctx, CARD_W_DP + 4);
            lp.height = Ui.dp(ctx, CARD_TOTAL_H_DP + 4);
            lp.setMargins(0, 0, Ui.dp(ctx, CARD_GAP_DP), Ui.dp(ctx, 6));
            mCardGrid.addView(card, lp);
        }
        // 布局完成、即将绘制时再触发加载：这时 isShown() 必为真，ImageLoader 不会丢弃请求
        scheduleCoverLoad();
        if (list.isEmpty() && emptyText != null && !emptyText.isEmpty()) {
            mPanelNote.setText(emptyText);
            mPanelNote.setVisibility(View.VISIBLE);
        } else {
            mPanelNote.setVisibility(View.GONE);
        }
    }

    /** 下一次布局/pre-draw 时再触发加载，保证卡片此刻已经真正可见。 */
    private void scheduleCoverLoad() {
        if (mCardGrid == null) return;
        if (mCardPreDraw != null) {
            ViewTreeObserver observer = mCardGrid.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(mCardPreDraw);
        }
        mCardPreDraw = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                ViewTreeObserver observer = mCardGrid.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                mCardPreDraw = null;
                for (int i = 0; i < mCardGrid.getChildCount(); i++) {
                    View child = mCardGrid.getChildAt(i);
                    if (child instanceof PosterCard) ((PosterCard) child).forceLoad();
                }
                return true;
            }
        };
        mCardGrid.getViewTreeObserver().addOnPreDrawListener(mCardPreDraw);
    }

    /** 面板宽度 / (卡片宽 + 4 + 间距)，与 CardGrid 的列数算法一致。 */
    private int cardColumns() {
        int widthPx = mPanel == null ? 0 : mPanel.getWidth();
        if (widthPx <= 0) widthPx = Ui.dp(ctx, 769);   // 首次渲染前按 1280dp 电视的默认面板宽度估算
        int target = Ui.dp(ctx, CARD_W_DP + 4);
        int gap = Ui.dp(ctx, CARD_GAP_DP);
        int columns = Math.max(1, (widthPx + gap) / (target + gap));
        return Math.min(columns, MAX_CARD_COLS);
    }

    private boolean insideCardRow(View view) {
        View current = view;
        while (current != null) {
            if (current == mCardGrid) return true;
            if (!(current.getParent() instanceof View)) return false;
            current = (View) current.getParent();
        }
        return false;
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    public void onShow() {
        loadHot();
        if (mFastOn) renderFastPanel(); else renderHomeSections();
    }

    @Override
    public boolean onBack() {
        // 高亮在候选卡片上按返回 → 回到删除键，而不是清空输入或退出
        if (mFastOn && insideCardRow(host.getCurrentFocus())) {
            mKeyboard.focusDelete();
            return true;
        }
        if (mFastOn) {
            if (mInput != null && !mInput.getText().toString().trim().isEmpty()) {
                mInput.setText("");
                renderFastPanel();
                mKeyboard.focusLetterM();   // 返回清空后，焦点回 M
                return true;
            }
            return false;
        }
        if (mQuery.isEmpty()) return false;
        doSearch("");
        focusFirst();
        mScroll.smoothScrollTo(0, 0);
        return true;
    }

    private void renderList(List<Series> list) {
        mGrid.setData(list);
    }

    @Override
    public void focusFirst() {
        if (mFastOn) {
            focusEntryKey();
            return;
        }
        focusSearchInput();
    }

    @Override
    public void bindNav(int navViewId) {
        mNavId = navViewId;
        if (mGrid != null) mGrid.setLeftNavId(navViewId);
        if (mHotGrid != null) mHotGrid.setLeftNavId(navViewId);
        if (mKeyboard != null) mKeyboard.bindExits(mFastBtn != null ? mFastBtn.getId() : 0, navViewId);
        if (mInput != null && mInput.getParent() instanceof View) {
            ((View) mInput.getParent()).setNextFocusLeftId(navViewId);
        }
    }
}
