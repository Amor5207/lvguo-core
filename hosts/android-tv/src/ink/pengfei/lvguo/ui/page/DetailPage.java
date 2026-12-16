package ink.pengfei.lvguo.ui.page;
import android.widget.HorizontalScrollView;

import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.PlayerActivity;
import ink.pengfei.lvguo.img.ImageLoader;
import ink.pengfei.lvguo.model.Episode;
import ink.pengfei.lvguo.model.Series;
import ink.pengfei.lvguo.net.Repo;
import ink.pengfei.lvguo.store.Store;
import ink.pengfei.lvguo.ui.IconView;
import ink.pengfei.lvguo.ui.Page;
import ink.pengfei.lvguo.ui.Ui;
import ink.pengfei.lvguo.ui.widget.BookInfoDialog;
import ink.pengfei.lvguo.ui.widget.FocusScrollView;
import ink.pengfei.lvguo.ui.widget.HScrollRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 详情页（全屏覆盖层）：海报 + 简介 + 收藏/喜欢 + 选集网格。
 *
 * 选集是短剧的核心操作，所以直接铺成网格（每行 10 个），
 * 焦点上下移动即可，不需要额外的"换页"动作。
 *
 * 数据来源：album_detail 旁路（2026-10-21 实测免签可用）——
 * 一次请求同时给出介绍/评分/热度/免费标识/演员/多季信息/完整选集。
 * 只有网络失败时才降级：用榜单带出的数据（标题/封面/集数/第 1 集 vid）渲染，
 * 保证"能看"——从第 1 集播放。
 */
public class DetailPage extends Page {

    private static final int COLS = 10;
    private static final int INTRO_COLLAPSED_LINES = 2;

    private String mSeriesId;
    private String mFallbackTitle;
    private String mFallbackCover;
    private Series mSeries;
    private Repo.Detail mDetail;
    private boolean mLoading;
    private int loadGeneration;
    private ink.pengfei.lvguo.ui.widget.SkeletonView infoSkeleton;
    /** true = 详情接口失败，当前是降级渲染 */
    private boolean mDegraded;

    private FocusScrollView mScroll;
    private LinearLayout mRangeHost;
    private boolean compactHeader;
    private ImageView mPoster;
    private TextView mTitle, mMeta, mIntro, mActors;
    private TextView mFavBtn, mLikeBtn, mPlayBtn, mCommentBtn, mReserveBtn;
    private boolean mReserved, mReserveBusy;
    private String mReservedDate = "", mBaseMeta = "";
    private int mReserveQuerySeq;
    private TextView mSeasonLabel;
    private HorizontalScrollView mSeasonScroll;
    private LinearLayout mSeasonTabs;
    private LinearLayout mEpisodeHeader;
    private TextView mHotTag;
    private LinearLayout mEpisodeHost;
    private TextView mEpHint;
    private LinearLayout mActions;
    private LinearLayout mRelatedHost, mRelatedContent;
    private TextView mRelatedTitle, mRelatedBtn;
    private String mRelatedKey;
    private int mRelatedToken;
    private boolean mRelatedExpanded;
    private boolean mRelatedBookDone, mRelatedWorksDone;
    private Repo.Book mRelatedBook;
    private List<Repo.RelatedWork> mRelatedWorks;
    private static final long RELATED_CACHE_TTL_MS = 10 * 60 * 1000L;
    private static final class RelatedCache {
        Repo.Book book;
        List<Repo.RelatedWork> works;
        long at;
    }
    private final java.util.Map<String, RelatedCache> mRelatedCache = new java.util.HashMap<>();
    private View mDegradedCard;
    private String mSeasonRequestAlbum;
    private boolean mSeasonRequestPending, mSeasonRequestResolved;

    private int mContinueIndex = 0;
    private boolean mIntroExpanded;
    private boolean mIntroExpandable;
    private int mPendingScrollY = -1;
    private ink.pengfei.lvguo.ui.widget.CoverBackdrop detailBackdrop;
    private int mNavId;
    private static final long SEASON_LIST_TTL_MS = 60_000L;
    private final java.util.Map<String,java.util.List<Repo.Season>> knownSeasonLists=new java.util.HashMap<>();
    private final java.util.Map<String,Long> knownSeasonListsTs=new java.util.HashMap<>();

    @Override
    protected View build() {
        FrameLayout root = new FrameLayout(ctx);
        root.setBackgroundColor(Ui.BG);
        detailBackdrop=new ink.pengfei.lvguo.ui.widget.CoverBackdrop(ctx);root.addView(detailBackdrop,new FrameLayout.LayoutParams(-1,-1));

        int heightDp=(int)(ctx.getResources().getDisplayMetrics().heightPixels/ctx.getResources().getDisplayMetrics().density);
        compactHeader=heightDp<480;
        LinearLayout col = Ui.column(ctx);
        col.setClipChildren(true);
        col.setPadding(0, Ui.dp(ctx, compactHeader?16:24), 0, Ui.dp(ctx, 12));
        mScroll=new FocusScrollView(ctx);mScroll.setVerticalScrollBarEnabled(false);mScroll.setFillViewport(true);mScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mScroll.addView(col,new ScrollView.LayoutParams(-1,-2));root.addView(mScroll,new FrameLayout.LayoutParams(-1,-1));

        // ---- 头部
        LinearLayout head = Ui.row(ctx);
        head.setClipChildren(false);head.setClipToPadding(false);
        head.setGravity(Gravity.TOP);
        head.setPadding(Ui.dp(ctx, 48), Ui.dp(ctx, 8), Ui.dp(ctx, 48), 0);

        mPoster = new ImageView(ctx);
        mPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mPoster.setBackground(Ui.round(ctx, Ui.SURFACE, 14));
        mPoster.setClipToOutline(true);
        mPoster.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(ctx, 14));
            }
        });
        int posterHeight=Math.max(80,Math.min(180,(int)(heightDp*.30f)));
        // 用外层容器裁圆角（与海报卡一致），软件渲染的盒子上也能保证圆角。
        FrameLayout posterFrame = new ink.pengfei.lvguo.ui.widget.RoundFrame(ctx, 16);
        posterFrame.setBackground(Ui.round(ctx, Ui.SURFACE, 16));
        posterFrame.addView(mPoster, new FrameLayout.LayoutParams(-1, -1));
        head.addView(posterFrame, Ui.lp(Ui.dp(ctx, Math.round(posterHeight*.727f)), Ui.dp(ctx, posterHeight)));

        LinearLayout info = Ui.column(ctx);
        info.setClipChildren(false);info.setClipToPadding(false);
        info.setPadding(Ui.dp(ctx, 20), 0, 0, 0);

        mHotTag = Ui.text(ctx, "", 11, Ui.PRIMARY, true);
        mHotTag.setBackground(Ui.pill(ctx, Ui.TINT_PRIMARY));
        mHotTag.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 4), Ui.dp(ctx, 10), Ui.dp(ctx, 4));
        mHotTag.setVisibility(View.GONE);

        // 「新剧/热播」标签跟在剧名后面，不再单独占一行（否则下方选集被挤出屏幕）
        LinearLayout titleRow = Ui.row(ctx);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        mTitle = Ui.text(ctx, "", compactHeader?20:23, Ui.TEXT, true);
        mTitle.setMaxLines(1);
        mTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleRow.addView(mTitle, Ui.lp(-2, -2, 1));   // 宽度随文字，太长时先压缩剧名
        LinearLayout.LayoutParams hotTagLp = Ui.lp(-2, -2);
        hotTagLp.leftMargin = Ui.dp(ctx, 12);
        titleRow.addView(mHotTag, hotTagLp);
        info.addView(titleRow, Ui.lp(-2, -2));

        infoSkeleton=new ink.pengfei.lvguo.ui.widget.SkeletonView(ctx,1,1,0,1);
        info.addView(infoSkeleton,Ui.lp(-1,Ui.dp(ctx,compactHeader?32:72)));
        mMeta = Ui.text(ctx, "", 13, Ui.TEXT_3, false);
        LinearLayout.LayoutParams metaLp = Ui.lp(-1, -2);
        metaLp.topMargin = Ui.dp(ctx, 6);
        mMeta.setMaxLines(1);mMeta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(mMeta, metaLp);

        mIntro = Ui.ellipsis(ctx, "", 14, Ui.TEXT_2, INTRO_COLLAPSED_LINES);
        int introPadH = Ui.dp(ctx, 10), introPadV = Ui.dp(ctx, 6);
        mIntro.setPadding(introPadH, introPadV, introPadH, introPadV);
        mIntro.setId(View.generateViewId());
        mIntro.setVisibility(View.GONE);
        mIntro.setOnClickListener(v -> toggleIntroExpanded());
        mIntro.setOnFocusChangeListener((v, has) -> paintIntroFocus(has));
        mIntro.setFocusable(false);
        mIntro.setClickable(false);
        mIntro.setNextFocusLeftId(mIntro.getId());
        mIntro.setNextFocusRightId(mIntro.getId());
        LinearLayout.LayoutParams introLp = Ui.lp(-1, -2);
        introLp.leftMargin = -introPadH;
        introLp.rightMargin = -introPadH;
        introLp.topMargin = Ui.dp(ctx, compactHeader ? 0 : 2);
        info.addView(mIntro, introLp);

        mActors = Ui.text(ctx, "", 13, Ui.TEXT_3, false);
        mActors.setMaxLines(1);
        mActors.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams actorsLp = Ui.lp(-1, -2);
        actorsLp.topMargin = Ui.dp(ctx, 6);
        info.addView(mActors, actorsLp);

        // 操作按钮
        mActions = Ui.row(ctx);
        mActions.setClipChildren(false);mActions.setClipToPadding(false);
        LinearLayout.LayoutParams actLp = Ui.lp(-1, -2);
        actLp.topMargin = Ui.dp(ctx, compactHeader?6:10);

        mPlayBtn = Ui.action(ctx, "开始播放", IconView.PLAY, false);
        mPlayBtn.setId(View.generateViewId());
        mPlayBtn.setMinWidth(Ui.dp(ctx, 136));
        mPlayBtn.setTextSize(15);
        mPlayBtn.setGravity(Gravity.CENTER);
        mPlayBtn.setFocusable(true);
        mPlayBtn.setFocusableInTouchMode(true);
        mPlayBtn.setIncludeFontPadding(false);
        mPlayBtn.setTextColor(Ui.TEXT);
        Ui.buttonState(mPlayBtn,false,false);
        mPlayBtn.setOnClickListener(v -> play(mContinueIndex,true));
        mIntro.setNextFocusDownId(mPlayBtn.getId());
        mActions.addView(mPlayBtn, Ui.lp(-2, Ui.dp(ctx, compactHeader?40:46)));

        // 预约按钮：仅未上线的剧/季出现（替代「开始播放」），主动预约追更入口
        mReserveBtn = Ui.action(ctx, "预约", IconView.STAR, false);
        mReserveBtn.setTextSize(15);
        mReserveBtn.setGravity(Gravity.CENTER);
        mReserveBtn.setFocusable(true);
        mReserveBtn.setFocusableInTouchMode(true);
        mReserveBtn.setIncludeFontPadding(false);
        mReserveBtn.setTextColor(Ui.TEXT);
        Ui.buttonState(mReserveBtn,false,false);
        mReserveBtn.setVisibility(View.GONE);
        mReserveBtn.setOnClickListener(v -> toggleReserve());
        mActions.addView(mReserveBtn, Ui.lp(Ui.dp(ctx, 176), Ui.dp(ctx, compactHeader?40:46)));

        mFavBtn = iconButton("追剧", IconView.STAR);
        mFavBtn.setOnClickListener(v -> {
            if (mSeriesId == null) return;
            ink.pengfei.lvguo.ui.widget.FavoriteActions.toggle(host,mSeriesId,displayTitle(),usableCover(),firstVid(),()->{
                refreshToggles();host.toast(Store.isFavorite(mSeriesId)?"已加入追剧":"已取消追剧");
            });
        });
        LinearLayout.LayoutParams favLp = Ui.lp(-2, Ui.dp(ctx, compactHeader?40:52));
        favLp.leftMargin = Ui.dp(ctx, 14);
        mActions.addView(mFavBtn, favLp);

        TextView comments=iconButton("剧评",IconView.COMMENT);mCommentBtn=comments;
        comments.setOnClickListener(v->{if(mSeriesId!=null)ink.pengfei.lvguo.ui.widget.CommentsDialog.show(host,mSeriesId);});
        LinearLayout.LayoutParams commentLp=Ui.lp(-2,Ui.dp(ctx,compactHeader?40:52));commentLp.leftMargin=Ui.dp(ctx,10);mActions.addView(comments,commentLp);

        mRelatedBtn = iconButton("展开同 IP", IconView.CHEVRON_DOWN);
        mRelatedBtn.setOnFocusChangeListener((v, f) -> Ui.buttonState(mRelatedBtn, f, mRelatedExpanded));
        mRelatedBtn.setOnClickListener(v -> toggleRelatedExpanded());
        LinearLayout.LayoutParams relBtnLp = Ui.lp(-2, Ui.dp(ctx, compactHeader ? 40 : 52));
        relBtnLp.leftMargin = Ui.dp(ctx, 10);
        mActions.addView(mRelatedBtn, relBtnLp);

        info.addView(mActions, actLp);
        head.addView(info, Ui.lp(0, -2, 1f));
        col.addView(head, Ui.lp(-1, -2));

        // 原著及同 IP 剧集：默认隐藏（0px，不抢选集主次）；点击顶部「同 IP」按钮或开启默认展开后在操作栏下方就地展开。
        mRelatedHost = Ui.column(ctx);
        mRelatedHost.setPadding(Ui.dp(ctx, 48), Ui.dp(ctx, compactHeader ? 10 : 16), Ui.dp(ctx, 48), Ui.dp(ctx, 8));
        mRelatedHost.setVisibility(View.GONE);
        LinearLayout relatedTitle = Ui.row(ctx);
        relatedTitle.setGravity(Gravity.CENTER_VERTICAL);
        mRelatedTitle = Ui.text(ctx, "原著及同 IP 剧集", 21, Ui.TEXT, true);
        relatedTitle.addView(mRelatedTitle);
        mRelatedHost.addView(relatedTitle, Ui.lp(-1, -2));
        mRelatedContent = Ui.column(ctx);
        mRelatedHost.addView(mRelatedContent, Ui.lp(-1, -2));
        col.addView(mRelatedHost, Ui.lp(-1, -2));

        mSeasonLabel=Ui.text(ctx,"选择季度",12,Ui.TEXT_3,false);Ui.padding(mSeasonLabel,48,18,48,8);mSeasonLabel.setVisibility(View.GONE);col.addView(mSeasonLabel,Ui.lp(-1,-2));
        mSeasonScroll=new HorizontalScrollView(ctx);
        mSeasonScroll.setHorizontalScrollBarEnabled(false);
        mSeasonScroll.setFillViewport(true);
        mSeasonScroll.setVisibility(View.GONE);
        mSeasonTabs=Ui.row(ctx);mSeasonScroll.addView(mSeasonTabs);
        LinearLayout.LayoutParams seasonsLp=Ui.lp(-1,-2);
        seasonsLp.setMargins(Ui.dp(ctx, 48),Ui.dp(ctx,compactHeader?6:10),Ui.dp(ctx, 48),Ui.dp(ctx,compactHeader?8:14));
        col.addView(mSeasonScroll,seasonsLp);

        // ---- 选集
        mEpisodeHeader = Ui.row(ctx);
        mEpisodeHeader.setPadding(Ui.dp(ctx, 48), Ui.dp(ctx, 24), Ui.dp(ctx, 48), 0);
        View ac = new View(ctx);
        ac.setVisibility(View.GONE);  // 分区标题统一不加色条
        mEpisodeHeader.addView(ac, Ui.lp(Ui.dp(ctx, 4), Ui.dp(ctx, 18)));
        TextView epTitle = Ui.text(ctx, "选集", 21, Ui.TEXT, true);
        LinearLayout.LayoutParams etLp = Ui.lp(-2, -2);
        etLp.leftMargin = Ui.dp(ctx, 12);
        mEpisodeHeader.addView(epTitle, etLp);
        mEpHint = Ui.text(ctx, "", 12, Ui.TEXT_3, false);
        LinearLayout.LayoutParams ehLp = Ui.lp(-2, -2);
        ehLp.leftMargin = Ui.dp(ctx, 10);
        mEpisodeHeader.addView(mEpHint, ehLp);
        col.addView(mEpisodeHeader, Ui.lp(-1, -2));mEpisodeHeader.setVisibility(View.GONE);

        mRangeHost=Ui.column(ctx);mRangeHost.setPadding(Ui.dp(ctx, 48),Ui.dp(ctx,compactHeader?8:14),Ui.dp(ctx, 48),Ui.dp(ctx,compactHeader?4:10));
        col.addView(mRangeHost,Ui.lp(-1,-2));
        mEpisodeHost = Ui.column(ctx);
        mEpisodeHost.setPadding(Ui.dp(ctx, 48),Ui.dp(ctx,4),Ui.dp(ctx, 48),Ui.dp(ctx,24));
        col.addView(mEpisodeHost,Ui.lp(-1,-2));

        return root;
    }

    /** 降级提示卡：剧集列表不可用时显示，带重试按钮 */
    private View buildDegradedCard() {
        LinearLayout card = Ui.column(ctx);
        card.setBackground(Ui.roundStroke(ctx, Ui.FILL_2, 16, 0x00000000, 1f));
        card.setPadding(Ui.dp(ctx, 26), Ui.dp(ctx, 22), Ui.dp(ctx, 26), Ui.dp(ctx, 22));

        TextView t1 = Ui.text(ctx, "详情暂时未能加载", 16, Ui.TEXT, true);
        card.addView(t1, Ui.lp(-1, -2));
        TextView t2 = Ui.text(ctx,
                "请检查网络后重试。",
                13, Ui.TEXT_3, false);
        LinearLayout.LayoutParams lp2 = Ui.lp(-1, -2);
        lp2.topMargin = Ui.dp(ctx, 8);
        card.addView(t2, lp2);

        TextView retry = new TextView(ctx);
        retry.setText("重新加载");
        retry.setTextSize(13);
        retry.setGravity(Gravity.CENTER);
        retry.setFocusable(true);
        retry.setIncludeFontPadding(false);
        retry.setTextColor(Ui.TEXT);
        Ui.tile(retry, false, true, 100);
        retry.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 10), Ui.dp(ctx, 22), Ui.dp(ctx, 10));
        retry.setOnFocusChangeListener((v, has) -> {
            Ui.tile(retry, has, true, 100);
        });
        retry.setOnClickListener(v -> {
            mDegraded = false;
            mDetail = null;
            load(true);
        });
        LinearLayout.LayoutParams rlp = Ui.lp(-2, -2);
        rlp.topMargin = Ui.dp(ctx, 16);
        card.addView(retry, rlp);
        return card;
    }

    private TextView iconButton(String label,int icon){
        TextView button=Ui.action(ctx,label,icon,false);
        button.setOnFocusChangeListener((v,has)->paintToggle(v,has));return button;
    }
    /** 已追剧：未聚焦时主题色文字 + 实心星；聚焦时用聚焦配色（不再主题色叠主题色导致看不见），星仍是实心。 */
    private void paintToggle(View view,boolean focused){
        TextView b=(TextView)view;
        boolean on=view==mFavBtn && Store.isFavorite(mSeriesId);
        Ui.buttonState(b,focused,false);
        if(on && !focused)b.setTextColor(Ui.ACCENT_TEXT);
        if(view==mFavBtn){
            Ui.icon(b,IconView.STAR,b.getCurrentTextColor(),18);
            if(b.getCompoundDrawables()[0] instanceof ink.pengfei.lvguo.ui.IconDrawable)((ink.pengfei.lvguo.ui.IconDrawable)b.getCompoundDrawables()[0]).setFilled(on);
        }
    }

    /** 完整数据入口（首页/筛选/搜索/我的 都传 Series 对象，带第 1 集 vid） */
    public void setSeries(Series s) {
        boolean same = s != null && s.seriesId != null && s.seriesId.equals(mSeriesId);
        mSeries = s;
        mSeriesId = s == null ? null : s.seriesId;
        mFallbackTitle = s == null ? null : s.title;
        mFallbackCover = s == null ? null : s.cover;
        resetView();
    }

    /** 兼容旧签名：只有 id/标题/封面时也能开 */
    public void setSeries(String seriesId, String title, String cover) {
        Series s = new Series();
        s.seriesId = seriesId;
        s.title = title;
        s.cover = cover;
        setSeries(s);
    }

    private String usableCover() {
        String c = Store.bestCover(mSeriesId, mFallbackCover);
        if (Store.usableCover(c)) return c;
        if (mDetail != null && !mDetail.episodes.isEmpty()) {
            String episodeCover = mDetail.episodes.get(0).cover;
            if (Store.usableCover(episodeCover)) return episodeCover;
        }
        return null;
    }

    private void resetView() {
        loadGeneration++;
        mDetail = null;
        mDegraded = false;
        mLoading = false;
        mReserved = false;
        mReservedDate = "";
        mBaseMeta = "";
        mReserveQuerySeq++;
        mSeasonRequestAlbum = null;
        mSeasonRequestPending = false;
        mSeasonRequestResolved = false;
        mContinueIndex = 0;
        mIntroExpanded = false;
        mIntroExpandable = false;
        mTitle.setText(mFallbackTitle == null ? "" : mFallbackTitle);
        mPlayBtn.setText("开始播放");
        mPlayBtn.setVisibility(View.VISIBLE);
        if (mReserveBtn != null) mReserveBtn.setVisibility(View.GONE);
        if (mRelatedBtn != null) mRelatedBtn.setVisibility(View.GONE);
        mIntro.setBackground(null);
        mIntro.setText("");
        mIntro.setMaxLines(INTRO_COLLAPSED_LINES);
        mIntro.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mIntro.setVisibility(View.GONE);
        updateIntroFocusability(false);
        mActors.setText("");
        mActors.setVisibility(View.GONE);
        mMeta.setText("");
        mHotTag.setVisibility(View.GONE);
        mHotTag.setText("");
        if (mSeasonScroll != null) {
            mSeasonScroll.setVisibility(View.GONE);
            mSeasonTabs.removeAllViews();
            setEpisodeHeaderSpacing(false);
        }
        mEpisodeHost.removeAllViews();
        mRangeHost.removeAllViews();
        if (mDegradedCard != null) {
            mEpisodeHost.removeView(mDegradedCard);
            mDegradedCard = null;
        }
        mEpHint.setText("");
        mRelatedToken++;
        mRelatedKey = null;
        mRelatedBook = null;
        mRelatedWorks = null;
        mRelatedBookDone = false;
        mRelatedWorksDone = false;
        mRelatedExpanded = false;
        if (mRelatedHost != null) mRelatedHost.setVisibility(View.GONE);
        if (mRelatedContent != null) {
            mRelatedContent.removeAllViews();
            mRelatedContent.setVisibility(View.GONE);
        }
        mPoster.setImageDrawable(null);
        String cover = usableCover();
        if (cover != null) {
            host.setCoverBackground(cover);detailBackdrop.showCover(cover,true);
            ImageLoader.load(cover, mPoster, Ui.dp(ctx, 192), Ui.dp(ctx, 264));
            Store.updateCover(mSeriesId, cover);
        }
        refreshToggles();
    }

    private void toggleRelatedExpanded() {
        mRelatedExpanded = !mRelatedExpanded;
        updateRelatedToggleUi();
        if (mRelatedExpanded) {
            if (mRelatedHost != null) {
                setRelatedTitle(hasOfficialBook() || hasOriginalHint());
                mRelatedHost.setVisibility(View.VISIBLE);
            }
            if (mRelatedContent != null) mRelatedContent.setVisibility(View.VISIBLE);
            loadRelatedRow();
        } else if (mRelatedHost != null) {
            mRelatedHost.setVisibility(View.GONE);
        }
    }

    private void updateRelatedToggleUi() {
        if (mRelatedBtn != null) {
            mRelatedBtn.setText(mRelatedExpanded ? "收起同 IP" : "展开同 IP");
            int iconType = mRelatedExpanded ? IconView.CHEVRON_UP : IconView.CHEVRON_DOWN;
            for (android.graphics.drawable.Drawable d : mRelatedBtn.getCompoundDrawables()) {
                if (d instanceof ink.pengfei.lvguo.ui.IconDrawable) {
                    ((ink.pengfei.lvguo.ui.IconDrawable) d).setType(iconType);
                }
            }
            Ui.buttonState(mRelatedBtn, mRelatedBtn.hasFocus(), mRelatedExpanded);
        }
    }

    private void loadRelatedRow() {
        if (mSeriesId == null || mDetail == null || mRelatedHost == null) return;
        String album = mDetail.relatedAlbumId == null ? "" : mDetail.relatedAlbumId;
        String key = album.isEmpty() ? mSeriesId : album;
        if (key.equals(mRelatedKey) && (mRelatedBookDone || mRelatedWorksDone)) return;
        boolean hasBook = hasOfficialBook();
        mRelatedKey = key;
        RelatedCache cached = mRelatedCache.get(key);
        if (cached != null && System.currentTimeMillis() - cached.at <= RELATED_CACHE_TTL_MS) {
            mRelatedToken++;
            mRelatedBook = cached.book;
            mRelatedWorks = cached.works;
            mRelatedBookDone = true;
            mRelatedWorksDone = true;
            maybeRenderRelated(mRelatedToken);
            return;
        }
        final int token = ++mRelatedToken;
        mRelatedBookDone = !hasBook;
        mRelatedWorksDone = false;
        mRelatedBook = null;
        mRelatedWorks = null;
        if (showRelatedPlaceholder()) {
            showRelatedSkeleton();
        } else {
            mRelatedHost.setVisibility(View.GONE);
            mRelatedContent.removeAllViews();
        }
        final String series = mSeriesId;
        if (hasBook) {
            App.io().execute(() -> {
                Repo.Book book = null;
                try { book = Repo.bookInfo(series); } catch (Throwable ignored) {}
                final Repo.Book value = book;
                host.runOnUiThread(() -> {
                    if (token != mRelatedToken) return;
                    mRelatedBook = value;
                    mRelatedBookDone = true;
                    maybeRenderRelated(token);
                });
            });
        }
        App.io().execute(() -> {
            List<Repo.RelatedWork> works = null;
            try { works = Repo.relatedWorks(series); } catch (Throwable ignored) {}
            final List<Repo.RelatedWork> value = works;
            host.runOnUiThread(() -> {
                if (token != mRelatedToken) return;
                mRelatedWorks = value;
                mRelatedWorksDone = true;
                maybeRenderRelated(token);
            });
        });
    }

    private void showRelatedEmptyOrHide() {
        boolean autoExpand = App.prefs().getBoolean("detail_related_auto_expand", false);
        if (autoExpand && !mRelatedExpanded) {
            mRelatedHost.setVisibility(View.GONE);
            mRelatedContent.removeAllViews();
        } else if (mRelatedContent != null) {
            mRelatedContent.removeAllViews();
            TextView empty = Ui.text(ctx, "暂无原著或同 IP 相关剧集", 13, Ui.TEXT_3, false);
            LinearLayout.LayoutParams lp = Ui.lp(-1, -2);
            lp.topMargin = Ui.dp(ctx, 10);
            mRelatedContent.addView(empty, lp);
            mRelatedContent.setVisibility(View.VISIBLE);
            mRelatedHost.setVisibility(View.VISIBLE);
        }
    }

    private void showRelatedSkeleton() {
        if (mRelatedContent == null) return;
        mRelatedContent.removeAllViews();
        ink.pengfei.lvguo.ui.widget.SkeletonView skeleton =
                new ink.pengfei.lvguo.ui.widget.SkeletonView(ctx,
                        ink.pengfei.lvguo.ui.widget.SkeletonView.GRID,
                        6, Ui.CARD_H, 1).gridGeometry(Ui.CARD_W, Ui.dp(ctx, 18), true);
        LinearLayout.LayoutParams lp = Ui.lp(-1, -2);
        lp.topMargin = Ui.dp(ctx, 12);
        mRelatedContent.addView(skeleton, lp);
    }

    private void maybeRenderRelated(int token) {
        if (token != mRelatedToken || mRelatedHost == null) return;
        if (!mRelatedBookDone && !mRelatedWorksDone) return;
        boolean hasBook = hasOfficialBook();
        if (!hasBook) {
            if (!mRelatedWorksDone) return;
            if (relatedGroups(mRelatedWorks).isEmpty()) {
                showRelatedEmptyOrHide();
                return;
            }
            setRelatedTitle(false);
            mRelatedHost.setVisibility(View.VISIBLE);
            renderRelatedRow();
        } else if (mRelatedBookDone && mRelatedBook == null) {
            if (!mRelatedWorksDone) return;
            if (relatedGroups(mRelatedWorks).isEmpty()) {
                showRelatedEmptyOrHide();
                return;
            }
            setRelatedTitle(false);
            mRelatedHost.setVisibility(View.VISIBLE);
            renderRelatedRow();
        } else {
            setRelatedTitle(true);
            mRelatedHost.setVisibility(View.VISIBLE);
            renderRelatedRow();
        }
        if (mRelatedBookDone && mRelatedWorksDone && mRelatedKey != null) {
            RelatedCache cache = new RelatedCache();
            cache.book = mRelatedBook;
            cache.works = mRelatedWorks;
            cache.at = System.currentTimeMillis();
            mRelatedCache.put(mRelatedKey, cache);
        }
    }

    private boolean hasOfficialBook() {
        return mDetail != null && mDetail.bookId != null && mDetail.bookId.matches("\\d+");
    }

    private boolean hasOriginalHint() {
        return mDetail != null && mDetail.originalBook != null
                && !mDetail.originalBook.trim().isEmpty();
    }

    private boolean showRelatedPlaceholder() {
        return hasOfficialBook() || hasOriginalHint();
    }

    private void setRelatedTitle(boolean hasBook) {
        if (mRelatedTitle != null) {
            mRelatedTitle.setText(hasBook ? "原著及同 IP 剧集" : "同 IP 剧集");
        }
    }

    private void renderRelatedRow() {
        if (mRelatedContent == null || mDetail == null) return;
        boolean hadFocus = mRelatedContent.hasFocus();
        mRelatedContent.removeAllViews();
        HScrollRow row = new HScrollRow(ctx, 18);

        boolean hasBook = hasOfficialBook();
        Repo.Book book = mRelatedBook;
        if (hasBook && !mRelatedBookDone) {
            row.add(relatedPlaceholder());
        } else if (hasBook && book != null && !book.displayName().isEmpty()) {
            Series bookSeries = new Series();
            bookSeries.seriesId = book.id.isEmpty() ? mDetail.bookId : book.id;
            bookSeries.title = book.displayName();
            bookSeries.cover = book.cover;
            ink.pengfei.lvguo.ui.widget.PosterCard card =
                    new ink.pengfei.lvguo.ui.widget.PosterCard(ctx, bookSeries, Ui.CARD_W, Ui.CARD_H);
            card.setBadge("原著");
            final Repo.Book bookInfo = book;
            card.setOnClickListener(v -> BookInfoDialog.show(host, bookInfo));
            row.add(card);
        }

        if (mRelatedWorksDone) {
            List<List<Repo.RelatedWork>> groups = relatedGroups(mRelatedWorks);
            for (List<Repo.RelatedWork> group : groups) {
                Repo.RelatedWork rep = group.get(0);
                Series series = new Series();
                series.seriesId = rep.id;
                series.title = cleanRelatedTitle(rep.title);
                series.cover = rep.cover;
                series.episodeCount = rep.episodes;
                series.playCount = rep.plays;
                series.firstVid = rep.firstVid;
                ink.pengfei.lvguo.ui.widget.PosterCard card =
                        new ink.pengfei.lvguo.ui.widget.PosterCard(ctx, series, Ui.CARD_W, Ui.CARD_H);
                if (rep.upcoming) card.setBadge("待上线");
                if (group.size() > 1) card.setSubtitle("共 " + group.size() + " 季");
                card.setOnClickListener(v -> host.openRelatedDetail(series));
                row.add(card);
            }
        } else {
            for (int i = 0; i < 4; i++) row.add(relatedPlaceholder());
        }

        if (row.size() == 0) {
            mRelatedHost.setVisibility(View.GONE);
            return;
        }
        LinearLayout.LayoutParams lp = Ui.lp(-1, -2);
        lp.topMargin = Ui.dp(ctx, 12);
        mRelatedContent.addView(row, lp);
        if (hadFocus && row.item(0) != null) row.item(0).requestFocus();
    }

    private View relatedPlaceholder() {
        FrameLayout holder = new FrameLayout(ctx);
        View block = new View(ctx);
        block.setBackground(Ui.round(ctx, Ui.SKELETON, 12));
        holder.addView(block, new FrameLayout.LayoutParams(
                Ui.dp(ctx, Ui.CARD_W), Ui.dp(ctx, Ui.CARD_H)));
        return holder;
    }

    private List<List<Repo.RelatedWork>> relatedGroups(List<Repo.RelatedWork> rows) {
        LinkedHashMap<String, List<Repo.RelatedWork>> map = new LinkedHashMap<>();
        if (rows != null) {
            for (Repo.RelatedWork row : rows) {
                if (row == null || row.id.isEmpty() || row.title.isEmpty()) continue;
                String key = row.albumId == null || row.albumId.isEmpty() ? row.id : row.albumId;
                List<Repo.RelatedWork> group = map.get(key);
                if (group == null) {
                    group = new ArrayList<>();
                    map.put(key, group);
                }
                group.add(row);
            }
        }
        String currentAlbum = mDetail == null || mDetail.relatedAlbumId == null ? "" : mDetail.relatedAlbumId;
        List<List<Repo.RelatedWork>> groups = new ArrayList<>();
        for (java.util.Map.Entry<String, List<Repo.RelatedWork>> entry : map.entrySet()) {
            if (!currentAlbum.isEmpty() && currentAlbum.equals(entry.getKey())) continue;
            List<Repo.RelatedWork> group = entry.getValue();
            boolean hasCurrent = false;
            for (Repo.RelatedWork row : group) {
                if (mSeriesId != null && mSeriesId.equals(row.id)) {
                    hasCurrent = true;
                    break;
                }
            }
            if (hasCurrent) continue;
            java.util.Collections.sort(group, (a, b) -> Integer.compare(
                    a.seasonIndex > 0 ? a.seasonIndex : 9999,
                    b.seasonIndex > 0 ? b.seasonIndex : 9999));
            groups.add(group);
        }
        java.util.Collections.sort(groups, (a, b) -> Integer.compare(b.size(), a.size()));
        return groups;
    }

    private static String cleanRelatedTitle(String title) {
        String value = title == null ? "" : title.trim();
        String clean = value.replaceFirst("第?[0-9零〇一二两三四五六七八九十百]+[季期部]\\s*$", "").trim();
        return clean.isEmpty() ? value : clean;
    }

    public Series currentSeries() { return mSeries; }
    public String currentSeriesId() { return mSeriesId; }
    public int scrollY() { return mScroll == null ? 0 : mScroll.getScrollY(); }
    public void restoreScroll(int y) {
        mPendingScrollY = Math.max(0, y);
        if (mScroll != null) mScroll.post(this::applyPendingScroll);
    }
    private void applyPendingScroll() {
        if (mPendingScrollY < 0) return;
        int y = mPendingScrollY;
        mPendingScrollY = -1;
        if (mScroll != null) mScroll.scrollTo(0, y);
    }

    public void onEnter() {
        mScroll.scrollTo(0, 0);
        load(false);
        mPlayBtn.post(() -> {mPlayBtn.requestFocus();mScroll.scrollTo(0,0);});
    }

    public void onLeave() {
        // 不主动清海报：返回首页立刻再进同一部剧时能秒开
    }

    private void load(boolean force) {
        if (mSeriesId == null || mLoading) return;
        if (mDetail != null && !force) {
            render();
            return;
        }
        mLoading = true;
        final int token=++loadGeneration;final String id=mSeriesId;
        infoSkeleton.setVisibility(View.VISIBLE);mMeta.setVisibility(View.GONE);mIntro.setVisibility(View.GONE);mActors.setVisibility(View.GONE);
        showEpisodeSkeleton();
        mEpHint.setText("加载中…");
        App.io().execute(() -> {
            Repo.Detail d = null;
            String err = null;
            try {
                d = force ? Repo.retryDetail(id) : Repo.detail(id);
            } catch (Throwable e) {
                err = e.getMessage();
            }
            final Repo.Detail dd = d;
            final String ee = err;
            host.runOnUiThread(() -> {
                if(token!=loadGeneration)return;
                infoSkeleton.setVisibility(View.GONE);mMeta.setVisibility(View.VISIBLE);
                mLoading = false;
                if (dd != null) {
                    mDetail = dd;
                    mDegraded = false;
                    render();
                } else {
                    // 详情拿不到 → 降级渲染（不挡用户观看）
                    mDegraded = true;
                    renderDegraded(ee);
                }
            });
        });
    }

    private String displayTitle() {
        if (mDetail != null && mDetail.title != null && !mDetail.title.isEmpty()) {
            return mDetail.title;
        }
        return mFallbackTitle;
    }

    /** 当前可用的第 1 集 vid：优先榜单带出，其次收藏/历史里留存的 */
    private String firstVid() {
        if (mSeries != null && mSeries.firstVid != null && !mSeries.firstVid.isEmpty()) {
            return mSeries.firstVid;
        }
        for (Store.Item it : Store.history()) {
            if (mSeriesId != null && mSeriesId.equals(it.seriesId)
                    && it.vid != null && !it.vid.isEmpty()) {
                return it.vid;
            }
        }
        Store.Item favorite = historyItem();
        if (favorite != null && favorite.vid != null && !favorite.vid.isEmpty()) return favorite.vid;
        return null;
    }

    private Store.Item historyItem() {
        Store.Item history = null;
        for (Store.Item it : Store.history()) {
            if (mSeriesId != null && mSeriesId.equals(it.seriesId)) { history = it; break; }
        }
        Store.Item shelfProgress = null;
        for (Store.Item it : Store.favorites()) {
            if (mSeriesId != null && mSeriesId.equals(it.seriesId) && it.progressTime > 0
                    && (shelfProgress == null || it.progressTime > shelfProgress.progressTime)) shelfProgress = it;
        }
        return shelfProgress != null && (history == null || shelfProgress.progressTime > history.time)
                ? shelfProgress : history;
    }

    // ------------------------------------------------------------ 渲染：完整模式

    private void render() {
        if (mDetail == null) return;
        int detailTotal = mDetail.episodes.isEmpty() ? mDetail.episodeCount : mDetail.episodes.size();
        Store.noteSeriesDetail(mSeriesId, detailTotal, mDetail.serialStatus);
        String cover = usableCover();
        if (cover != null) {
            host.setCoverBackground(cover);detailBackdrop.showCover(cover,true);
            ImageLoader.load(cover, mPoster, Ui.dp(ctx, 192), Ui.dp(ctx, 264));
            Store.updateCover(mSeriesId, cover);
        }
        if (mDegradedCard != null) {
            mEpisodeHost.removeView(mDegradedCard);
            mDegradedCard = null;
        }
        mTitle.setText(displayTitle());
        renderIntro();

        // 演员（intro 下方一行，没有则隐藏）
        if (!compactHeader && !mDetail.actors.isEmpty()) {
            StringBuilder ab = new StringBuilder("主演：");
            for (int i = 0; i < mDetail.actors.size(); i++) {
                if (i > 0) ab.append(" / ");
                ab.append(mDetail.actors.get(i));
            }
            mActors.setText(ab);
            mActors.setVisibility(View.VISIBLE);
        } else {
            mActors.setVisibility(View.GONE);
        }

        // 运营标签（爆剧/热播）
        if (!compactHeader && mDetail.hotTag != null && !mDetail.hotTag.isEmpty()) {
            mHotTag.setText(mDetail.hotTag);
            mHotTag.setVisibility(View.VISIBLE);
        } else {
            mHotTag.setVisibility(View.GONE);
        }

        if (mRelatedHost != null) {
            boolean showEntry = (hasOfficialBook() || hasOriginalHint())
                    && App.prefs().getBoolean("detail_related_show", true);
            boolean autoExpand = showEntry && App.prefs().getBoolean("detail_related_auto_expand", false);
            if (mRelatedBtn != null) {
                mRelatedBtn.setVisibility(showEntry ? View.VISIBLE : View.GONE);
            }
            if (!showEntry) {
                mRelatedExpanded = false;
                mRelatedHost.setVisibility(View.GONE);
                mRelatedContent.removeAllViews();
                mRelatedContent.setVisibility(View.GONE);
            } else if (autoExpand) {
                mRelatedExpanded = true;
                updateRelatedToggleUi();
                mRelatedContent.setVisibility(View.VISIBLE);
                if (showRelatedPlaceholder()) {
                    mRelatedHost.setVisibility(View.VISIBLE);
                    setRelatedTitle(hasOfficialBook());
                } else {
                    mRelatedHost.setVisibility(View.GONE);
                    mRelatedContent.removeAllViews();
                }
                loadRelatedRow();
            } else {
                // 默认折叠：页面仅保留顶部「同 IP」按钮，不占选集空间，点击后再按需拉取展开
                mRelatedExpanded = false;
                updateRelatedToggleUi();
                mRelatedContent.removeAllViews();
                mRelatedContent.setVisibility(View.GONE);
                mRelatedHost.setVisibility(View.GONE);
            }
        }

        boolean seasonsLoading = loadSeasons();

        StringBuilder meta = new StringBuilder();
        int cnt = mDetail.episodes.size();
        if (!seasonsLoading && cnt > 0) meta.append(mDetail.isOngoing() ? "更新至 " : "全 ").append(cnt).append(" 集");
        if (!seasonsLoading && mDetail.seasonIndex > 0) {
            if (meta.length() > 0) meta.append("   ·   ");
            meta.append("第 ").append(mDetail.seasonIndex).append(" 季");
        } else if (!seasonsLoading && mDetail.multiSeason) {
            if (meta.length() > 0) meta.append("   ·   ");
            meta.append("多季");
        }
        if (mDetail.rating != null && !mDetail.rating.isEmpty()) {
            if (meta.length() > 0) meta.append("   ·   ");
            meta.append(mDetail.rating);
        }
        String heat = formatHeat(mDetail.heatText);
        if (!heat.isEmpty()) {
            if (meta.length() > 0) meta.append("   ·   ");
            meta.append("热度 ").append(heat);
        }
        if (mDetail.payType == 0) {
            if (meta.length() > 0) meta.append("   ·   ");
            meta.append("免费");
        } else if (mDetail.payType > 0) {
            if (meta.length() > 0) meta.append("   ·   ");
            meta.append("付费");
        }
        mBaseMeta = meta.toString();
        applyMetaText();

        // 历史页数据有延迟时，收藏页按 App 的 read_progress/get 回读进度作为续播补充。
        Store.Item progress = historyItem();
        if (progress != null) mContinueIndex = Math.max(0, Math.min(cnt - 1, progress.episodeIndex));
        Episode cur = cnt > 0 ? mDetail.episodes.get(Math.min(mContinueIndex, cnt - 1)) : null;
        updatePlayButtonLabel(progress, cnt);

        boolean done = progress != null && Store.isCompleted(progress);
        mEpHint.setText(seasonsLoading ? "" : cnt>0?(done?"已看完 · 共 "+cnt+" 集":mContinueIndex>0?"已看 "+(cur==null?mContinueIndex+1:cur.index)+"/"+cnt+" 集":"共 "+cnt+" 集"):"");
        if (!seasonsLoading) buildEpisodes();
        refreshToggles();
        updateReserveState();
        if (mPendingScrollY >= 0) mScroll.post(this::applyPendingScroll);
    }

    @Override
    public void onShow() {
        if (mDetail == null || mDetail.episodes == null || mDetail.episodes.isEmpty()) {
            refreshToggles();
            return;
        }
        int cnt = mDetail.episodes.size();
        Store.Item progress = historyItem();
        int nextIdx = progress != null ? Math.max(0, Math.min(cnt - 1, progress.episodeIndex)) : 0;
        boolean done = progress != null && Store.isCompleted(progress);
        mContinueIndex = nextIdx;
        Episode cur = mDetail.episodes.get(Math.min(mContinueIndex, cnt - 1));
        updatePlayButtonLabel(progress, cnt);
        if (mEpHint != null && !mSeasonRequestPending) {
            mEpHint.setText(done ? "已看完 · 共 " + cnt + " 集" : (mContinueIndex > 0 ? "已看 " + (cur == null ? mContinueIndex + 1 : cur.index) + "/" + cnt + " 集" : "共 " + cnt + " 集"));
        }
        if (!mSeasonRequestPending) buildEpisodes();
        refreshToggles();
    }

    // ------------------------------------------------------------ 渲染：降级模式

    private void updatePlayButtonLabel(Store.Item progress, int count) {
        if (mPlayBtn == null) return;
        int target = resumeTargetIndex(progress, count);
        if (progress == null || target <= 0 || mDetail == null || count <= 0) {
            mPlayBtn.setText("开始播放");
            return;
        }
        Episode ep = mDetail.episodes.get(Math.min(target, count - 1));
        int number = ep.index > 0 ? ep.index : target + 1;
        mPlayBtn.setText("继续播放 · 第 " + number + " 集");
    }

    /** 与 play(index, true) 的结尾跳下一集规则保持一致。 */
    private int resumeTargetIndex(Store.Item progress, int count) {
        if (progress == null || count <= 0) return 0;
        int idx = Math.max(0, Math.min(count - 1, progress.episodeIndex));
        if (progress.episodeIndex == idx
                && progress.durationMs > 0
                && progress.positionMs >= progress.durationMs - 1000
                && idx + 1 < count) idx++;
        return idx;
    }

    private static String formatHeat(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("([0-9]+(?:\\.[0-9]+)?)\\s*(万|亿)?").matcher(s);
        if (!m.find()) return s;
        try {
            long n = Math.round(Double.parseDouble(m.group(1)));
            String unit = m.group(2);
            return unit == null ? String.valueOf(n) : n + " " + unit;
        } catch (Exception ignored) {
            return s;
        }
    }

    private void renderIntro() {
        String intro = mDetail == null ? null : mDetail.intro;
        boolean available = intro != null && !intro.trim().isEmpty();
        mIntroExpanded = false;
        mIntroExpandable = false;
        mIntro.setBackground(null);
        mIntro.setText(available ? intro.replace("\n", " ") : "");
        mIntro.setVisibility(available ? View.VISIBLE : View.GONE);
        applyIntroExpansion();
        updateIntroFocusability(false);
        if (available) mIntro.post(this::detectIntroExpandable);
    }

    private void detectIntroExpandable() {
        if (mIntro == null || mIntro.getVisibility() != View.VISIBLE || mIntroExpanded) return;
        if (mIntro.getWidth() <= 0 || mIntro.getLayout() == null) {
            mIntro.post(this::detectIntroExpandable);
            return;
        }
        android.text.Layout layout = mIntro.getLayout();
        int lines = mIntro.getLineCount();
        boolean more = lines > 0
                && (layout.getEllipsisCount(lines - 1) > 0
                    || layout.getLineEnd(lines - 1) < mIntro.getText().length());
        mIntroExpandable = more;
        updateIntroFocusability(more);
    }

    private void toggleIntroExpanded() {
        if (!mIntroExpandable && !mIntroExpanded) return;
        mIntroExpanded = !mIntroExpanded;
        applyIntroExpansion();
        mIntro.post(() -> {
            if (mIntro.hasFocus()) mScroll.scrollFocusedChildIntoView(mIntro);
        });
    }

    private void applyIntroExpansion() {
        if (mIntroExpanded) {
            mIntro.setMaxLines(Integer.MAX_VALUE);
            mIntro.setEllipsize(null);
        } else {
            mIntro.setMaxLines(INTRO_COLLAPSED_LINES);
            mIntro.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        mIntro.requestLayout();
    }

    private void updateIntroFocusability(boolean enabled) {
        if (mIntro != null) {
            mIntro.setFocusable(enabled);
            mIntro.setFocusableInTouchMode(enabled);
            mIntro.setClickable(enabled);
            if (!enabled && mIntro.hasFocus() && mPlayBtn != null) mPlayBtn.requestFocus();
        }
        int upId = enabled && mIntro != null ? mIntro.getId() : View.NO_ID;
        if (mPlayBtn != null) mPlayBtn.setNextFocusUpId(upId);
        for (View action : new View[]{mFavBtn, mCommentBtn, mRelatedBtn, mReserveBtn}) {
            if (action != null) action.setNextFocusUpId(upId);
        }
    }

    private void paintIntroFocus(boolean focused) {
        mIntro.setBackground(focused ? Ui.roundStroke(ctx, 0x00000000, 10, Ui.PRIMARY, 2) : null);
    }

    private void renderDegraded(String err) {
        android.util.Log.w("DetailPage","Detail unavailable: "+mSeriesId+" : "+err);mRangeHost.removeAllViews();mRangeHost.setVisibility(View.GONE);mSeasonTabs.removeAllViews();mSeasonScroll.setVisibility(View.GONE);setEpisodeHeaderSpacing(false);
        if (mRelatedBtn != null) mRelatedBtn.setVisibility(View.GONE);
        mTitle.setText(displayTitle());
        renderIntro();

        StringBuilder meta = new StringBuilder();
        int cnt = mDetail != null ? mDetail.episodes.size() : 0;
        if (cnt <= 0 && mSeries != null) cnt = mSeries.episodeCount;
        if (cnt > 0) meta.append(mDetail != null && mDetail.isOngoing() ? "更新至 " : "全 ").append(cnt).append(" 集");
        if (mSeries != null && mSeries.durationSec > 0) {
            int min = Math.round(mSeries.durationSec / 60f);
            if (min > 0) {
                if (meta.length() > 0) meta.append("   ·   ");
                meta.append("约 ").append(min).append(" 分钟");
            }
        }
        meta.append("   ·   短剧");
        mBaseMeta = meta.toString();
        applyMetaText();

        // 播放按钮文案：有历史且带 vid（第 2 集起）→ 继续播放 · 第 N 集；否则从第 1 集
        Store.Item his = historyItem();
        boolean canResume = his != null && his.vid != null && !his.vid.isEmpty()
                && his.lastEpisode > 1;
        mPlayBtn.setText(canResume ? "继续播放 · 第 " + his.lastEpisode + " 集" : "开始播放");

        mEpHint.setText("暂不可用");
        mEpisodeHost.removeAllViews();
        mDegradedCard = buildDegradedCard();
        mEpisodeHost.addView(mDegradedCard, Ui.lp(-1, -2));
        refreshToggles();
        updateReserveState();
    }

    /** 未上线的剧/季 → 显示「预约」替代「开始播放」；上线或降级可播的隐藏预约、显示播放。 */
    private void updateReserveState() {
        boolean playable = (mDetail != null && !mDetail.episodes.isEmpty()) || (mDegraded && firstVid() != null);
        if (mReserveBtn == null || mPlayBtn == null) return;
        mPlayBtn.setVisibility(playable ? View.VISIBLE : View.GONE);
        mReserveBtn.setVisibility(playable ? View.GONE : View.VISIBLE);
        if (!playable) {
            applyReserveLabel();
            if (!mReserveBtn.hasFocus() && !mPlayBtn.hasFocus()) mReserveBtn.post(mReserveBtn::requestFocus);
            // 后台回读是否已预约及上线日期（只有未上线时才查，不拖慢正常详情）
            final String sid = mSeriesId;
            final int querySeq = ++mReserveQuerySeq;
            ink.pengfei.lvguo.App.pool().execute(() -> {
                boolean reserved = false;
                String date = "";
                try {
                    for (ink.pengfei.lvguo.net.Account.Entry e : ink.pengfei.lvguo.net.Account.reservations(false).items)
                        if (sid != null && sid.equals(e.seriesId)) {
                            reserved = true;
                            date = ink.pengfei.lvguo.net.Account.publishDateLabel(e);
                            break;
                        }
                } catch (Exception ignored) {}
                final boolean r = reserved;
                final String d = date;
                host.runOnUiThread(() -> {
                    if (sid != null && sid.equals(mSeriesId) && querySeq == mReserveQuerySeq) {
                        mReserved = r;
                        mReservedDate = r ? d : "";
                        applyReserveLabel();
                        applyMetaText();
                    }
                });
            });
        }
    }
    private void applyReserveLabel() {
        if (mReserveBtn != null) mReserveBtn.setText(mReserved ? "已预约" : "预约");
    }
    private void applyMetaText() {
        StringBuilder out = new StringBuilder(mBaseMeta == null ? "" : mBaseMeta);
        boolean playable = mDetail != null && !mDetail.episodes.isEmpty();
        if (!playable && mReservedDate != null && !mReservedDate.isEmpty()) {
            if (out.length() > 0) out.append("   ·   ");
            out.append(mReservedDate);
        }
        mMeta.setText(out);
    }
    private void toggleReserve() {
        if (mSeriesId == null || mReserveBusy) return;
        if (!ink.pengfei.lvguo.net.Session.loggedIn()) { ink.pengfei.lvguo.ui.widget.LoginPrompt.showForFeature(host, "登录后可预约上线提醒，开播第一时间在「我的」查看。"); return; }
        if (mReserved) {   // 取消预约必须二次确认，防误触
            ink.pengfei.lvguo.ui.widget.TvDialog.confirm(host, "取消预约？", "《" + displayTitle() + "》上线后将不再提醒。", "取消预约", () -> applyReserve(false));
            return;
        }
        applyReserve(true);
    }
    private void applyReserve(final boolean add) {
        if (mSeriesId == null || mReserveBusy) return;
        mReserveBusy = true;
        final String sid = mSeriesId;
        ink.pengfei.lvguo.App.pool().execute(() -> {
            String err = null;
            String date = "";
            try {
                ink.pengfei.lvguo.net.Account.setReservation(sid, add);
                if (add) date = ink.pengfei.lvguo.net.Account.upcomingDateLabel(sid);
            } catch (Exception e) { err = e.getMessage(); }
            final String error = err;
            final String d = date;
            host.runOnUiThread(() -> {
                mReserveBusy = false;
                if (!sid.equals(mSeriesId)) return;
                if (error != null) { host.toast(error); return; }
                mReserveQuerySeq++;
                mReserved = add;
                mReservedDate = add ? d : "";
                applyReserveLabel();
                applyMetaText();
                host.toast(add ? "已预约" : "已取消预约");
            });
        });
    }

    private void refreshToggles() {
        if (mFavBtn != null) {
            mFavBtn.setText(Store.isFavorite(mSeriesId) ? "已追剧" : "追剧");
            paintToggle(mFavBtn, mFavBtn.hasFocus());
        }
        if (mLikeBtn != null) {
            mLikeBtn.setText(Store.isLiked(mSeriesId) ? "已喜欢" : "喜欢");
            paintToggle(mLikeBtn, mLikeBtn.hasFocus());
        }
    }

    private void buildEpisodes() {
        mEpisodeHost.removeAllViews();
        mRangeHost.removeAllViews();mScroll.scrollTo(0,0);
        mRangeHost.setVisibility(mDetail!=null&&mDetail.episodes.size()>100?View.VISIBLE:View.GONE);
        if (mDetail == null || mDetail.episodes.isEmpty()) return;
        TextView episodeLabel=Ui.text(ctx,"选择剧集",12,Ui.TEXT_3,false);Ui.padding(episodeLabel,0,8,0,8);mEpisodeHost.addView(episodeLabel);
        if(mDetail.episodes.size()>100){TextView rangeLabel=Ui.text(ctx,"集数范围",12,Ui.TEXT_3,false);Ui.padding(rangeLabel,0,0,0,8);mRangeHost.addView(rangeLabel);}

        HorizontalScrollView ranges=new HorizontalScrollView(ctx);ranges.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs=Ui.row(ctx);ranges.addView(tabs);if(mDetail.episodes.size()>100)mRangeHost.addView(ranges,Ui.lp(-1,Ui.dp(ctx,44)));
        LinearLayout target=Ui.column(ctx);mEpisodeHost.addView(target,Ui.lp(-1,-2));
        final java.util.List<TextView> buttons=new java.util.ArrayList<>();final int[] selected={mContinueIndex/100};
        for(int page=0;mDetail.episodes.size()>100 && page*100<mDetail.episodes.size();page++){
            final int range=page;TextView tab=Ui.action(ctx,(page*100+1)+"～"+Math.min(page*100+100,mDetail.episodes.size()),IconView.EPISODES,false);
            tab.setCompoundDrawables(null,null,null,null);tab.setCompoundDrawablePadding(0);paintRangeTab(tab,false,page==selected[0]);
            LinearLayout.LayoutParams lp=Ui.lp(Ui.dp(ctx,104),Ui.dp(ctx,36));lp.rightMargin=Ui.dp(ctx,10);tabs.addView(tab,lp);buttons.add(tab);
            tab.setOnFocusChangeListener((v,focus)->{paintRangeTab(tab,focus,range==selected[0]);});
            tab.setOnClickListener(v->{selected[0]=range;buildEpisodeRange(target,range);mScroll.smoothScrollTo(0,0);for(int n=0;n<buttons.size();n++){TextView t=buttons.get(n);boolean active=n==range;paintRangeTab(t,t.hasFocus(),active);}tab.requestFocus();});
        }
        if(!buttons.isEmpty()){TextView last=buttons.get(buttons.size()-1);last.setId(View.generateViewId());last.setNextFocusRightId(last.getId());   // 最后一个范围页签右键停住
            TextView cur0=buttons.get(selected[0]);if(cur0.getId()==View.NO_ID)cur0.setId(View.generateViewId());
            for(View act:new View[]{mPlayBtn,mFavBtn,mCommentBtn})if(act!=null)act.setNextFocusDownId(cur0.getId());}
        if(!buttons.isEmpty()){TextView current=buttons.get(selected[0]);paintRangeTab(current,current.hasFocus(),true);ranges.post(()->ranges.smoothScrollTo(current.getLeft(),0));}
        buildEpisodeRange(target,selected[0]);
    }
    private void paintRangeTab(TextView tab,boolean focus,boolean selected){
        Ui.tile(tab,focus,selected,100);
    }

    private View episodeEntry;
    private void buildEpisodeRange(LinearLayout target,int page){
        target.removeAllViews();episodeEntry=null;
        // 短剧选集比影视长文案更重要：更大的遥控器可点击区域。
        int btnH = Ui.dp(ctx, 48);
        int gap = Ui.dp(ctx, 10);

        LinearLayout row = null;
        List<TextView> cells = new ArrayList<>();
        int start=page*100,end=Math.min(start+100,mDetail.episodes.size());
        for (int i = start; i < end; i++) {
            if ((i-start) % COLS == 0) {
                row = Ui.row(ctx);
                LinearLayout.LayoutParams rlp = Ui.lp(-1, -2);
                rlp.bottomMargin = gap;
                target.addView(row, rlp);
            }
            final int idx = i;
            Episode ep = mDetail.episodes.get(i);
            TextView b = new TextView(ctx);
            b.setText(String.valueOf(ep.index > 0 ? ep.index : (i + 1)));
            b.setTextSize(16);
            b.setGravity(Gravity.CENTER);
            final boolean isContinue = (i == mContinueIndex);
            b.setFocusable(true);
            b.setIncludeFontPadding(false);
            b.setFontFeatureSettings("tnum");
            Ui.tile(b, false, isContinue, 12);
            b.setOnFocusChangeListener((v, has) -> {
                Ui.tile((TextView) v, has, isContinue, 12);
            });
            b.setOnClickListener(v -> play(idx));
            b.setId(View.generateViewId());
            cells.add(b);
            // 从上方按钮往下：落在「继续看的那一集」（不在本页就落在本页第一集），而不是正下方随便一集
            if (isContinue || (i == start && (mContinueIndex < start || mContinueIndex >= end))) episodeEntry = b;
            LinearLayout.LayoutParams blp = Ui.lp(0, btnH, 1);
            if ((i-start) % COLS != 0) blp.leftMargin = gap;
            row.addView(b, blp);
        }
        // 每行最左按左跳到上一行最右；最右按右跳到下一行最左；首尾停住。
        for (int n = 0; n < cells.size(); n++) {
            TextView b = cells.get(n);
            int col = n % COLS;
            if (col == 0) {
                b.setNextFocusLeftId(n > 0 ? cells.get(n - 1).getId() : b.getId());
            }
            if (n == cells.size() - 1) {
                b.setNextFocusRightId(b.getId());
            } else if (col == COLS - 1) {
                b.setNextFocusRightId(cells.get(n + 1).getId());
            }
        }
        if (episodeEntry != null && (mRangeHost == null || mRangeHost.getVisibility() != View.VISIBLE))
            for (View act : new View[]{mPlayBtn, mFavBtn, mCommentBtn}) if (act != null) act.setNextFocusDownId(episodeEntry.getId());
        int remainder = (end-start) % COLS;
        if (row != null && remainder > 0) for (int i = remainder; i < COLS; i++) {
            LinearLayout.LayoutParams blank = Ui.lp(0, 1, 1);
            blank.leftMargin = gap;
            row.addView(new View(ctx), blank);
        }
    }

    private boolean loadSeasons() {
        if(mDetail==null || !mDetail.multiSeason || mDetail.relatedAlbumId==null || mDetail.relatedAlbumId.isEmpty()){
            mSeasonScroll.setVisibility(View.GONE);mSeasonTabs.removeAllViews();setEpisodeHeaderSpacing(false);return false;
        }
        final String id=mSeriesId,album=mDetail.relatedAlbumId;final int generation=loadGeneration;
        java.util.List<Repo.Season> known=knownSeasonLists.get(album);
        Long knownTs=knownSeasonListsTs.get(album);
        if(known!=null && knownTs!=null && System.currentTimeMillis()-knownTs<=SEASON_LIST_TTL_MS){renderSeasonTabs(known);return false;}
        if (album.equals(mSeasonRequestAlbum)) {
            if (mSeasonRequestPending) return true;
            if (mSeasonRequestResolved) {
                mSeasonTabs.removeAllViews();mSeasonScroll.setVisibility(View.GONE);setEpisodeHeaderSpacing(false);
                return false;
            }
        }
        mSeasonRequestAlbum = album;
        mSeasonRequestPending = true;
        mSeasonRequestResolved = false;
        mSeasonScroll.setVisibility(View.VISIBLE);mSeasonTabs.removeAllViews();setEpisodeHeaderSpacing(true);
        mSeasonTabs.addView(new ink.pengfei.lvguo.ui.widget.SkeletonView(ctx,ink.pengfei.lvguo.ui.widget.SkeletonView.SEASONS,1,0,1),Ui.lp(-1,Ui.dp(ctx,46)));
        App.io().execute(()->{
            try{
                java.util.List<Repo.Season> seasons=Repo.seasonsQuick(id,album);
                host.runOnUiThread(()->{
                    if(generation!=loadGeneration || !id.equals(mSeriesId))return;
                    mSeasonRequestPending=false;
                    mSeasonRequestResolved=true;
                    if(seasons!=null&&!seasons.isEmpty()){
                        knownSeasonLists.put(album,new java.util.ArrayList<>(seasons));
                        knownSeasonListsTs.put(album,System.currentTimeMillis());
                    }
                    renderSeasonTabs(seasons);
                    // Publish the episode grid only after the season request has settled.
                    render();
                });
            }catch(Exception error){host.runOnUiThread(()->{
                if(generation!=loadGeneration || !id.equals(mSeriesId))return;
                mSeasonRequestPending=false;
                mSeasonRequestResolved=true;
                mSeasonTabs.removeAllViews();mSeasonScroll.setVisibility(View.GONE);setEpisodeHeaderSpacing(false);
                // Season metadata is optional: show available episodes after the failure.
                render();
            });}
        });
        return true;
    }
    private void renderSeasonTabs(java.util.List<Repo.Season> seasons){
        mSeasonTabs.removeAllViews();
        if(seasons==null||seasons.size()<=1){mSeasonScroll.setVisibility(View.GONE);setEpisodeHeaderSpacing(false);return;}
        mSeasonScroll.setVisibility(View.VISIBLE);setEpisodeHeaderSpacing(true);
        boolean exact=false;for(Repo.Season row:seasons)if(mSeriesId.equals(row.id))exact=true;
        for(Repo.Season season:seasons){
            boolean current=mSeriesId.equals(season.id)||(!exact&&mDetail!=null&&mDetail.seasonIndex==season.number);
            boolean upcoming=!current&&season.episodes<=0;
            String base="第 "+season.number+" 季";
            String label=upcoming?base+" · 待上线":base;
            TextView tab=Ui.action(ctx,label,0,false);
            tab.setCompoundDrawables(null,null,null,null);tab.setCompoundDrawablePadding(0);
            paintRangeTab(tab,false,current);tab.setContentDescription(label+"，"+season.title);
            tab.setOnFocusChangeListener((v,has)->paintRangeTab(tab,has,current));
            tab.setOnClickListener(v->{
                if(current)return;
                if(upcoming){ink.pengfei.lvguo.ui.widget.UpcomingSeasonDialog.show(host,season);return;}
                Series s=new Series();s.seriesId=season.id;s.title=season.title;s.cover=season.cover;host.openDetail(s);
            });
            LinearLayout.LayoutParams lp=Ui.lp(-2,Ui.dp(ctx,compactHeader?36:44));lp.rightMargin=Ui.dp(ctx,10);mSeasonTabs.addView(tab,lp);
            if(current)tab.post(()->mSeasonScroll.smoothScrollTo(Math.max(0,tab.getLeft()-Ui.dp(ctx,24)),0));
        }
    }
    private void setEpisodeHeaderSpacing(boolean hasSeasons){
        if(mSeasonLabel!=null)mSeasonLabel.setVisibility(hasSeasons?View.VISIBLE:View.GONE);
        if(mEpisodeHeader==null)return;
        mEpisodeHeader.setPadding(Ui.dp(ctx, 48),Ui.dp(ctx,hasSeasons?8:compactHeader?16:24),Ui.dp(ctx, 48),0);
    }
    private void showEpisodeSkeleton(){
        int heightDp=(int)(ctx.getResources().getDisplayMetrics().heightPixels/ctx.getResources().getDisplayMetrics().density);
        int rows=Math.max(5,(heightDp-160)/60);
        mSeasonTabs.removeAllViews();mSeasonScroll.setVisibility(View.GONE);setEpisodeHeaderSpacing(false);
        mEpisodeHost.removeAllViews();
        mRangeHost.removeAllViews();mRangeHost.setVisibility(View.GONE);
        mEpisodeHost.addView(new ink.pengfei.lvguo.ui.widget.SkeletonView(ctx,ink.pengfei.lvguo.ui.widget.SkeletonView.EPISODES,COLS,44,rows),Ui.lp(-1,-2));
    }

    private void play(int index) {
        play(index,false);
    }
    private void play(int index,boolean resume) {
        if (mSeriesId == null) return;
        Intent i = new Intent(host, PlayerActivity.class);
        i.putExtra(PlayerActivity.EXTRA_SERIES, mSeriesId);
        i.putExtra(PlayerActivity.EXTRA_TITLE, displayTitle());
        String cover = usableCover();
        if (cover != null) i.putExtra(PlayerActivity.EXTRA_COVER, cover);
        if (mDetail != null && !mDetail.episodes.isEmpty()) {
            Store.Item saved=resume?historyItem():null;
            if(saved!=null && saved.episodeIndex==index){
                int position=saved.positionMs;
                if(saved.durationMs>0 && position>=saved.durationMs-1000){position=0;if(index+1<mDetail.episodes.size())index++;}
                i.putExtra("position_ms",position);
            }
            i.putExtra(PlayerActivity.EXTRA_INDEX, index);
            if (index >= 0 && index < mDetail.episodes.size()) {
                String vid = mDetail.episodes.get(index).vid;
                if (vid != null && !vid.isEmpty()) {
                    i.putExtra(PlayerActivity.EXTRA_VID, vid);
                    i.putExtra(PlayerActivity.EXTRA_EPISODE_NO, mDetail.episodes.get(index).index);
                }
            }
        } else {
            // 降级模式：只带 vid（第 1 集或历史里记录的那一集）
            Store.Item his = historyItem();
            String vid = firstVid();
            int epNo = 1;
            if (his != null && his.vid != null && !his.vid.isEmpty() && his.lastEpisode > 1) {
                vid = his.vid;
                epNo = his.lastEpisode;
            }
            if (vid == null) {
                host.toast("暂无可播放内容");
                return;
            }
            i.putExtra(PlayerActivity.EXTRA_INDEX, 0);
            i.putExtra(PlayerActivity.EXTRA_VID, vid);
            i.putExtra(PlayerActivity.EXTRA_EPISODE_NO, epNo);
        }
        if (host instanceof ink.pengfei.lvguo.PlaybackHostActivity) ((ink.pengfei.lvguo.PlaybackHostActivity) host).releaseForExternalPlayback();
        host.startPlayerFromDetail(i);
    }

    @Override
    public void focusFirst() {
        if (mPlayBtn != null) mPlayBtn.requestFocus();
    }
}
