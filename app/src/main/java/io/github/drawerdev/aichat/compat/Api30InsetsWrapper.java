package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

@TargetApi(30)
public final class Api30InsetsWrapper {
    private Api30InsetsWrapper() {}

    public static void applyEdgeToEdge(Activity activity, View rootView) {
        Window window = activity.getWindow();
        window.setDecorFitsSystemWindows(false);

        rootView.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int mask = WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout();
                Insets barInsets = insets.getInsets(mask);
                v.setPadding(barInsets.left, barInsets.top, barInsets.right, barInsets.bottom);
                return WindowInsets.CONSUMED;
            }
        });
        rootView.requestApplyInsets();
    }

    public static void setSystemBarLightAppearance(Activity activity, boolean isLightBg) {
        WindowInsetsController controller = activity.getWindow().getInsetsController();
        if (controller == null) {
            return;
        }
        int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        int appearance = isLightBg ? mask : 0;
        controller.setSystemBarsAppearance(appearance, mask);
    }

    @SuppressWarnings("deprecation")
    public static void applyDialogEdgeToEdge(Window window, View backdrop, final int extraPaddingPx) {
        window.setDecorFitsSystemWindows(false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);

        backdrop.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int mask = WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout();
                Insets barInsets = insets.getInsets(mask);
                v.setPadding(
                        barInsets.left + extraPaddingPx,
                        barInsets.top + extraPaddingPx,
                        barInsets.right + extraPaddingPx,
                        barInsets.bottom + extraPaddingPx);
                return WindowInsets.CONSUMED;
            }
        });
        backdrop.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.requestApplyInsets();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
            }
        });
        backdrop.requestApplyInsets();
    }
}
