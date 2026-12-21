package io.github.drawerdev.aichat.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;

/**
 * Design tokens and API 9+ drawing utilities matching DESIGN.md §2.1.
 */
public final class ThemeTokens {
    public final boolean isDark;
    public final int bg;
    public final int surface;
    public final int surfaceAlt;
    public final int border;
    public final int text;
    public final int subText;
    public final int accentBg;
    public final int accentFg;
    public final int codeBg;
    public final int codeHeaderBg;
    public final int errorText;
    public final int inlineCodeBg;
    public final int quoteBar;
    public final int scrim;

    private ThemeTokens(
            boolean isDark,
            int bg,
            int surface,
            int surfaceAlt,
            int border,
            int text,
            int subText,
            int accentBg,
            int accentFg,
            int codeBg,
            int codeHeaderBg,
            int errorText,
            int inlineCodeBg,
            int quoteBar,
            int scrim) {
        this.isDark = isDark;
        this.bg = bg;
        this.surface = surface;
        this.surfaceAlt = surfaceAlt;
        this.border = border;
        this.text = text;
        this.subText = subText;
        this.accentBg = accentBg;
        this.accentFg = accentFg;
        this.codeBg = codeBg;
        this.codeHeaderBg = codeHeaderBg;
        this.errorText = errorText;
        this.inlineCodeBg = inlineCodeBg;
        this.quoteBar = quoteBar;
        this.scrim = scrim;
    }

    public static final ThemeTokens DARK = new ThemeTokens(
            true,
            Color.parseColor("#121214"),
            Color.parseColor("#202024"),
            Color.parseColor("#2A2A30"),
            Color.parseColor("#2E2E34"),
            Color.parseColor("#ECECF1"),
            Color.parseColor("#9A9AA4"),
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#121214"),
            Color.parseColor("#18181B"),
            Color.parseColor("#232329"),
            Color.parseColor("#F87171"),
            Color.parseColor("#2C2C34"),
            Color.parseColor("#4E4E5A"),
            Color.parseColor("#99000000")
    );

    public static final ThemeTokens LIGHT = new ThemeTokens(
            false,
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#F4F4F6"),
            Color.parseColor("#EAEAEF"),
            Color.parseColor("#E4E4E9"),
            Color.parseColor("#18181B"),
            Color.parseColor("#6B6B76"),
            Color.parseColor("#18181B"),
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#F6F6F9"),
            Color.parseColor("#EAEAF0"),
            Color.parseColor("#DC2626"),
            Color.parseColor("#E6E6EC"),
            Color.parseColor("#C2C2CC"),
            Color.parseColor("#77000000")
    );

    public static ThemeTokens of(boolean darkTheme) {
        return darkTheme ? DARK : LIGHT;
    }

    public static int dp(Context context, int dp) {
        if (dp == 0 || context == null) {
            return 0;
        }
        float density = context.getResources().getDisplayMetrics().density;
        int px = (int) (dp * density + (dp > 0 ? 0.5f : -0.5f));
        return px == 0 ? (dp > 0 ? 1 : -1) : px;
    }

    public static GradientDrawable makeRoundedBg(
            Context context,
            int fillColor,
            int strokeColor,
            int radiusDp,
            int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        if (radiusDp > 0) {
            float density = context.getResources().getDisplayMetrics().density;
            drawable.setCornerRadius(radiusDp * density);
        }
        if (strokeDp > 0 && strokeColor != Color.TRANSPARENT) {
            drawable.setStroke(dp(context, strokeDp), strokeColor);
        }
        return drawable;
    }

    public static GradientDrawable makeTopRoundedBg(
            Context context,
            int fillColor,
            int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        if (radiusDp > 0) {
            float r = radiusDp * context.getResources().getDisplayMetrics().density;
            drawable.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        }
        return drawable;
    }

    @SuppressWarnings("deprecation")
    public static void setBg(View view, Drawable drawable) {
        if (view != null) {
            view.setBackgroundDrawable(drawable);
        }
    }

    public static void hideSoftKeyboard(View view) {
        if (view == null) {
            return;
        }
        try {
            InputMethodManager imm = (InputMethodManager) view.getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void dismissInputFocus(EditText editText, View focusTarget) {
        if (editText == null) {
            return;
        }
        editText.clearFocus();
        if (focusTarget != null) {
            focusTarget.requestFocus();
        }
        hideSoftKeyboard(editText);
    }

    /**
     * Dismisses the soft keyboard cleanly when pressing Enter or Done on single-line inputs.
     */
    public static void enableHideKeyboardOnEnter(final EditText editText, final View focusTarget) {
        if (editText == null) {
            return;
        }
        editText.setImeOptions(EditorInfo.IME_ACTION_DONE);
        editText.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                boolean isAction = actionId == EditorInfo.IME_ACTION_DONE
                        || actionId == EditorInfo.IME_ACTION_SEARCH
                        || actionId == EditorInfo.IME_ACTION_GO
                        || actionId == EditorInfo.IME_ACTION_SEND
                        || actionId == EditorInfo.IME_ACTION_NEXT;
                boolean isEnter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                if (isAction || isEnter) {
                    if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) {
                        dismissInputFocus(editText, focusTarget);
                    }
                    return true;
                }
                return false;
            }
        });
        editText.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_ENTER && event != null) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        dismissInputFocus(editText, focusTarget);
                    }
                    return true;
                }
                return false;
            }
        });
    }

    /** The text-field look: darker fill, 1dp border, 2dp accent border when focused, 8dp corners, 48dp min height.
     *  monoWhenFilled: hint in the normal face, typed text in monospace (for keys and codes). */
    public static void styleInputField(Context ctx, ThemeTokens theme, final EditText et, boolean monoWhenFilled) {
        et.setTextColor(theme.text);
        et.setHintTextColor(theme.subText);
        if (monoWhenFilled) {
            // The visible-password type uses a monospace face, which makes the hint too wide on small
            // screens. The hint uses the normal face; a typed key or code uses monospace (l, 1, I and O, 0).
            et.setTypeface(android.graphics.Typeface.DEFAULT);
            et.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(android.text.Editable s) {
                    android.graphics.Typeface want = s.length() == 0
                            ? android.graphics.Typeface.DEFAULT : android.graphics.Typeface.MONOSPACE;
                    if (et.getTypeface() != want) {
                        et.setTypeface(want);
                    }
                }
            });
        }
        et.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));
        et.setMinimumHeight(dp(ctx, 48));
        int fill = theme.isDark ? 0xFF0B0B0D : 0xFFFFFFFF;
        android.graphics.drawable.StateListDrawable inputBg = new android.graphics.drawable.StateListDrawable();
        inputBg.addState(new int[] {android.R.attr.state_focused},
                makeRoundedBg(ctx, fill, theme.accentBg, 8, 2));
        inputBg.addState(new int[] {},
                makeRoundedBg(ctx, fill, theme.subText, 8, 1));
        setBg(et, inputBg);
    }
}
