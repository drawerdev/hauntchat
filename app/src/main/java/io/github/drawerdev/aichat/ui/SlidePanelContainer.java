package io.github.drawerdev.aichat.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.FrameLayout;

/**
 * Lightweight left-edge drawer container using API 1+ TranslateAnimation & AlphaAnimation.
 * Drawer width is 82% of viewport width, capped at 320dp.
 */
public class SlidePanelContainer extends FrameLayout {
    public interface DrawerListener {
        void onDrawerStateChanged(boolean isOpen);
    }

    private static final long ANIM_DURATION_MS = 220L;

    private final FrameLayout mainSlot;
    private final View scrimView;
    private final FrameLayout drawerSlot;

    private int drawerWidthPx;
    private boolean drawerOpen = false;
    private DrawerListener listener;

    public SlidePanelContainer(Context context) {
        super(context);

        mainSlot = new FrameLayout(context);
        mainSlot.setLayoutParams(new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        addView(mainSlot);

        scrimView = new View(context);
        scrimView.setBackgroundColor(ThemeTokens.DARK.scrim);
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
                ViewGroup.LayoutParams lp = drawerSlot.getLayoutParams();
                if (lp != null) {
                    lp.width = drawerWidthPx;
                    drawerSlot.setLayoutParams(lp);
                }
            }
        }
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
        scrimView.setBackgroundColor(color);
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

        scrimView.clearAnimation();
        drawerSlot.clearAnimation();

        scrimView.setVisibility(View.VISIBLE);
        AlphaAnimation fadeIn = new AlphaAnimation(0.0f, 1.0f);
        fadeIn.setDuration(ANIM_DURATION_MS);
        scrimView.startAnimation(fadeIn);

        drawerSlot.setVisibility(View.VISIBLE);
        TranslateAnimation slideIn = new TranslateAnimation(-drawerWidthPx, 0f, 0f, 0f);
        slideIn.setDuration(ANIM_DURATION_MS);
        slideIn.setInterpolator(new DecelerateInterpolator());
        drawerSlot.startAnimation(slideIn);

        if (listener != null) {
            listener.onDrawerStateChanged(true);
        }
    }

    public void closeDrawer() {
        if (!drawerOpen) {
            return;
        }
        drawerOpen = false;

        scrimView.clearAnimation();
        drawerSlot.clearAnimation();

        AlphaAnimation fadeOut = new AlphaAnimation(1.0f, 0.0f);
        fadeOut.setDuration(ANIM_DURATION_MS);
        scrimView.startAnimation(fadeOut);

        TranslateAnimation slideOut = new TranslateAnimation(0f, -drawerWidthPx, 0f, 0f);
        slideOut.setDuration(ANIM_DURATION_MS);
        slideOut.setInterpolator(new DecelerateInterpolator());
        slideOut.setAnimationListener(new Animation.AnimationListener() {
            @Override
            public void onAnimationStart(Animation animation) {}

            @Override
            public void onAnimationEnd(Animation animation) {
                if (!drawerOpen) {
                    drawerSlot.setVisibility(View.GONE);
                    scrimView.setVisibility(View.GONE);
                }
            }

            @Override
            public void onAnimationRepeat(Animation animation) {}
        });
        drawerSlot.startAnimation(slideOut);

        if (listener != null) {
            listener.onDrawerStateChanged(false);
        }
    }
}
