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
    public static final String[] DENSITY_LABELS = {"少", "正常", "多", "不限"};
    public static final float[] AREAS = {0.25f, 0.50f, 0.75f, 1.0f};
    public static final String[] AREA_LABELS = {"1/4 屏", "半屏", "3/4 屏", "全屏"};
    private static final int[] DENSITY_CAPS = {12, 32, 64, 180};
    private static final long[] DENSITY_COOLDOWN_MS = {520L, 170L, 65L, 0L};

    private static final class Segment {
        final String text;
        final Drawable emoji;
        final float width;
        Segment(String text, Drawable emoji, float width) {
            this.text = text;
            this.emoji = emoji;
            this.width = width;
        }
    }

    private static final class Item {
        final List<Segment> segments = new ArrayList<>();
        float x, width, textWidth, iconSize, speedFactor = 1f; int lane; boolean mine; long likes; String likesText;
    }

    private final List<Item> items = new ArrayList<>();
    private final List<Item> pending = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable likeIcon;
    private long lastFrame, lastSpawnMs;
    private int laneCursor;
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
    public static int densityIndex() { return clamp(App.prefs().getInt("dm_density", 1), DENSITY_LABELS.length); }
    public static int areaIndex() { return clamp(App.prefs().getInt("dm_area", 1), AREAS.length); }
    private static int clamp(int v, int n) { return Math.max(0, Math.min(n - 1, v)); }

    public void applySettings() {
        float px = Ui.dp(getContext(), SIZES[sizeIndex()]);
        fill.setTextSize(px); stroke.setTextSize(px);
        stroke.setStrokeWidth(Math.max(2f, px / 9f));
        fill.setFakeBoldText(true);
        setAlpha(ALPHAS[alphaIndex()] / 100f);
        setVisibility(enabled() ? VISIBLE : GONE);
        if (!enabled()) clear();
        else if (getHeight() > 0) {
            int maxLanes = lanes();
            for (Iterator<Item> i = items.iterator(); i.hasNext(); ) {
                if (i.next().lane >= maxLanes) i.remove();
            }
            laneCursor = laneCursor % maxLanes;
        }
        invalidate();
    }

    // ------------------------------------------------------------ 控制

    public void clear() { items.clear(); pending.clear(); invalidate(); }
    public void setPaused(boolean value) { paused = value; lastFrame = 0; if (!paused) postInvalidateOnAnimation(); }
    public int active() { return items.size(); }

    private float lineHeight() { return fill.getTextSize() * 1.55f; }
    private int lanes() {
        float usable = Math.max(0f, getHeight() - Ui.dp(getContext(), 28));
        return Math.max(1, (int) (usable * AREAS[areaIndex()] / lineHeight()));
    }

    /** 发一条弹幕。支持站内表情并尽量避免与同轨道弹幕重叠；轨道占满时进入等待队列。 */
    public boolean add(String text, long likes, boolean mine) {
        if (!enabled() || getWidth() <= 0 || text == null) return false;
        String clean = text.replaceAll("[\\r\\n]+", " ").trim();
        if (clean.isEmpty()) return false;

        Item it = new Item();
        it.likes = Math.max(0, likes);
        it.mine = mine;

        int emojiSize = Math.round(fill.getTextSize() * 1.15f);
        float emojiPad = Ui.dp(getContext(), 2);
        java.util.regex.Matcher m = CommentEmoji.TOKEN.matcher(clean);
        int cursor = 0;
        int charBudget = 36;
        float totalW = 0f;
        while (m.find() && charBudget > 0) {
            if (m.start() > cursor) {
                String part = clean.substring(cursor, m.start()).replaceAll("\\s+", " ");
                if (!part.isEmpty()) {
                    if (part.length() > charBudget) {
                        part = part.substring(0, Math.max(1, charBudget - 1)) + "…";
                        charBudget = 0;
                    } else {
                        charBudget -= part.length();
                    }
                    float w = fill.measureText(part);
                    it.segments.add(new Segment(part, null, w));
                    totalW += w;
                }
            }
            if (charBudget <= 0) {
                cursor = clean.length();
                break;
            }
            String token = m.group();
            Drawable emo = CommentEmoji.drawable(getContext(), token, emojiSize);
            if (emo != null) {
                float w = emojiSize + emojiPad * 2;
                it.segments.add(new Segment(null, emo, w));
                totalW += w;
                charBudget = Math.max(0, charBudget - 2);
            } else {
                String fallback = token.length() > charBudget ? token.substring(0, Math.max(1, charBudget - 1)) + "…" : token;
                float w = fill.measureText(fallback);
                it.segments.add(new Segment(fallback, null, w));
                totalW += w;
                charBudget = Math.max(0, charBudget - fallback.length());
            }
            cursor = m.end();
        }
        if (cursor < clean.length() && charBudget > 0) {
            String tail = clean.substring(cursor).replaceAll("\\s+", " ");
            if (!tail.isEmpty()) {
                if (tail.length() > charBudget) tail = tail.substring(0, Math.max(1, charBudget - 1)) + "…";
                float w = fill.measureText(tail);
                it.segments.add(new Segment(tail, null, w));
                totalW += w;
            }
        }
        if (it.segments.isEmpty() || totalW <= 0f) return false;

        it.textWidth = totalW;
        it.likesText = it.likes > 0 ? formatLikes(it.likes) : "";
        it.iconSize = it.likes > 0 ? fill.getTextSize() * 0.9f : 0;
        float extra = it.likes > 0 ? Ui.dp(getContext(), 4) + it.iconSize + (it.likesText.isEmpty() ? 0 : Ui.dp(getContext(), 2) + fill.measureText(it.likesText)) : 0;
        it.width = it.textWidth + extra;
        float widthFactor = Math.min(0.10f, it.width / Math.max(600f, getWidth()) * 0.22f);
        float microVar = ((clean.hashCode() & 7) - 3) * 0.014f;
        it.speedFactor = Math.max(0.90f, Math.min(1.12f, 0.96f + widthFactor + microVar));

        int di = densityIndex();
        int cap = DENSITY_CAPS[di];
        if (!mine && items.size() >= cap) {
            if (pending.size() < cap) pending.add(it);
            return false;
        }
        long now = android.os.SystemClock.uptimeMillis();
        long cooldown = DENSITY_COOLDOWN_MS[di];
        if (!mine && cooldown > 0 && lastSpawnMs > 0 && now - lastSpawnMs < cooldown) {
            if (pending.size() < cap) pending.add(it);
            postInvalidateOnAnimation();
            return false;
        }

        if (place(it, di, mine)) {
            lastSpawnMs = now;
            postInvalidateOnAnimation();
            return true;
        }
        if (pending.size() < cap) pending.add(it);
        return false;
    }

    private static String formatLikes(long n) {
        if (n >= 10000) return String.format(Locale.US, "%.1fw", n / 10000.0);
        return String.valueOf(n);
    }

    /** 把一条弹幕尽量均衡错落放到空闲度最高的轨道；不限模式下允许适度叠轨。 */
    private boolean place(Item it, int di, boolean force) {
        int lanes = lanes(), w0 = getWidth();
        if (lanes <= 0 || w0 <= 0) return false;
        int cap = DENSITY_CAPS[di];
        if (!force && items.size() >= cap) return false;

        float[] tail = new float[lanes];
        for (Item cur : items) if (cur.lane < lanes) tail[cur.lane] = Math.max(tail[cur.lane], cur.x + cur.width);
        float gap = Ui.dp(getContext(), di == 0 ? 52 : di == 1 ? 28 : di == 2 ? 18 : 10);

        // 优先挑选右侧最空闲、且不堆在顶部的轨道，避免全部挤在第 0 轨
        int chosen = -1;
        float bestTail = Float.MAX_VALUE;
        for (int offset = 0; offset < lanes; offset++) {
            int lane = (laneCursor + offset) % lanes;
            if (tail[lane] + gap < w0 && tail[lane] < bestTail) {
                bestTail = tail[lane];
                chosen = lane;
                if (bestTail <= 0f) break;
            }
        }
        float stagger = 0f;
        if (chosen < 0) {
            if (!force && di != 3) return false;
            chosen = laneCursor % lanes;
            bestTail = tail[chosen];
            for (int offset = 1; offset < lanes; offset++) {
                int lane = (laneCursor + offset) % lanes;
                if (tail[lane] < bestTail) { bestTail = tail[lane]; chosen = lane; }
            }
        } else if (tail[chosen] > w0 * 0.55f) {
            stagger = Ui.dp(getContext(), ((items.size() + chosen) % 4) * 14);
        }

        boolean wasEmpty = items.isEmpty();
        it.lane = chosen;
        it.x = w0 + stagger;
        items.add(it);
        laneCursor = (chosen + 1) % lanes;
        if (wasEmpty) lastFrame = 0;
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (items.isEmpty() && pending.isEmpty()) { lastFrame = 0; return; }
        long now = android.os.SystemClock.uptimeMillis();
        float dt = lastFrame == 0 || paused ? 0 : Math.min(64, now - lastFrame);
        lastFrame = now;
        // 一条弹幕约 9 秒横穿屏幕（标准速度），每条带微调流速保持自然感
        float pxPerMs = (getWidth() + Ui.dp(getContext(), 200)) / 9000f * SPEEDS[speedIndex()];
        float line = lineHeight(), top = Ui.dp(getContext(), 28);
        Paint.FontMetrics fm = fill.getFontMetrics();
        float emojiPad = Ui.dp(getContext(), 2);
        for (Iterator<Item> i = items.iterator(); i.hasNext(); ) {
            Item it = i.next();
            it.x -= dt * pxPerMs * it.speedFactor;
            if (it.x + it.width < 0) { i.remove(); continue; }
            float y = top + it.lane * line + (line - (fm.descent - fm.ascent)) / 2 - fm.ascent;
            fill.setColor(it.mine ? 0xFF7CF29C : 0xFFFFFFFF);
            float cursorX = it.x;
            for (Segment seg : it.segments) {
                if (seg.emoji != null) {
                    int size = seg.emoji.getBounds().width();
                    int et = Math.round(y + (fm.ascent + fm.descent - size) / 2f);
                    int el = Math.round(cursorX + emojiPad);
                    seg.emoji.setBounds(el, et, el + size, et + size);
                    seg.emoji.draw(canvas);
                } else if (seg.text != null) {
                    canvas.drawText(seg.text, cursorX, y, stroke);
                    canvas.drawText(seg.text, cursorX, y, fill);
                }
                cursorX += seg.width;
            }
            if (it.likes > 0) drawLikes(canvas, it, y);
        }
        // 按密度间隔从等待队列平稳释放，避免突发性排成一竖墙
        if (!pending.isEmpty() && !paused) {
            int di = densityIndex();
            long cooldown = DENSITY_COOLDOWN_MS[di];
            if (cooldown == 0 || lastSpawnMs == 0 || now - lastSpawnMs >= cooldown) {
                int budget = di == 3 ? 6 : 1;
                int drained = 0;
                for (Iterator<Item> pi = pending.iterator(); pi.hasNext() && drained < budget; ) {
                    Item it = pi.next();
                    if (place(it, di, it.mine)) {
                        pi.remove();
                        lastSpawnMs = now;
                        drained++;
                    } else {
                        break;
                    }
                }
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
            float tx = r + Ui.dp(getContext(), 2);
            canvas.drawText(it.likesText, tx, baselineY, stroke);
            canvas.drawText(it.likesText, tx, baselineY, fill);
        }
    }
}
