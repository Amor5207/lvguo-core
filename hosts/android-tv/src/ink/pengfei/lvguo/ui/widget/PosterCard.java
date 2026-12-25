package ink.pengfei.lvguo.ui.widget;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.img.ImageLoader;
import ink.pengfei.lvguo.model.SeasonTitle;
import ink.pengfei.lvguo.model.Series;
import ink.pengfei.lvguo.ui.Ui;

/**
 * 竖版短剧封面卡（约 2:3）。聚焦时保持原尺寸，用珊瑚描边和标题提亮提示焦点。
 *
 * 只负责展示与聚焦反馈；封面加载延后到"进入视窗"时才触发（见 onActiveChanged）。
 */
public class PosterCard extends LinearLayout implements HScrollRow.Visible {

    public interface OnHighlighted { void onHighlighted(); }
    private OnHighlighted mOnHighlighted;
    private Runnable mOnFocused;
    private TextView mSubtitle;

    public void setOnHighlighted(OnHighlighted cb) { mOnHighlighted = cb; }
    public void setOnFocused(Runnable callback) { mOnFocused = callback; }
    public Runnable getOnFocused() { return mOnFocused; }
    public void setBadge(String badge) {
        if (badge == null || badge.isEmpty()) {
            mBadge.setVisibility(GONE);
        } else {
            mBadge.setText(badge);
            mBadge.setVisibility(VISIBLE);
            mBadge.setTextColor(0xFFFFFFFF);
        }
    }
    public void setSubtitle(String subtitle) {
        if (mSubtitle == null) {
            mSubtitle = Ui.ellipsis(getContext(), "", 12f, Ui.TEXT_3, 1);
            LayoutParams lp = new LayoutParams(mW, -2);
            lp.topMargin = Ui.dp(getContext(), 1);
            addView(mSubtitle, lp);
        }
        mSubtitle.setText(subtitle == null ? "" : subtitle);
        mSubtitle.setVisibility(subtitle == null || subtitle.isEmpty() ? GONE : VISIBLE);
    }

    private final ImageView mCover;
    private final TextView mTitle;
    private final TextView mBadge;
    private TextView mSeasonBadge;
    private final TextView mMissingCover;
    private boolean mSeasonBadgeEnabled;
    private String mSeasonTitle;
    private final FrameLayout mFrame;
    private final int mW, mH;
    private String mUrl;
    private String mSeriesId;
    private boolean mLoaded;
    private boolean mActive;

    public String getSeriesId() { return mSeriesId; }

    /** 封面角标统一基础样式：11sp、透黑胶囊、相同的 7/3dp 内边距，字重由调用方指定。 */
    private static TextView cornerBadge(Context c, int textColor, boolean bold) {
        TextView badge = Ui.text(c, "", 11, textColor, bold);
        badge.setBackground(Ui.pill(c, 0x8C000000));
        badge.setPadding(Ui.dp(c, 7), Ui.dp(c, 3), Ui.dp(c, 7), Ui.dp(c, 3));
        return badge;
    }

    public PosterCard(Context c, Series s, int wDp, int hDp) {
        super(c);
        mW = Ui.dp(c, wDp);
        mH = Ui.dp(c, hDp);

        setOrientation(VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setClipChildren(false);
        setClipToPadding(false);
        setBackgroundColor(Color.TRANSPARENT);
        if(android.os.Build.VERSION.SDK_INT>=26)setDefaultFocusHighlightEnabled(false);
        setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2));

        // ---- 封面容器
        mFrame = new RoundFrame(c, 12);
        mFrame.setBackground(Ui.round(c, Ui.SURFACE, 12));

        mCover = new ImageView(c);
        mCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mFrame.addView(mCover, new FrameLayout.LayoutParams(-1, -1));
        mMissingCover = Ui.text(c, "暂无封面", 15f, Ui.TEXT_4, false);
        mMissingCover.setGravity(Gravity.CENTER);
        mFrame.addView(mMissingCover, new FrameLayout.LayoutParams(-1, -1));
        mMissingCover.setVisibility(GONE);

        // 底部渐变，保证角标可读
        View scrim = new View(c);
        scrim.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0x99000000, 0x00000000}));
        mFrame.addView(scrim, new FrameLayout.LayoutParams(-1, Ui.dp(c, 48), Gravity.BOTTOM));

        // 右下角：集数 / 榜单名次
        mBadge = cornerBadge(c, 0xFFFFFFFF, false);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.RIGHT);
        bp.setMargins(0, 0, Ui.dp(c, 7), Ui.dp(c, 7));
        mFrame.addView(mBadge, bp);
        mBadge.setVisibility(GONE);

        // 左下角：季数角标（关闭时完全不创建视图）
        mSeasonBadgeEnabled = App.prefs().getBoolean("show_season_badge", false);
        if (mSeasonBadgeEnabled) ensureSeasonBadge(c);

        addView(mFrame, new LayoutParams(mW, mH));

        // ---- 标题
        mTitle = Ui.ellipsis(c, s == null ? "" : s.title, 14f, Ui.TEXT_2, 1);
        LinearLayout.LayoutParams tp = new LayoutParams(mW, Ui.dp(c, 24));
        mTitle.setGravity(Gravity.CENTER_VERTICAL);
        tp.topMargin = Ui.dp(c, 7);
        mTitle.setPadding(Ui.dp(c, 2), 0, Ui.dp(c, 2), 0);
        addView(mTitle, tp);
        if (Ui.cardTitleLines > 1) setTitleLines(Ui.cardTitleLines);   // 全局「剧名行数」设置

        setOnFocusChangeListener((v, has) -> {
            Ui.focus(mFrame);               // 卡片获得焦点时保持原尺寸
            mTitle.setTextColor(has ? Ui.TEXT : Ui.TEXT_2);
            mTitle.setTypeface(android.graphics.Typeface.defaultFromStyle(has ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
            ((RoundFrame) mFrame).setRing(has, Ui.FOCUS_RING, 3f);
            if (has) {
                ensureLoaded();
                if(getContext() instanceof ink.pengfei.lvguo.ui.RootActivity)((ink.pengfei.lvguo.ui.RootActivity)getContext()).setCoverBackground(mUrl);
                if (mOnFocused != null) mOnFocused.run();
                if (mOnHighlighted != null) mOnHighlighted.onHighlighted();
            }
        });

        if (s != null) bind(s);
    }

    public void bind(Series s) {
        mSeriesId = s.seriesId;
        mUrl = s.cover;
        if(getContext() instanceof ink.pengfei.lvguo.ui.RootActivity)((ink.pengfei.lvguo.ui.RootActivity)getContext()).seedCoverBackground(mUrl);
        mMissingCover.setVisibility(mUrl == null ||
                !(mUrl.startsWith("http://") || mUrl.startsWith("https://")) ? VISIBLE : GONE);
        mLoaded = false;
        mCover.setTag(ink.pengfei.lvguo.R.id.img_tag,null);
        mCover.setImageDrawable(null);
        mFrame.setBackground(Ui.round(getContext(), Ui.SURFACE, 12));

        String badge = null;
        if (s.rank > 0 && s.rank <= 99 && s.showRank) {
            badge = "TOP " + s.rank;
        } else if (s.episodeCount > 0) {
            badge = s.episodeCount + "集";
        }
        if (badge != null) {
            mBadge.setText(badge);
            mBadge.setVisibility(VISIBLE);
            mBadge.setTextColor(s.showRank && s.rank <= 3 ? 0xFFFFD27A : 0xFFFFFFFF);
        } else {
            mBadge.setVisibility(GONE);
        }
        setTitleText(s.title == null ? "" : s.title);
        if (mSeasonBadgeEnabled) {
            mSeasonTitle = s.title;
            updateSeasonBadge();
        }
        if (mActive) ensureLoaded();
    }

    private void setTitleText(String title) {
        if (mTitle == null) return;
        String text = title == null ? "" : title;
        if (mTitleLineHeightPx <= 0 || text.isEmpty()) {
            mTitle.setText(text);
            return;
        }
        final int target = mTitleLineHeightPx;
        android.text.SpannableString span = new android.text.SpannableString(text);
        span.setSpan(new android.text.style.LineHeightSpan() {
            @Override public void chooseHeight(CharSequence s, int start, int end, int spanstartv,
                                               int lineHeight, android.graphics.Paint.FontMetricsInt fm) {
                int extra = target - (fm.descent - fm.ascent);
                if (extra > 0) fm.descent += extra;
            }
        }, 0, text.length(), android.text.Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
        mTitle.setText(span);
    }

    private void ensureSeasonBadge(Context c) {
        if (mSeasonBadge != null) return;
        mSeasonBadge = cornerBadge(c, 0xFFC6ED92, true);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.LEFT);
        sp.setMargins(Ui.dp(c, 7), 0, 0, Ui.dp(c, 7));
        mFrame.addView(mSeasonBadge, sp);
        mSeasonBadge.setVisibility(GONE);
    }

    /** 个别页面可单独关闭季数角标；默认跟随设置页全局开关。 */
    public void setSeasonBadgeEnabled(boolean enabled) {
        mSeasonBadgeEnabled = enabled;
        if (enabled) {
            if (App.prefs().getBoolean("show_season_badge", false)) {
                ensureSeasonBadge(getContext());
                updateSeasonBadge();
            } else if (mSeasonBadge != null) {
                mSeasonBadge.setVisibility(GONE);
            }
        } else if (mSeasonBadge != null) {
            mSeasonBadge.setVisibility(GONE);
        }
    }

    private void updateSeasonBadge() {
        if (mSeasonBadge == null) return;
        String label = mSeasonBadgeEnabled ? SeasonTitle.badge(mSeasonTitle) : null;
        if (label == null) {
            mSeasonBadge.setVisibility(GONE);
        } else {
            mSeasonBadge.setText(label);
            mSeasonBadge.setVisibility(VISIBLE);
        }
    }

    /** 仅刷新卡片内容；用于分页追加时同组卡片换代表季，保留当前焦点描边。 */
    public void rebind(Series s) {
        boolean focused = hasFocus();
        bind(s);
        if (focused) {
            ensureLoaded();
            Ui.focus(mFrame);
            mTitle.setTextColor(Ui.TEXT);
            mTitle.setTypeface(android.graphics.Typeface.defaultFromStyle(android.graphics.Typeface.BOLD));
            ((RoundFrame) mFrame).setRing(true, Ui.FOCUS_RING, 3f);
        }
    }

    private void ensureLoaded() {
        if (mLoaded || mUrl == null || mUrl.isEmpty()) return;
        mLoaded = true;
        ImageLoader.load(mUrl, mCover, mW, mH);
    }

    @Override
    public void onActiveChanged(boolean active) {
        mActive = active;
        if (active) ensureLoaded();
        else if(mLoaded){mLoaded=false;mCover.setTag(ink.pengfei.lvguo.R.id.img_tag,null);mCover.setImageDrawable(null);}
    }

    @Override protected void onDetachedFromWindow(){
        onActiveChanged(false);super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------ 封面上的操作蒙层

    private static PosterCard sMasked;
    private FrameLayout mMask;

    /** 蒙层动作：由页面决定文案、图标和是否危险操作。 */
    public static final class Action {
        final String label;
        final int icon, fill, ink;
        final Runnable action;

        private Action(String label, int icon, int fill, int ink, Runnable action) {
            this.label = label == null ? "" : label;
            this.icon = icon;
            this.fill = fill;
            this.ink = ink;
            this.action = action;
        }
    }

    public static Action action(String label, int icon, Runnable action) {
        return new Action(label, icon, 0xFFFFFFFF, 0xFF111111, action);
    }

    public static Action dangerAction(String label, int icon, Runnable action) {
        return new Action(label, icon, 0xFFFF453A, 0xFFFFFFFF, action);
    }

    /**
     * 在封面上盖一层蒙层，按传入顺序竖排按钮，焦点先落在第一个动作。
     * 聚焦的按钮是实心，未聚焦只是半透明描边；上下键切换；左右键 / 菜单键 / 返回键取消。
     */
    private void showActions(Action... actions) {
        if (actions == null || actions.length == 0) return;
        if (sMasked != null && sMasked != this) sMasked.hideAction(false);
        Context c = getContext();
        if (mMask == null) {
            mMask = new FrameLayout(c);
            mMask.setBackgroundColor(0xD9000000);
            mFrame.addView(mMask, new FrameLayout.LayoutParams(-1, -1));
        }
        mMask.removeAllViews();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        col.setGravity(Gravity.CENTER);
        int bw = Math.min(mW - Ui.dp(c, 20), Ui.dp(c, 96));
        final View[] buttons = new View[actions.length];
        for (int i = 0; i < actions.length; i++) {
            Action item = actions[i];
            View button = maskButton(c, item.label, item.icon, item.fill, item.ink);
            LayoutParams lp = new LayoutParams(bw, Ui.dp(c, 38));
            if (i > 0) lp.topMargin = Ui.dp(c, 12);
            col.addView(button, lp);
            buttons[i] = button;
        }
        mMask.addView(col, new FrameLayout.LayoutParams(-1, -1));
        mMask.setVisibility(VISIBLE);
        mMask.setAlpha(0f);
        mMask.animate().alpha(1f).setDuration(140).start();
        for (int i = 0; i < buttons.length; i++) {
            final View button = buttons[i];
            final Action item = actions[i];
            button.setId(View.generateViewId());
            button.setOnClickListener(v -> {
                hideAction(false);
                requestFocus();
                if (item.action != null) item.action.run();
            });
        }
        for (int i = 0; i < buttons.length; i++) {
            View button = buttons[i];
            button.setNextFocusUpId(i == 0 ? button.getId() : buttons[i - 1].getId());
            button.setNextFocusDownId(i == buttons.length - 1 ? button.getId() : buttons[i + 1].getId());
        }
        android.view.View.OnKeyListener keys = (v, code, e) -> {
            if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
            switch (code) {
                case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                case android.view.KeyEvent.KEYCODE_MENU:
                    hideAction(true);
                    return true;
            }
            return false;
        };
        // 焦点离开按钮（比如被别的界面抢走）就收起蒙层
        android.view.View.OnFocusChangeListener lost = (v, has) -> {
            if (has) return;
            post(() -> {
                if (mMask == null || mMask.getVisibility() != VISIBLE) return;
                for (View button : buttons) if (button.hasFocus()) return;
                hideAction(false);
            });
        };
        for (View button : buttons) {
            button.setOnKeyListener(keys);
            chainFocus(button, lost);
        }
        sMasked = this;
        buttons[0].requestFocus();
    }

    private static void chainFocus(View v, android.view.View.OnFocusChangeListener extra) {
        final android.view.View.OnFocusChangeListener own = v.getOnFocusChangeListener();
        v.setOnFocusChangeListener((x, has) -> { if (own != null) own.onFocusChange(x, has); extra.onFocusChange(x, has); });
    }

    /** 蒙层上的按钮（图标 + 文字居中）：聚焦=实心色块 + 粗体；未聚焦=透明底 + 半透明白描边。 */
    private static View maskButton(Context c, String text, int icon, int fill, int ink) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) b.setDefaultFocusHighlightEnabled(false);
        ink.pengfei.lvguo.ui.IconView iv = new ink.pengfei.lvguo.ui.IconView(c, icon, 15);
        b.addView(iv, new LayoutParams(Ui.dp(c, 15), Ui.dp(c, 15)));
        TextView t = Ui.text(c, text, 14, 0xFFFFFFFF, true);
        t.setSingleLine(true);
        LayoutParams tl = new LayoutParams(-2, -2); tl.leftMargin = Ui.dp(c, 5);
        b.addView(t, tl);
        Runnable paint = () -> {
            boolean f = b.isFocused();
            b.setBackground(f ? Ui.round(c, fill, 19) : Ui.roundStroke(c, 0x33FFFFFF, 19, 0x66FFFFFF, 1));
            int color = f ? ink : 0xFFFFFFFF;
            t.setTextColor(color);
            iv.setColor(color);
            t.setTypeface(android.graphics.Typeface.defaultFromStyle(f ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
        };
        paint.run();
        b.setOnFocusChangeListener((v, has) -> paint.run());
        return b;
    }

    public void hideAction(boolean refocus) {
        if (sMasked == this) sMasked = null;
        if (mMask == null || mMask.getVisibility() != VISIBLE) return;
        mMask.setVisibility(GONE);
        if (refocus) requestFocus();
    }

    /** 返回键先关掉正在显示的蒙层（由 RootActivity 调用）。 */
    public static boolean dismissActive() {
        if (sMasked == null) return false;
        sMasked.hideAction(true);
        return true;
    }

    /** 卡片：长按确定或菜单键弹出指定操作蒙层。 */
    public void enableActions(Action... actions) {
        if (actions == null || actions.length == 0) return;
        final Action[] items = actions;
        Runnable open = () -> showActions(items);
        setOnLongClickListener(v -> { open.run(); return true; });
        setOnKeyListener((v, code, e) -> {
            if (code == android.view.KeyEvent.KEYCODE_MENU && e.getAction() == android.view.KeyEvent.ACTION_DOWN) { open.run(); return true; }
            return false;
        });
    }

    /** 让外部（如横向行）能精确控制何时解码 */
    public void forceLoad() {
        ensureLoaded();
    }

    private int mTitleHeightPx = -1;
    private int mTitleLineHeightPx = -1;

    /** 标题最多显示几行；统一首行基线，避免单行/多行因行距布局产生垂直偏移。 */
    public void setTitleLines(int lines) {
        if (lines <= 1 || mTitle == null) return;
        if (mTitleLineHeightPx <= 0) mTitleLineHeightPx = mTitle.getLineHeight();
        mTitle.setSingleLine(false);
        mTitle.setMaxLines(lines);
        mTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mTitle.setGravity(Gravity.TOP | Gravity.START);
        mTitle.setLineSpacing(0, 1f);
        android.view.ViewGroup.LayoutParams lp = mTitle.getLayoutParams();
        if (lp != null) {
            mTitleHeightPx = mTitleLineHeightPx * lines + Ui.dp(getContext(), 6);
            lp.height = mTitleHeightPx;
            mTitle.setLayoutParams(lp);
        }
        setTitleText(mTitle.getText() == null ? "" : mTitle.getText().toString());
    }

}
