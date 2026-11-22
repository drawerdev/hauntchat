package io.github.drawerdev.aichat.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;

import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.util.I18n;

/**
 * Provider names as shown in the UI, with a small "Untested" tag for providers the author
 * has not tried yet ({@link ProviderType#authorVerified}). Untested providers stay selectable.
 */
public final class ProviderLabels {
    private ProviderLabels() {}

    /**
     * Provider name in the UI language. Brand names stay as they are; only the descriptive
     * parts ("Compatible", "LAN") are translated. Error reports keep {@link ProviderType#displayName}.
     */
    public static String name(ProviderType p) {
        if (p == null) {
            return "";
        }
        switch (p) {
            case OPENAI_COMPAT:
                return I18n.tr(p.displayName, "OpenAI 互換");
            case OLLAMA:
                return I18n.tr(p.displayName, "Ollama（LAN）");
            default:
                return p.displayName;
        }
    }

    public static String untestedTag() {
        return I18n.tr("Untested", "未確認");
    }

    /** Plain-text label, for lists and dialogs: "OpenAI (Untested)" / "OpenAI（未確認）". */
    public static String plainLabel(ProviderType p) {
        if (p == null) {
            return "";
        }
        if (p.authorVerified) {
            return name(p);
        }
        return name(p) + I18n.tr(" (" + untestedTag() + ")", "（" + untestedTag() + "）");
    }

    /**
     * Label with the tag in a smaller size. The tag keeps the label's own text colour so it
     * stays readable on dim screens; only its size changes.
     */
    public static CharSequence pillLabel(ProviderType p) {
        if (p == null) {
            return "";
        }
        if (p.authorVerified) {
            return name(p);
        }
        SpannableStringBuilder sb = new SpannableStringBuilder(name(p));
        sb.append("  ");
        int start = sb.length();
        sb.append(untestedTag());
        sb.setSpan(new RelativeSizeSpan(0.8f), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    public static String untestedNoticeTitle() {
        return I18n.tr("Untested provider", "未確認のプロバイダ");
    }

    public static String untestedNoticeMessage(ProviderType p) {
        String name = name(p);
        return I18n.tr(
                "The author has not tried HauntChat with " + name + " yet. "
                        + "If it does not work, please report it.",
                "作者はまだ " + name + " でこのアプリを試していません。"
                        + "動かなければ報告してください。");
    }

    /**
     * Shows the one-time notice the first time an untested provider is chosen.
     * Returns true when the notice was shown now.
     */
    public static boolean maybeShowUntestedNotice(Context context, SecurePrefManager prefs, ProviderType p) {
        if (context == null || prefs == null || p == null || p.authorVerified) {
            return false;
        }
        if (prefs.isUntestedNoticeShown(p.id)) {
            return false;
        }
        prefs.setUntestedNoticeShown(p.id);
        new AlertDialog.Builder(context)
                .setTitle(untestedNoticeTitle())
                .setMessage(untestedNoticeMessage(p))
                .setPositiveButton(I18n.tr("OK", "OK"), null)
                .show();
        return true;
    }
}
