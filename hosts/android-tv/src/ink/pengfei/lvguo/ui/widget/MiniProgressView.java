package ink.pengfei.lvguo.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** 正式播放页底部常驻细进度条：浮点比例绘制，并由 value animator 在每次 tick 间平滑补间。 */
public class MiniProgressView extends View {
    private final Paint track = new Paint();
    private final Paint fill = new Paint();
    private float fraction;
    private ValueAnimator animator;

    public MiniProgressView(Context c) {
        super(c);
        track.setColor(0x33FFFFFF);
        fill.setColor(0xCC22C55E);
        setFocusable(false);
        setClickable(false);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    private static float clamp(float f) {
        return Math.max(0f, Math.min(1f, f));
    }

    public void snapToFraction(float value) {
        cancelAnimation();
        fraction = clamp(value);
        invalidate();
    }

    /** 从当前显示比例线性过渡到目标比例；目标相近时忽略，避免重复动画。 */
    public void animateToFraction(float target, long durationMs) {
        target = clamp(target);
        if (animator != null && animator.isRunning()) animator.cancel();
        if (Math.abs(target - fraction) < 0.00005f) return;
        animator = ValueAnimator.ofFloat(fraction, target);
        animator.setDuration(Math.max(1L, durationMs));
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            fraction = clamp((float) a.getAnimatedValue());
            invalidate();
        });
        animator.start();
    }

    public void cancelAnimation() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override protected void onDetachedFromWindow() {
        cancelAnimation();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        c.drawRect(0, 0, w, h, track);
        if (fraction > 0f) c.drawRect(0, 0, w * fraction, h, fill);
    }
}
