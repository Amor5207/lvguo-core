package ink.pengfei.lvguo.ui.page;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import ink.pengfei.lvguo.feed.CategoryFilterState;
import ink.pengfei.lvguo.feed.CategorySettingsStore;
import ink.pengfei.lvguo.ui.Ui;
import ink.pengfei.lvguo.ui.widget.TvDialog;

/** 筛选设置：7 行，普通行中键直接开关，内容行二选一。 */
public final class CategorySettingsDialog {
    private static final String[][] ROWS = {
            {"genre", "体裁"},
            {"orient", "画幅"},
            {"content", "内容"},
            {"sort", "推荐"},
            {"status", "状态"},
            {"gender", "受众"},
            {"days", "时间"}
    };

    private CategorySettingsDialog() {}

    private static final class RowRef {
        final String key;
        final LinearLayout row;
        final TextView label;
        final TextView value;

        RowRef(String key, LinearLayout row, TextView label, TextView value) {
            this.key = key;
            this.row = row;
            this.label = label;
            this.value = value;
        }
    }

    public static Dialog open(Activity host, View anchor, CategoryFilterState state, Runnable onChanged) {
        return open(host, anchor, state, "筛选设置", onChanged);
    }

    public static Dialog open(Activity host, View anchor, CategoryFilterState state,
                              String dialogTitle, Runnable onChanged) {
        final CategoryFilterState current = state == null ? CategorySettingsStore.load() : state;
        Dialog dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = Ui.column(host);
        Ui.padding(panel, 24, 22, 24, 18);
        panel.setBackground(Ui.roundStroke(host, Ui.SURFACE, 18, Ui.SEPARATOR, 1));
        panel.addView(Ui.text(host, dialogTitle == null || dialogTitle.isEmpty() ? "筛选设置" : dialogTitle, 21, Ui.TEXT, true), Ui.lp(-1, -2));
        TextView hint = Ui.text(host, "显示或隐藏筛选项，切换剧集内容的划分类型", 13, Ui.TEXT_3, false);
        LinearLayout.LayoutParams hlp = Ui.lp(-1, -2);
        hlp.topMargin = Ui.dp(host, 6);
        panel.addView(hint, hlp);

        final List<RowRef> refs = new ArrayList<>();
        final Runnable paintAll = () -> {
            for (RowRef ref : refs) {
                boolean focused = ref.row.hasFocus();
                boolean on = "content".equals(ref.key)
                        ? true : current.isEnabled(ref.key);
                String valueText = "content".equals(ref.key)
                        ? current.contentModeLabel()
                        : (on ? "开启" : "关闭");
                ref.value.setText(valueText);
                ref.row.setBackground(focused ? Ui.round(host, Ui.FOCUS_FILL, 12) : null);
                int labelColor = focused ? Ui.ON_FOCUS : Ui.TEXT;
                int valueColor = focused ? Ui.ON_FOCUS : (on ? Ui.ACCENT_TEXT : Ui.TEXT_3);
                ref.label.setTextColor(labelColor);
                ref.value.setTextColor(valueColor);
                ref.label.setTypeface(null, focused ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                ref.value.setTypeface(null, focused || on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
        };

        for (String[] item : ROWS) {
            final String key = item[0], title = item[1];
            LinearLayout row = Ui.row(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            Ui.padding(row, 18, 0, 14, 0);
            if (android.os.Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);
            TextView label = Ui.text(host, title, 17, Ui.TEXT, false);
            row.addView(label, Ui.lp(0, -2, 1));
            TextView value = Ui.text(host, "", 15, Ui.TEXT_3, false);
            value.setSingleLine(true);
            row.addView(value, Ui.lp(-2, -2));
            final RowRef ref = new RowRef(key, row, label, value);
            refs.add(ref);
            row.setOnFocusChangeListener((v, focused) -> {
                if (!focused) v.setFocusableInTouchMode(false);
                paintAll.run();
            });
            row.setOnClickListener(v -> {
                if ("content".equals(key)) {
                    String[] choices = {"精选题材", "精细主题/设定/背景"};
                    int selected = current.getContentMode() == CategoryFilterState.ContentMode.DETAILED ? 1 : 0;
                    TvDialog.choose(host, "内容", null, choices, selected, row, i -> {
                        current.setContentMode(i == 1
                                ? CategoryFilterState.ContentMode.DETAILED
                                : CategoryFilterState.ContentMode.CURATED);
                        CategorySettingsStore.save(current);
                        paintAll.run();
                        if (onChanged != null) onChanged.run();
                    });
                    return;
                }
                current.setEnabled(key, !current.isEnabled(key));
                CategorySettingsStore.save(current);
                paintAll.run();
                if (onChanged != null) onChanged.run();
            });
            LinearLayout.LayoutParams lp = Ui.lp(-1, Ui.dp(host, 50));
            lp.topMargin = Ui.dp(host, 6);
            panel.addView(row, lp);
        }

        paintAll.run();
        dialog.setContentView(panel);
        Ui.popIn(panel);
        dialog.setCanceledOnTouchOutside(true);
        Ui.closeOnBack(dialog);
        dialog.setOnDismissListener(x -> {
            if (anchor != null) anchor.post(anchor::requestFocus);
        });
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(host, 520),
                    host.getResources().getDisplayMetrics().widthPixels - Ui.dp(host, 40)), -2);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(.55f);
        }
        if (!refs.isEmpty()) {
            LinearLayout first = refs.get(0).row;
            first.setFocusableInTouchMode(true);
            first.requestFocus();
            first.post(first::requestFocus);
        }
        return dialog;
    }
}
