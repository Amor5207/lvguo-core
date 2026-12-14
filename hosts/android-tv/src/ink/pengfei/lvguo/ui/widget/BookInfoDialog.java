package ink.pengfei.lvguo.ui.widget;

import android.app.Dialog;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import ink.pengfei.lvguo.img.ImageLoader;
import ink.pengfei.lvguo.net.Repo;
import ink.pengfei.lvguo.ui.IconView;
import ink.pengfei.lvguo.ui.RootActivity;
import ink.pengfei.lvguo.ui.Ui;

/** 详情页原著卡片弹窗：封面、资料和简介。 */
public final class BookInfoDialog {

    public static Dialog show(RootActivity host, Repo.Book book) {
        if (book == null || book.displayName().isEmpty()) return null;
        Dialog dialog = new Dialog(host);
        LinearLayout panel = Ui.column(host);
        Ui.padding(panel, 28, 24, 28, 22);
        panel.setBackground(Ui.round(host, Ui.SURFACE, 18));

        LinearLayout head = Ui.row(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(host, "原著信息", 22, Ui.TEXT, true), Ui.lp(0, -2, 1));
        TextView close = Ui.action(host, "关闭", IconView.CLOSE, false);
        close.setOnClickListener(v -> dialog.dismiss());
        head.addView(close, Ui.lp(-2, Ui.dp(host, 44)));
        panel.addView(head);

        ScrollView scroll = new FocusScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = Ui.column(host);
        Ui.padding(content, 0, 16, 0, 0);
        scroll.addView(content);
        panel.addView(scroll, Ui.lp(-1, 0, 1));

        LinearLayout top = Ui.row(host);
        top.setGravity(Gravity.TOP);

        FrameLayout coverFrame = new RoundFrame(host, 12);
        coverFrame.setBackground(Ui.round(host, Ui.SURFACE_2, 12));
        ImageView cover = new ImageView(host);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverFrame.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        if (book.cover != null && !book.cover.isEmpty()) {
            ImageLoader.load(book.cover, cover, Ui.dp(host, 150), Ui.dp(host, 200));
        }
        top.addView(coverFrame, Ui.lp(Ui.dp(host, 140), Ui.dp(host, 190)));

        LinearLayout info = Ui.column(host);
        LinearLayout.LayoutParams infoLp = Ui.lp(0, -2, 1f);
        infoLp.leftMargin = Ui.dp(host, 22);
        top.addView(info, infoLp);
        info.addView(Ui.text(host, book.displayName(), 24, Ui.TEXT, true), Ui.lp(-1, -2));

        StringBuilder meta = new StringBuilder();
        if (book.author != null && !book.author.isEmpty()) meta.append(book.author);
        if (book.statusText != null && !book.statusText.isEmpty()) append(meta, book.statusText);
        if (book.chapterCount > 0) append(meta, "共 " + book.chapterCount + " 章");
        if (book.wordCount > 0) append(meta, book.wordCount >= 10000
                ? String.format(java.util.Locale.US, "%.1f 万字", book.wordCount / 10000.0)
                : book.wordCount + " 字");
        if (book.readCount > 0) append(meta, book.readCount >= 10000
                ? String.format(java.util.Locale.US, "%.1f 万阅读", book.readCount / 10000.0)
                : book.readCount + " 阅读");
        if (book.score != null && !book.score.isEmpty()) append(meta, "评分 " + book.score);
        if (meta.length() > 0) {
            TextView sub = Ui.text(host, meta.toString(), 13, Ui.TEXT_3, false);
            LinearLayout.LayoutParams lp = Ui.lp(-1, -2);
            lp.topMargin = Ui.dp(host, 8);
            info.addView(sub, lp);
        }
        if (!book.tags.isEmpty()) {
            StringBuilder tags = new StringBuilder();
            for (int i = 0; i < book.tags.size() && i < 10; i++) {
                if (i > 0) tags.append("  ·  ");
                tags.append(book.tags.get(i));
            }
            TextView tag = Ui.text(host, tags.toString(), 13, Ui.TEXT_3, false);
            LinearLayout.LayoutParams lp = Ui.lp(-1, -2);
            lp.topMargin = Ui.dp(host, 8);
            info.addView(tag, lp);
        }
        content.addView(top);

        if (book.intro != null && !book.intro.isEmpty()) {
            TextView introTitle = Ui.text(host, "简介", 18, Ui.TEXT, true);
            LinearLayout.LayoutParams titleLp = Ui.lp(-1, -2);
            titleLp.topMargin = Ui.dp(host, 22);
            content.addView(introTitle, titleLp);
            TextView intro = Ui.text(host, book.intro, 15, Ui.TEXT_2, false);
            intro.setLineSpacing(Ui.dp(host, 5), 1);
            LinearLayout.LayoutParams introLp = Ui.lp(-1, -2);
            introLp.topMargin = Ui.dp(host, 10);
            content.addView(intro, introLp);
        }

        dialog.setOnKeyListener((d, key, event) -> {
            if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE
                    || key == KeyEvent.KEYCODE_BUTTON_B) {
                if (event.getAction() == KeyEvent.ACTION_UP) dialog.dismiss();
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (key == KeyEvent.KEYCODE_DPAD_DOWN && scroll.canScrollVertically(1)) {
                    scroll.smoothScrollBy(0, Ui.dp(host, 120));
                    return true;
                }
                if (key == KeyEvent.KEYCODE_DPAD_UP && scroll.canScrollVertically(-1)) {
                    scroll.smoothScrollBy(0, -Ui.dp(host, 120));
                    return true;
                }
            }
            return false;
        });
        dialog.setContentView(panel);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.getDecorView().setSystemUiVisibility(
                    host.getWindow().getDecorView().getSystemUiVisibility());
            window.setBackgroundDrawableResource(android.R.color.transparent);
            int width = Math.min(Ui.dp(host, 760),
                    (int) (host.getResources().getDisplayMetrics().widthPixels * .72f));
            int height = Math.min(Ui.dp(host, 720),
                    (int) (host.getResources().getDisplayMetrics().heightPixels * .82f));
            window.setLayout(width, height);
        }
        close.requestFocus();
        return dialog;
    }

    private static void append(StringBuilder sb, String value) {
        if (value == null || value.isEmpty()) return;
        if (sb.length() > 0) sb.append("   ·   ");
        sb.append(value);
    }
}
