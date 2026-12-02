package io.github.drawerdev.aichat.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import io.github.drawerdev.aichat.compat.Api30InsetsWrapper;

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
    private final int maxWidthPx;
    private final int maxHeightPx;

    private DialogFrame(Context context, int maxWidthPx, int maxHeightPx) {
        super(context);
        this.maxWidthPx = maxWidthPx;
        this.maxHeightPx = maxHeightPx;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (maxWidthPx > 0) {
            int wMode = MeasureSpec.getMode(widthMeasureSpec);
            int wSize = MeasureSpec.getSize(widthMeasureSpec);
            int w = (wMode == MeasureSpec.UNSPECIFIED) ? maxWidthPx : Math.min(maxWidthPx, wSize);
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
        }
        int mode = MeasureSpec.getMode(heightMeasureSpec);
        int size = MeasureSpec.getSize(heightMeasureSpec);
        int h = (mode == MeasureSpec.UNSPECIFIED) ? maxHeightPx : Math.min(maxHeightPx, size);
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    }

    /**
     * Puts {@code content} in the dialog with the given width and maximum height, a transparent
     * window background and {@code SOFT_INPUT_ADJUST_RESIZE} plus {@code softInputState}.
     */
    public static void install(final Dialog dialog, View content, int widthPx, int maxHeightPx, int softInputState) {
        if (Build.VERSION.SDK_INT >= 30) {
            FrameLayout backdrop = new FrameLayout(dialog.getContext());
            backdrop.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.cancel();
                }
            });
            DialogFrame frame = new DialogFrame(dialog.getContext(), widthPx, maxHeightPx);
            frame.setClickable(true);
            frame.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            backdrop.addView(frame, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER));
            dialog.setContentView(backdrop);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setSoftInputMode(softInputState | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                Api30InsetsWrapper.applyDialogEdgeToEdge(
                        window, backdrop, ThemeTokens.dp(dialog.getContext(), 8));
            }
            return;
        }

        DialogFrame frame = new DialogFrame(dialog.getContext(), 0, maxHeightPx);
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
