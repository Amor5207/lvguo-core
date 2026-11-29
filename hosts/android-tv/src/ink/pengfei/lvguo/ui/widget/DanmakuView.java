package ink.pengfei.lvguo.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

import ink.pengfei.lvguo.App;
import ink.pengfei.lvguo.R;
import ink.pengfei.lvguo.ui.Ui;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * 弹幕层：多轨道从右向左滚动，只占画面上半部分，不挡字幕和控制条。
 * 文字带深色描边，亮画面上也清晰。暂停时停住，继续播放后接着走。
 */
public class DanmakuView extends View {
    public static final float[] SPEEDS = {0.7f, 1f, 1.4f};
    public static final String[] SPEED_LABELS = {"慢", "标准", "快"};
    public static final int[] SIZES = {18, 22, 28};
    public static final String[] SIZE_LABELS = {"小", "中", "大"};
    public static final int[] ALPHAS = {25, 50, 75, 100};

    private static final class Item {
        String text; float x, width, textWidth, iconSize; int lane; boolean mine; long likes; String likesText;
    }

    private final List<Item> items = new ArrayList<>();
    private final List<Item> pending = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable likeIcon;
    private long lastFrame;
    private boolean paused;

    public DanmakuView(Context c) {
        super(c);
        setWillNotDraw(false);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(0xCC000000);
        fill.setColor(0xFFFFFFFF);
        likeIcon = c.getDrawable(R.drawable.ic_dm_like);
        applySettings();
    }

    // ------------------------------------------------------------ 设置（持久化）

    public static boolean enabled() { return App.prefs().getBoolean("dm_on", true); }
    public static int speedIndex() { return clamp(App.prefs().getInt("dm_speed", 1), SPEEDS.length); }
    public static int sizeIndex() { return clamp(App.prefs().getInt("dm_size", 1), SIZES.length); }
    public static int alphaIndex() { return clamp(App.prefs().getInt("dm_alpha", 2), ALPHAS.length); }
    private static int clamp(int v, int n) { return Math.max(0, Math.min(n - 1, v)); }

    public void applySettings() {
        float px = Ui.dp(getContext(), SIZES[sizeIndex()]);
        fill.setTextSize(px); stroke.setTextSize(px);
        stroke.setStrokeWidth(Math.max(2f, px / 9f));
        fill.setFakeBoldText(true);
        setAlpha(ALPHAS[alphaIndex()] / 100f);
        setVisibility(enabled() ? VISIBLE : GONE);
        if (!enabled()) clear();
        invalidate();
    }

    // ------------------------------------------------------------ 控制

    public void clear() { items.clear(); pending.clear(); invalidate(); }
    public void setPaused(boolean value) { paused = value; lastFrame = 0; if (!paused) postInvalidateOnAnimation(); }
    public int active() { return items.size(); }

    private float lineHeight() { return fill.getTextSize() * 1.55f; }
    private int lanes() { return Math.max(1, (int) (getHeight() * 0.42f / lineHeight())); }

    /** 发一条弹幕。轨道暂时占满时进入等待队列，等有轨道空出后再显示。 */
    public boolean add(String text, long likes, boolean mine) {
        if (!enabled() || getWidth() <= 0 || text == null) return false;
        String t = text.replaceAll("\\[[^\\]]{1,6}\\]", "").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return false;
        if (t.length() > 36) t = t.substring(0, 35) + "…";

        Item it = new Item();
        it.text = t; it.likes = Math.max(0, likes); it.mine = mine;
        it.textWidth = fill.measureText(t);
        it.likesText = it.likes > 0 ? formatLikes(it.likes) : "";
        it.iconSize = it.likes > 0 ? fill.getTextSize() * 0.9f : 0;
        float extra = it.likes > 0 ? Ui.dp(getContext(), 4) + it.iconSize + (it.likesText.isEmpty() ? 0 : Ui.dp(getContext(), 2) + fill.measureText(it.likesText)) : 0;
        it.width = it.textWidth + extra;

        if (place(it)) {
            postInvalidateOnAnimation();
            return true;
        }
        if (pending.size() < 300) pending.add(it);
        return false;
    }

    private static String formatLikes(long n) {
        if (n >= 10000) return String.format(Locale.US, "%.1fw", n / 10000.0);
        return String.valueOf(n);
    }

    /** 把一条弹幕放到可用轨道；没有空位返回 false。 */
    private boolean place(Item it) {
        int lanes = lanes(), w0 = getWidth();
        if (lanes <= 0 || w0 <= 0) return false;
        float[] tail = new float[lanes];
        for (Item cur : items) if (cur.lane < lanes) tail[cur.lane] = Math.max(tail[cur.lane], cur.x + cur.width);
        float gap = Ui.dp(getContext(), 24);
        for (int lane = 0; lane < lanes; lane++) {
            if (tail[lane] + gap < w0) {
                it.lane = lane;
                it.x = w0;
                items.add(it);
                lastFrame = 0;
                return true;
            }
        }
        return false;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (items.isEmpty() && pending.isEmpty()) { lastFrame = 0; return; }
        long now = android.os.SystemClock.uptimeMillis();
        float dt = lastFrame == 0 || paused ? 0 : Math.min(64, now - lastFrame);
        lastFrame = now;
        // 一条弹幕约 9 秒横穿屏幕（标准速度）
        float pxPerMs = (getWidth() + Ui.dp(getContext(), 200)) / 9000f * SPEEDS[speedIndex()];
        float line = lineHeight(), top = Ui.dp(getContext(), 28);
        Paint.FontMetrics fm = fill.getFontMetrics();
        for (Iterator<Item> i = items.iterator(); i.hasNext(); ) {
            Item it = i.next();
            it.x -= dt * pxPerMs;
            if (it.x + it.width < 0) { i.remove(); continue; }
            float y = top + it.lane * line + (line - (fm.descent - fm.ascent)) / 2 - fm.ascent;
            canvas.drawText(it.text, it.x, y, stroke);
            fill.setColor(it.mine ? 0xFF7CF29C : 0xFFFFFFFF);
            canvas.drawText(it.text, it.x, y, fill);
            if (it.likes > 0) drawLikes(canvas, it, y);
        }
        // 有轨道空出时，把等待队列里的弹幕补上
        if (!pending.isEmpty()) {
            for (Iterator<Item> pi = pending.iterator(); pi.hasNext(); ) {
                Item it = pi.next();
                if (place(it)) pi.remove(); else break;
            }
        }
        if (!items.isEmpty() && !paused) postInvalidateOnAnimation();
    }

    private void drawLikes(Canvas canvas, Item it, float baselineY) {
        if (likeIcon == null || it.iconSize <= 0) return;
        float x = it.x + it.textWidth + Ui.dp(getContext(), 4);
        float top = baselineY - fill.getTextSize() * 0.92f;
        int l = (int) x, t = (int) top, r = (int) (x + it.iconSize), b = (int) (top + it.iconSize);
        likeIcon.setBounds(l, t, r, b);
        likeIcon.setTint(it.mine ? 0xFF7CF29C : 0xFFFFFFFF);
        likeIcon.draw(canvas);
        if (!it.likesText.isEmpty()) {
            canvas.drawText(it.likesText, r + Ui.dp(getContext(), 2), baselineY, fill);
        }
    }
}
