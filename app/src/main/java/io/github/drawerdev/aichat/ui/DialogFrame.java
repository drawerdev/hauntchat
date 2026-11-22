package io.github.drawerdev.aichat.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Sizes a floating dialog so it shrinks when the on-screen keyboard opens.
 * <p>
 * A dialog window with a fixed pixel height cannot be resized by
 * {@code SOFT_INPUT_ADJUST_RESIZE}. Android 4.x then pushes the whole window up above the
 * keyboard, so its top (the search or text field being typed in) leaves the screen.
 * Here the window is WRAP_CONTENT and this frame takes {@code min(maxHeight, space left)}
 * as its exact height, so the dialog keeps its size normally and shrinks above the keyboard.
 */
public final class DialogFrame extends FrameLayout {
    private final int maxHeightPx;

    private DialogFrame(Context context, int maxHeightPx) {
        super(context);
        this.maxHeightPx = maxHeightPx;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int mode = MeasureSpec.getMode(heightMeasureSpec);
        int size = MeasureSpec.getSize(heightMeasureSpec);
        int h = (mode == MeasureSpec.UNSPECIFIED) ? maxHeightPx : Math.min(maxHeightPx, size);
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    }

    /**
     * Puts {@code content} in the dialog with the given width and maximum height, a transparent
     * window background and {@code SOFT_INPUT_ADJUST_RESIZE} plus {@code softInputState}.
     */
    public static void install(Dialog dialog, View content, int widthPx, int maxHeightPx, int softInputState) {
        DialogFrame frame = new DialogFrame(dialog.getContext(), maxHeightPx);
        frame.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dialog.setContentView(frame);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setSoftInputMode(softInputState | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
