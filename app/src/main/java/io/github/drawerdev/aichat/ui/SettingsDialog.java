package io.github.drawerdev.aichat.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.drawerdev.aichat.BuildConfig;
import io.github.drawerdev.aichat.R;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.model.ProxyMode;
import io.github.drawerdev.aichat.net.LlmDispatcher;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.util.I18n;
import io.github.drawerdev.aichat.util.LocalizedText;

import java.util.HashMap;
import java.util.Map;

/**
 * Full settings modal for language, theme, image long-edge limit, provider keys/URLs,
 * proxy & LAN bypass, proxy /health test, passcode lock, and JSON/Markdown export/import triggers.
 */
public class SettingsDialog {
    public interface SettingsListener {
        void onThemeChanged(boolean isDark);
        void onSettingsSaved();
        /** The physical-keyboard setting changed; apply it right away. */
        void onHardKeyboardModeChanged();
        void onExportJsonRequested();
        void onImportJsonRequested();
        void onExportMarkdownRequested();
        /** Copies the error report (latest failed reply in the open chat, if any) to the clipboard. */
        void onCopyErrorReportRequested();
        /** The user switched provider with the pills; reported once when the screen closes. */
        void onProviderChosen(ProviderType provider);
    }

    private final Context context;
    private final SecurePrefManager prefManager;
    private final SettingsListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ThemeTokens theme;
    private Dialog dialog;
    private LinearLayout rootContainer;
    private ScrollView bodyScroll;
    private View focusHolder;

    private final Map<String, String> baseUrlsDraft = new HashMap<String, String>();
    private ProviderType selectedProvider = ProviderType.GEMINI;
    private boolean providerSwitched = false;

    private String languageDraft;
    private boolean darkThemeDraft;
    private boolean persistedOnClose = true;
    private int chatFontSizeDraft;
    private int imageMaxEdgeDraft;
    private int proxyModeDraft;
    private String proxyUrlDraft;
    private String proxyTokenDraft;
    private boolean delegateAuthDraft;
    private boolean bypassLanDraft;
    private boolean aiTitleDraft;

    private final int[] chatFontSizeValues = new int[]{13, 15, 18, 21};
    private TextView chatFontLabel;
    private TextView[] chatFontPills;
    private TextView[] hardKeyboardPills;
    private String hardKeyboardModeDraft;
    private static final String[] HARD_KEYBOARD_MODES = new String[]{
            io.github.drawerdev.aichat.util.HardKeyboard.MODE_AUTO,
            io.github.drawerdev.aichat.util.HardKeyboard.MODE_ON,
            io.github.drawerdev.aichat.util.HardKeyboard.MODE_OFF};
    private final int[] imageEdgeValues = new int[]{512, 768, 1024};
    private TextView[] imageEdgePills;
    private TextView[] providerPills;
    private TextView apiKeyLabel;
    private TextView apiKeyStatus;
    private TextView changeApiKeyBtn;
    private EditText baseUrlInput;
    private final int[] proxyModeValues = new int[]{
            ProxyMode.AUTO, ProxyMode.ALWAYS_DIRECT, ProxyMode.ALWAYS_PROXY
    };
    private TextView[] proxyModePills;
    private EditText proxyUrlInput;
    private EditText proxyTokenInput;
    private TextView proxyTestStatus;
    private boolean testingProxy = false;

    private TextView passcodeStateTv;
    private EditText passcodeInput;
    private TextView passcodeActionBtn;
    private TextView passcodeStatus;

    private interface ToggleCallback {
        boolean onToggle();
    }

    public SettingsDialog(
            Context context,
            SecurePrefManager prefManager,
            ThemeTokens theme,
            ProviderType initialProvider,
            SettingsListener listener) {
        this.context = context;
        this.prefManager = prefManager;
        this.theme = theme == null ? ThemeTokens.DARK : theme;
        this.selectedProvider = initialProvider != null ? initialProvider : ProviderType.GEMINI;
        this.listener = listener;
        loadDraftsFromPrefs();
    }

    private void loadDraftsFromPrefs() {
        ProviderType[] providers = ProviderType.values();
        for (int i = 0; i < providers.length; i++) {
            ProviderType p = providers[i];
            String url = prefManager.getBaseUrl(p.id);
            baseUrlsDraft.put(p.id, url != null && url.length() > 0 ? url : p.defaultBaseUrl);
        }
        languageDraft = I18n.normalizeMode(prefManager.getLanguageMode());
        I18n.setLanguageMode(languageDraft);
        darkThemeDraft = prefManager.isDarkTheme();
        theme = ThemeTokens.of(darkThemeDraft);
        chatFontSizeDraft = normalizeChatFontSize(prefManager.getChatFontSizeSp());
        imageMaxEdgeDraft = normalizeImageEdge(prefManager.getMaxImageEdgePx());
        hardKeyboardModeDraft = prefManager.getHardKeyboardMode();
        proxyModeDraft = prefManager.getProxyMode();
        String pUrl = prefManager.getProxyUrl();
        proxyUrlDraft = pUrl != null ? pUrl : "";
        String pToken = prefManager.getProxyToken();
        proxyTokenDraft = pToken != null ? pToken : "";
        delegateAuthDraft = prefManager.isProxyDelegatedAuth();
        bypassLanDraft = prefManager.isProxyBypassLocal();
        aiTitleDraft = prefManager.isAiTitleEnabled();
    }

    private static int normalizeChatFontSize(int val) {
        if (val == 13 || val == 15 || val == 18 || val == 21) {
            return val;
        }
        return SecurePrefManager.DEFAULT_CHAT_FONT_SIZE_SP;
    }

    private static int normalizeImageEdge(int val) {
        if (val == 512 || val == 768 || val == 1024) {
            return val;
        }
        return 1024;
    }

    public void show() {
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        rootContainer = new LinearLayout(context);
        rootContainer.setOrientation(LinearLayout.VERTICAL);
        rootContainer.setFocusable(true);
        rootContainer.setFocusableInTouchMode(true);
        rebuildDialogViews();
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int width = Math.min((int) (dm.widthPixels * 0.94f), ThemeTokens.dp(context, 500));
        int height = Math.min((int) (dm.heightPixels * 0.88f), ThemeTokens.dp(context, 700));
        DialogFrame.install(dialog, rootContainer, width, height,
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);

        persistedOnClose = false;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                persistAndNotifyOnClose();
            }
        });
        dialog.show();
        requestFocusOnHolder();
    }

    public void dismiss() {
        persistAndNotifyOnClose();
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private void requestFocusOnHolder() {
        if (focusHolder != null) {
            focusHolder.requestFocus();
        } else if (rootContainer != null) {
            rootContainer.requestFocus();
        }
    }

    private void syncVisibleInputsToDrafts() {
        if (baseUrlInput != null) {
            baseUrlsDraft.put(selectedProvider.id, baseUrlInput.getText().toString().trim());
        }
        if (proxyUrlInput != null) {
            proxyUrlDraft = proxyUrlInput.getText().toString().trim();
        }
        if (proxyTokenInput != null) {
            proxyTokenDraft = proxyTokenInput.getText().toString().trim();
        }
    }

    private void rebuildDialogViews() {
        syncVisibleInputsToDrafts();
        final int savedScrollY = bodyScroll != null ? bodyScroll.getScrollY() : 0;
        rootContainer.removeAllViews();
        rootContainer.setPadding(
                ThemeTokens.dp(context, 16),
                ThemeTokens.dp(context, 14),
                ThemeTokens.dp(context, 16),
                ThemeTokens.dp(context, 14));
        ThemeTokens.setBg(rootContainer, ThemeTokens.makeRoundedBg(context, theme.bg, theme.border, 16, 1));

        // Zero-size focus holder at the top prevents EditTexts (like API key) from auto-focusing & popping IME
        focusHolder = new View(context);
        focusHolder.setFocusable(true);
        focusHolder.setFocusableInTouchMode(true);
        focusHolder.setLayoutParams(new LinearLayout.LayoutParams(0, 0));
        rootContainer.addView(focusHolder);

        // Header
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = ThemeTokens.dp(context, 10);
        header.setLayoutParams(hLp);

        TextView title = new TextView(context);
        title.setText(I18n.tr("Settings", "設定"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        title.setTextColor(theme.text);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        header.addView(title);

        ImageView closeBtn = IconFactory.createIconView(context, IconFactory.IconType.CLOSE, 20, theme.subText);
        closeBtn.setPadding(
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 6));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        header.addView(closeBtn);
        rootContainer.addView(header);

        // Scroll body
        bodyScroll = new ScrollView(context);
        bodyScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, ThemeTokens.dp(context, 8));

        buildAppearanceSection(body);
        buildProviderSection(body);
        buildProxySection(body);
        buildPasscodeSection(body);
        buildDataSection(body);
        buildAboutSection(body);

        bodyScroll.addView(body);
        rootContainer.addView(bodyScroll);

        // Footer Close button
        TextView closeFooterBtn = new TextView(context);
        closeFooterBtn.setText(I18n.tr("Close", "閉じる"));
        closeFooterBtn.setGravity(Gravity.CENTER);
        closeFooterBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        closeFooterBtn.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        closeFooterBtn.setTextColor(theme.accentFg);
        closeFooterBtn.setPadding(
                ThemeTokens.dp(context, 16),
                ThemeTokens.dp(context, 11),
                ThemeTokens.dp(context, 16),
                ThemeTokens.dp(context, 11));
        ThemeTokens.setBg(closeFooterBtn, ThemeTokens.makeRoundedBg(context, theme.accentBg, theme.accentBg, 14, 0));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = ThemeTokens.dp(context, 10);
        closeFooterBtn.setLayoutParams(sbLp);
        closeFooterBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        rootContainer.addView(closeFooterBtn);

        requestFocusOnHolder();
        if (savedScrollY > 0) {
            bodyScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (bodyScroll != null) {
                        bodyScroll.scrollTo(0, savedScrollY);
                    }
                }
            });
        }
    }

    private void buildAppearanceSection(LinearLayout parent) {
        parent.addView(createSectionHeader(I18n.tr("Appearance & Images", "外観・言語・画像")));
        LinearLayout card = createSectionCard();

        card.addView(createFieldLabel(I18n.tr("Language / 言語", "言語 / Language")));
        LinearLayout langRow = new LinearLayout(context);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrLp.bottomMargin = ThemeTokens.dp(context, 10);
        langRow.setLayoutParams(lrLp);

        langRow.addView(createSegmentPill(
                I18n.tr("Auto", "自動"),
                I18n.LANG_AUTO.equals(languageDraft),
                createLanguageClickListener(I18n.LANG_AUTO),
                true));
        langRow.addView(createSegmentPill(
                "English",
                I18n.LANG_EN.equals(languageDraft),
                createLanguageClickListener(I18n.LANG_EN),
                true));
        langRow.addView(createSegmentPill(
                "日本語",
                I18n.LANG_JA.equals(languageDraft),
                createLanguageClickListener(I18n.LANG_JA),
                false));
        card.addView(langRow);

        card.addView(createFieldLabel(I18n.tr("Theme", "テーマ")));
        LinearLayout themeRow = new LinearLayout(context);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = ThemeTokens.dp(context, 10);
        themeRow.setLayoutParams(trLp);

        themeRow.addView(createSegmentPill(I18n.tr("Dark", "ダーク"), darkThemeDraft, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!darkThemeDraft) {
                    darkThemeDraft = true;
                    theme = ThemeTokens.DARK;
                    persistToggleSettings();
                    rebuildDialogViews();
                }
            }
        }, true));
        themeRow.addView(createSegmentPill(I18n.tr("Light", "ライト"), !darkThemeDraft, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (darkThemeDraft) {
                    darkThemeDraft = false;
                    theme = ThemeTokens.LIGHT;
                    persistToggleSettings();
                    rebuildDialogViews();
                }
            }
        }, false));
        card.addView(themeRow);

        chatFontLabel = createFieldLabel("");
        updateChatFontLabel();
        card.addView(chatFontLabel);

        LinearLayout fontRow = new LinearLayout(context);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frLp.bottomMargin = ThemeTokens.dp(context, 10);
        fontRow.setLayoutParams(frLp);

        String[] fontLabels = new String[]{
                I18n.tr("Small", "小"),
                I18n.tr("Medium", "標準"),
                I18n.tr("Large", "大"),
                I18n.tr("XL", "特大")
        };
        chatFontPills = new TextView[chatFontSizeValues.length];
        for (int i = 0; i < chatFontSizeValues.length; i++) {
            final int fontSp = chatFontSizeValues[i];
            TextView pill = createSegmentPill(fontLabels[i], chatFontSizeDraft == fontSp, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (chatFontSizeDraft != fontSp) {
                        chatFontSizeDraft = fontSp;
                        persistToggleSettings();
                        updateSegmentPills(chatFontPills, chatFontSizeValues, chatFontSizeDraft);
                        updateChatFontLabel();
                    }
                }
            }, i < chatFontSizeValues.length - 1);
            chatFontPills[i] = pill;
            fontRow.addView(pill);
        }
        card.addView(fontRow);

        card.addView(createFieldLabel(I18n.tr("Physical keyboard", "物理キーボード")));
        LinearLayout hkRow = new LinearLayout(context);
        hkRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams hkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hkLp.bottomMargin = ThemeTokens.dp(context, 4);
        hkRow.setLayoutParams(hkLp);
        String[] hkLabels = new String[]{
                I18n.tr("Auto", "自動"),
                I18n.tr("On", "オン"),
                I18n.tr("Off", "オフ")
        };
        hardKeyboardPills = new TextView[HARD_KEYBOARD_MODES.length];
        for (int i = 0; i < HARD_KEYBOARD_MODES.length; i++) {
            final String hkMode = HARD_KEYBOARD_MODES[i];
            hardKeyboardPills[i] = createSegmentPill(hkLabels[i],
                    hkMode.equals(hardKeyboardModeDraft), new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (!hkMode.equals(hardKeyboardModeDraft)) {
                                hardKeyboardModeDraft = hkMode;
                                persistToggleSettings();
                                for (int k = 0; k < hardKeyboardPills.length; k++) {
                                    applySegmentPillStyle(hardKeyboardPills[k],
                                            HARD_KEYBOARD_MODES[k].equals(hardKeyboardModeDraft));
                                }
                                listener.onHardKeyboardModeChanged();
                            }
                        }
                    }, i < HARD_KEYBOARD_MODES.length - 1);
            hkRow.addView(hardKeyboardPills[i]);
        }
        card.addView(hkRow);
        TextView hkNote = createAboutText(I18n.tr(
                "Press Enter twice to send. The message box stays ready for typing. Choose On if your phone has a keyboard but Auto does not work.",
                "Enter を 2 回続けて押すと送ります。入力欄にはそのまま打てます。キーボードのある機種で自動が効かないときは「オン」にしてください。"),
                11, false, theme.subText);
        ((LinearLayout.LayoutParams) hkNote.getLayoutParams()).bottomMargin = ThemeTokens.dp(context, 10);
        card.addView(hkNote);

        card.addView(createFieldLabel(I18n.tr("Vision Image Max Long Edge", "Vision 送信画像 長辺上限")));
        LinearLayout edgeRow = new LinearLayout(context);
        edgeRow.setOrientation(LinearLayout.HORIZONTAL);
        imageEdgePills = new TextView[imageEdgeValues.length];
        for (int i = 0; i < imageEdgeValues.length; i++) {
            final int edge = imageEdgeValues[i];
            TextView pill = createSegmentPill(edge + "px", imageMaxEdgeDraft == edge, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (imageMaxEdgeDraft != edge) {
                        imageMaxEdgeDraft = edge;
                        persistToggleSettings();
                        updateSegmentPills(imageEdgePills, imageEdgeValues, imageMaxEdgeDraft);
                    }
                }
            }, i < imageEdgeValues.length - 1);
            imageEdgePills[i] = pill;
            edgeRow.addView(pill);
        }
        card.addView(edgeRow);

        parent.addView(card);
    }

    private void updateChatFontLabel() {
        if (chatFontLabel != null) {
            chatFontLabel.setText(I18n.tr(
                    "Chat Text Size (" + chatFontSizeDraft + "sp)",
                    "チャット文字サイズ（" + chatFontSizeDraft + "sp）"));
        }
    }

    private View.OnClickListener createLanguageClickListener(final String mode) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!mode.equals(languageDraft)) {
                    languageDraft = mode;
                    I18n.setLanguageMode(languageDraft);
                    persistToggleSettings();
                    rebuildDialogViews();
                }
            }
        };
    }

    private void buildProviderSection(LinearLayout parent) {
        parent.addView(createSectionHeader(I18n.tr("AI Provider Settings", "AI プロバイダ設定")));
        LinearLayout card = createSectionCard();

        // Wrapping layout keeps all providers visible & tappable on narrow screens without horizontal scroll conflict
        FlowWrapLayout pWrap = new FlowWrapLayout(context, 6, 6);
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pwLp.bottomMargin = ThemeTokens.dp(context, 10);
        pWrap.setLayoutParams(pwLp);

        ProviderType[] providers = ProviderType.values();
        providerPills = new TextView[providers.length];
        for (int i = 0; i < providers.length; i++) {
            final ProviderType p = providers[i];
            TextView pill = new TextView(context);
            pill.setText(ProviderLabels.pillLabel(p));
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            pill.setPadding(
                    ThemeTokens.dp(context, 10),
                    ThemeTokens.dp(context, 6),
                    ThemeTokens.dp(context, 10),
                    ThemeTokens.dp(context, 6));
            applyProviderPillStyle(pill, p == selectedProvider);
            pill.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectedProvider != p) {
                        syncVisibleInputsToDrafts();
                        persistProviderSettings(selectedProvider);
                        requestFocusOnHolder();
                        selectedProvider = p;
                        providerSwitched = true;
                        updateProviderSectionUi();
                        ProviderLabels.maybeShowUntestedNotice(context, prefManager, p);
                    }
                }
            });
            providerPills[i] = pill;
            pWrap.addView(pill);
        }
        card.addView(pWrap);

        apiKeyLabel = createFieldLabel("");
        card.addView(apiKeyLabel);

        LinearLayout keyRow = new LinearLayout(context);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        krLp.bottomMargin = ThemeTokens.dp(context, 10);
        keyRow.setLayoutParams(krLp);

        apiKeyStatus = new TextView(context);
        apiKeyStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        apiKeyStatus.setTextColor(theme.text);
        apiKeyStatus.setGravity(Gravity.CENTER_VERTICAL);
        apiKeyStatus.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        keyRow.addView(apiKeyStatus);

        changeApiKeyBtn = new TextView(context);
        changeApiKeyBtn.setText(I18n.tr("Change", "変える"));
        changeApiKeyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        changeApiKeyBtn.setTextColor(theme.text);
        changeApiKeyBtn.setPadding(
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 8));
        ThemeTokens.setBg(changeApiKeyBtn, ThemeTokens.makeRoundedBg(
                context, theme.surfaceAlt, theme.border, 10, 1));
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.leftMargin = ThemeTokens.dp(context, 6);
        changeApiKeyBtn.setLayoutParams(tvLp);
        changeApiKeyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showApiKeyChangeDialog();
            }
        });
        keyRow.addView(changeApiKeyBtn);
        card.addView(keyRow);

        card.addView(createFieldLabel(I18n.tr("Base URL", "ベース URL")));
        baseUrlInput = createStyledEditText("", "");
        baseUrlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(baseUrlInput);

        // Applies to every provider, so it sits below the per-provider fields.
        LinearLayout aiTitleRow = createToggleRow(
                I18n.tr("AI-made chat titles", "AI で会話の題を作る"),
                I18n.tr("Sends one more request after the first reply (paid APIs charge for it). "
                                + "Off: the title comes from your first message.",
                        "最初の返事のあとに要求をもう 1 回送ります（有料の API では料金がかかります）。"
                                + "オフ: 最初の文から題を作ります。"),
                aiTitleDraft,
                new ToggleCallback() {
                    @Override
                    public boolean onToggle() {
                        aiTitleDraft = !aiTitleDraft;
                        persistToggleSettings();
                        return aiTitleDraft;
                    }
                });
        LinearLayout.LayoutParams atLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        atLp.topMargin = ThemeTokens.dp(context, 8);
        aiTitleRow.setLayoutParams(atLp);
        card.addView(aiTitleRow);

        updateProviderSectionUi();

        parent.addView(card);
    }

    private void applyProviderPillStyle(TextView pill, boolean active) {
        pill.setTextColor(active ? theme.accentFg : theme.subText);
        ThemeTokens.setBg(pill, ThemeTokens.makeRoundedBg(
                context,
                active ? theme.accentBg : theme.surfaceAlt,
                active ? theme.accentBg : theme.border,
                12,
                1));
    }

    private void updateProviderSectionUi() {
        ProviderType[] providers = ProviderType.values();
        if (providerPills != null) {
            for (int i = 0; i < providers.length && i < providerPills.length; i++) {
                applyProviderPillStyle(providerPills[i], providers[i] == selectedProvider);
            }
        }
        if (apiKeyLabel != null) {
            apiKeyLabel.setText(ProviderLabels.plainLabel(selectedProvider) + I18n.tr(" API Key", " API キー"));
        }
        refreshApiKeyStatus();
        if (baseUrlInput != null) {
            baseUrlInput.setHint(selectedProvider.defaultBaseUrl);
            String urlDraft = baseUrlsDraft.get(selectedProvider.id);
            baseUrlInput.setText(urlDraft != null ? urlDraft : "");
        }
    }

    private void refreshApiKeyStatus() {
        if (apiKeyStatus == null) {
            return;
        }
        String stored = prefManager.getApiKey(selectedProvider.id);
        String status = ApiKeyText.status(stored);
        if (!selectedProvider.requiresKey && (stored == null || stored.trim().length() == 0)) {
            status = I18n.tr("Not set (not needed)", "未設定（不要）");
        }
        apiKeyStatus.setText(status);
    }

    /** A small dialog to type a new key. The stored key is never shown; nothing is saved until "Save". */
    private void showApiKeyChangeDialog() {
        final ProviderType provider = selectedProvider;
        final Dialog keyDialog = new Dialog(context);
        keyDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ThemeTokens.dp(context, 18), ThemeTokens.dp(context, 16),
                ThemeTokens.dp(context, 18), ThemeTokens.dp(context, 16));
        ThemeTokens.setBg(box, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 16, 1));

        TextView title = new TextView(context);
        title.setText(ProviderLabels.plainLabel(provider) + I18n.tr(" API key", " API キー"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        title.setTextColor(theme.text);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.bottomMargin = ThemeTokens.dp(context, 10);
        title.setLayoutParams(titleLp);
        box.addView(title);

        final EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setHint(I18n.tr("Paste or type your key here", "ここにキーを貼るか、打ち込む"));
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        ThemeTokens.styleInputField(context, theme, input, true);
        input.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(input);

        final boolean[] plain = new boolean[] {false};
        final TextView toggle = new TextView(context);
        toggle.setText(I18n.tr("Show", "表示"));
        toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        toggle.setTextColor(theme.text);
        toggle.setPadding(ThemeTokens.dp(context, 10), ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 10), ThemeTokens.dp(context, 8));
        ThemeTokens.setBg(toggle, ThemeTokens.makeRoundedBg(
                context, theme.surfaceAlt, theme.border, 10, 1));
        LinearLayout.LayoutParams togLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        togLp.topMargin = ThemeTokens.dp(context, 8);
        toggle.setLayoutParams(togLp);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                plain[0] = !plain[0];
                int selStart = input.getSelectionStart();
                int selEnd = input.getSelectionEnd();
                input.setInputType(plain[0]
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                int len = input.getText().length();
                if (selStart >= 0 && selEnd >= 0) {
                    input.setSelection(Math.min(selStart, len), Math.min(selEnd, len));
                }
                toggle.setText(plain[0] ? I18n.tr("Hide", "隠す") : I18n.tr("Show", "表示"));
            }
        });
        box.addView(toggle);

        LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = ThemeTokens.dp(context, 14);
        buttons.setLayoutParams(btnRowLp);

        TextView cancel = makeKeyDialogButton(I18n.tr("Cancel", "やめる"), theme.text,
                ThemeTokens.makeRoundedBg(context, theme.surfaceAlt, theme.border, 12, 1));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                keyDialog.dismiss();
            }
        });
        buttons.addView(cancel);

        TextView save = makeKeyDialogButton(I18n.tr("Save", "保存"), theme.accentFg,
                ThemeTokens.makeRoundedBg(context, theme.accentBg, theme.accentBg, 12, 0));
        ((LinearLayout.LayoutParams) save.getLayoutParams()).leftMargin = ThemeTokens.dp(context, 8);
        final Runnable doSave = new Runnable() {
            @Override
            public void run() {
                saveApiKeyFromDialog(keyDialog, provider, input.getText().toString());
            }
        };
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSave.run();
            }
        });
        buttons.addView(save);
        box.addView(buttons);

        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                boolean isAction = actionId == EditorInfo.IME_ACTION_DONE;
                boolean isEnter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                if (isAction || isEnter) {
                    if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) {
                        doSave.run();
                    }
                    return true;
                }
                return false;
            }
        });
        input.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_ENTER && event != null) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        doSave.run();
                    }
                    return true;
                }
                return false;
            }
        });

        keyDialog.setContentView(box);
        keyDialog.setCanceledOnTouchOutside(true);
        Window w = keyDialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            int width = Math.min(dm.widthPixels - ThemeTokens.dp(context, 32), ThemeTokens.dp(context, 420));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        keyDialog.show();
    }

    private TextView makeKeyDialogButton(String label, int color, android.graphics.drawable.Drawable bg) {
        TextView b = new TextView(context);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        b.setTextColor(color);
        b.setGravity(Gravity.CENTER);
        b.setPadding(ThemeTokens.dp(context, 16), ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 16), ThemeTokens.dp(context, 10));
        b.setClickable(true);
        ThemeTokens.setBg(b, bg);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private void saveApiKeyFromDialog(final Dialog keyDialog, final ProviderType provider, String typed) {
        String stored = prefManager.getApiKey(provider.id);
        final String input = typed == null ? "" : typed.trim();
        switch (ApiKeyText.saveAction(input, stored)) {
            case ApiKeyText.SAVE_KEY:
                prefManager.setApiKey(provider.id, input);
                keyDialog.dismiss();
                refreshApiKeyStatus();
                Toast.makeText(context, I18n.tr("Saved", "保存しました"), Toast.LENGTH_SHORT).show();
                break;
            case ApiKeyText.SAVE_CONFIRM_DELETE:
                new AlertDialog.Builder(context)
                        .setMessage(I18n.tr("Delete the key?", "キーを消しますか？"))
                        .setPositiveButton(I18n.tr("Delete", "消す"), new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                prefManager.setApiKey(provider.id, "");
                                keyDialog.dismiss();
                                refreshApiKeyStatus();
                                Toast.makeText(context, I18n.tr("Deleted", "消しました"),
                                        Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton(I18n.tr("Cancel", "やめる"), null)
                        .show();
                break;
            default:
                keyDialog.dismiss();
                break;
        }
    }

    private void buildProxySection(LinearLayout parent) {
        parent.addView(createSectionHeader(I18n.tr("Network & Companion Proxy", "通信・コンパニオンプロキシ")));
        LinearLayout card = createSectionCard();

        card.addView(createFieldLabel(I18n.tr("Connection Mode", "接続モード")));
        LinearLayout modeRow = new LinearLayout(context);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.bottomMargin = ThemeTokens.dp(context, 10);
        modeRow.setLayoutParams(mrLp);

        String[] modeLabels = new String[]{
                I18n.tr("Auto", "自動"),
                I18n.tr("Direct", "直接"),
                I18n.tr("Proxy", "プロキシ")
        };
        proxyModePills = new TextView[proxyModeValues.length];
        for (int i = 0; i < proxyModeValues.length; i++) {
            final int mode = proxyModeValues[i];
            TextView pill = createSegmentPill(
                    modeLabels[i],
                    proxyModeDraft == mode,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (proxyModeDraft != mode) {
                                proxyModeDraft = mode;
                                persistToggleSettings();
                                updateSegmentPills(proxyModePills, proxyModeValues, proxyModeDraft);
                            }
                        }
                    },
                    i < proxyModeValues.length - 1);
            proxyModePills[i] = pill;
            modeRow.addView(pill);
        }
        card.addView(modeRow);

        card.addView(createFieldLabel(I18n.tr("Proxy URL", "プロキシ URL")));
        proxyUrlInput = createStyledEditText("http://192.168.1.15:8787", proxyUrlDraft);
        proxyUrlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams puLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        puLp.bottomMargin = ThemeTokens.dp(context, 10);
        proxyUrlInput.setLayoutParams(puLp);
        card.addView(proxyUrlInput);

        card.addView(createFieldLabel(I18n.tr("Proxy Token (X-Proxy-Token)", "プロキシトークン (X-Proxy-Token)")));
        // The explanation goes in a wrapping line under the field: a long hint in a
        // single-line EditText was cut mid-word on Android 2.3.
        proxyTokenInput = createStyledEditText("", proxyTokenDraft);
        proxyTokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(proxyTokenInput);
        TextView tokenHelp = new TextView(context);
        tokenHelp.setText(I18n.tr(
                "The token companion-proxy shows when it starts on the PC.",
                "PC で companion-proxy を起動したときに表示されるトークンです。"));
        tokenHelp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tokenHelp.setTextColor(theme.subText);
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ptLp.topMargin = ThemeTokens.dp(context, 4);
        ptLp.bottomMargin = ThemeTokens.dp(context, 10);
        tokenHelp.setLayoutParams(ptLp);
        card.addView(tokenHelp);

        card.addView(createToggleRow(
                I18n.tr("Delegated Auth Mode (Recommended)", "代理認証モード（推奨）"),
                I18n.tr("Use API keys stored on the proxy instead of sending them over LAN",
                        "端末から API キーを送らず、プロキシ側のキーを使用します"),
                delegateAuthDraft,
                new ToggleCallback() {
                    @Override
                    public boolean onToggle() {
                        delegateAuthDraft = !delegateAuthDraft;
                        persistToggleSettings();
                        return delegateAuthDraft;
                    }
                }));

        card.addView(createToggleRow(
                I18n.tr("Bypass Proxy for Local LAN", "LAN 内直結バイパス"),
                I18n.tr("Connect directly to private LAN hosts even in Always Proxy mode",
                        "「プロキシ」のときも、LAN 内のアドレスへは直接つなぎます"),
                bypassLanDraft,
                new ToggleCallback() {
                    @Override
                    public boolean onToggle() {
                        bypassLanDraft = !bypassLanDraft;
                        persistToggleSettings();
                        return bypassLanDraft;
                    }
                }));

        LinearLayout testRow = new LinearLayout(context);
        testRow.setOrientation(LinearLayout.HORIZONTAL);
        testRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = ThemeTokens.dp(context, 6);
        testRow.setLayoutParams(trLp);

        TextView testBtn = new TextView(context);
        testBtn.setText(testingProxy
                ? I18n.tr("Testing...", "テスト中...")
                : I18n.tr("Test Proxy (/health)", "プロキシ接続テスト (/health)"));
        testBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        testBtn.setTextColor(theme.text);
        testBtn.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 7),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 7));
        ThemeTokens.setBg(testBtn, ThemeTokens.makeRoundedBg(
                context, theme.surfaceAlt, theme.border, 10, 1));
        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runProxyHealthTest();
            }
        });
        testRow.addView(testBtn);
        card.addView(testRow);

        // Full width under the button so longer results and hints wrap at word breaks.
        proxyTestStatus = new TextView(context);
        proxyTestStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        proxyTestStatus.setTextColor(theme.subText);
        LinearLayout.LayoutParams ptsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ptsLp.topMargin = ThemeTokens.dp(context, 6);
        proxyTestStatus.setLayoutParams(ptsLp);
        card.addView(proxyTestStatus);

        parent.addView(card);
    }

    private void buildPasscodeSection(LinearLayout parent) {
        parent.addView(createSectionHeader(I18n.tr("Security (Passcode Lock)", "セキュリティ（パスコードロック）")));
        LinearLayout card = createSectionCard();

        passcodeStateTv = new TextView(context);
        passcodeStateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        passcodeStateTv.setTextColor(theme.text);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.bottomMargin = ThemeTokens.dp(context, 8);
        passcodeStateTv.setLayoutParams(stLp);
        card.addView(passcodeStateTv);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        passcodeInput = createStyledEditText("", "");
        passcodeInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passcodeInput.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        row.addView(passcodeInput);

        passcodeActionBtn = new TextView(context);
        passcodeActionBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        passcodeActionBtn.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 8));
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.leftMargin = ThemeTokens.dp(context, 8);
        passcodeActionBtn.setLayoutParams(abLp);
        passcodeActionBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handlePasscodeAction();
            }
        });
        row.addView(passcodeActionBtn);
        card.addView(row);

        passcodeStatus = new TextView(context);
        passcodeStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        passcodeStatus.setVisibility(View.GONE);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psLp.topMargin = ThemeTokens.dp(context, 6);
        passcodeStatus.setLayoutParams(psLp);
        card.addView(passcodeStatus);

        updatePasscodeSectionUi();

        parent.addView(card);
    }

    private void updatePasscodeSectionUi() {
        boolean hasLock = prefManager.hasPasscode();
        if (passcodeStateTv != null) {
            passcodeStateTv.setText(hasLock
                    ? I18n.tr("Status: Passcode lock enabled", "状態: パスコードロック有効")
                    : I18n.tr("Status: Not set", "状態: 未設定"));
        }
        if (passcodeInput != null) {
            passcodeInput.setText("");
            passcodeInput.setHint(hasLock
                    ? I18n.tr("Enter current passcode", "現在のパスコードを入力")
                    : I18n.tr("New passcode (4+ digits)", "新しいパスコード (4桁以上)"));
        }
        if (passcodeActionBtn != null) {
            passcodeActionBtn.setText(hasLock ? I18n.tr("Remove", "解除する") : I18n.tr("Set Lock", "設定する"));
            passcodeActionBtn.setTextColor(hasLock ? theme.errorText : theme.accentFg);
            ThemeTokens.setBg(passcodeActionBtn, ThemeTokens.makeRoundedBg(
                    context,
                    hasLock ? theme.surfaceAlt : theme.accentBg,
                    hasLock ? theme.border : theme.accentBg,
                    10,
                    1));
        }
    }

    private void buildDataSection(LinearLayout parent) {
        parent.addView(createSectionHeader(I18n.tr(
                "Data Management (API keys excluded)",
                "データ管理（API キーは除外されます）")));
        LinearLayout card = createSectionCard();

        card.addView(createActionButtonRow(
                I18n.tr("Export All History as JSON", "全履歴を JSON エクスポート"),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        if (listener != null) {
                            listener.onExportJsonRequested();
                        }
                    }
                },
                true));
        card.addView(createActionButtonRow(
                I18n.tr("Import History from JSON", "JSON インポート"),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        if (listener != null) {
                            listener.onImportJsonRequested();
                        }
                    }
                },
                true));
        card.addView(createActionButtonRow(
                I18n.tr("Export Current Thread as Markdown", "現在のスレッドを Markdown エクスポート"),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        if (listener != null) {
                            listener.onExportMarkdownRequested();
                        }
                    }
                },
                false));

        parent.addView(card);
    }

    /**
     * The "About" screen shared by all drawerdev apps (same order and headings). Kept at the
     * bottom of Settings. No links: the official site is shown as text and a QR code.
     */
    private void buildAboutSection(LinearLayout parent) {
        // Read every string first: below API 17 LocalizedText briefly changes the shared assets.
        String title, version, by, tagline, officialTitle, officialSite, officialNote,
                thisAppTitle, thisAppBody, thisAppVoice, reportTitle, reportCopy, reportWhere,
                reportUrl, otherTitle, otherMataoto, otherMataotoLite, otherKurakagi,
                licenseTitle, licenseBody, bundledTitle, bundledBody, appName;
        LocalizedText t = LocalizedText.open(context);
        try {
            appName = t.get(R.string.app_name);
            title = t.get(R.string.about_title);
            version = t.get(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE);
            by = t.get(R.string.about_by);
            tagline = t.get(R.string.about_tagline);
            officialTitle = t.get(R.string.about_official_title);
            officialSite = t.get(R.string.about_official_site);
            officialNote = t.get(R.string.about_official_note);
            thisAppTitle = t.get(R.string.about_this_app_title);
            thisAppBody = t.get(R.string.about_this_app_body);
            thisAppVoice = t.get(R.string.about_this_app_voice);
            reportTitle = t.get(R.string.about_report_title);
            reportCopy = t.get(R.string.about_report_copy);
            reportWhere = t.get(R.string.about_report_where);
            reportUrl = t.get(R.string.about_report_url);
            otherTitle = t.get(R.string.about_other_apps_title);
            otherMataoto = t.get(R.string.about_other_mataoto);
            otherMataotoLite = t.get(R.string.about_other_mataoto_lite);
            otherKurakagi = t.get(R.string.about_other_kurakagi);
            licenseTitle = t.get(R.string.about_license_title);
            licenseBody = t.get(R.string.about_license_body);
            bundledTitle = t.get(R.string.about_license_bundled_title);
            bundledBody = t.get(R.string.about_license_bundled_body);
        } finally {
            t.close();
        }

        parent.addView(createSectionHeader(title));
        LinearLayout card = createSectionCard();

        // App name and version
        TextView name = createAboutText(appName, 16, true, theme.text);
        card.addView(name);
        card.addView(createAboutText(version, 12, false, theme.subText));

        // by drawerdev
        TextView byTv = createAboutText(by, 13, true, theme.text);
        ((LinearLayout.LayoutParams) byTv.getLayoutParams()).topMargin = ThemeTokens.dp(context, 8);
        card.addView(byTv);
        card.addView(createAboutText(tagline, 12, false, theme.subText));

        // Official download: text and QR (not a link)
        card.addView(createAboutHeading(officialTitle));
        card.addView(createAboutText(officialSite, 14, true, theme.text));
        card.addView(createSiteQrView());
        card.addView(createAboutText(officialNote, 12, false, theme.subText));

        // About this app
        card.addView(createAboutHeading(thisAppTitle));
        card.addView(createAboutText(thisAppBody, 13, false, theme.text));
        card.addView(createAboutText(thisAppVoice, 12, false, theme.subText));

        // Report a problem
        card.addView(createAboutHeading(reportTitle));
        TextView copyBtn = createActionButtonRow(reportCopy, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onCopyErrorReportRequested();
                }
            }
        }, true);
        card.addView(copyBtn);
        card.addView(createAboutText(reportWhere, 12, false, theme.subText));
        card.addView(createAboutText(reportUrl, 12, false, theme.text));

        // Other apps
        card.addView(createAboutHeading(otherTitle));
        card.addView(createAboutText(otherMataoto, 13, false, theme.text));
        card.addView(createAboutText(otherMataotoLite, 13, false, theme.text));
        card.addView(createAboutText(otherKurakagi, 13, false, theme.text));

        // License
        card.addView(createAboutHeading(licenseTitle));
        card.addView(createAboutText(licenseBody, 13, false, theme.text));
        TextView bundledHead = createAboutText(bundledTitle, 12, true, theme.subText);
        ((LinearLayout.LayoutParams) bundledHead.getLayoutParams()).topMargin = ThemeTokens.dp(context, 6);
        card.addView(bundledHead);
        card.addView(createAboutText(bundledBody, 12, false, theme.subText));

        parent.addView(card);
    }

    private TextView createAboutHeading(String text) {
        TextView tv = createAboutText(text, 12, true, theme.subText);
        ((LinearLayout.LayoutParams) tv.getLayoutParams()).topMargin = ThemeTokens.dp(context, 14);
        ((LinearLayout.LayoutParams) tv.getLayoutParams()).bottomMargin = ThemeTokens.dp(context, 4);
        return tv;
    }

    private TextView createAboutText(String text, int sizeSp, boolean bold, int color) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        if (bold) {
            tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        }
        tv.setTextColor(color);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return tv;
    }

    /**
     * QR code for https://drawerdev.github.io/ (1 px per module, 4-module quiet zone included),
     * scaled up by a whole number with no filtering so the modules stay sharp. Always on a white
     * background so it scans in the dark theme too.
     */
    private View createSiteQrView() {
        ImageView iv = new ImageView(context);
        Bitmap src = BitmapFactory.decodeResource(context.getResources(), R.drawable.qr_drawerdev_site);
        if (src != null) {
            int target = ThemeTokens.dp(context, 140);
            int scale = Math.max(1, target / src.getWidth());
            Bitmap scaled = Bitmap.createScaledBitmap(
                    src, src.getWidth() * scale, src.getHeight() * scale, false);
            iv.setImageBitmap(scaled);
            if (scaled != src) {
                src.recycle();
            }
        }
        iv.setBackgroundColor(Color.WHITE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemeTokens.dp(context, 6);
        lp.bottomMargin = ThemeTokens.dp(context, 6);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        iv.setLayoutParams(lp);
        return iv;
    }

    private void handlePasscodeAction() {
        boolean currentlyLocked = prefManager.hasPasscode();
        String code = passcodeInput.getText().toString().trim();
        if (currentlyLocked) {
            if (prefManager.verifyPasscode(code)) {
                prefManager.clearPasscode();
                requestFocusOnHolder();
                updatePasscodeSectionUi();
                passcodeStatus.setVisibility(View.GONE);
            } else {
                passcodeStatus.setTextColor(theme.errorText);
                passcodeStatus.setText(I18n.tr("Incorrect passcode", "パスコードが一致しません"));
                passcodeStatus.setVisibility(View.VISIBLE);
            }
        } else {
            if (code.length() < 4) {
                passcodeStatus.setTextColor(theme.errorText);
                passcodeStatus.setText(I18n.tr("Enter at least 4 digits", "4桁以上の数字を入力してください"));
                passcodeStatus.setVisibility(View.VISIBLE);
                return;
            }
            prefManager.setPasscode(code);
            requestFocusOnHolder();
            updatePasscodeSectionUi();
            passcodeStatus.setVisibility(View.GONE);
        }
    }

    private void runProxyHealthTest() {
        if (testingProxy) {
            return;
        }
        syncVisibleInputsToDrafts();
        if (proxyUrlDraft.length() == 0) {
            proxyTestStatus.setTextColor(theme.errorText);
            proxyTestStatus.setText(I18n.tr("Enter Proxy URL first", "プロキシ URL を入力してください"));
            return;
        }
        testingProxy = true;
        proxyTestStatus.setTextColor(theme.subText);
        proxyTestStatus.setText(I18n.tr("Checking...", "接続確認中..."));

        final String testUrl = proxyUrlDraft;
        final String testToken = proxyTokenDraft;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String res = LlmDispatcher.testProxyHealth(context, testUrl, testToken);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            testingProxy = false;
                            proxyTestStatus.setTextColor(theme.text);
                            proxyTestStatus.setText(res != null && res.length() > 0
                                    ? res : I18n.tr("Connected OK", "接続 OK"));
                        }
                    });
                } catch (final Throwable t) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            testingProxy = false;
                            proxyTestStatus.setTextColor(theme.errorText);
                            String msg = t.getMessage();
                            proxyTestStatus.setText(msg != null && msg.length() > 0
                                    ? msg : I18n.tr("Connection failed", "接続失敗"));
                        }
                    });
                }
            }
        }, "proxy-health-test").start();
    }

    private void persistProviderSettings(ProviderType p) {
        if (p == null) {
            return;
        }
        String url = baseUrlsDraft.get(p.id);
        prefManager.setBaseUrl(p.id, (url != null && url.length() > 0) ? url : p.defaultBaseUrl);
    }

    private void persistToggleSettings() {
        I18n.setLanguageMode(languageDraft);
        prefManager.setLanguageMode(languageDraft);
        prefManager.setDarkTheme(darkThemeDraft);
        prefManager.setChatFontSizeSp(chatFontSizeDraft);
        prefManager.setMaxImageEdgePx(imageMaxEdgeDraft);
        prefManager.setHardKeyboardMode(hardKeyboardModeDraft);
        prefManager.setProxyMode(proxyModeDraft);
        prefManager.setProxyDelegatedAuth(delegateAuthDraft);
        prefManager.setProxyBypassLocal(bypassLanDraft);
        prefManager.setAiTitleEnabled(aiTitleDraft);
    }

    private void persistAllSettings() {
        syncVisibleInputsToDrafts();

        ProviderType[] providers = ProviderType.values();
        for (int i = 0; i < providers.length; i++) {
            persistProviderSettings(providers[i]);
        }

        persistToggleSettings();
        prefManager.setProxyUrl(proxyUrlDraft);
        prefManager.setProxyToken(proxyTokenDraft);
    }

    private void persistAndNotifyOnClose() {
        if (persistedOnClose) {
            return;
        }
        persistedOnClose = true;
        persistAllSettings();
        if (listener != null) {
            if (providerSwitched) {
                listener.onProviderChosen(selectedProvider);
            }
            listener.onSettingsSaved();
        }
    }

    private TextView createSectionHeader(String title) {
        TextView tv = new TextView(context);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        tv.setTextColor(theme.subText);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemeTokens.dp(context, 10);
        lp.bottomMargin = ThemeTokens.dp(context, 6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout createSectionCard() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 12));
        ThemeTokens.setBg(card, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 12, 1));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private TextView createFieldLabel(String label) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(theme.subText);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeTokens.dp(context, 4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private EditText createStyledEditText(String hint, String value) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setText(value != null ? value : "");
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        et.setTextColor(theme.text);
        et.setHintTextColor(theme.subText);
        et.setSingleLine(true);
        et.setSelectAllOnFocus(false);
        ThemeTokens.enableHideKeyboardOnEnter(et, focusHolder);
        et.setPadding(
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 8));
        ThemeTokens.setBg(et, ThemeTokens.makeRoundedBg(context, theme.bg, theme.border, 10, 1));
        return et;
    }

    private void applySegmentPillStyle(TextView tv, boolean active) {
        tv.setTextColor(active ? theme.accentFg : theme.text);
        ThemeTokens.setBg(tv, ThemeTokens.makeRoundedBg(
                context,
                active ? theme.accentBg : theme.surfaceAlt,
                active ? theme.accentBg : theme.border,
                10,
                1));
    }

    private void updateSegmentPills(TextView[] pills, int[] values, int selectedValue) {
        if (pills == null || values == null) {
            return;
        }
        for (int i = 0; i < pills.length && i < values.length; i++) {
            applySegmentPillStyle(pills[i], values[i] == selectedValue);
        }
    }

    private TextView createSegmentPill(
            String text,
            boolean active,
            View.OnClickListener clickListener,
            boolean addRightMargin) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        // Pills share the row equally; on narrow 2.3 screens 10dp side padding split
        // "Medium" over two lines. Keep labels on one line and trim the padding.
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(
                ThemeTokens.dp(context, 4),
                ThemeTokens.dp(context, 7),
                ThemeTokens.dp(context, 4),
                ThemeTokens.dp(context, 7));
        applySegmentPillStyle(tv, active);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        if (addRightMargin) {
            lp.rightMargin = ThemeTokens.dp(context, 6);
        }
        tv.setLayoutParams(lp);
        tv.setOnClickListener(clickListener);
        return tv;
    }

    private void applyToggleBadgeStyle(TextView pill, boolean enabled) {
        pill.setText(enabled ? "ON" : "OFF");
        pill.setTextColor(enabled ? theme.accentFg : theme.subText);
        ThemeTokens.setBg(pill, ThemeTokens.makeRoundedBg(
                context,
                enabled ? theme.accentBg : theme.surfaceAlt,
                enabled ? theme.accentBg : theme.border,
                12,
                1));
    }

    private LinearLayout createToggleRow(
            String title,
            String subtitle,
            boolean enabled,
            final ToggleCallback toggleCallback) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ThemeTokens.dp(context, 6), 0, ThemeTokens.dp(context, 6));

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        TextView t = new TextView(context);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(theme.text);
        textCol.addView(t);

        TextView s = new TextView(context);
        s.setText(subtitle);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        s.setTextColor(theme.subText);
        textCol.addView(s);
        row.addView(textCol);

        final TextView pill = new TextView(context);
        pill.setGravity(Gravity.CENTER);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        pill.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        pill.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 5),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 5));
        applyToggleBadgeStyle(pill, enabled);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.leftMargin = ThemeTokens.dp(context, 10);
        pill.setLayoutParams(pLp);
        row.addView(pill);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (toggleCallback != null) {
                    applyToggleBadgeStyle(pill, toggleCallback.onToggle());
                }
            }
        });
        return row;
    }

    private TextView createActionButtonRow(String label, View.OnClickListener onClick, boolean bottomMargin) {
        TextView btn = new TextView(context);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTextColor(theme.text);
        btn.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 9),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 9));
        ThemeTokens.setBg(btn, ThemeTokens.makeRoundedBg(
                context, theme.surfaceAlt, theme.border, 10, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (bottomMargin) {
            lp.bottomMargin = ThemeTokens.dp(context, 8);
        }
        btn.setLayoutParams(lp);
        btn.setOnClickListener(onClick);
        return btn;
    }
}
