package ink.pengfei.lvguo.ui.widget;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.img.ImageLoader;
import ink.pengfei.lvguo.net.Account;
import ink.pengfei.lvguo.net.Repo;
import ink.pengfei.lvguo.net.Session;
import ink.pengfei.lvguo.store.Store;
import ink.pengfei.lvguo.ui.IconView;
import ink.pengfei.lvguo.ui.Ui;

/**
 * 未上线季弹窗：封面 + 简介 + 预约/已预约 + 关闭。
 * 样式沿用启动续播弹窗（ResumePrompt），从详情页季列表的「待上线」季标签打开。
 */
public final class UpcomingSeasonDialog {
    private UpcomingSeasonDialog() {}

    public static Dialog show(Activity host, Repo.Season season) {
        if (host == null || host.isFinishing() || host.isDestroyed()
                || season == null || season.id == null || season.id.isEmpty()) return null;
        final String sid = season.id;
        final boolean hasSeasonTitle = season.title != null && !season.title.trim().isEmpty();
        final String seasonTitle = hasSeasonTitle ? season.title.trim()
                : (season.number > 0 ? "第 " + season.number + " 季" : "待上线剧集");
        final String[] displayTitle = {seasonTitle};

        Dialog d = new Dialog(host);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = Ui.row(host);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        Ui.padding(panel, 24, 24, 28, 24);
        panel.setBackground(Ui.roundStroke(host, Ui.SURFACE, 20, Ui.SEPARATOR, 1));

        RoundFrame coverFrame = new RoundFrame(host, 12);
        coverFrame.setBackground(Ui.round(host, Ui.SKELETON, 12));
        ImageView cover = new ImageView(host);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverFrame.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        panel.addView(coverFrame, Ui.lp(Ui.dp(host, 112), Ui.dp(host, 158)));

        LinearLayout info = Ui.column(host);
        // 顶部一行只有右上角「× 关闭」，和启动续播弹窗保持一致
        LinearLayout top = Ui.row(host);
        top.setGravity(Gravity.END | Gravity.TOP);
        TextView close = Ui.action(host, "关闭", IconView.CLOSE, false);
        Ui.padding(close, 14, 0, 16, 0);
        close.setMinHeight(Ui.dp(host, 34));
        top.addView(close, Ui.lp(-2, Ui.dp(host, 34)));
        info.addView(top, Ui.lp(-1, Ui.dp(host, 46)));

        LinearLayout details = Ui.column(host);
        TextView title = Ui.text(host, seasonTitle, 22, Ui.TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(title, Ui.lp(-1, -2));
        final String baseMeta = season.number > 0 ? "第 " + season.number + " 季" : "";
        TextView meta = Ui.text(host, baseMeta.isEmpty() ? "待上线" : baseMeta + " · 待上线", 15, Ui.TEXT_2, false);
        LinearLayout.LayoutParams ml = Ui.lp(-1, -2);
        ml.topMargin = Ui.dp(host, 8);
        details.addView(meta, ml);
        TextView intro = Ui.text(host, "简介加载中…", 13, Ui.TEXT_3, false);
        intro.setMaxLines(5);
        intro.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams il = Ui.lp(-1, -2);
        il.topMargin = Ui.dp(host, 10);
        details.addView(intro, il);
        info.addView(details, Ui.lp(-1, -2));

        LinearLayout actions = Ui.row(host);
        actions.setGravity(Gravity.END | Gravity.BOTTOM);
        TextView reserveBtn = Ui.action(host, "预约", IconView.STAR, true);
        actions.addView(reserveBtn, Ui.lp(-2, Ui.dp(host, 46)));
        info.addView(actions, Ui.lp(-1, Ui.dp(host, 46)));

        LinearLayout.LayoutParams infoLp = Ui.lp(0, -2, 1);
        infoLp.leftMargin = Ui.dp(host, 22);
        panel.addView(info, infoLp);

        final boolean[] reserved = {false};
        final boolean[] busy = {false};
        final boolean[] touched = {false};
        final String[] dateLabel = {""};
        final Runnable paint = () -> {
            reserveBtn.setText(reserved[0] ? "已预约" : "预约");
            String tail = reserved[0] && !dateLabel[0].isEmpty() ? dateLabel[0] : "待上线";
            meta.setText(baseMeta.isEmpty() ? tail : baseMeta + " · " + tail);
        };
        paint.run();

        reserveBtn.setOnClickListener(v -> {
            if (busy[0]) return;
            if (!Session.loggedIn()) {
                LoginPrompt.showForFeature(host, "登录后可预约上线提醒，开播第一时间在「我的」查看。");
                return;
            }
            touched[0] = true;
            if (reserved[0]) {
                Dialog confirm = TvDialog.confirm(host, "取消预约？", "《" + displayTitle[0] + "》上线后将不再提醒。", "取消预约",
                        () -> applyReservation(host, sid, false, dateLabel, reserved, busy, paint, d, reserveBtn));
                if (confirm != null) {
                    confirm.setOnDismissListener(x -> {
                        if (d.isShowing()) reserveBtn.post(reserveBtn::requestFocus);
                    });
                }
                return;
            }
            applyReservation(host, sid, true, dateLabel, reserved, busy, paint, d, reserveBtn);
        });
        close.setOnClickListener(v -> d.dismiss());

        d.setContentView(panel);
        Ui.popIn(panel);
        Ui.closeOnBack(d);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(host, 600), host.getResources().getDisplayMetrics().widthPixels - Ui.dp(host, 40)), -2);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(.6f);
        }
        reserveBtn.requestFocus();
        ImageLoader.load(Store.bestCover(sid, season.cover), cover, Ui.dp(host, 224), Ui.dp(host, 316));

        // 简介只存在于该季详情里，异步补齐；拿不到就显示占位，不影响预约
        App.io().execute(() -> {
            try {
                Repo.Detail det = Repo.detail(sid);
                String text = det.intro == null ? "" : det.intro.trim().replace("\n", " ");
                String detailTitle = det.title == null ? "" : det.title.trim();
                host.runOnUiThread(() -> {
                    if (!d.isShowing()) return;
                    if (text.isEmpty()) {
                        intro.setText("暂无简介");
                    } else {
                        intro.setTextColor(Ui.TEXT_2);
                        intro.setText(text);
                    }
                    if (!hasSeasonTitle && !detailTitle.isEmpty()) {
                        displayTitle[0] = detailTitle;
                        title.setText(detailTitle);
                    }
                });
                if ((season.cover == null || season.cover.isEmpty()) && det.cover != null && !det.cover.isEmpty()) {
                    host.runOnUiThread(() -> {
                        if (d.isShowing()) ImageLoader.load(Store.bestCover(sid, det.cover), cover, Ui.dp(host, 224), Ui.dp(host, 316));
                    });
                }
            } catch (Exception ignored) {
                host.runOnUiThread(() -> {
                    if (d.isShowing() && "简介加载中…".contentEquals(intro.getText())) intro.setText("暂无简介");
                });
            }
        });

        // 回读是否已预约及上线日期（只查待上线列表）
        if (Session.loggedIn()) {
            App.io().execute(() -> {
                boolean found = false;
                String date = "";
                try {
                    Account.Entry entry = Account.upcomingReservation(sid);
                    if (entry != null) {
                        found = true;
                        date = Account.publishDateLabel(entry);
                    }
                } catch (Exception ignored) {}
                final boolean isReserved = found;
                final String dateText = date;
                host.runOnUiThread(() -> {
                    if (!d.isShowing() || touched[0]) return;
                    reserved[0] = isReserved;
                    dateLabel[0] = isReserved ? dateText : "";
                    paint.run();
                });
            });
        }
        return d;
    }

    private static void applyReservation(Activity host, String sid, boolean add, String[] dateLabel, boolean[] reserved, boolean[] busy,
                                         Runnable paint, Dialog dialog, TextView reserveBtn) {
        busy[0] = true;
        final boolean target = add;
        App.io().execute(() -> {
            String err = null;
            String date = "";
            try {
                Account.setReservation(sid, target);
                if (target) date = Account.upcomingDateLabel(sid);
            } catch (Exception e) {
                err = e.getMessage() == null ? "预约失败" : e.getMessage();
            }
            final String error = err;
            final String dateText = date;
            host.runOnUiThread(() -> {
                busy[0] = false;
                if (host.isFinishing() || host.isDestroyed() || !dialog.isShowing()) return;
                if (error != null) {
                    Toast.makeText(host, error, Toast.LENGTH_LONG).show();
                    reserveBtn.post(reserveBtn::requestFocus);
                    return;
                }
                reserved[0] = target;
                dateLabel[0] = target ? dateText : "";
                paint.run();
                Toast.makeText(host, target ? "已预约" : "已取消预约", Toast.LENGTH_SHORT).show();
                reserveBtn.post(reserveBtn::requestFocus);
            });
        });
    }
}
