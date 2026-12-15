package ink.pengfei.lvguo.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.R;
import ink.pengfei.lvguo.img.ImageLoader;
import ink.pengfei.lvguo.net.Account;
import ink.pengfei.lvguo.net.LibrarySync;
import ink.pengfei.lvguo.net.Session;
import ink.pengfei.lvguo.ui.widget.RoundFrame;
import ink.pengfei.lvguo.ui.widget.TvDialog;

import java.util.ArrayList;
import java.util.List;

/**
 * 大屏多账号选择页（参考 YouTube TV / 抖音 TV「谁在观看？」交互）。
 *
 * - 横向居中排列已保存的红果账号头像卡片 + 最右侧「+ 添加账号」卡片；
 * - 遥控器左右移动自动平滑放大与高亮描边，按确定键一键免密切换；
 * - 聚焦某账号卡片后按 ↓ 可移除该账号（二次确认，不误删）；
 * - 顶部提供品牌标识与「返回」按钮。
 */
public class AccountPickerActivity extends Activity {

    private static final int[] AVATAR_PALETTE = {
            0xFF3E6B52, 0xFF3B5E7A, 0xFF6B4E71, 0xFF7A5A3B, 0xFF3F6E6E, 0xFF6E4B5A
    };

    private LinearLayout cardsRow;
    private HorizontalScrollView cardsScroll;
    private TextView backBtn;
    private TextView removeBtn;
    private TextView subtitleView;

    private List<Session.SavedAccount> accounts = new ArrayList<>();
    private final List<View> tileViews = new ArrayList<>();
    private Session.SavedAccount focusedAccount;
    private View lastFocusedCard;

    private boolean waitingForAdd;
    private long genBeforeAdd;
    private volatile boolean switching;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (ink.pengfei.lvguo.care.RestMode.enforce(this)) return;
        Ui.adaptScreen(this);
        Ui.applyTheme(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildUi());
        reloadAccounts();
    }

    @Override protected void onResume() {
        super.onResume();
        if (waitingForAdd) {
            waitingForAdd = false;
            if (Session.generation() != genBeforeAdd && Session.loggedIn()) {
                // 新账号登录成功，直接回到主界面展示新账号
                finish();
                return;
            }
            reloadAccounts();
        }
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        root.setClipChildren(false);

        // ---------- 顶部栏：品牌 Logo + 绿果TV + 右上角「返回」
        LinearLayout topBar = Ui.row(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo_mark);
        topBar.addView(logo, Ui.lp(Ui.dp(this, 32), Ui.dp(this, 32)));
        TextView brand = Ui.text(this, "绿果TV", 18, Ui.TEXT, true);
        LinearLayout.LayoutParams blp = Ui.lp(-2, -2);
        blp.leftMargin = Ui.dp(this, 10);
        topBar.addView(brand, blp);
        topBar.addView(new View(this), Ui.lp(0, 1, 1));

        backBtn = Ui.action(this, "返回", IconView.BACK, false);
        backBtn.setId(View.generateViewId());
        backBtn.setTextSize(14);
        backBtn.setMinHeight(Ui.dp(this, 40));
        Ui.padding(backBtn, 16, 0, 18, 0);
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn, Ui.lp(-2, Ui.dp(this, 40)));

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        topLp.setMargins(Ui.dp(this, 48), Ui.dp(this, 28), Ui.dp(this, 48), 0);
        root.addView(topBar, topLp);

        // ---------- 中央主舞台：标题 + 副标题 + 横向账号卡片行 + 底部移除按钮
        LinearLayout stage = Ui.column(this);
        stage.setGravity(Gravity.CENTER);
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        Ui.padding(stage, 36, 76, 36, 36);

        TextView title = Ui.text(this, "谁在观看？", 30, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        stage.addView(title, Ui.lp(-2, -2));

        subtitleView = Ui.text(this, "选择已保存账号免密进入，或选择游客模式；观看历史与收藏按账号独立", 13.5f, Ui.TEXT_3, false);
        subtitleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = Ui.lp(-2, -2);
        subLp.topMargin = Ui.dp(this, 10);
        stage.addView(subtitleView, subLp);

        cardsScroll = new HorizontalScrollView(this);
        cardsScroll.setHorizontalScrollBarEnabled(false);
        cardsScroll.setClipChildren(false);
        cardsScroll.setClipToPadding(false);
        cardsScroll.setFillViewport(true);
        cardsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        cardsRow = Ui.row(this);
        cardsRow.setGravity(Gravity.CENTER);
        cardsRow.setClipChildren(false);
        cardsRow.setClipToPadding(false);
        Ui.padding(cardsRow, 24, 24, 24, 24);
        cardsScroll.addView(cardsRow, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        LinearLayout.LayoutParams rowLp = Ui.lp(-1, -2);
        rowLp.topMargin = Ui.dp(this, 24);
        stage.addView(cardsScroll, rowLp);

        // 底部管理栏（固定 44dp 高度，显隐不导致画面跳动）
        FrameLayout manageBar = new FrameLayout(this);
        LinearLayout.LayoutParams manageLp = Ui.lp(-1, Ui.dp(this, 44));
        manageLp.topMargin = Ui.dp(this, 18);
        stage.addView(manageBar, manageLp);

        removeBtn = Ui.text(this, "", 13, Ui.TEXT_3, false);
        removeBtn.setId(View.generateViewId());
        removeBtn.setFocusable(true);
        removeBtn.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 26) removeBtn.setDefaultFocusHighlightEnabled(false);
        Ui.padding(removeBtn, 20, 0, 20, 0);
        removeBtn.setVisibility(View.INVISIBLE);
        paintRemoveBtn(false);
        removeBtn.setOnFocusChangeListener((v, has) -> paintRemoveBtn(has));
        removeBtn.setOnClickListener(v -> {
            if (focusedAccount != null) confirmRemove(focusedAccount);
        });
        removeBtn.setOnKeyListener((v, code, e) -> {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_BACK) {
                    if (lastFocusedCard != null) {
                        lastFocusedCard.requestFocus();
                        return true;
                    }
                }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                        || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    return true;
                }
            }
            return false;
        });
        manageBar.addView(removeBtn, new FrameLayout.LayoutParams(-2, Ui.dp(this, 36), Gravity.CENTER));

        root.addView(stage, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        return root;
    }

    private void paintRemoveBtn(boolean focused) {
        if (removeBtn == null) return;
        String nick = focusedAccount != null ? focusedAccount.displayName() : "";
        if (focused) {
            removeBtn.setText("移除「" + nick + "」");
            removeBtn.setBackground(Ui.pill(this, 0xFFFF453A));
            removeBtn.setTextColor(0xFFFFFFFF);
            removeBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        } else {
            removeBtn.setText("按 ↓ 可移除「" + nick + "」");
            removeBtn.setBackground(Ui.pill(this, Ui.FILL_2));
            removeBtn.setTextColor(Ui.TEXT_3);
            removeBtn.setTypeface(android.graphics.Typeface.DEFAULT);
        }
    }

    private void reloadAccounts() {
        App.io().execute(() -> {
            List<Session.SavedAccount> list = Session.listAccounts();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                accounts = list;
                renderCards();
            });
        });
    }

    private void renderCards() {
        cardsRow.removeAllViews();
        tileViews.clear();
        focusedAccount = null;
        lastFocusedCard = null;
        removeBtn.setVisibility(View.INVISIBLE);

        String activeId = Session.activeAccountId();
        boolean loggedIn = Session.loggedIn();
        boolean guestActive = !loggedIn;
        View initialFocus = null;

        View guestTile = buildGuestTile(guestActive);
        cardsRow.addView(guestTile, Ui.lp(Ui.dp(this, 164), Ui.dp(this, 210)));
        tileViews.add(guestTile);
        if (guestActive) initialFocus = guestTile;

        for (int i = 0; i < accounts.size(); i++) {
            Session.SavedAccount acct = accounts.get(i);
            boolean isActive = loggedIn && (acct.active || (!activeId.isEmpty() && activeId.equals(acct.id)));
            View tile = buildAccountTile(acct, isActive, i);
            LinearLayout.LayoutParams lp = Ui.lp(Ui.dp(this, 164), Ui.dp(this, 210));
            lp.leftMargin = Ui.dp(this, 18);
            cardsRow.addView(tile, lp);
            tileViews.add(tile);
            if (isActive || initialFocus == null) initialFocus = tile;
        }

        View addTile = buildAddTile();
        LinearLayout.LayoutParams addLp = Ui.lp(Ui.dp(this, 164), Ui.dp(this, 210));
        addLp.leftMargin = Ui.dp(this, 18);
        cardsRow.addView(addTile, addLp);
        tileViews.add(addTile);
        if (initialFocus == null) initialFocus = addTile;

        wireFocusGraph(initialFocus);

        final View targetFocus = initialFocus;
        cardsRow.post(() -> {
            if (targetFocus != null) targetFocus.requestFocus();
        });
    }

    private View buildGuestTile(boolean isActive) {
        LinearLayout card = Ui.column(this);
        card.setId(View.generateViewId());
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        Ui.padding(card, 14, 24, 14, 18);

        RoundFrame avatarBox = new RoundFrame(this, 44);
        avatarBox.setBackground(Ui.round(this, Ui.FILL_2, 44));
        IconView guestIcon = new IconView(this, IconView.USER, 36);
        guestIcon.setColor(Ui.TEXT_2);
        avatarBox.addView(guestIcon, new FrameLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36), Gravity.CENTER));
        card.addView(avatarBox, Ui.lp(Ui.dp(this, 88), Ui.dp(this, 88)));

        TextView nameTv = Ui.text(this, "游客", 16.5f, Ui.TEXT, true);
        nameTv.setSingleLine(true);
        nameTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = Ui.lp(-1, -2);
        nlp.topMargin = Ui.dp(this, 16);
        card.addView(nameTv, nlp);

        String statusStr = isActive ? "● 当前使用" : "数据仅保存在本机";
        TextView statusTv = Ui.text(this, statusStr, 12, isActive ? Ui.ACCENT_TEXT : Ui.TEXT_3, isActive);
        statusTv.setSingleLine(true);
        statusTv.setEllipsize(TextUtils.TruncateAt.END);
        statusTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = Ui.lp(-1, -2);
        slp.topMargin = Ui.dp(this, 6);
        card.addView(statusTv, slp);

        paintCard(card, false, isActive);
        card.setOnFocusChangeListener((v, has) -> {
            paintCard(card, has, isActive);
            animateTileFocus(card, has);
            if (has) {
                focusedAccount = null;
                lastFocusedCard = card;
                removeBtn.setVisibility(View.INVISIBLE);
                scrollCardIntoView(card);
            }
        });
        card.setOnClickListener(v -> onSelectGuest());
        return card;
    }

    private View buildAccountTile(Session.SavedAccount acct, boolean isActive, int index) {
        LinearLayout card = Ui.column(this);
        card.setId(View.generateViewId());
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        Ui.padding(card, 14, 24, 14, 18);

        // 88dp 圆形头像
        RoundFrame avatarBox = new RoundFrame(this, 44);
        int bgColor = AVATAR_PALETTE[Math.abs((acct.uid + acct.id).hashCode() + index) % AVATAR_PALETTE.length];
        String nick = acct.displayName();
        String firstChar = nick.isEmpty() ? "红" : nick.substring(0, nick.offsetByCodePoints(0, 1));
        TextView letter = Ui.text(this, firstChar, 34, 0xFFFFFFFF, true);
        letter.setGravity(Gravity.CENTER);
        letter.setBackgroundColor(bgColor);
        avatarBox.addView(letter, new FrameLayout.LayoutParams(-1, -1));

        ImageView avatarImg = new ImageView(this);
        avatarImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarBox.addView(avatarImg, new FrameLayout.LayoutParams(-1, -1));
        if (acct.avatar != null && acct.avatar.startsWith("http")) {
            ImageLoader.load(acct.avatar, avatarImg, Ui.dp(this, 180), Ui.dp(this, 180));
        }
        card.addView(avatarBox, Ui.lp(Ui.dp(this, 88), Ui.dp(this, 88)));

        // 昵称
        TextView nameTv = Ui.text(this, nick, 16.5f, Ui.TEXT, true);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = Ui.lp(-1, -2);
        nlp.topMargin = Ui.dp(this, 16);
        card.addView(nameTv, nlp);

        // 状态标签
        String statusStr = isActive ? "● 当前使用" : (acct.vip ? "VIP · 免密直连" : "免密直连");
        int statusColor = isActive ? Ui.ACCENT_TEXT : Ui.TEXT_3;
        TextView statusTv = Ui.text(this, statusStr, 12, statusColor, isActive);
        statusTv.setSingleLine(true);
        statusTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = Ui.lp(-1, -2);
        slp.topMargin = Ui.dp(this, 6);
        card.addView(statusTv, slp);

        paintCard(card, false, isActive);
        card.setOnFocusChangeListener((v, has) -> {
            paintCard(card, has, isActive);
            animateTileFocus(card, has);
            if (has) {
                focusedAccount = acct;
                lastFocusedCard = card;
                removeBtn.setVisibility(View.VISIBLE);
                paintRemoveBtn(false);
                scrollCardIntoView(card);
            }
        });
        card.setOnClickListener(v -> onSelectAccount(acct, isActive));
        return card;
    }

    private View buildAddTile() {
        LinearLayout card = Ui.column(this);
        card.setId(View.generateViewId());
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        Ui.padding(card, 14, 24, 14, 18);

        FrameLayout plusCircle = new FrameLayout(this);
        IconView plusIcon = new IconView(this, IconView.PLUS, 34);
        plusCircle.addView(plusIcon, new FrameLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34), Gravity.CENTER));
        card.addView(plusCircle, Ui.lp(Ui.dp(this, 88), Ui.dp(this, 88)));

        TextView titleTv = Ui.text(this, "添加账号", 16.5f, Ui.TEXT, true);
        titleTv.setSingleLine(true);
        titleTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = Ui.lp(-1, -2);
        tlp.topMargin = Ui.dp(this, 16);
        card.addView(titleTv, tlp);

        TextView subTv = Ui.text(this, "红果扫码 / 手机号", 12, Ui.TEXT_3, false);
        subTv.setSingleLine(true);
        subTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = Ui.lp(-1, -2);
        slp.topMargin = Ui.dp(this, 6);
        card.addView(subTv, slp);

        Runnable paintAdd = () -> {
            boolean f = card.isFocused();
            paintCard(card, f, false);
            plusCircle.setBackground(Ui.round(this, f ? Ui.PRIMARY : Ui.FILL_2, 44));
            plusIcon.setColor(f ? Ui.ON_ACCENT : Ui.TEXT_2);
        };
        paintAdd.run();
        card.setOnFocusChangeListener((v, has) -> {
            paintAdd.run();
            animateTileFocus(card, has);
            if (has) {
                focusedAccount = null;
                lastFocusedCard = card;
                removeBtn.setVisibility(View.INVISIBLE);
                scrollCardIntoView(card);
            }
        });
        card.setOnClickListener(v -> {
            waitingForAdd = true;
            genBeforeAdd = Session.generation();
            Intent intent = new Intent(this, LoginActivity.class);
            intent.putExtra(LoginActivity.EXTRA_ADD_ACCOUNT, true);
            startActivity(intent);
        });
        return card;
    }

    private void paintCard(View card, boolean focused, boolean isActive) {
        if (focused) {
            int stroke = Ui.isDark ? Ui.PRIMARY : Ui.FOCUS_FILL;
            int bg = Ui.isDark ? Ui.SURFACE_2 : 0xFFFFFFFF;
            card.setBackground(Ui.roundStroke(this, bg, 22, stroke, 2.5f));
        } else {
            int bg = Ui.SURFACE;
            int stroke = isActive ? Ui.PRIMARY_DIM : Ui.SEPARATOR;
            card.setBackground(Ui.roundStroke(this, bg, 22, stroke, isActive ? 1.5f : 1f));
        }
    }

    private void animateTileFocus(View v, boolean focused) {
        v.animate().cancel();
        float scale = focused ? 1.05f : 1f;
        v.animate().scaleX(scale).scaleY(scale).setDuration(140).start();
        if (Build.VERSION.SDK_INT >= 21) {
            v.setTranslationZ(focused ? Ui.dp(this, 8) : 0f);
        }
    }

    private void scrollCardIntoView(View card) {
        if (cardsScroll == null) return;
        cardsScroll.post(() -> {
            int center = card.getLeft() + card.getWidth() / 2;
            int target = center - cardsScroll.getWidth() / 2;
            cardsScroll.smoothScrollTo(Math.max(0, target), 0);
        });
    }

    private void wireFocusGraph(View initialFocus) {
        int n = tileViews.size();
        for (int i = 0; i < n; i++) {
            View cur = tileViews.get(i);
            cur.setNextFocusLeftId(i > 0 ? tileViews.get(i - 1).getId() : cur.getId());
            cur.setNextFocusRightId(i + 1 < n ? tileViews.get(i + 1).getId() : cur.getId());
            cur.setNextFocusUpId(backBtn.getId());
            boolean isAccountCard = i >= 1 && i <= accounts.size();
            cur.setNextFocusDownId(isAccountCard ? removeBtn.getId() : cur.getId());
        }
        if (initialFocus != null) {
            backBtn.setNextFocusDownId(initialFocus.getId());
        }
        backBtn.setNextFocusLeftId(backBtn.getId());
        backBtn.setNextFocusRightId(backBtn.getId());
        backBtn.setNextFocusUpId(backBtn.getId());
    }

    private void onSelectGuest() {
        if (switching) return;
        // 只有真正处在 Core 的 guest 槽位才算已在游客；未登录的 default 仍需切到 guest
        if (Session.isGuest()) {
            finish();
            return;
        }
        switching = true;
        Toast.makeText(this, "正在切换至游客…", Toast.LENGTH_SHORT).show();
        App.io().execute(() -> {
            boolean ok = Session.switchAccount(Session.GUEST_ACCOUNT_ID);
            runOnUiThread(() -> {
                switching = false;
                if (isFinishing() || isDestroyed()) return;
                if (!ok) {
                    Toast.makeText(this, "切换游客失败，请重试", Toast.LENGTH_SHORT).show();
                    return;
                }
                Toast.makeText(this, "已切换至游客", Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            });
        });
    }

    private void onSelectAccount(Session.SavedAccount target, boolean isActive) {
        if (switching) return;
        if (isActive) {
            finish();
            return;
        }
        switching = true;
        Toast.makeText(this, "正在切换至 " + target.displayName() + "…", Toast.LENGTH_SHORT).show();
        App.io().execute(() -> {
            boolean ok = Session.switchAccount(target.id);
            if (ok) {
                try { Account.profile(); } catch (Exception ignored) { }
                LibrarySync.pull();
            }
            runOnUiThread(() -> {
                switching = false;
                if (isFinishing() || isDestroyed()) return;
                if (!ok) {
                    Toast.makeText(this, "切换账号失败，请重试", Toast.LENGTH_SHORT).show();
                    return;
                }
                Toast.makeText(this, "已切换至 " + target.displayName(), Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            });
        });
    }

    private void confirmRemove(Session.SavedAccount target) {
        TvDialog.confirm(this,
                "移除账号？",
                "将从本机移除「" + target.displayName() + "」的登录凭据，不影响红果云端数据。",
                "移除",
                () -> App.io().execute(() -> {
                    boolean ok = Session.removeAccount(target.id);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(this, ok ? "已移除 " + target.displayName() : "移除失败", Toast.LENGTH_SHORT).show();
                        reloadAccounts();
                    });
                }));
    }
}
