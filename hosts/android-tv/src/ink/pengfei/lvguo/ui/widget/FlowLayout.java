package ink.pengfei.lvguo.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * TV 焦点友好的自动换行容器：按可用宽度从左到右排列子项，放不下时换到下一行，不限制行数。
 * 子项使用 MarginLayoutParams 控制间距，适合筛选 chip 这类宽度不固定的控件。
 */
public class FlowLayout extends ViewGroup {
    public FlowLayout(Context context) {
        super(context);
        init();
    }

    public FlowLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public FlowLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setFocusable(false);
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int paddingH = getPaddingLeft() + getPaddingRight();
        int paddingV = getPaddingTop() + getPaddingBottom();
        int available = widthMode == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE : Math.max(0, widthSize - paddingH);

        int x = 0;
        int lineHeight = 0;
        int totalHeight = 0;
        int maxLineWidth = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0);
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int cw = child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            int ch = child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            int visualWidth = lp.leftMargin + child.getMeasuredWidth();
            if (x > 0 && x + visualWidth > available) {
                maxLineWidth = Math.max(maxLineWidth, x);
                totalHeight += lineHeight;
                x = 0;
                lineHeight = 0;
            }
            x += cw;
            maxLineWidth = Math.max(maxLineWidth, x - lp.rightMargin);
            lineHeight = Math.max(lineHeight, ch);
        }
        if (x > 0 || maxLineWidth == 0) {
            totalHeight += lineHeight;
        }

        int measuredWidth = widthMode == MeasureSpec.UNSPECIFIED
                ? maxLineWidth + paddingH : widthSize;
        setMeasuredDimension(
                resolveSize(measuredWidth, widthMeasureSpec),
                resolveSize(totalHeight + paddingV, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int available = Math.max(0, right - left - getPaddingLeft() - getPaddingRight());
        int x = 0;
        int y = getPaddingTop();
        int lineHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int cw = child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            int ch = child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            int visualWidth = lp.leftMargin + child.getMeasuredWidth();
            if (x > 0 && x + visualWidth > available) {
                x = 0;
                y += lineHeight;
                lineHeight = 0;
            }
            int childLeft = getPaddingLeft() + x + lp.leftMargin;
            int childTop = y + lp.topMargin;
            child.layout(childLeft, childTop,
                    childLeft + child.getMeasuredWidth(), childTop + child.getMeasuredHeight());
            x += cw;
            lineHeight = Math.max(lineHeight, ch);
        }
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new MarginLayoutParams(getContext(), attrs);
    }

    @Override
    protected LayoutParams generateLayoutParams(LayoutParams p) {
        return p instanceof MarginLayoutParams
                ? new MarginLayoutParams((MarginLayoutParams) p)
                : new MarginLayoutParams(p);
    }

    @Override
    protected boolean checkLayoutParams(LayoutParams p) {
        return p instanceof MarginLayoutParams;
    }
}
