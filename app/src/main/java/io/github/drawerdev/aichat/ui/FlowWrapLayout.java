package io.github.drawerdev.aichat.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Lightweight pure-Java ViewGroup that arranges children left-to-right and wraps
 * onto additional rows when horizontal space is exhausted (API 9+).
 */
public class FlowWrapLayout extends ViewGroup {
    private int horizontalGapPx;
    private int verticalGapPx;

    public FlowWrapLayout(Context context, int horizontalGapDp, int verticalGapDp) {
        super(context);
        this.horizontalGapPx = ThemeTokens.dp(context, horizontalGapDp);
        this.verticalGapPx = ThemeTokens.dp(context, verticalGapDp);
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int padL = getPaddingLeft();
        int padR = getPaddingRight();
        int padT = getPaddingTop();
        int padB = getPaddingBottom();

        int availWidth = (widthMode == MeasureSpec.UNSPECIFIED)
                ? Integer.MAX_VALUE
                : Math.max(0, widthSize - padL - padR);

        int childWSpec = availWidth == Integer.MAX_VALUE
                ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                : MeasureSpec.makeMeasureSpec(availWidth, MeasureSpec.AT_MOST);
        int childHSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);

        int lineW = 0;
        int lineH = 0;
        int maxLineW = 0;
        int totalH = 0;
        boolean hasLineItem = false;
        boolean hasAnyItem = false;

        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            child.measure(childWSpec, childHSpec);
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();

            if (hasLineItem && lineW + horizontalGapPx + cw > availWidth) {
                maxLineW = Math.max(maxLineW, lineW);
                totalH += lineH + verticalGapPx;
                lineW = cw;
                lineH = ch;
            } else {
                if (hasLineItem) {
                    lineW += horizontalGapPx;
                }
                lineW += cw;
                lineH = Math.max(lineH, ch);
                hasLineItem = true;
            }
            hasAnyItem = true;
        }

        if (hasAnyItem) {
            maxLineW = Math.max(maxLineW, lineW);
            totalH += lineH;
        }

        int measuredW = resolveSize(padL + maxLineW + padR, widthMeasureSpec);
        int measuredH = resolveSize(padT + totalH + padB, heightMeasureSpec);
        setMeasuredDimension(measuredW, measuredH);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int padL = getPaddingLeft();
        int padT = getPaddingTop();
        int maxRight = (r - l) - getPaddingRight();

        int x = padL;
        int y = padT;
        int lineH = 0;
        boolean hasLineItem = false;

        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();

            if (hasLineItem && x + cw > maxRight) {
                x = padL;
                y += lineH + verticalGapPx;
                lineH = 0;
            }

            child.layout(x, y, x + cw, y + ch);
            x += cw + horizontalGapPx;
            lineH = Math.max(lineH, ch);
            hasLineItem = true;
        }
    }
}
