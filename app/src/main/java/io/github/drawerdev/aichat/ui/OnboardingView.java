package io.github.drawerdev.aichat.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.drawerdev.aichat.SignInService;
import io.github.drawerdev.aichat.compat.ClipboardHelper;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.net.LlmDispatcher;
import io.github.drawerdev.aichat.onboarding.CallbackServer;
import io.github.drawerdev.aichat.onboarding.OnboardingLogic;
import io.github.drawerdev.aichat.onboarding.OpenRouterAuth;
import io.github.drawerdev.aichat.onboarding.Pkce;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.util.I18n;

import java.io.IOException;
import java.security.SecureRandom;

/**
 * The first-run overlay: a welcome step and a sign-in step (OpenRouter on Android 5.0 and
 * above, a Google Gemini key on Android 5.1 and below). Never logs or shows the key, the OAuth
 * code or the code verifier.
 */
public final class OnboardingView extends ScrollView {
    public interface Host {
        /** "Use my own key": mark onboarding done, hide this view and open the settings. */
        void onOwnKeyChosen();

        /** The OpenRouter key is saved. */
        void onOpenRouterReady();

        /** The Gemini key is saved and works. */
        void onGeminiReady(String chosenModelId);

        /** The key is saved; stop waiting for the model list and show the chat screen. */
        void onSkipModelWait();

        /** Step 2 appeared or went away (drives the back button). */
        void onStep2Changed(boolean onStep2);
    }

    private static final String RETURN_URL = "io.github.drawerdev.aichat://return";
    /** How long the loopback receiver waits; new accounts can take a while to sign up. */
    private static final long CALLBACK_TIMEOUT_MS = 30L * 60L * 1000L;
    private static final int MAX_CONTENT_DP = 420;

    private final Activity act;
    private final SecurePrefManager prefs;
    private final LlmDispatcher dispatcher;
    private final ThemeTokens theme;
    private final Host host;
    private final boolean gemini;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SecureRandom random = new SecureRandom();

    private final FrameLayout holder;
    private int step = 1;
    private boolean destroyed = false;
    private String pendingCode;
    private long pendingCodeAt;
    private boolean hostResumed = false;
    /** Bumped whenever an attempt ends, so late answers are ignored. */
    private int attempt = 0;

    private CallbackServer server;
    private String verifier;
    private String oauthState;
    private String challenge;

    private TextView statusView;
    private TextView geminiStartBtn;
    private EditText geminiKeyInput;
    private boolean checking = false;
    private static final int WAIT_NONE = 0;
    private static final int WAIT_EXCHANGE = 1;
    private static final int WAIT_MODEL = 2;
    private static final int WAIT_GEMINI = 3;
    private int waiting = WAIT_NONE;
    private Dialog headlessDialog;

    public OnboardingView(Activity activity, SecurePrefManager prefs, LlmDispatcher dispatcher,
                          ThemeTokens theme, boolean geminiFlow, Host host) {
        super(activity);
        this.act = activity;
        this.prefs = prefs;
        this.dispatcher = dispatcher;
        this.theme = theme;
        this.gemini = geminiFlow;
        this.host = host;

        setFillViewport(true);
        setBackgroundColor(theme.bg);
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(true);

        holder = new FrameLayout(activity);
        addView(holder, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        showWelcome(null);
    }

    public boolean isOnStep2() {
        return step == 2;
    }

    /** Handles the back button; true when it was used (step 2 goes back to step 1). */
    public boolean onBack() {
        if (waiting == WAIT_MODEL) {
            host.onSkipModelWait();
            return true;
        }
        if (step == 2) {
            cancelStep2();
            return true;
        }
        return false;
    }

    /** MainActivity calls this from onResume/onPause (and once right after creating the view). */
    public void setHostResumed(boolean resumed) {
        hostResumed = resumed;
        if (resumed) {
            tryPendingExchange();
        }
    }

    private void tryPendingExchange() {
        if (pendingCode == null || destroyed || step != 2) {
            return;
        }
        int d = OnboardingLogic.exchangeDecision(hostResumed, pendingCodeAt, SystemClock.elapsedRealtime());
        if (d == OnboardingLogic.EXCHANGE_NOW) {
            String c = pendingCode;
            pendingCode = null;
            exchange(c);
        } else if (d == OnboardingLogic.EXCHANGE_EXPIRED) {
            pendingCode = null;
            endLogin();
            setStatus(timedOutText());
        }
    }

    /** Picks up a sign-in that was in progress when the process ended. Call once, after adding the view. */
    public void resumeIfPending() {
        if (gemini || step != 1) {
            return;
        }
        String v = prefs.getPendingLoginVerifier();
        String s = prefs.getPendingLoginState();
        int port = prefs.getPendingLoginPort();
        long started = prefs.getPendingLoginStartedAt();
        String key = prefs.getApiKey(OnboardingLogic.OPENROUTER_PROVIDER_ID);
        boolean hasKey = key != null && key.length() > 0;
        switch (OnboardingLogic.resumeDecision(hasKey, v, s, port, started, System.currentTimeMillis())) {
            case OnboardingLogic.RESUME_CLEAR:
                prefs.clearPendingOpenRouterLogin();
                break;
            case OnboardingLogic.RESUME_EXPIRED:
                prefs.clearPendingOpenRouterLogin();
                showWelcome(timedOutText());
                break;
            case OnboardingLogic.RESUME_OK:
                attempt++;
                pendingCode = null;
                verifier = v;
                oauthState = s;
                challenge = Pkce.codeChallengeS256(v);
                if (startReceiver(port) < 0) {
                    endLogin();
                    showWelcome(timedOutText());
                    return;
                }
                SignInService.start(act);
                // The browser is already open on its failed redirect; do not open it again.
                showOpenRouterStep(true);
                break;
            default:
                break;
        }
    }

    private static String timedOutText() {
        return I18n.tr("Sign-in timed out. Please start again.",
                "時間切れになりました。もう一度始めてください");
    }

    public void destroy() {
        destroyed = true;
        pendingCode = null;
        attempt++;
        stopServer();
        // The saved sign-in stays: the screen may come back.
        SignInService.stop(act);
        dismissHeadless();
        main.removeCallbacksAndMessages(null);
    }

    // ---- Step 1 ----

    private void showWelcome(String notice) {
        waiting = WAIT_NONE;
        pendingCode = null;
        boolean wasStep2 = step == 2;
        step = 1;
        statusView = null;
        geminiStartBtn = null;
        geminiKeyInput = null;
        LinearLayout col = newColumn();

        col.addView(ghost());
        col.addView(text(I18n.tr("Welcome to HauntChat", "HauntChat へようこそ"),
                22, theme.text, true, Gravity.CENTER, 0, 12, 0, 0));
        col.addView(text(I18n.tr("Talk to AI, even on an old phone", "古いスマホでも、AI と話せます"),
                14, theme.subText, false, Gravity.CENTER, 0, 6, 0, 18));

        String[] lines;
        if (gemini) {
            lines = new String[]{
                    I18n.tr("Uses Google Gemini's free tier, an outside service with limits",
                            "外部のサービス「Google Gemini」の無料枠を使います（上限あり）"),
                    I18n.tr("You create the key on another phone or a computer",
                            "キーは、別のスマホか PC で作ります"),
                    I18n.tr("Your chats never pass through the developer", "会話は作者を通りません")
            };
        } else {
            lines = new String[]{
                    I18n.tr("Uses OpenRouter, an outside service with a free daily limit",
                            "外部のサービス「OpenRouter」の無料枠を使います（上限あり）"),
                    I18n.tr("No need to copy a key", "キーのコピーは要りません"),
                    I18n.tr("Your chats never pass through the developer", "会話は作者を通りません")
            };
        }
        LinearLayout card = newCard();
        for (int i = 0; i < lines.length; i++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                rowLp.topMargin = dp(10);
            }
            row.setLayoutParams(rowLp);
            TextView mark = text("\u2713", 15, theme.text, true, Gravity.LEFT, 0, 0, 0, 0);
            mark.setLayoutParams(new LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(mark);
            TextView body = text(lines[i], 14, theme.text, false, Gravity.LEFT, 0, 0, 0, 0);
            body.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(body);
            card.addView(row);
        }
        col.addView(card);
        if (notice != null) {
            addStatusView(col);
            setStatus(notice);
        }

        TextView primary = primaryButton(gemini
                ? I18n.tr("Start with a free Gemini key", "Gemini の無料キーで始める")
                : I18n.tr("Start free with OpenRouter", "OpenRouter で無料で始める"));
        primary.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (gemini) {
                    showGeminiStep();
                } else {
                    startOpenRouterLogin();
                }
            }
        });
        LinearLayout.LayoutParams pLp = (LinearLayout.LayoutParams) primary.getLayoutParams();
        pLp.topMargin = dp(20);
        col.addView(primary);
        col.addView(text(gemini
                        ? I18n.tr("Made with your Google account (18+)", "Google のアカウントで作ります（18 歳以上）")
                        : I18n.tr("Opens the OpenRouter website", "OpenRouter のサイトが開きます"),
                12, theme.subText, false, Gravity.CENTER, 0, 6, 0, 0));

        TextView own = secondaryButton(I18n.tr("Use my own key", "自分のキーを使う"));
        own.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.onOwnKeyChosen();
            }
        });
        ((LinearLayout.LayoutParams) own.getLayoutParams()).topMargin = dp(14);
        col.addView(own);

        col.addView(text(gemini
                        ? I18n.tr("On the free tier, Google may use your input to improve its products, and people may read it. Don't send personal information.",
                        "無料枠では、入力を Google が改善に使い、人が読むことがあります。個人の情報は送らないでください")
                        : I18n.tr("Free models may use your input for training. Don't send personal information.",
                        "無料のモデルは、入力を学習に使うことがあります。個人の情報は送らないでください"),
                12, theme.subText, false, Gravity.CENTER, 0, 20, 0, 0));
        setColumn(col);
        if (wasStep2) {
            host.onStep2Changed(false);
        }
    }

    // ---- Step 2: OpenRouter ----

    private void startOpenRouterLogin() {
        attempt++;
        pendingCode = null;
        stopServer();
        verifier = Pkce.newCodeVerifier(random);
        oauthState = Pkce.newState(random);
        challenge = Pkce.codeChallengeS256(verifier);
        final String myState = oauthState;

        int port = startReceiver(0);
        if (port > 0) {
            prefs.savePendingOpenRouterLogin(verifier, oauthState, port, System.currentTimeMillis());
        }
        SignInService.start(act);

        showOpenRouterStep(false);
        if (port < 0) {
            // No local receiver: the paste-the-code way still works.
            showHeadlessDialog();
            return;
        }
        try {
            String url = OpenRouterAuth.buildAuthUrl(port, challenge, myState);
            // In its own task: a browser on top of ours would hide this screen when the app is reopened.
            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            showHeadlessDialog();
        }
    }

    /** Starts the local receiver for the current attempt; returns its port, or -1 when it can't. */
    private int startReceiver(int port) {
        final int myAttempt = attempt;
        try {
            CallbackServer s = new CallbackServer(oauthState, new CallbackServer.Listener() {
                @Override
                public void onCode(final String code) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            onServerCode(code, myAttempt);
                        }
                    });
                }

                @Override
                public void onTimeout() {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!destroyed && step == 2 && attempt == myAttempt) {
                                endLogin();
                                setStatus(timedOutText());
                            }
                        }
                    });
                }
            }, returnPageHtml());
            int bound = s.start(port, CALLBACK_TIMEOUT_MS);
            server = s;
            return bound;
        } catch (IOException e) {
            server = null;
            return -1;
        }
    }

    private void showOpenRouterStep(boolean resumed) {
        boolean wasStep1 = step == 1;
        step = 2;
        LinearLayout col = newColumn();
        col.addView(ghost());
        col.addView(text(I18n.tr("Signing in with your browser", "ブラウザーでログイン中"),
                22, theme.text, true, Gravity.CENTER, 0, 12, 0, 0));
        col.addView(text(I18n.tr("When you're done, come back to HauntChat",
                        "終わったら、HauntChat に戻ってください"),
                14, theme.subText, false, Gravity.CENTER, 0, 6, 0, 18));

        LinearLayout card = newCard();
        addNumbered(card, 1, I18n.tr("Sign in to OpenRouter (sign up if it's your first time)",
                "OpenRouter にログイン（初めてなら登録）"), false);
        addNumbered(card, 2, I18n.tr("If OpenRouter asks you to buy credits, you don't need to: tap \"Maybe later!\" at the bottom",
                "OpenRouter のお金の画面が出たら、買わずに、いちばん下の「Maybe later!」を押す"), true);
        addNumbered(card, 3, I18n.tr("Scroll down and tap \"Authorize\" on the right", "下に送って、右の「Authorize」を押す"), true);
        addNumbered(card, 4, I18n.tr("Return to HauntChat", "HauntChat に戻る"), true);
        col.addView(card);
        if (resumed) {
            col.addView(text(I18n.tr("In the browser, tap \"Try again\" or reload the page.",
                    "ブラウザーで「再試行」を押すか、ページを読み込み直してください"),
                    14, theme.text, true, Gravity.CENTER, 0, 14, 0, 0));
        }

        addStatusView(col);

        TextView noBrowser = text(I18n.tr("Trouble with the browser?", "ブラウザーでうまくいかないとき"),
                14, theme.text, false, Gravity.CENTER, 0, 18, 0, 0);
        noBrowser.setPaintFlags(noBrowser.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        noBrowser.setPadding(dp(8), dp(10), dp(8), dp(10));
        noBrowser.setClickable(true);
        noBrowser.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHeadlessDialog();
            }
        });
        col.addView(noBrowser);

        TextView cancel = secondaryButton(I18n.tr("Cancel", "やめる"));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelStep2();
            }
        });
        ((LinearLayout.LayoutParams) cancel.getLayoutParams()).topMargin = dp(8);
        col.addView(cancel);
        setColumn(col);
        if (wasStep1) {
            host.onStep2Changed(true);
        }
    }

    private void onServerCode(String code, int myAttempt) {
        if (destroyed || step != 2 || attempt != myAttempt) {
            return;
        }
        stopServer();
        pendingCode = code;
        pendingCodeAt = SystemClock.elapsedRealtime();
        try {
            act.startActivity(io.github.drawerdev.aichat.ReturnActivity.bringToFrontIntent(act));
        } catch (Exception ignored) {
            // Android 10+ may block this from the background; the link on the page covers it.
        }
        tryPendingExchange();
    }

    private void exchange(final String code) {
        stopServer();
        final int myAttempt = attempt;
        final String v = verifier;
        waiting = WAIT_EXCHANGE;
        showWaiting(I18n.tr("Getting your key…", "キーを受け取っています…"), true);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final OpenRouterAuth.ExchangeResult r = OpenRouterAuth.exchange(act, code, v);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed || step != 2 || attempt != myAttempt) {
                            return;
                        }
                        if (r.ok && r.key != null) {
                            attempt++;
                            verifier = null;
                            oauthState = null;
                            challenge = null;
                            endLogin();
                            prefs.setApiKey(OnboardingLogic.OPENROUTER_PROVIDER_ID, r.key);
                            waiting = WAIT_MODEL;
                            host.onOpenRouterReady();
                        } else {
                            waiting = WAIT_NONE;
                            endLogin();
                            // The receiver is closed now, so the "reload the page" line would mislead.
                            showOpenRouterStep(false);
                            String d = OpenRouterAuth.failureDetail(r.httpStatus, r.reason);
                            String n = d != null ? I18n.tr(" (" + d + ")", "（" + d + "）") : "";
                            setStatus(I18n.tr("Couldn't confirm the sign-in" + n + ". Please try again.",
                                    "ログインを確かめられませんでした" + n + "。もう一度試してください"));
                        }
                    }
                });
            }
        }, "HauntChat-OAuthExchange");
        t.setDaemon(true);
        t.start();
    }

    private void cancelStep2() {
        attempt++;
        pendingCode = null;
        endLogin();
        dismissHeadless();
        verifier = null;
        oauthState = null;
        challenge = null;
        waiting = WAIT_NONE;
        showWelcome(null);
    }

    /** The "please wait" screen shown while the key is fetched or checked. */
    private void showWaiting(String title, final boolean openRouter) {
        // The key field goes away here, so put the keyboard away with it.
        View focused = act.getCurrentFocus();
        if (focused != null) {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
        }
        LinearLayout col = newColumn();
        col.addView(ghost());
        col.addView(text(title, 22, theme.text, true, Gravity.CENTER, 0, 12, 0, 0));
        ProgressBar bar = new ProgressBar(act, null, theme.isDark
                ? android.R.attr.progressBarStyle
                : android.R.attr.progressBarStyleInverse);
        bar.setIndeterminate(true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        blp.topMargin = dp(16);
        blp.bottomMargin = dp(18);
        col.addView(bar, blp);
        TextView cancel = secondaryButton(I18n.tr("Cancel", "やめる"));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelWaiting();
            }
        });
        ((LinearLayout.LayoutParams) cancel.getLayoutParams()).topMargin = dp(8);
        col.addView(cancel);
        statusView = null;
        setColumn(col);
    }

    private void cancelWaiting() {
        if (waiting == WAIT_MODEL) {
            host.onSkipModelWait();
        } else if (waiting == WAIT_EXCHANGE || waiting == WAIT_GEMINI) {
            waiting = WAIT_NONE;
            cancelStep2();
        }
    }

    /** The sign-in is over: close the receiver and the service, and forget what was saved. */
    private void endLogin() {
        stopServer();
        SignInService.stop(act);
        prefs.clearPendingOpenRouterLogin();
    }

    private void stopServer() {
        CallbackServer s = server;
        server = null;
        if (s != null) {
            s.stop();
        }
    }

    private void dismissHeadless() {
        if (headlessDialog != null) {
            try {
                headlessDialog.dismiss();
            } catch (Exception ignored) {
            }
            headlessDialog = null;
        }
    }

    private String returnPageHtml() {
        String heading = esc(I18n.tr("Please return to HauntChat", "HauntChat に戻ってください"));
        String label = esc(I18n.tr("Return to HauntChat", "HauntChat に戻る"));
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>HauntChat</title></head>"
                + "<body style=\"background:#000;color:#fff;font-family:sans-serif;text-align:center;padding:48px 16px\">"
                + "<h1 style=\"font-size:24px\">" + heading + "</h1>"
                + "<p style=\"margin-top:32px\"><a href=\"" + RETURN_URL + "\" "
                + "style=\"color:#fff;font-size:22px;font-weight:bold\">" + label + "</a></p>"
                + "</body></html>";
    }

    private static String esc(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&') {
                sb.append("&amp;");
            } else if (c == '<') {
                sb.append("&lt;");
            } else if (c == '>') {
                sb.append("&gt;");
            } else if (c == '"') {
                sb.append("&quot;");
            } else if (c == '\'') {
                sb.append("&#39;");
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    // ---- "Trouble with the browser?" ----

    private void showHeadlessDialog() {
        if (challenge == null) {
            return;
        }
        dismissHeadless();
        final Dialog dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        ThemeTokens.setBg(box, ThemeTokens.makeRoundedBg(act, theme.surface, theme.border, 16, 1));

        box.addView(text(I18n.tr("Sign in on another device", "別の機器でログインする"),
                17, theme.text, true, Gravity.LEFT, 0, 0, 0, 0));
        box.addView(text(I18n.tr("Open this page on another phone or a computer, sign in, then paste the code it shows here. The code expires in 10 minutes.",
                        "別のスマホか PC で次のページを開いてログインし、表示されたコードをここに貼ってください。コードは 10 分で切れます。"),
                13, theme.subText, false, Gravity.LEFT, 0, 8, 0, 10));

        final String url = OpenRouterAuth.buildHeadlessAuthUrl(challenge);
        TextView urlView = text(url, 12, theme.text, false, Gravity.LEFT, 0, 0, 0, 0);
        urlView.setPadding(dp(10), dp(8), dp(10), dp(8));
        ThemeTokens.setBg(urlView, ThemeTokens.makeRoundedBg(act, theme.bg, theme.border, 10, 1));
        if (Build.VERSION.SDK_INT >= 11) {
            urlView.setTextIsSelectable(true);
        }
        box.addView(urlView);

        TextView copy = secondaryButton(I18n.tr("Copy", "コピー"));
        LinearLayout.LayoutParams copyLp = (LinearLayout.LayoutParams) copy.getLayoutParams();
        copyLp.topMargin = dp(8);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardHelper.copyText(act, url);
                Toast.makeText(act, I18n.tr("Copied", "コピーしました"), Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(copy);

        final EditText codeInput = newInput(false, I18n.tr("Paste the code shown", "表示されたコードを貼る"));
        LinearLayout codeBox = labeled(I18n.tr("Code", "コード"), codeInput);
        ((LinearLayout.LayoutParams) codeBox.getLayoutParams()).topMargin = dp(12);
        box.addView(codeBox);

        LinearLayout buttons = new LinearLayout(act);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(12);
        buttons.setLayoutParams(bLp);
        TextView cancel = secondaryButton(I18n.tr("Cancel", "やめる"));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        cLp.rightMargin = dp(6);
        cancel.setLayoutParams(cLp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        final TextView start = primaryButton(I18n.tr("Start", "始める"));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        sLp.leftMargin = dp(6);
        start.setLayoutParams(sLp);
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String code = OpenRouterAuth.normalizePastedCode(codeInput.getText().toString());
                if (code == null) {
                    return;
                }
                dialog.dismiss();
                if (!destroyed && step == 2) {
                    exchange(code);
                }
            }
        });
        buttons.addView(cancel);
        buttons.addView(start);
        box.addView(buttons);

        ScrollView sv = new ScrollView(act);
        sv.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int width = Math.min((int) (dm.widthPixels * 0.94f), dp(480));
        int height = Math.min((int) (dm.heightPixels * 0.90f), dp(640));
        DialogFrame.install(dialog, sv, width, height, WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                if (headlessDialog == dialog) {
                    headlessDialog = null;
                }
            }
        });
        headlessDialog = dialog;
        dialog.show();
    }

    // ---- Step 2: Gemini key ----

    private void showGeminiStep() {
        boolean wasStep1 = step == 1;
        step = 2;
        checking = false;
        LinearLayout col = newColumn();
        col.addView(ghost());
        col.addView(text(I18n.tr("Create a key, then enter it here", "キーを作って、ここに入れます"),
                22, theme.text, true, Gravity.CENTER, 0, 12, 0, 18));

        LinearLayout card = newCard();
        addNumbered(card, 1, I18n.tr("On another phone or a computer, open this page and sign in with Google",
                "別のスマホか PC で、次のページを開いて Google でログイン"), false);
        TextView page = text("aistudio.google.com/api-keys", 19, theme.text, true,
                Gravity.LEFT, 34, 6, 0, 0);
        if (Build.VERSION.SDK_INT >= 11) {
            page.setTextIsSelectable(true);
        }
        card.addView(page);
        addNumbered(card, 2, I18n.tr("Copy your key (if there is none, tap \"Create API key\")",
                "キーをコピーする（無ければ「Create API key」を押す）"), true);
        addNumbered(card, 3, I18n.tr("Enter it below. If you type it, upper and lower case matter.",
                "下の欄に入れる。打つときは大文字と小文字に気をつけて"), true);
        col.addView(card);

        geminiKeyInput = newInput(true, I18n.tr("Paste or type your key here", "ここにキーを貼るか、打ち込む"));
        LinearLayout keyBox = labeled(I18n.tr("API key", "API キー"), geminiKeyInput);
        ((LinearLayout.LayoutParams) keyBox.getLayoutParams()).topMargin = dp(16);
        col.addView(keyBox);

        addStatusView(col);

        geminiStartBtn = primaryButton(I18n.tr("Start", "始める"));
        ((LinearLayout.LayoutParams) geminiStartBtn.getLayoutParams()).topMargin = dp(14);
        geminiStartBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startGeminiCheck();
            }
        });
        col.addView(geminiStartBtn);

        TextView cancel = secondaryButton(I18n.tr("Cancel", "やめる"));
        ((LinearLayout.LayoutParams) cancel.getLayoutParams()).topMargin = dp(8);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelStep2();
            }
        });
        col.addView(cancel);
        setColumn(col);
        if (wasStep1) {
            host.onStep2Changed(true);
        }
    }

    private void startGeminiCheck() {
        if (checking || geminiKeyInput == null) {
            return;
        }
        final String key = geminiKeyInput.getText().toString().trim();
        if (key.length() == 0) {
            return;
        }
        final String gid = ProviderType.GEMINI.id;
        final String oldKey = prefs.getApiKey(gid);
        prefs.setApiKey(gid, key);
        checking = true;
        waiting = WAIT_GEMINI;
        showWaiting(I18n.tr("Checking your key…", "キーを確かめています…"), false);
        final int myAttempt = attempt;
        dispatcher.checkModelsAccess(ProviderType.GEMINI, new LlmDispatcher.KeyCheckCallback() {
            @Override
            public void onResult(boolean ok, int httpStatus, boolean handshakeRefused, String message,
                                 java.util.List<String> modelIds) {
                boolean stale = destroyed || step != 2 || attempt != myAttempt;
                if (ok && !stale) {
                    checking = false;
                    waiting = WAIT_NONE;
                    host.onGeminiReady(OnboardingLogic.chooseGeminiModel(modelIds));
                    return;
                }
                prefs.setApiKey(gid, oldKey != null ? oldKey : "");
                if (stale) {
                    return;
                }
                checking = false;
                waiting = WAIT_NONE;
                showGeminiStep();
                if (geminiKeyInput != null) {
                    geminiKeyInput.setText(key);
                    geminiKeyInput.setSelection(key.length());
                }
                setStatus(OnboardingLogic.geminiKeyCheckError(httpStatus, handshakeRefused, message));
            }
        });
    }

    // ---- View helpers ----

    private static void setDim(View v, boolean dim) {
        if (Build.VERSION.SDK_INT >= 11) {
            v.setAlpha(dim ? 0.5f : 1f);
        }
    }

    private int dp(int v) {
        return ThemeTokens.dp(act, v);
    }

    private void setStatus(String msg) {
        if (statusView == null) {
            return;
        }
        if (msg == null || msg.length() == 0) {
            statusView.setVisibility(View.GONE);
        } else {
            statusView.setText(msg);
            statusView.setVisibility(View.VISIBLE);
        }
    }

    private void addStatusView(LinearLayout col) {
        statusView = text("", 13, theme.errorText, false, Gravity.CENTER, 0, 14, 0, 0);
        statusView.setVisibility(View.GONE);
        col.addView(statusView);
    }

    private void addNumbered(LinearLayout card, int n, String body, boolean spaced) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (spaced) {
            rowLp.topMargin = dp(12);
        }
        row.setLayoutParams(rowLp);
        TextView num = text(String.valueOf(n), 15, theme.text, true, Gravity.LEFT, 0, 0, 0, 0);
        num.setLayoutParams(new LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(num);
        TextView t = text(body, 14, theme.text, false, Gravity.LEFT, 0, 0, 0, 0);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(t);
        card.addView(row);
    }

    private LinearLayout labeled(String label, EditText et) {
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(text(label, 13, theme.subText, false, Gravity.LEFT, 0, 0, 0, 6));
        wrap.addView(et);
        return wrap;
    }

    private EditText newInput(boolean keyField, String hint) {
        final EditText et = new EditText(act);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        et.setHint(hint);
        ThemeTokens.styleInputField(act, theme, et, true);
        et.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (keyField) {
            // Enter (hardware or soft keyboard) means "Start"; it never adds a line break.
            et.setImeOptions(EditorInfo.IME_ACTION_DONE);
            et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                @Override
                public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                    boolean isAction = actionId == EditorInfo.IME_ACTION_DONE;
                    boolean isEnter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                    if (isAction || isEnter) {
                        if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) {
                            startGeminiCheck();
                        }
                        return true;
                    }
                    return false;
                }
            });
            et.setOnKeyListener(new View.OnKeyListener() {
                @Override
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (keyCode == KeyEvent.KEYCODE_ENTER && event != null) {
                        if (event.getAction() == KeyEvent.ACTION_DOWN) {
                            startGeminiCheck();
                        }
                        return true;
                    }
                    return false;
                }
            });
        }
        return et;
    }

    private View ghost() {
        android.widget.ImageView iv = new android.widget.ImageView(act);
        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        iv.setImageDrawable(IconFactory.createGhostEmblem(act, 64, theme.isDark));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        iv.setLayoutParams(lp);
        return iv;
    }

    private TextView text(String s, int sp, int color, boolean bold, int gravity,
                          int leftDp, int topDp, int rightDp, int bottomDp) {
        TextView tv = new TextView(act);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) {
            tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        }
        tv.setGravity(gravity);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(leftDp), dp(topDp), dp(rightDp), dp(bottomDp));
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout newCard() {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        ThemeTokens.setBg(card, ThemeTokens.makeRoundedBg(act, theme.surface, theme.border, 14, 1));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private TextView primaryButton(String label) {
        TextView b = button(label, theme.accentFg);
        ThemeTokens.setBg(b, ThemeTokens.makeRoundedBg(act, theme.accentBg, theme.accentBg, 12, 0));
        return b;
    }

    private TextView secondaryButton(String label) {
        TextView b = button(label, theme.text);
        ThemeTokens.setBg(b, ThemeTokens.makeRoundedBg(act, theme.surface, theme.border, 12, 1));
        return b;
    }

    private TextView button(String label, int color) {
        TextView b = new TextView(act);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        b.setTextColor(color);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setClickable(true);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        return b;
    }

    private LinearLayout newColumn() {
        LinearLayout col = new MaxWidthLinearLayout(act, dp(MAX_CONTENT_DP));
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(24), dp(24), dp(24));
        return col;
    }

    private void setColumn(LinearLayout col) {
        holder.removeAllViews();
        holder.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        scrollTo(0, 0);
    }

    /** A vertical column that is at most {@code maxPx + padding} wide. */
    private static final class MaxWidthLinearLayout extends LinearLayout {
        private final int maxPx;

        MaxWidthLinearLayout(Activity a, int maxPx) {
            super(a);
            this.maxPx = maxPx;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int size = MeasureSpec.getSize(widthMeasureSpec);
            int limit = maxPx + getPaddingLeft() + getPaddingRight();
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && size > limit) {
                widthMeasureSpec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.EXACTLY);
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }
}
