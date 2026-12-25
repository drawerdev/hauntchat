package io.github.drawerdev.aichat.ui;

import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;

/**
 * Lightweight left-edge drawer container. The drawer is moved by its real position
 * (offsetLeftAndRight), so a swipe can follow the finger or take over a running animation.
 * Drawer width is 82% of viewport width, capped at 320dp.
 */
public class SlidePanelContainer extends FrameLayout {
    public interface DrawerListener {
        void onDrawerStateChanged(boolean isOpen);

        /** A swipe started to pull the closed drawer into view. */
        void onDrawerDragStart();
    }

    private static final float FLING_DP_PER_SECOND = 400f;

    private final FrameLayout mainSlot;
    private final View scrimView;
    private final FrameLayout drawerSlot;

    private final Interpolator slideInterpolator = new DecelerateInterpolator();
    private final Interpolator fadeInterpolator = new AccelerateDecelerateInterpolator();
    private final int touchSlop;
    private final float flingVelocity;

    private int drawerWidthPx;
    private boolean drawerOpen = false;
    private DrawerListener listener;

    private int scrimBaseColor = ThemeTokens.DARK.scrim;
    private int visiblePx = 0;
    private float scrimFraction = 0f;

    private boolean settling;
    private int settleFrom;
    private int settleTo;
    private float fadeFrom;
    private boolean fadeFollowsDrawer;
    private long settleStart;
    private long settleDuration;

    private boolean swipeCandidate;
    private boolean dragging;
    private int activePointerId;
    private float downX;
    private float downY;
    private float dragStartX;
    private int dragStartVisible;
    private VelocityTracker velocityTracker;

    private final Runnable hideIfClosed = new Runnable() {
        @Override
        public void run() {
            if (!drawerOpen && !settling && !dragging) {
                drawerSlot.setVisibility(View.GONE);
                scrimView.setVisibility(View.GONE);
            }
        }
    };

    public SlidePanelContainer(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        flingVelocity = FLING_DP_PER_SECOND * context.getResources().getDisplayMetrics().density;

        mainSlot = new FrameLayout(context);
        mainSlot.setLayoutParams(new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        addView(mainSlot);

        scrimView = new View(context);
        scrimView.setBackgroundColor(scrimBaseColor);
        scrimView.setLayoutParams(new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        scrimView.setVisibility(View.GONE);
        scrimView.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                closeDrawer();
            }
        });
        addView(scrimView);

        drawerWidthPx = computeDrawerWidth(context, getResources().getDisplayMetrics().widthPixels);
        drawerSlot = new FrameLayout(context);
        LayoutParams drawerLp = new LayoutParams(
                drawerWidthPx,
                ViewGroup.LayoutParams.MATCH_PARENT);
        drawerLp.gravity = Gravity.LEFT;
        drawerSlot.setLayoutParams(drawerLp);
        drawerSlot.setVisibility(View.GONE);
        drawerSlot.setClickable(true);
        addView(drawerSlot);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && w != oldw) {
            int newWidth = computeDrawerWidth(getContext(), w);
            if (newWidth != drawerWidthPx) {
                drawerWidthPx = newWidth;
                if (settling) {
                    settleTo = drawerOpen ? newWidth : 0;
                } else if (!dragging) {
                    visiblePx = drawerOpen ? newWidth : 0;
                }
                ViewGroup.LayoutParams lp = drawerSlot.getLayoutParams();
                if (lp != null) {
                    lp.width = drawerWidthPx;
                    drawerSlot.setLayoutParams(lp);
                }
            }
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Layout puts the drawer back at the left edge; restore where it really is.
        placeDrawer();
    }

    private static int computeDrawerWidth(Context context, int totalWidthPx) {
        int pctWidth = (int) (totalWidthPx * 0.82f);
        int maxPx = ThemeTokens.dp(context, 320);
        int w = Math.min(pctWidth, maxPx);
        return Math.max(ThemeTokens.dp(context, 220), w);
    }

    public void setDrawerListener(DrawerListener listener) {
        this.listener = listener;
    }

    public void setScrimColor(int color) {
        scrimBaseColor = color;
        if (settling || dragging || drawerOpen) {
            setScrimFraction(scrimFraction);
        }
    }

    public void setMainView(View view) {
        mainSlot.removeAllViews();
        if (view != null) {
            mainSlot.addView(view, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    public void setDrawerView(View view) {
        drawerSlot.removeAllViews();
        if (view != null) {
            drawerSlot.addView(view, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    public boolean isDrawerOpen() {
        return drawerOpen;
    }

    public void toggleDrawer() {
        if (drawerOpen) {
            closeDrawer();
        } else {
            openDrawer();
        }
    }

    public void openDrawer() {
        if (drawerOpen) {
            return;
        }
        drawerOpen = true;
        startSettle(drawerWidthPx, DrawerDrag.FULL_DURATION_MS, false);
        if (listener != null) {
            listener.onDrawerStateChanged(true);
        }
    }

    public void closeDrawer() {
        if (!drawerOpen) {
            return;
        }
        drawerOpen = false;
        startSettle(0, DrawerDrag.FULL_DURATION_MS, false);
        if (listener != null) {
            listener.onDrawerStateChanged(false);
        }
    }

    private void showPanels() {
        removeCallbacks(hideIfClosed);
        setScrimFraction(scrimFraction);
        scrimView.setVisibility(View.VISIBLE);
        drawerSlot.setVisibility(View.VISIBLE);
        placeDrawer();
    }

    private void placeDrawer() {
        drawerSlot.offsetLeftAndRight(visiblePx - drawerWidthPx - drawerSlot.getLeft());
        invalidate();
    }

    private void setScrimFraction(float fraction) {
        scrimFraction = fraction;
        scrimView.setBackgroundColor(DrawerDrag.scrimColor(scrimBaseColor, fraction));
    }

    /** Moves from wherever the drawer is now. Any swipe in progress is over. */
    private void startSettle(int target, long duration, boolean followDrawer) {
        dragging = false;
        swipeCandidate = false;
        settling = true;
        settleFrom = visiblePx;
        settleTo = target;
        fadeFrom = scrimFraction;
        fadeFollowsDrawer = followDrawer;
        settleStart = SystemClock.uptimeMillis();
        settleDuration = duration;
        showPanels();
    }

    @Override
    public void computeScroll() {
        super.computeScroll();
        if (!settling) {
            return;
        }
        float t = Math.min(1f, (SystemClock.uptimeMillis() - settleStart) / (float) settleDuration);
        visiblePx = settleFrom + Math.round((settleTo - settleFrom) * slideInterpolator.getInterpolation(t));
        if (fadeFollowsDrawer) {
            setScrimFraction(visiblePx / (float) drawerWidthPx);
        } else {
            float fadeTo = settleTo > 0 ? 1f : 0f;
            setScrimFraction(fadeFrom + (fadeTo - fadeFrom) * fadeInterpolator.getInterpolation(t));
        }
        placeDrawer();
        if (t < 1f) {
            postInvalidate();
        } else {
            settling = false;
            if (settleTo == 0) {
                post(hideIfClosed);
            }
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            recycleVelocityTracker();
            velocityTracker = VelocityTracker.obtain();
        }
        if (velocityTracker != null) {
            velocityTracker.addMovement(ev);
        }
        boolean handled = super.dispatchTouchEvent(ev);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            recycleVelocityTracker();
        }
        return handled;
    }

    @Override
    protected void onDetachedFromWindow() {
        recycleVelocityTracker();
        super.onDetachedFromWindow();
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (dragging) {
                    settleToState();
                }
                activePointerId = ev.getPointerId(0);
                downX = ev.getX();
                downY = ev.getY();
                swipeCandidate = !isOverSidewaysControl(downX, downY);
                return false;

            case MotionEvent.ACTION_POINTER_DOWN:
                swipeCandidate = false;
                break;

            case MotionEvent.ACTION_MOVE:
                tryStartDrag(ev);
                break;

            default:
                break;
        }
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Nothing underneath wanted this finger: keep it so that its moves arrive here.
                return swipeCandidate || super.onTouchEvent(ev);

            case MotionEvent.ACTION_POINTER_DOWN:
                swipeCandidate = false;
                break;

            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    follow(ev);
                } else {
                    tryStartDrag(ev);
                }
                break;

            case MotionEvent.ACTION_POINTER_UP:
                if (dragging && ev.getPointerId(ev.getActionIndex()) == activePointerId) {
                    release();
                }
                break;

            case MotionEvent.ACTION_UP:
                if (dragging) {
                    follow(ev);
                    release();
                }
                break;

            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    settleToState();
                }
                break;

            default:
                break;
        }
        return true;
    }

    private void tryStartDrag(MotionEvent ev) {
        if (!swipeCandidate || dragging) {
            return;
        }
        int index = ev.findPointerIndex(activePointerId);
        if (index < 0) {
            return;
        }
        float dx = ev.getX(index) - downX;
        float dy = ev.getY(index) - downY;
        if (DrawerDrag.isVertical(dx, dy, touchSlop)) {
            swipeCandidate = false;
            return;
        }
        if (!DrawerDrag.shouldStart(dx, dy, touchSlop)) {
            return;
        }
        dragging = true;
        settling = false;
        // Count from where the swipe was recognised, not from this event: slow phones report the
        // finger so rarely that it may already be far along.
        dragStartX = downX + (dx > 0 ? 2 * touchSlop : -2 * touchSlop);
        dragStartVisible = visiblePx;
        showPanels();
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (!drawerOpen && listener != null) {
            listener.onDrawerDragStart();
        }
        follow(ev);
    }

    private void follow(MotionEvent ev) {
        int index = ev.findPointerIndex(activePointerId);
        if (index < 0) {
            return;
        }
        int moved = Math.round(ev.getX(index) - dragStartX);
        visiblePx = DrawerDrag.clampVisible(dragStartVisible + moved, drawerWidthPx);
        setScrimFraction(visiblePx / (float) drawerWidthPx);
        placeDrawer();
    }

    private void release() {
        float velocityX = 0f;
        if (velocityTracker != null) {
            velocityTracker.computeCurrentVelocity(1000);
            velocityX = velocityTracker.getXVelocity(activePointerId);
        }
        boolean open = DrawerDrag.settlesOpen(visiblePx, drawerWidthPx, velocityX, flingVelocity);
        boolean changed = open != drawerOpen;
        drawerOpen = open;
        settleToState();
        if (changed && listener != null) {
            listener.onDrawerStateChanged(open);
        }
    }

    /**
     * Moves to the open or closed state the drawer is in. When the system takes a gesture away
     * that is the state from before the swipe.
     */
    private void settleToState() {
        int target = drawerOpen ? drawerWidthPx : 0;
        startSettle(target, DrawerDrag.remainingDuration(target - visiblePx, drawerWidthPx), true);
    }

    /** True when the finger is on a code box or a text field, which use sideways moves themselves. */
    private boolean isOverSidewaysControl(float x, float y) {
        if (drawerSlot.getVisibility() == View.VISIBLE && contains(drawerSlot, x, y)) {
            return hasSidewaysControl(drawerSlot, x - drawerSlot.getLeft(), y - drawerSlot.getTop());
        }
        if (scrimView.getVisibility() == View.VISIBLE) {
            return false;
        }
        return hasSidewaysControl(mainSlot, x - mainSlot.getLeft(), y - mainSlot.getTop());
    }

    private static boolean contains(View view, float x, float y) {
        return x >= view.getLeft() && x < view.getRight() && y >= view.getTop() && y < view.getBottom();
    }

    /** x and y are relative to the view itself. */
    private static boolean hasSidewaysControl(View view, float x, float y) {
        if (view instanceof HorizontalScrollView || view instanceof EditText) {
            return true;
        }
        if (!(view instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) view;
        float innerX = x + group.getScrollX();
        float innerY = y + group.getScrollY();
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            View child = group.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && contains(child, innerX, innerY)
                    && hasSidewaysControl(child, innerX - child.getLeft(), innerY - child.getTop())) {
                return true;
            }
        }
        return false;
    }
}
