package io.github.drawerdev.aichat.ui;

/**
 * The decisions behind the drawer swipe, kept free of Android classes so they can be unit tested.
 * "Visible" means how many pixels of the drawer are on screen: 0 is closed, the width is open.
 */
final class DrawerDrag {
    static final long FULL_DURATION_MS = 220L;
    static final long MIN_DURATION_MS = 80L;

    private DrawerDrag() {}

    /**
     * True when the finger has moved clearly sideways. Both directions count: a swipe the wrong way
     * moves nothing, but it must not end as a tap on the card or chat underneath.
     */
    static boolean shouldStart(float dx, float dy, int touchSlop) {
        return Math.abs(dx) > 2 * touchSlop && Math.abs(dx) > 1.5f * Math.abs(dy);
    }

    /** True when the finger is already scrolling up or down, so this gesture is not a swipe. */
    static boolean isVertical(float dx, float dy, int touchSlop) {
        return Math.abs(dy) > touchSlop && Math.abs(dy) > Math.abs(dx);
    }

    static int clampVisible(int visible, int width) {
        return Math.max(0, Math.min(width, visible));
    }

    /** Where to go when the finger lifts. Positive velocity is towards the right. */
    static boolean settlesOpen(int visible, int width, float velocityX, float flingVelocity) {
        if (velocityX >= flingVelocity) {
            return true;
        }
        if (velocityX <= -flingVelocity) {
            return false;
        }
        return visible * 2 > width;
    }

    static long remainingDuration(int remaining, int width) {
        if (width <= 0) {
            return MIN_DURATION_MS;
        }
        long duration = FULL_DURATION_MS * Math.abs(remaining) / width;
        return Math.max(MIN_DURATION_MS, Math.min(FULL_DURATION_MS, duration));
    }

    /** The scrim colour with its opacity scaled by how far the drawer is open. */
    static int scrimColor(int baseColor, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        int alpha = Math.round((baseColor >>> 24) * f);
        return (alpha << 24) | (baseColor & 0x00FFFFFF);
    }
}
