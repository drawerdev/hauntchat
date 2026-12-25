package io.github.drawerdev.aichat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.drawerdev.aichat.compat.Api19SafWrapper;
import io.github.drawerdev.aichat.compat.Api20InsetsWrapper;
import io.github.drawerdev.aichat.compat.Api30InsetsWrapper;
import io.github.drawerdev.aichat.compat.Api33BackWrapper;
import io.github.drawerdev.aichat.compat.Api33PhotoPickerWrapper;
import io.github.drawerdev.aichat.compat.ClipboardHelper;
import io.github.drawerdev.aichat.model.Attachment;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.model.ChatThread;
import io.github.drawerdev.aichat.model.ModelInfo;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.model.SystemPromptPreset;
import io.github.drawerdev.aichat.net.LlmDispatcher;
import io.github.drawerdev.aichat.net.ProviderAdapter;
import io.github.drawerdev.aichat.ui.ProviderLabels;
import io.github.drawerdev.aichat.util.ErrorReport;
import io.github.drawerdev.aichat.util.FirstExchange;
import io.github.drawerdev.aichat.net.RawHttpClient;
import io.github.drawerdev.aichat.onboarding.OnboardingLogic;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.storage.AttachmentHelper;
import io.github.drawerdev.aichat.storage.ChatDatabaseHelper;
import io.github.drawerdev.aichat.storage.ExportImportManager;
import io.github.drawerdev.aichat.ui.IconFactory;
import io.github.drawerdev.aichat.ui.MessageAdapter;
import io.github.drawerdev.aichat.ui.ModelPickerDialog;
import io.github.drawerdev.aichat.ui.OnboardingView;
import io.github.drawerdev.aichat.ui.SettingsDialog;
import io.github.drawerdev.aichat.ui.SlidePanelContainer;
import io.github.drawerdev.aichat.ui.SystemPromptDialog;
import io.github.drawerdev.aichat.ui.ThemeTokens;
import io.github.drawerdev.aichat.util.HardKeyboard;
import io.github.drawerdev.aichat.util.I18n;
import io.github.drawerdev.aichat.util.InterruptedReply;
import io.github.drawerdev.aichat.util.LocalizedText;
import io.github.drawerdev.aichat.voice.VoiceHelper;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PAGE_SIZE = 50;

    private static final int REQ_PICK_IMAGE = 1001;
    private static final int REQ_PICK_TEXT = 1002;
    private static final int REQ_SPEECH = 1003;
    private static final int REQ_EXPORT_JSON = 1004;
    private static final int REQ_IMPORT_JSON = 1005;
    private static final int REQ_EXPORT_MD = 1006;

    private SecurePrefManager prefs;
    private ChatDatabaseHelper dbHelper;
    private LlmDispatcher dispatcher;
    private VoiceHelper voiceHelper;
    private ThemeTokens theme;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private Object backCallbackToken;

    // State
    private ChatThread currentThread;
    /** Error details per failed assistant message id, for "Copy error report" (kept in memory only). */
    private final java.util.HashMap<Long, ErrorDetails> errorDetailsByMessageId =
            new java.util.HashMap<Long, ErrorDetails>();

    private static final class ErrorDetails {
        final String providerId;
        final String modelId;
        final int httpStatus;
        final boolean viaProxy;
        final String stage;
        final String errorType;
        final int elapsedSec;

        ErrorDetails(String providerId, String modelId, int httpStatus, boolean viaProxy,
                     String stage, String errorType, int elapsedSec) {
            this.stage = stage;
            this.errorType = errorType;
            this.elapsedSec = elapsedSec;
            this.providerId = providerId;
            this.modelId = modelId;
            this.httpStatus = httpStatus;
            this.viaProxy = viaProxy;
        }
    }
    private final List<ChatMessage> messages = new ArrayList<ChatMessage>();
    private final List<Attachment> pendingAttachments = new ArrayList<Attachment>();
    private final List<ChatThread> drawerThreads = new ArrayList<ChatThread>();
    private long activeSystemPromptId = 0L;
    private String activeProviderId;
    // Provider picked in settings but with no model chosen yet: the model picker opens on it.
    // Not saved; the provider and model used for sending stay as they are.
    private String pickerStartProviderId;
    private String activeModelId;
    private ModelInfo activeModelInfo;
    private boolean isStreaming = false;
    private RawHttpClient.CancelToken activeCancelToken;
    private int loadedOffset = 0;
    private long sessionGeneration = 0L;

    // Live streaming status tracking
    private int streamAttemptStatus = LlmDispatcher.STATUS_CONNECTING;
    private int streamAttempt = 0;
    private int streamMaxRetries = 0;
    private int streamHttpStatus = 0;
    private long streamStartTimeMs = 0L;
    private boolean firstChunkReceived = false;
    // Set while a cut-off reply is being continued: the saved text with its mark (restored when
    // nothing new arrives) and whether any new text has arrived yet.
    private String continuingOriginal = null;
    private boolean continuationReceived = false;
    private ChatMessage streamingAssistantMsg = null;
    private boolean autoFollowStreaming = true;
    private boolean userTouchingList = false;

    private final Runnable alignBottomRunnable = new Runnable() {
        @Override
        public void run() {
            alignLastItemToBottom();
            updateScrollToBottomBtn();
        }
    };

    private final Runnable scrollToBottomRunnable = new Runnable() {
        @Override
        public void run() {
            if (chatListView == null || messageAdapter == null) {
                return;
            }
            int count = messageAdapter.getCount();
            if (count <= 0) {
                updateScrollToBottomBtn();
                return;
            }
            if (alignLastItemToBottom()) {
                updateScrollToBottomBtn();
                return;
            }
            chatListView.setSelection(count - 1);
            chatListView.removeCallbacks(alignBottomRunnable);
            chatListView.post(alignBottomRunnable);
        }
    };

    private final Runnable streamStatusTicker = new Runnable() {
        @Override
        public void run() {
            if (!isStreaming || streamingAssistantMsg == null) {
                return;
            }
            if (!isAwaitingFirstText()) {
                messageAdapter.setStreamingStatus("");
                return;
            }
            updateStreamingStatusText();
            mainHandler.postDelayed(this, 1000L);
        }
    };

    // Root & Drawer Views
    private FrameLayout appRoot;
    private OnboardingView onboardingView;
    private final Runnable finishOnboardingRunnable = new Runnable() {
        @Override
        public void run() {
            finishOnboardingIfShown();
        }
    };
    private boolean activityResumed = false;
    private SlidePanelContainer slideContainer;
    private LinearLayout mainRoot;
    private FrameLayout topBar;
    private ImageView menuIconBtn;
    private LinearLayout modelPillLayout;
    private TextView modelPillLabel;
    private ImageView modelPillChevron;
    private ImageView newChatIconBtn;
    private LinearLayout promptSubBar;
    private TextView promptChip;

    // Chat Area
    private FrameLayout chatBodyFrame;
    private ScrollView welcomeScroll;
    private LinearLayout welcomeContainer;
    private ImageView welcomeGhostView;
    private ListView chatListView;
    private MessageAdapter messageAdapter;
    private FrameLayout scrollToBottomBtn;
    private ImageView scrollToBottomIcon;
    private boolean scrollBtnTargetVisible = false;

    // Composer
    private LinearLayout pendingAttachRow;
    private LinearLayout composerOuter;
    private LinearLayout composerBar;
    private ImageView attachIconBtn;
    private ImageView micIconBtn;
    private EditText promptInput;
    private FrameLayout sendBtnContainer;
    private ImageView sendIconView;

    // Drawer Views
    private LinearLayout drawerRoot;
    private TextView drawerTitle;
    private TextView drawerNewBtn;
    private LinearLayout drawerSearchWrap;
    private ImageView drawerSearchIcon;
    private EditText drawerSearchInput;
    private ListView drawerThreadList;
    private ThreadListAdapter threadListAdapter;
    private LinearLayout drawerFooter;
    private TextView drawerPromptBtn;
    private TextView drawerSettingsBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = new SecurePrefManager(this);
        I18n.setLanguageMode(prefs.getLanguageMode());
        dbHelper = ChatDatabaseHelper.getInstance(this);
        dispatcher = new LlmDispatcher(this, prefs);
        voiceHelper = new VoiceHelper(this);
        voiceHelper.setTtsStatusListener(new VoiceHelper.TtsStatusListener() {
            @Override
            public void onTtsAvailabilityChanged(final boolean available) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (messageAdapter != null) {
                            messageAdapter.setTtsAvailable(available);
                        }
                    }
                });
            }
        });
        voiceHelper.initTts();

        theme = ThemeTokens.of(prefs.isDarkTheme());
        activeProviderId = prefs.getActiveProviderId();
        activeModelId = prefs.getActiveModelId();

        SystemPromptPreset defaultPreset = dbHelper.getDefaultSystemPrompt();
        if (defaultPreset != null) {
            activeSystemPromptId = defaultPreset.id;
        }

        buildUi();
        appRoot = new FrameLayout(this);
        appRoot.addView(slideContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(appRoot);
        applyWindowInsets();
        applyTheme();

        refreshThreadList("");
        startNewChatSession(false);

        if (prefs.isLocked()) {
            showPasscodeUnlockDialog();
        } else {
            maybeShowOnboarding();
        }

        String autoFreeId = prefs.getAutoFreeModelId();
        if (autoFreeId != null && autoFreeId.trim().length() > 0
                && OnboardingLogic.isAutoFreeModel(autoFreeId, activeProviderId, activeModelId)) {
            selectFreeModel(false, null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (onboardingView != null) {
            onboardingView.setHostResumed(true);
        }
        updateWelcomeGhostAnimation();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            focusPromptForHardKeyboard();
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyHardKeyboardMode();
        focusPromptForHardKeyboard();
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (hardKeyboardMode && event != null
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                && HardKeyboard.isPlainTypingKey(event.isPrintingKey(), event.getMetaState())
                && promptInput != null
                && !promptInput.hasFocus()
                && !(getCurrentFocus() instanceof EditText)
                && !(slideContainer != null && slideContainer.isDrawerOpen())
                && !prefs.isLocked()) {
            promptInput.requestFocus();
        }
        return super.dispatchKeyEvent(event);
    }

    /** True while Enter-twice-to-send and the always-ready input field are on. */
    private boolean hardKeyboardMode = false;
    private TextWatcher doubleEnterWatcher;
    private Runnable pendingDoubleEnterSend;
    private long lastLineBreakAt;

    /** Delay before a double Enter sends; a held Enter key adds a line break about every 115 ms. */
    private static final long DOUBLE_ENTER_SEND_DELAY_MS = 200L;

    private void applyHardKeyboardMode() {
        if (promptInput == null) {
            return;
        }
        android.content.res.Configuration cfg = getResources().getConfiguration();
        boolean want = HardKeyboard.isEnabled(prefs.getHardKeyboardMode(), cfg.keyboard, cfg.hardKeyboardHidden);
        if (want == hardKeyboardMode) {
            return;
        }
        hardKeyboardMode = want;
        if (want) {
            doubleEnterWatcher = new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    // Any change cancels a pending send, so the repeats of a held Enter key stop
                    // the send that its first repeat (the "second Enter") started.
                    cancelPendingDoubleEnterSend();
                    long sinceLast = android.os.SystemClock.uptimeMillis() - lastLineBreakAt;
                    if (count == 1 && s.charAt(start) == '\n') {
                        lastLineBreakAt += sinceLast;
                    }
                    if (HardKeyboard.isDoubleEnter(s, start, before, count, sinceLast)) {
                        pendingDoubleEnterSend = new Runnable() {
                            @Override
                            public void run() {
                                pendingDoubleEnterSend = null;
                                runDoubleEnterSend();
                            }
                        };
                        promptInput.postDelayed(pendingDoubleEnterSend, DOUBLE_ENTER_SEND_DELAY_MS);
                    }
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            };
            promptInput.addTextChangedListener(doubleEnterWatcher);
        } else {
            disableDoubleEnterWatcher();
        }
    }

    private void cancelPendingDoubleEnterSend() {
        if (pendingDoubleEnterSend != null && promptInput != null) {
            promptInput.removeCallbacks(pendingDoubleEnterSend);
        }
        pendingDoubleEnterSend = null;
    }

    private void disableDoubleEnterWatcher() {
        cancelPendingDoubleEnterSend();
        if (doubleEnterWatcher != null && promptInput != null) {
            promptInput.removeTextChangedListener(doubleEnterWatcher);
        }
        doubleEnterWatcher = null;
    }

    private void runDoubleEnterSend() {
        if (!hardKeyboardMode || promptInput == null) {
            return;
        }
        if (isStreaming) {
            // Keep the message but drop the two line breaks, so Enter twice works again later.
            Editable kept = promptInput.getText();
            kept.delete(Math.max(0, kept.length() - 2), kept.length());
            return;
        }
        String text = promptInput.getText().toString();
        if (text.trim().length() == 0 && pendingAttachments.isEmpty()) {
            promptInput.setText("");
            return;
        }
        sendUserMessage();
    }

    /** Applies the physical-keyboard setting right away (settings screen). */
    private void onHardKeyboardSettingChanged() {
        applyHardKeyboardMode();
        focusPromptForHardKeyboard();
    }

    private void focusPromptForHardKeyboard() {
        if (!hardKeyboardMode || promptInput == null || prefs == null || prefs.isLocked()
                || onboardingView != null
                || (slideContainer != null && slideContainer.isDrawerOpen())) {
            return;
        }
        promptInput.requestFocus();
        // Right after window focus the system may ignore showSoftInput; ask again after a post.
        promptInput.post(new Runnable() {
            @Override
            public void run() {
                if (!hardKeyboardMode || !hasWindowFocus() || promptInput == null || onboardingView != null
                        || !promptInput.hasFocus() || prefs.isLocked()
                        || (slideContainer != null && slideContainer.isDrawerOpen())) {
                    return;
                }
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(promptInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });
    }

    @Override
    protected void onPause() {
        cancelPendingDoubleEnterSend();
        activityResumed = false;
        if (onboardingView != null) {
            onboardingView.setHostResumed(false);
        }
        if (welcomeGhostView != null) {
            welcomeGhostView.clearAnimation();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacks(finishOnboardingRunnable);
        if (onboardingView != null) {
            onboardingView.destroy();
            onboardingView = null;
        }
        disableDoubleEnterWatcher();
        stopStreamStatusTicker();
        if (welcomeGhostView != null) {
            welcomeGhostView.clearAnimation();
        }
        if (chatListView != null) {
            chatListView.removeCallbacks(scrollToBottomRunnable);
            chatListView.removeCallbacks(alignBottomRunnable);
        }
        if (activeCancelToken != null) {
            activeCancelToken.cancel();
            activeCancelToken = null;
        }
        setBackInterceptionEnabled(false);
        if (messageAdapter != null) {
            messageAdapter.shutdown();
        }
        if (voiceHelper != null) {
            voiceHelper.shutdown();
        }
        if (dispatcher != null) {
            dispatcher.shutdown();
        }
        ioExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (onboardingView != null && onboardingView.onBack()) {
            return;
        }
        if (slideContainer != null && slideContainer.isDrawerOpen()) {
            slideContainer.closeDrawer();
            return;
        }
        super.onBackPressed();
    }

    private void setBackInterceptionEnabled(boolean enabled) {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (enabled && backCallbackToken == null) {
            backCallbackToken = Api33BackWrapper.register(this, new Runnable() {
                @Override
                public void run() {
                    if (onboardingView != null && onboardingView.onBack()) {
                        return;
                    }
                    if (slideContainer != null && slideContainer.isDrawerOpen()) {
                        slideContainer.closeDrawer();
                    }
                }
            });
        } else if (!enabled && backCallbackToken != null) {
            Api33BackWrapper.unregister(this, backCallbackToken);
            backCallbackToken = null;
        }
    }

    private void buildUi() {
        slideContainer = new SlidePanelContainer(this);
        slideContainer.setDrawerListener(new SlidePanelContainer.DrawerListener() {
            @Override
            public void onDrawerStateChanged(boolean isOpen) {
                setBackInterceptionEnabled(isOpen || (onboardingView != null && onboardingView.isOnStep2()));
                if (isOpen) {
                    ThemeTokens.hideSoftKeyboard(promptInput);
                    drawerRoot.requestFocus();
                    refreshThreadList(drawerSearchInput != null ? drawerSearchInput.getText().toString() : "");
                } else {
                    focusPromptForHardKeyboard();
                }
            }

            @Override
            public void onDrawerDragStart() {
                ThemeTokens.hideSoftKeyboard(promptInput);
                refreshThreadList(drawerSearchInput != null ? drawerSearchInput.getText().toString() : "");
            }
        });

        mainRoot = new LinearLayout(this);
        mainRoot.setOrientation(LinearLayout.VERTICAL);
        mainRoot.setFocusable(true);
        mainRoot.setFocusableInTouchMode(true);
        mainRoot.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildTopBar();
        buildPromptSubBar();
        buildChatArea();
        buildPendingAttachRow();
        buildComposer();

        slideContainer.setMainView(mainRoot);
        buildDrawer();
        slideContainer.setDrawerView(drawerRoot);
    }

    private void buildTopBar() {
        topBar = new FrameLayout(this);
        topBar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        topBar.setPadding(dp(12), dp(4), dp(12), dp(4));

        int iconTap = dp(34);
        int pad = dp(7);

        menuIconBtn = new ImageView(this);
        FrameLayout.LayoutParams menuLp = new FrameLayout.LayoutParams(iconTap, iconTap);
        menuLp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
        menuIconBtn.setLayoutParams(menuLp);
        menuIconBtn.setPadding(pad, pad, pad, pad);
        menuIconBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        menuIconBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                slideContainer.toggleDrawer();
            }
        });
        topBar.addView(menuIconBtn);

        FrameLayout centerWrap = new FrameLayout(this);
        FrameLayout.LayoutParams centerWrapLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        centerWrapLp.gravity = Gravity.CENTER;
        centerWrapLp.leftMargin = dp(40);
        centerWrapLp.rightMargin = dp(40);
        centerWrap.setLayoutParams(centerWrapLp);

        modelPillLayout = new LinearLayout(this);
        modelPillLayout.setOrientation(LinearLayout.HORIZONTAL);
        modelPillLayout.setGravity(Gravity.CENTER_VERTICAL);
        modelPillLayout.setPadding(dp(11), dp(4), dp(9), dp(4));
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.gravity = Gravity.CENTER;
        modelPillLayout.setLayoutParams(pillLp);
        modelPillLayout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openModelPicker();
            }
        });

        modelPillLabel = new TextView(this);
        modelPillLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        modelPillLabel.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        modelPillLabel.setSingleLine(true);
        modelPillLabel.setGravity(Gravity.CENTER);
        modelPillLabel.setEllipsize(TextUtils.TruncateAt.END);
        modelPillLabel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        modelPillLayout.addView(modelPillLabel);

        modelPillChevron = new ImageView(this);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        chevLp.leftMargin = dp(4);
        modelPillChevron.setLayoutParams(chevLp);
        modelPillChevron.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        modelPillLayout.addView(modelPillChevron);

        centerWrap.addView(modelPillLayout);
        topBar.addView(centerWrap);

        newChatIconBtn = new ImageView(this);
        FrameLayout.LayoutParams newChatLp = new FrameLayout.LayoutParams(iconTap, iconTap);
        newChatLp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        newChatIconBtn.setLayoutParams(newChatLp);
        newChatIconBtn.setPadding(pad, pad, pad, pad);
        newChatIconBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        newChatIconBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startNewChatSession(true);
            }
        });
        topBar.addView(newChatIconBtn);

        mainRoot.addView(topBar);
    }

    private void buildPromptSubBar() {
        promptSubBar = new LinearLayout(this);
        promptSubBar.setGravity(Gravity.CENTER);
        promptSubBar.setPadding(dp(16), 0, dp(16), dp(4));
        promptSubBar.setVisibility(View.GONE);

        promptChip = new TextView(this);
        promptChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        promptChip.setPadding(dp(10), dp(2), dp(10), dp(2));
        promptChip.setSingleLine(true);
        promptChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSystemPromptDialog();
            }
        });
        promptSubBar.addView(promptChip);
        mainRoot.addView(promptSubBar);
    }

    private void buildChatArea() {
        chatBodyFrame = new FrameLayout(this);
        chatBodyFrame.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        // Welcome screen
        welcomeScroll = new ScrollView(this);
        welcomeScroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        welcomeContainer = new LinearLayout(this);
        welcomeContainer.setOrientation(LinearLayout.VERTICAL);
        welcomeContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        welcomeContainer.setPadding(dp(24), dp(24), dp(24), dp(24));
        welcomeScroll.addView(welcomeContainer);
        chatBodyFrame.addView(welcomeScroll);

        // Chat ListView
        chatListView = new ListView(this);
        chatListView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        chatListView.setDivider(null);
        chatListView.setDividerHeight(0);
        chatListView.setCacheColorHint(Color.TRANSPARENT);
        chatListView.setTranscriptMode(ListView.TRANSCRIPT_MODE_DISABLED);
        chatListView.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL
                        || scrollState == AbsListView.OnScrollListener.SCROLL_STATE_FLING) {
                    userTouchingList = true;
                    if (!isAtListBottom()) {
                        autoFollowStreaming = false;
                    }
                } else if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) {
                    userTouchingList = false;
                    autoFollowStreaming = isAtListBottom();
                }
                updateScrollToBottomBtn();
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (userTouchingList) {
                    autoFollowStreaming = isAtListBottom();
                }
                updateScrollToBottomBtn();
            }
        });

        messageAdapter = new MessageAdapter(this, theme);
        messageAdapter.setChatFontSizeSp(prefs.getChatFontSizeSp());
        messageAdapter.setTtsAvailable(!voiceHelper.isTtsUnavailable());
        messageAdapter.setMessageActionListener(new MessageAdapter.MessageActionListener() {
            @Override
            public void onCopyMessage(ChatMessage message) {
                if (message != null && message.content != null) {
                    ClipboardHelper.copyText(MainActivity.this, message.content);
                    Toast.makeText(MainActivity.this, I18n.tr("Copied", "コピーしました"), Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onSpeakMessage(ChatMessage message) {
                if (message == null || message.content == null) {
                    return;
                }
                if (voiceHelper.isSpeaking()) {
                    voiceHelper.stop();
                    return;
                }
                boolean started = voiceHelper.speakMarkdown(message.content);
                if (!started) {
                    Toast.makeText(MainActivity.this,
                            I18n.tr("Text-to-speech is not available on this device", "この端末では音声読み上げを利用できません"),
                            Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onRegenerateMessage(ChatMessage message) {
                regenerateFromMessage(message);
            }

            @Override
            public void onContinueMessage(ChatMessage message) {
                continueFromMessage(message);
            }

            @Override
            public void onLoadMoreHistory() {
                loadOlderMessages();
            }

            @Override
            public void onAttachmentClick(Attachment attachment) {
                showAttachmentPreviewDialog(attachment);
            }

            @Override
            public void onErrorReport(ChatMessage message, boolean openReportPage) {
                if (message == null) {
                    return;
                }
                ClipboardHelper.copyText(MainActivity.this, buildErrorReport(message));
                Toast.makeText(MainActivity.this,
                        I18n.tr("Error report copied (no API keys or chat content)",
                                "報告用の情報をコピーしました（API キーや会話の中身は含みません）"),
                        Toast.LENGTH_LONG).show();
                if (openReportPage && ErrorReport.hasReportUrl()) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ErrorReport.REPORT_URL)));
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onToggleThinking(ChatMessage message) {
                if (message != null && message.id > 0) {
                    dbHelper.updateMessageThinkingExpanded(message.id, message.thinkingExpanded);
                }
            }
        });
        chatListView.setAdapter(messageAdapter);
        chatBodyFrame.addView(chatListView);

        scrollToBottomBtn = new FrameLayout(this);
        FrameLayout.LayoutParams stbLp = new FrameLayout.LayoutParams(dp(36), dp(36));
        stbLp.gravity = Gravity.RIGHT | Gravity.BOTTOM;
        stbLp.rightMargin = dp(12);
        stbLp.bottomMargin = dp(12);
        scrollToBottomBtn.setLayoutParams(stbLp);
        scrollToBottomBtn.setVisibility(View.GONE);
        scrollToBottomIcon = new ImageView(this);
        FrameLayout.LayoutParams stbiLp = new FrameLayout.LayoutParams(dp(18), dp(18));
        stbiLp.gravity = Gravity.CENTER;
        scrollToBottomIcon.setLayoutParams(stbiLp);
        scrollToBottomIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        scrollToBottomBtn.addView(scrollToBottomIcon);
        scrollToBottomBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                userTouchingList = false;
                autoFollowStreaming = true;
                scrollToBottom();
            }
        });
        chatBodyFrame.addView(scrollToBottomBtn);

        mainRoot.addView(chatBodyFrame);
    }

    private void buildPendingAttachRow() {
        pendingAttachRow = new LinearLayout(this);
        pendingAttachRow.setOrientation(LinearLayout.HORIZONTAL);
        pendingAttachRow.setPadding(dp(16), dp(4), dp(16), dp(4));
        pendingAttachRow.setVisibility(View.GONE);
        mainRoot.addView(pendingAttachRow);
    }

    private void buildComposer() {
        composerOuter = new LinearLayout(this);
        composerOuter.setPadding(dp(14), dp(6), dp(14), dp(12));

        composerBar = new LinearLayout(this);
        composerBar.setOrientation(LinearLayout.HORIZONTAL);
        composerBar.setGravity(Gravity.CENTER_VERTICAL);
        composerBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        composerBar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int btnDim = dp(36);
        int pad = dp(8);

        attachIconBtn = new ImageView(this);
        attachIconBtn.setLayoutParams(new LinearLayout.LayoutParams(btnDim, btnDim));
        attachIconBtn.setPadding(pad, pad, pad, pad);
        attachIconBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        attachIconBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAttachMenu();
            }
        });
        composerBar.addView(attachIconBtn);

        promptInput = new EditText(this);
        promptInput.setHint(I18n.tr("Type a message...", "メッセージを入力..."));
        promptInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        promptInput.setMaxLines(5);
        promptInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        ThemeTokens.setBg(promptInput, null);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        inputLp.leftMargin = dp(4);
        inputLp.rightMargin = dp(4);
        promptInput.setLayoutParams(inputLp);
        composerBar.addView(promptInput);
        applyHardKeyboardMode();

        micIconBtn = new ImageView(this);
        micIconBtn.setLayoutParams(new LinearLayout.LayoutParams(btnDim, btnDim));
        micIconBtn.setPadding(pad, pad, pad, pad);
        micIconBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        micIconBtn.setVisibility(VoiceHelper.isSpeechRecognitionAvailable(this) ? View.VISIBLE : View.GONE);
        micIconBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchVoiceInput();
            }
        });
        composerBar.addView(micIconBtn);

        sendBtnContainer = new FrameLayout(this);
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(btnDim, btnDim);
        sendLp.leftMargin = dp(4);
        sendBtnContainer.setLayoutParams(sendLp);
        sendBtnContainer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                IconFactory.playTapBounce(v);
                if (isStreaming) {
                    stopStreaming();
                } else {
                    sendUserMessage();
                }
            }
        });

        sendIconView = new ImageView(this);
        sendIconView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sendIconView.setPadding(dp(8), dp(8), dp(8), dp(8));
        sendIconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        sendBtnContainer.addView(sendIconView);
        composerBar.addView(sendBtnContainer);

        composerOuter.addView(composerBar);
        mainRoot.addView(composerOuter);
    }

    /** While searching with the on-screen keyboard up, the buttons make room for the results. */
    private final Runnable updateDrawerButtons = new Runnable() {
        @Override
        public void run() {
            boolean hide = drawerSearchInput.hasFocus() && drawerRoot.getHeight() < dp(280);
            drawerNewBtn.setVisibility(hide ? View.GONE : View.VISIBLE);
            drawerFooter.setVisibility(hide ? View.GONE : View.VISIBLE);
        }
    };

    private void buildDrawer() {
        drawerRoot = new LinearLayout(this) {
            @Override
            protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                post(updateDrawerButtons);
            }
        };
        drawerRoot.setOrientation(LinearLayout.VERTICAL);
        drawerRoot.setFocusable(true);
        drawerRoot.setFocusableInTouchMode(true);
        drawerRoot.setPadding(dp(12), dp(14), dp(12), dp(14));
        drawerRoot.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(4), dp(4), dp(4), dp(10));
        headerRow.setMinimumHeight(dp(42));

        drawerTitle = new TextView(this);
        drawerTitle.setText(I18n.tr("Chat History", "会話履歴"));
        drawerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        drawerTitle.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        drawerTitle.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        headerRow.addView(drawerTitle);

        drawerRoot.addView(headerRow);

        drawerSearchWrap = new LinearLayout(this);
        drawerSearchWrap.setOrientation(LinearLayout.HORIZONTAL);
        drawerSearchWrap.setGravity(Gravity.CENTER_VERTICAL);
        drawerSearchWrap.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.bottomMargin = dp(10);
        drawerSearchWrap.setLayoutParams(searchLp);

        drawerSearchIcon = new ImageView(this);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        siLp.rightMargin = dp(8);
        drawerSearchIcon.setLayoutParams(siLp);
        drawerSearchWrap.addView(drawerSearchIcon);

        drawerSearchInput = new EditText(this);
        drawerSearchInput.setHint(I18n.tr("Search history...", "履歴を検索..."));
        drawerSearchInput.setSingleLine(true);
        ThemeTokens.enableHideKeyboardOnEnter(drawerSearchInput, drawerRoot);
        drawerSearchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        ThemeTokens.setBg(drawerSearchInput, null);
        drawerSearchInput.setPadding(0, dp(2), 0, dp(2));
        drawerSearchInput.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        drawerSearchInput.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                updateDrawerButtons.run();
            }
        });
        drawerSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                refreshThreadList(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
        drawerSearchWrap.addView(drawerSearchInput);
        drawerRoot.addView(drawerSearchWrap);

        drawerThreadList = new ListView(this);
        drawerThreadList.setDivider(null);
        drawerThreadList.setDividerHeight(dp(4));
        drawerThreadList.setCacheColorHint(Color.TRANSPARENT);
        drawerThreadList.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        threadListAdapter = new ThreadListAdapter();
        drawerThreadList.setAdapter(threadListAdapter);
        drawerThreadList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < drawerThreads.size()) {
                    loadThread(drawerThreads.get(position));
                    slideContainer.closeDrawer();
                }
            }
        });
        drawerThreadList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < drawerThreads.size()) {
                    showThreadOptionsDialog(drawerThreads.get(position));
                    return true;
                }
                return false;
            }
        });
        drawerRoot.addView(drawerThreadList);

        drawerNewBtn = new TextView(this);
        drawerNewBtn.setText(I18n.tr("+ New chat", "+ 新しい会話"));
        drawerNewBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        drawerNewBtn.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        drawerNewBtn.setGravity(Gravity.CENTER);
        drawerNewBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
        drawerNewBtn.setMinimumHeight(dp(48));
        LinearLayout.LayoutParams newBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        newBtnLp.topMargin = dp(10);
        drawerNewBtn.setLayoutParams(newBtnLp);
        drawerNewBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                slideContainer.closeDrawer();
                startNewChatSession(true);
            }
        });
        drawerRoot.addView(drawerNewBtn);

        drawerFooter = new LinearLayout(this);
        drawerFooter.setOrientation(LinearLayout.HORIZONTAL);
        drawerFooter.setPadding(0, dp(10), 0, 0);

        drawerPromptBtn = new TextView(this);
        drawerPromptBtn.setText(I18n.tr("System Prompt", "システム指示"));
        drawerPromptBtn.setGravity(Gravity.CENTER);
        drawerPromptBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        drawerPromptBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        drawerPromptBtn.setMinimumHeight(dp(44));
        LinearLayout.LayoutParams fp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        fp1.rightMargin = dp(6);
        drawerPromptBtn.setLayoutParams(fp1);
        drawerPromptBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                slideContainer.closeDrawer();
                openSystemPromptDialog();
            }
        });
        drawerFooter.addView(drawerPromptBtn);

        drawerSettingsBtn = new TextView(this);
        drawerSettingsBtn.setText(I18n.tr("Settings", "設定"));
        drawerSettingsBtn.setGravity(Gravity.CENTER);
        drawerSettingsBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        drawerSettingsBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        drawerSettingsBtn.setMinimumHeight(dp(44));
        drawerSettingsBtn.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        drawerSettingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                slideContainer.closeDrawer();
                openSettingsDialog();
            }
        });
        drawerFooter.addView(drawerSettingsBtn);

        drawerRoot.addView(drawerFooter);
    }

    private void rebuildWelcomeCards() {
        if (welcomeGhostView != null) {
            welcomeGhostView.clearAnimation();
        }
        welcomeContainer.removeAllViews();

        welcomeGhostView = new ImageView(this);
        welcomeGhostView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        welcomeGhostView.setImageDrawable(IconFactory.createGhostEmblem(this, 64, theme.isDark));
        LinearLayout.LayoutParams ghostLp = new LinearLayout.LayoutParams(dp(64), dp(64));
        ghostLp.bottomMargin = dp(8);
        welcomeGhostView.setLayoutParams(ghostLp);
        welcomeContainer.addView(welcomeGhostView);

        TextView title = new TextView(this);
        title.setText("HauntChat");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        title.setTextColor(theme.text);
        title.setGravity(Gravity.CENTER);
        welcomeContainer.addView(title);
        updateWelcomeGhostAnimation();

        final boolean configured = dispatcher.isActiveProviderConfigured(
                ProviderType.fromId(activeProviderId));
        final int subState = OnboardingLogic.subtitleState(prefs.isOnboardingJustDone(), configured);
        String[] subLines = OnboardingLogic.subtitleLines(subState);
        for (int li = 0; li < subLines.length; li++) {
            boolean lead = subState == OnboardingLogic.SUBTITLE_READY && li == 0;
            TextView subtitle = new TextView(this);
            subtitle.setText(subLines[li]);
            subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, lead ? 15 : 13);
            subtitle.setTextColor(lead ? theme.text : theme.subText);
            subtitle.setGravity(Gravity.CENTER);
            subtitle.setLineSpacing(dp(3), 1.2f);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(li == 0 ? 8 : 4);
            subLp.bottomMargin = dp(li == subLines.length - 1 ? 22 : 0);
            subtitle.setLayoutParams(subLp);
            welcomeContainer.addView(subtitle);
        }

        // {title, body, "send" or "insert"}
        final String[][] prompts = new String[][]{
                {
                        I18n.tr("Uses for an old phone", "古いスマホの使い道"),
                        I18n.tr("Give me 5 useful ways to use an old phone I no longer need",
                                "使わなくなった古いスマホの、便利な使い道を 5 つ教えて"),
                        "send"
                },
                {
                        I18n.tr("Summarize text", "文を短くまとめる"),
                        I18n.tr("Summarize the following in 3 lines:", "次の文を 3 行にまとめて："),
                        "insert"
                },
                {
                        I18n.tr("Translate", "訳す"),
                        I18n.tr("Translate the following into {}:", "次の文を（{}）に訳して："),
                        "insert"
                }
        };

        for (int i = 0; i < prompts.length; i++) {
            final String label = prompts[i][0];
            final String query = prompts[i][1];
            final boolean sendNow = "send".equals(prompts[i][2]);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            ThemeTokens.setBg(card, ThemeTokens.makeRoundedBg(
                    this, theme.surface, theme.border, 14, 1));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(10);
            card.setLayoutParams(cardLp);

            TextView cardTitle = new TextView(this);
            cardTitle.setText(label);
            cardTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            cardTitle.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            cardTitle.setTextColor(theme.text);
            card.addView(cardTitle);

            TextView cardBody = new TextView(this);
            cardBody.setText(OnboardingLogic.starterPreview(query));
            cardBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            cardBody.setTextColor(theme.subText);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bodyLp.topMargin = dp(3);
            cardBody.setLayoutParams(bodyLp);
            card.addView(cardBody);

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!configured) {
                        openSettingsDialog();
                        return;
                    }
                    if (sendNow) {
                        promptInput.setText(query);
                        promptInput.setSelection(query.length());
                        sendUserMessage();
                    } else {
                        insertPromptStarter(query);
                    }
                }
            });

            welcomeContainer.addView(card);
        }
    }

    /** Puts the text and a line break in the input, cursor at the template's mark (or the end), and opens the keyboard. */
    private void insertPromptStarter(String body) {
        String t = OnboardingLogic.starterText(body);
        final int cursor = Math.max(0, Math.min(OnboardingLogic.starterCursor(body), t.length()));
        promptInput.setText(t);
        promptInput.setSelection(cursor);
        if (hardKeyboardMode) {
            focusPromptForHardKeyboard();
            promptInput.setSelection(Math.min(cursor, promptInput.getText().length()));
            return;
        }
        promptInput.requestFocus();
        promptInput.setSelection(Math.min(cursor, promptInput.getText().length()));
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(promptInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }
    }

    // ---- First-run onboarding ----

    private void maybeShowOnboarding() {
        boolean configured = dispatcher.isActiveProviderConfigured(ProviderType.fromId(activeProviderId));
        boolean anyKey = prefs.hasAnyApiKey();
        boolean done = prefs.isOnboardingDone();
        if (OnboardingLogic.shouldShowOnboarding(done, configured, anyKey)) {
            showOnboarding();
        } else {
            // Leave nothing stale from an interrupted sign-in behind.
            prefs.clearPendingOpenRouterLogin();
            SignInService.stop(this);
            if (!done && (configured || anyKey)) {
                prefs.setOnboardingDone(true);
            }
        }
    }

    private void showOnboarding() {
        onboardingView = new OnboardingView(this, prefs, dispatcher, theme,
                OnboardingLogic.useGeminiFlow(Build.VERSION.SDK_INT),
                new OnboardingView.Host() {
                    @Override
                    public void onOwnKeyChosen() {
                        prefs.setOnboardingDone(true);
                        hideOnboarding();
                        openSettingsDialog();
                    }

                    @Override
                    public void onOpenRouterReady() {
                        activeProviderId = OnboardingLogic.OPENROUTER_PROVIDER_ID;
                        pickerStartProviderId = null;
                        prefs.setActiveProviderId(activeProviderId);
                        final Runnable done = finishOnboardingRunnable;
                        selectFreeModel(true, done);
                        // Do not keep the user waiting on a slow network: the choice still lands in the background.
                        mainHandler.postDelayed(done, 20000L);
                    }

                    @Override
                    public void onSkipModelWait() {
                        finishOnboardingIfShown();
                    }

                    @Override
                    public void onGeminiReady(String chosen) {
                        activeProviderId = ProviderType.GEMINI.id;
                        pickerStartProviderId = null;
                        prefs.setActiveProviderId(activeProviderId);
                        if (chosen != null) {
                            activeModelId = chosen;
                            prefs.setActiveModelId(chosen);
                            prefs.setAutoGeminiModelId(chosen);
                        } else {
                            activeModelId = "";
                            prefs.setActiveModelId("");
                            prefs.setAutoGeminiModelId("");
                        }
                        finishOnboarding();
                        if (chosen == null) {
                            Toast.makeText(MainActivity.this,
                                    I18n.tr("Please choose a model", "モデルを選んでください"),
                                    Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onStep2Changed(boolean onStep2) {
                        setBackInterceptionEnabled(onStep2);
                    }
                });
        onboardingView.setHostResumed(activityResumed);
        appRoot.addView(onboardingView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        onboardingView.resumeIfPending();
        // The message box under the welcome may already hold the focus (physical keyboard).
        promptInput.clearFocus();
        ThemeTokens.hideSoftKeyboard(promptInput);
    }

    private void hideOnboarding() {
        if (onboardingView != null) {
            ThemeTokens.hideSoftKeyboard(onboardingView);
            onboardingView.destroy();
            appRoot.removeView(onboardingView);
            onboardingView = null;
        }
        setBackInterceptionEnabled(slideContainer != null && slideContainer.isDrawerOpen());
    }

    private void finishOnboardingIfShown() {
        if (onboardingView != null) {
            finishOnboarding();
        }
    }

    /** Step 3 is the normal screen. */
    private void finishOnboarding() {
        prefs.setOnboardingDone(true);
        prefs.setOnboardingJustDone(true);
        hideOnboarding();
        updateHeaderLabels();
        rebuildWelcomeCards();
        focusPromptForHardKeyboard();
    }

    /**
     * Picks the free model on OpenRouter ("openrouter/free", else the first ":free" one) and
     * remembers that the app chose it. {@code firstSelection} also tells the user when nothing
     * could be chosen; at startup it stays quiet.
     */
    private void selectFreeModel(final boolean firstSelection, final Runnable onDone) {
        dispatcher.fetchModels(ProviderType.OPENROUTER, new LlmDispatcher.ModelsCallback() {
            @Override
            public void onSuccess(List<ModelInfo> models) {
                List<String> ids = new ArrayList<String>();
                if (models != null) {
                    for (ModelInfo m : models) {
                        if (m != null) {
                            ids.add(m.id);
                        }
                    }
                }
                String chosen = OnboardingLogic.chooseFreeModel(ids);
                if (chosen == null) {
                    if (firstSelection) {
                        toastNoFreeModel();
                    }
                } else if (!OnboardingLogic.OPENROUTER_PROVIDER_ID.equals(activeProviderId)) {
                    // Another provider is active now; nothing to choose.
                } else if (!firstSelection && !OnboardingLogic.isAutoFreeModel(
                        prefs.getAutoFreeModelId(), activeProviderId, activeModelId)) {
                    // The user picked a model meanwhile; keep it.
                } else {
                    activeModelId = chosen;
                    prefs.setActiveModelId(chosen);
                    prefs.setAutoFreeModelId(chosen);
                    updateHeaderLabels();
                }
                if (onDone != null) {
                    onDone.run();
                }
            }

            @Override
            public void onError(String message) {
                if (firstSelection) {
                    toastNoFreeModel();
                }
                if (onDone != null) {
                    onDone.run();
                }
            }
        });
    }

    private void toastNoFreeModel() {
        Toast.makeText(this,
                I18n.tr("No free model is available right now", "今は無料のモデルが見つかりません"),
                Toast.LENGTH_LONG).show();
    }

    private void applyWindowInsets() {
        if (Build.VERSION.SDK_INT >= 30) {
            Api30InsetsWrapper.applyEdgeToEdge(this, appRoot);
        } else if (Build.VERSION.SDK_INT >= 20) {
            Api20InsetsWrapper.applyEdgeToEdge(this, appRoot);
        }
    }

    private void applyTheme() {
        I18n.setLanguageMode(prefs.getLanguageMode());
        theme = ThemeTokens.of(prefs.isDarkTheme());

        appRoot.setBackgroundColor(theme.bg);
        slideContainer.setBackgroundColor(theme.bg);
        slideContainer.setScrimColor(theme.scrim);
        mainRoot.setBackgroundColor(theme.bg);
        topBar.setBackgroundColor(theme.bg);
        promptSubBar.setBackgroundColor(theme.bg);
        composerOuter.setBackgroundColor(theme.bg);

        IconFactory.tintImageView(menuIconBtn, this, IconFactory.IconType.MENU, 20, theme.text);
        updateNewChatIcon();

        ThemeTokens.setBg(modelPillLayout, ThemeTokens.makeRoundedBg(
                this, theme.surface, theme.border, 16, 1));
        modelPillLabel.setTextColor(theme.text);
        IconFactory.tintImageView(modelPillChevron, this, IconFactory.IconType.CHEVRON_DOWN, 13, theme.subText);

        ThemeTokens.setBg(promptChip, ThemeTokens.makeRoundedBg(
                this, theme.surface, theme.border, 12, 1));
        promptChip.setTextColor(theme.subText);

        if (scrollToBottomBtn != null) {
            ThemeTokens.setBg(scrollToBottomBtn, ThemeTokens.makeRoundedBg(
                    this, theme.surface, theme.border, 18, 1));
            IconFactory.tintImageView(scrollToBottomIcon, this, IconFactory.IconType.CHEVRON_DOWN, 18, theme.text);
        }

        ThemeTokens.setBg(composerBar, ThemeTokens.makeRoundedBg(
                this, theme.surface, theme.border, 24, 1));
        IconFactory.tintImageView(attachIconBtn, this, IconFactory.IconType.PLUS, 20, theme.text);
        IconFactory.tintImageView(micIconBtn, this, IconFactory.IconType.MIC, 20, theme.subText);
        promptInput.setTextColor(theme.text);
        promptInput.setHintTextColor(theme.subText);

        updateSendButtonAppearance();
        renderPendingAttachments();

        if (messageAdapter != null) {
            messageAdapter.setTheme(theme);
            messageAdapter.setChatFontSizeSp(prefs.getChatFontSizeSp());
        }

        // Drawer theme
        drawerRoot.setBackgroundColor(theme.surfaceAlt);
        drawerTitle.setTextColor(theme.text);
        ThemeTokens.setBg(drawerNewBtn, ThemeTokens.makeRoundedBg(
                this, theme.accentBg, theme.accentBg, 24, 0));
        drawerNewBtn.setTextColor(theme.accentFg);

        ThemeTokens.setBg(drawerSearchWrap, ThemeTokens.makeRoundedBg(
                this, theme.surface, theme.border, 12, 1));
        IconFactory.tintImageView(drawerSearchIcon, this, IconFactory.IconType.SEARCH, 16, theme.subText);
        drawerSearchInput.setTextColor(theme.text);
        drawerSearchInput.setHintTextColor(theme.subText);

        ThemeTokens.setBg(drawerPromptBtn, ThemeTokens.makeRoundedBg(
                this, theme.surface, theme.border, 10, 1));
        drawerPromptBtn.setTextColor(theme.text);
        ThemeTokens.setBg(drawerSettingsBtn, ThemeTokens.makeRoundedBg(
                this, theme.surface, theme.border, 10, 1));
        drawerSettingsBtn.setTextColor(theme.text);

        refreshLocalizedTexts();

        if (Build.VERSION.SDK_INT >= 30) {
            Api30InsetsWrapper.setSystemBarLightAppearance(this, !theme.isDark);
        } else if (Build.VERSION.SDK_INT >= 20) {
            Api20InsetsWrapper.setSystemBarLightAppearance(this, !theme.isDark);
        }
    }

    private void refreshLocalizedTexts() {
        updateHeaderLabels();
        promptInput.setHint(I18n.tr("Type a message...", "メッセージを入力..."));
        drawerTitle.setText(I18n.tr("Chat History", "会話履歴"));
        drawerNewBtn.setText(I18n.tr("+ New chat", "+ 新しい会話"));
        newChatIconBtn.setContentDescription(I18n.tr("New chat", "新しい会話"));
        drawerSearchInput.setHint(I18n.tr("Search history...", "履歴を検索..."));
        drawerPromptBtn.setText(I18n.tr("System Prompt", "システム指示"));
        drawerSettingsBtn.setText(I18n.tr("Settings", "設定"));
        rebuildWelcomeCards();
        if (isStreaming && streamingAssistantMsg != null && isAwaitingFirstText()) {
            updateStreamingStatusText();
        }
        if (messageAdapter != null) {
            messageAdapter.notifyDataSetChanged();
        }
        if (threadListAdapter != null) {
            threadListAdapter.notifyDataSetChanged();
        }
        if (voiceHelper != null) {
            voiceHelper.refreshLanguage();
        }
    }

    private void updateSendButtonAppearance() {
        ThemeTokens.setBg(sendBtnContainer, ThemeTokens.makeRoundedBg(
                this, theme.accentBg, theme.accentBg, 18, 0));
        IconFactory.IconType type = isStreaming ? IconFactory.IconType.STOP : IconFactory.IconType.SEND;
        IconFactory.tintImageView(sendIconView, this, type, 18, theme.accentFg);
    }

    private ModelInfo resolveActiveModelInfo() {
        ProviderType provider = ProviderType.fromId(activeProviderId);
        String targetId = activeModelId != null ? activeModelId.trim() : "";
        if (targetId.length() == 0) {
            return new ModelInfo("", "", provider.id, false, false);
        }
        if (activeModelInfo != null
                && targetId.equals(activeModelInfo.id)
                && provider.id.equals(activeModelInfo.providerId)) {
            return activeModelInfo;
        }
        List<ModelInfo> saved = prefs.getSavedModels(provider.id);
        if (saved != null) {
            for (int i = 0; i < saved.size(); i++) {
                ModelInfo m = saved.get(i);
                if (m != null && targetId.equals(m.id)) {
                    return m;
                }
            }
        }
        // Not in the saved list (typed by hand, or the list was never fetched):
        // let the provider's adapter guess, leaning towards "supported" for new names.
        return ProviderAdapter.forProvider(provider).inferModelInfo(targetId);
    }

    private void updateHeaderLabels() {
        if (activeModelId == null || activeModelId.trim().length() == 0) {
            modelPillLabel.setText(I18n.tr("Select Model", "モデルを選択"));
        } else {
            ModelInfo resolved = resolveActiveModelInfo();
            String display = (resolved.displayName != null && resolved.displayName.length() > 0)
                    ? resolved.displayName : activeModelId;
            if (OnboardingLogic.isAutoFreeModel(prefs.getAutoFreeModelId(), activeProviderId, activeModelId)) {
                display = I18n.tr("Free model (auto)", "無料モデル（自動）");
            }
            modelPillLabel.setText(display);
        }

        SystemPromptPreset preset = activeSystemPromptId > 0
                ? dbHelper.getSystemPrompt(activeSystemPromptId)
                : null;
        if (preset != null && !preset.isDefault) {
            promptChip.setText(I18n.tr("Prompt: ", "指示: ") + preset.name);
            promptSubBar.setVisibility(View.VISIBLE);
        } else {
            promptSubBar.setVisibility(View.GONE);
        }
    }

    private void updateWelcomeGhostAnimation() {
        if (welcomeGhostView == null || welcomeScroll == null) {
            return;
        }
        if (welcomeScroll.getVisibility() == View.VISIBLE) {
            if (welcomeGhostView.getAnimation() == null) {
                TranslateAnimation floatAnim = new TranslateAnimation(0f, 0f, -dp(4), dp(4));
                floatAnim.setDuration(2200L);
                floatAnim.setRepeatCount(Animation.INFINITE);
                floatAnim.setRepeatMode(Animation.REVERSE);
                floatAnim.setInterpolator(new AccelerateDecelerateInterpolator());
                welcomeGhostView.startAnimation(floatAnim);
            }
        } else {
            welcomeGhostView.clearAnimation();
        }
    }

    private void updateEmptyOrListVisibility() {
        if (messages.isEmpty()) {
            welcomeScroll.setVisibility(View.VISIBLE);
            chatListView.setVisibility(View.GONE);
        } else {
            welcomeScroll.setVisibility(View.GONE);
            chatListView.setVisibility(View.VISIBLE);
        }
        updateWelcomeGhostAnimation();
        updateScrollToBottomBtn();
        updateNewChatIcon();
    }

    /** The top right button is faint and disabled while the chat is still empty. */
    private void updateNewChatIcon() {
        boolean enabled = !messages.isEmpty();
        int color = enabled ? theme.text : (theme.text & 0x00FFFFFF) | 0x59000000;
        IconFactory.tintImageView(newChatIconBtn, this, IconFactory.IconType.NEW_CHAT, 20, color);
        newChatIconBtn.setEnabled(enabled);
    }

    private void startNewChatSession(boolean stopOngoing) {
        if (stopOngoing && isStreaming) {
            stopStreaming();
        }
        sessionGeneration++;
        currentThread = null;
        messages.clear();
        loadedOffset = 0;
        clearPendingAttachments();
        messageAdapter.setHasMoreHistory(false);
        messageAdapter.setMessages(messages);
        updateHeaderLabels();
        rebuildWelcomeCards();
        updateEmptyOrListVisibility();
        if (threadListAdapter != null) {
            threadListAdapter.notifyDataSetChanged();
        }
        focusPromptForHardKeyboard();
    }

    private void loadThread(ChatThread thread) {
        if (thread == null) {
            return;
        }
        if (isStreaming) {
            stopStreaming();
        }
        sessionGeneration++;
        currentThread = thread;
        activeProviderId = thread.providerId;
        pickerStartProviderId = null;
        activeModelId = thread.modelId;
        activeModelInfo = null;
        activeSystemPromptId = thread.systemPromptId;
        prefs.setActiveProviderId(activeProviderId);
        prefs.setActiveModelId(activeModelId);

        clearPendingAttachments();
        messages.clear();
        int total = dbHelper.getMessageCount(thread.id);
        List<ChatMessage> latest = dbHelper.getLatestMessages(thread.id, PAGE_SIZE);
        messages.addAll(latest);
        loadedOffset = latest.size();

        messageAdapter.setHasMoreHistory(total > loadedOffset);
        messageAdapter.setMessages(messages);
        updateHeaderLabels();
        updateEmptyOrListVisibility();
        userTouchingList = false;
        autoFollowStreaming = true;
        scrollToBottom();
        if (threadListAdapter != null) {
            threadListAdapter.notifyDataSetChanged();
        }
        focusPromptForHardKeyboard();
    }

    private void loadOlderMessages() {
        if (currentThread == null) {
            return;
        }
        final int oldFirstPos = chatListView.getFirstVisiblePosition();
        View firstChild = chatListView.getChildAt(0);
        final int oldTop = firstChild != null ? firstChild.getTop() : 0;
        final boolean hadLoadMoreHeader = true;

        int total = dbHelper.getMessageCount(currentThread.id);
        List<ChatMessage> older = dbHelper.getMessagesPage(currentThread.id, PAGE_SIZE, loadedOffset);
        if (!older.isEmpty()) {
            messages.addAll(0, older);
            loadedOffset += older.size();
        }
        boolean stillHasMore = total > loadedOffset;
        messageAdapter.setHasMoreHistory(stillHasMore);
        messageAdapter.setLoadingHistory(false);
        messageAdapter.setMessages(messages);

        if (!older.isEmpty()) {
            int headerDelta = (hadLoadMoreHeader && !stillHasMore) ? -1 : 0;
            final int targetPos = Math.max(0, oldFirstPos + older.size() + headerDelta);
            chatListView.post(new Runnable() {
                @Override
                public void run() {
                    chatListView.setSelectionFromTop(targetPos, oldTop);
                }
            });
        }
    }

    private void refreshThreadList(String query) {
        drawerThreads.clear();
        if (query != null && query.trim().length() > 0) {
            drawerThreads.addAll(dbHelper.searchThreads(query.trim()));
        } else {
            drawerThreads.addAll(dbHelper.getAllThreads());
        }
        if (threadListAdapter != null) {
            threadListAdapter.notifyDataSetChanged();
        }
    }

    private void sendUserMessage() {
        if (prefs.isLocked()) {
            showPasscodeUnlockDialog();
            return;
        }
        String text = promptInput.getText().toString().trim();
        if (text.length() == 0 && pendingAttachments.isEmpty()) {
            return;
        }
        if (isStreaming) {
            return;
        }
        if (activeModelId == null || activeModelId.trim().length() == 0) {
            Toast.makeText(this,
                    I18n.tr("Please select a model first", "先にモデルを選択してください"),
                    Toast.LENGTH_SHORT).show();
            openModelPicker();
            return;
        }

        promptInput.setText("");
        if (!hardKeyboardMode) {
            ThemeTokens.dismissInputFocus(promptInput, mainRoot);
        }
        long now = System.currentTimeMillis();

        final boolean isNewThread = (currentThread == null);
        if (isNewThread) {
            String initialTitle = LlmDispatcher.buildLocalTitle(text);
            ChatThread created = new ChatThread(
                    0L, initialTitle, activeProviderId, activeModelId, activeSystemPromptId, now, now);
            created.id = dbHelper.insertThread(created);
            currentThread = created;
        }

        ChatMessage userMsg = new ChatMessage(
                currentThread.id, ChatMessage.ROLE_USER, text, activeModelId, now);
        userMsg.attachments.addAll(pendingAttachments);
        userMsg.id = dbHelper.insertMessage(userMsg);
        pendingAttachments.clear();
        renderPendingAttachments();

        messages.add(userMsg);
        messageAdapter.markAnimateMessage(userMsg.id);
        if (prefs.isOnboardingJustDone()) {
            prefs.setOnboardingJustDone(false);
        }
        startAssistantResponse(isNewThread, text);
    }

    private void startAssistantResponse(final boolean isFirstExchange, final String firstUserText) {
        long now = System.currentTimeMillis();
        final ChatMessage assistantMsg = new ChatMessage(
                currentThread.id, ChatMessage.ROLE_ASSISTANT, "", activeModelId, now);
        assistantMsg.id = dbHelper.insertMessage(assistantMsg);
        messages.add(assistantMsg);
        messageAdapter.markAnimateMessage(assistantMsg.id);

        // History without the empty placeholder; the mark of cut-off replies is removed.
        List<ChatMessage> historyForApi = InterruptedReply.historyForApi(messages, messages.size() - 1);
        streamAssistantReply(assistantMsg, historyForApi, isFirstExchange, firstUserText, null);
    }

    /**
     * Continues the last reply when it was cut off: the new text is added to the same message.
     * The saved (marked) text stays in the database until the stream ends.
     */
    private void continueFromMessage(ChatMessage target) {
        if (prefs.isLocked() || target == null || currentThread == null || isStreaming
                || messages.isEmpty()) {
            return;
        }
        int idx = messages.size() - 1;
        ChatMessage last = messages.get(idx);
        if (last.id != target.id || !ChatMessage.ROLE_ASSISTANT.equals(last.role)
                || last.isError || !InterruptedReply.isInterrupted(last.content)) {
            return;
        }
        if (activeModelId == null || activeModelId.trim().length() == 0) {
            Toast.makeText(this,
                    I18n.tr("Please select a model first", "先にモデルを選択してください"),
                    Toast.LENGTH_SHORT).show();
            openModelPicker();
            return;
        }
        // Stored messages before this reply: all of them but the reply itself.
        String titleText = firstExchangeText(messages.subList(0, idx),
                dbHelper.getMessageCount(currentThread.id) - 1);
        List<ChatMessage> historyForApi = InterruptedReply.continuationHistory(messages, idx);
        String marked = last.content;
        last.content = InterruptedReply.strip(marked);
        streamAssistantReply(last, historyForApi, titleText.length() > 0, titleText, marked);
    }

    /**
     * Sends {@code historyForApi} and writes the reply into {@code assistantMsg}. Shared by a
     * normal send, regenerate and continue ({@code continuedFrom} is the saved text with its
     * mark for a continue, otherwise null).
     */
    private void streamAssistantReply(final ChatMessage assistantMsg,
                                      List<ChatMessage> historyForApi,
                                      final boolean isFirstExchange,
                                      final String firstUserText,
                                      final String continuedFrom) {
        final boolean[] continuationGot = new boolean[1];
        continuingOriginal = continuedFrom;
        continuationReceived = false;

        isStreaming = true;
        streamAttemptStatus = LlmDispatcher.STATUS_CONNECTING;
        streamAttempt = 0;
        streamMaxRetries = 0;
        streamHttpStatus = 0;
        streamStartTimeMs = System.currentTimeMillis();
        firstChunkReceived = false;
        streamingAssistantMsg = assistantMsg;

        updateSendButtonAppearance();
        messageAdapter.setStreamingState(true, assistantMsg.id);
        messageAdapter.setMessages(messages);
        updateEmptyOrListVisibility();
        userTouchingList = false;
        autoFollowStreaming = true;
        scrollToBottom();

        String systemPromptText = "";
        if (activeSystemPromptId > 0) {
            SystemPromptPreset preset = dbHelper.getSystemPrompt(activeSystemPromptId);
            if (preset != null && preset.content != null) {
                systemPromptText = preset.content;
            }
        }

        final ProviderType provider = ProviderType.fromId(activeProviderId);
        final String modelId = activeModelId;
        final long threadId = currentThread.id;

        final RawHttpClient.CancelToken[] tokenHolder = new RawHttpClient.CancelToken[1];
        tokenHolder[0] = dispatcher.sendChat(historyForApi, systemPromptText, provider, modelId,
                new LlmDispatcher.StreamCallback() {
                    @Override
                    public void onStatus(int status, int attempt, int maxRetries, int httpStatus) {
                        if (tokenHolder[0].isCancelled() || activeCancelToken != tokenHolder[0]) {
                            return;
                        }
                        streamAttemptStatus = status;
                        streamAttempt = attempt;
                        streamMaxRetries = maxRetries;
                        streamHttpStatus = httpStatus;
                        updateStreamingStatusText();
                    }

                    @Override
                    public void onThinkingDelta(String delta) {
                        if (tokenHolder[0].isCancelled() || activeCancelToken != tokenHolder[0]) {
                            return;
                        }
                        if (delta != null && delta.length() > 0) {
                            firstChunkReceived = true;
                            assistantMsg.thinking = (assistantMsg.thinking != null ? assistantMsg.thinking : "") + delta;
                            if (isAwaitingFirstText()) {
                                updateStreamingStatusText();
                            }
                            messageAdapter.notifyDataSetChanged();
                        }
                    }

                    @Override
                    public void onContentDelta(String delta) {
                        if (tokenHolder[0].isCancelled() || activeCancelToken != tokenHolder[0]) {
                            return;
                        }
                        if (delta != null && delta.length() > 0) {
                            boolean wasEmpty = continuedFrom != null
                                    ? !continuationGot[0]
                                    : (assistantMsg.content == null || assistantMsg.content.length() == 0);
                            continuationGot[0] = true;
                            continuationReceived = true;
                            firstChunkReceived = true;
                            assistantMsg.content = (assistantMsg.content != null ? assistantMsg.content : "") + delta;
                            if (wasEmpty) {
                                stopStreamStatusTicker();
                                messageAdapter.setStreamingStatus("");
                            }
                            messageAdapter.notifyDataSetChanged();
                            if (autoFollowStreaming) {
                                scrollToBottom();
                            } else {
                                updateScrollToBottomBtn();
                            }
                        }
                    }

                    @Override
                    public void onComplete() {
                        if (isSupersededStream(assistantMsg, tokenHolder[0])) {
                            return;
                        }
                        if (continuedFrom != null && !continuationGot[0]) {
                            // Nothing new came (stopped, or an empty answer): keep the cut-off text.
                            assistantMsg.content = continuedFrom;
                        }
                        assistantMsg.isError = false;
                        dbHelper.updateMessage(assistantMsg);

                        if (activeCancelToken == null || activeCancelToken == tokenHolder[0]) {
                            finishStreamingUi();
                        }
                        refreshThreadList(drawerSearchInput.getText().toString());

                        if (BuildConfig.DEBUG) {
                            Log.d("HauntChatTitle", "onComplete: cancelled=" + tokenHolder[0].isCancelled()
                                    + " isFirstExchange=" + isFirstExchange
                                    + " hasUserText=" + (firstUserText != null && firstUserText.length() > 0)
                                    + " hasAssistantText=" + (assistantMsg.content != null && assistantMsg.content.length() > 0)
                                    + " aiTitleEnabled=" + prefs.isAiTitleEnabled());
                        }
                        if (!tokenHolder[0].isCancelled()
                                && isFirstExchange
                                && (continuedFrom == null || continuationGot[0])
                                && firstUserText != null && firstUserText.length() > 0
                                && assistantMsg.content != null && assistantMsg.content.length() > 0) {
                            dispatcher.generateTitle(provider, modelId, firstUserText, assistantMsg.content,
                                    new LlmDispatcher.TitleCallback() {
                                        @Override
                                        public void onTitle(String title) {
                                            if (title != null && title.trim().length() > 0) {
                                                dbHelper.updateThreadTitle(threadId, title.trim());
                                                if (currentThread != null && currentThread.id == threadId) {
                                                    currentThread.title = title.trim();
                                                }
                                                refreshThreadList(drawerSearchInput.getText().toString());
                                            }
                                        }
                                    });
                        }
                    }

                    @Override
                    public void onErrorDetails(int httpStatus, boolean viaProxy, String stage,
                                               String errorType, int elapsedSec) {
                        errorDetailsByMessageId.put(assistantMsg.id,
                                new ErrorDetails(provider.id, modelId, httpStatus, viaProxy,
                                        stage, errorType, elapsedSec));
                    }

                    @Override
                    public void onError(String message, boolean partialPreserved) {
                        if (isSupersededStream(assistantMsg, tokenHolder[0])
                                || (tokenHolder[0].isCancelled()
                                        && InterruptedReply.isInterrupted(assistantMsg.content))) {
                            // Late result after a stop: the text is already saved with its mark.
                            return;
                        }
                        if (assistantMsg.content != null && assistantMsg.content.length() > 0) {
                            // Kept even when partialPreserved is false: a failed continue still
                            // holds the earlier text, which must not be replaced by the error.
                            assistantMsg.content = InterruptedReply.mark(assistantMsg.content,
                                    message != null
                                            ? message
                                            : I18n.tr("Network error occurred", "通信エラーが発生しました"));
                        } else {
                            assistantMsg.content = message != null
                                    ? message
                                    : I18n.tr("Network error occurred", "通信エラーが発生しました");
                            assistantMsg.isError = true;
                        }
                        dbHelper.updateMessage(assistantMsg);
                        if (activeCancelToken == null || activeCancelToken == tokenHolder[0]) {
                            finishStreamingUi();
                        }
                    }
                });
        activeCancelToken = tokenHolder[0];
        startStreamStatusTicker();
    }

    /** Report text for a failed reply. Never includes API keys, proxy token, base URLs or chat content. */
    private String buildErrorReport(ChatMessage message) {
        ErrorDetails d = errorDetailsByMessageId.get(message.id);
        String providerId = d != null ? d.providerId
                : (currentThread != null ? currentThread.providerId : activeProviderId);
        ProviderType provider = ProviderType.fromId(providerId);
        String modelId = d != null ? d.modelId : message.modelId;
        String mode = d == null ? ErrorReport.MODE_UNKNOWN
                : (d.viaProxy ? ErrorReport.MODE_PROXY : ErrorReport.MODE_DIRECT);
        String appVersion = BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")";
        return ErrorReport.build(
                appVersion,
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                Build.MANUFACTURER + " " + Build.MODEL,
                provider.displayName,
                modelId,
                mode,
                d != null ? d.httpStatus : 0,
                d != null ? d.stage : null,
                d != null ? d.errorType : null,
                d != null ? d.elapsedSec : -1,
                message.content,
                prefs.getApiKey(provider.id),
                prefs.getProxyToken());
    }

    private void startStreamStatusTicker() {
        mainHandler.removeCallbacks(streamStatusTicker);
        updateStreamingStatusText();
        mainHandler.postDelayed(streamStatusTicker, 1000L);
    }

    private void stopStreamStatusTicker() {
        mainHandler.removeCallbacks(streamStatusTicker);
    }

    /**
     * True when {@code token} was stopped and "Continue" was tapped again on the same reply before
     * the stopped request's last callback arrived: the text now belongs to the newer request.
     */
    private boolean isSupersededStream(ChatMessage msg, RawHttpClient.CancelToken token) {
        return token.isCancelled() && streamingAssistantMsg == msg
                && activeCancelToken != null && activeCancelToken != token;
    }

    /** True until the reply (or, for a continue, the new part) has produced its first text. */
    private boolean isAwaitingFirstText() {
        if (streamingAssistantMsg == null) {
            return false;
        }
        if (continuingOriginal != null) {
            return !continuationReceived;
        }
        return streamingAssistantMsg.content == null || streamingAssistantMsg.content.length() == 0;
    }

    private void updateStreamingStatusText() {
        if (!isStreaming || streamingAssistantMsg == null) {
            return;
        }
        if (!isAwaitingFirstText()) {
            messageAdapter.setStreamingStatus("");
            return;
        }
        long elapsedSec = Math.max(0L, (System.currentTimeMillis() - streamStartTimeMs) / 1000L);
        boolean hasThinking = (streamingAssistantMsg.thinking != null && streamingAssistantMsg.thinking.length() > 0)
                || firstChunkReceived;
        String statusText;
        if (hasThinking) {
            statusText = I18n.tr(
                    "Thinking... (" + elapsedSec + "s)",
                    "思考中... (" + elapsedSec + "s)");
        } else if (streamAttemptStatus == LlmDispatcher.STATUS_RETRYING) {
            String httpPart = streamHttpStatus > 0 ? (" (HTTP " + streamHttpStatus + ")") : "";
            statusText = I18n.tr(
                    "Transient error" + httpPart + " - Retrying (" + streamAttempt + "/" + streamMaxRetries + ")...",
                    "一時エラー" + httpPart + " - 再試行中 (" + streamAttempt + "/" + streamMaxRetries + ")...");
        } else if (streamAttempt > 0) {
            statusText = I18n.tr(
                    "Reconnecting (" + streamAttempt + "/" + streamMaxRetries + ")... (" + elapsedSec + "s)",
                    "再接続中 (" + streamAttempt + "/" + streamMaxRetries + ")... (" + elapsedSec + "s)");
        } else {
            statusText = I18n.tr(
                    "Connecting... (" + elapsedSec + "s)",
                    "接続・応答待機中... (" + elapsedSec + "s)");
        }
        messageAdapter.setStreamingStatus(statusText);
    }

    private void stopStreaming() {
        if (activeCancelToken != null) {
            activeCancelToken.cancel();
            activeCancelToken = null;
        }
        if (!messages.isEmpty()) {
            ChatMessage last = messages.get(messages.size() - 1);
            if (ChatMessage.ROLE_ASSISTANT.equals(last.role)) {
                if (continuingOriginal != null && !continuationReceived && last == streamingAssistantMsg) {
                    // Stopped before anything new arrived: back to the saved, marked text.
                    last.content = continuingOriginal;
                }
                dbHelper.updateMessage(last);
            }
        }
        finishStreamingUi();
    }

    private void finishStreamingUi() {
        stopStreamStatusTicker();
        isStreaming = false;
        activeCancelToken = null;
        streamingAssistantMsg = null;
        continuingOriginal = null;
        continuationReceived = false;
        updateSendButtonAppearance();
        messageAdapter.setStreamingStatus("");
        messageAdapter.setStreamingState(false, -1L);
        messageAdapter.notifyDataSetChanged();
        if (autoFollowStreaming && chatListView != null) {
            chatListView.removeCallbacks(scrollToBottomRunnable);
            chatListView.postDelayed(scrollToBottomRunnable, 48L);
        } else {
            updateScrollToBottomBtn();
        }
    }

    private void regenerateFromMessage(ChatMessage target) {
        if (target == null || currentThread == null || isStreaming) {
            return;
        }
        int idx = -1;
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).id == target.id) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            return;
        }
        // Remove target and any trailing messages after it
        for (int i = messages.size() - 1; i >= idx; i--) {
            ChatMessage removed = messages.remove(i);
            dbHelper.deleteMessage(removed.id);
        }
        String titleText = firstExchangeText(messages, dbHelper.getMessageCount(currentThread.id));
        startAssistantResponse(titleText.length() > 0, titleText);
    }

    /**
     * The first user text when a retried or continued reply still belongs to the first exchange
     * of a chat with its automatic title, so an AI title may be made; otherwise "".
     */
    private String firstExchangeText(List<ChatMessage> beforeReply, int storedBeforeReply) {
        String first = beforeReply.isEmpty() ? "" : beforeReply.get(0).content;
        return FirstExchange.isUntitledFirstExchange(beforeReply, storedBeforeReply,
                currentThread.title, LlmDispatcher.buildLocalTitle(first)) ? first : "";
    }

    private boolean isAtListBottom() {
        if (chatListView == null) {
            return true;
        }
        int count = chatListView.getCount();
        int childCount = chatListView.getChildCount();
        if (count == 0 || childCount == 0) {
            return true;
        }
        if (chatListView.getLastVisiblePosition() < count - 1) {
            return false;
        }
        View lastChild = chatListView.getChildAt(childCount - 1);
        if (lastChild == null) {
            return false;
        }
        int listBottom = chatListView.getHeight() - chatListView.getPaddingBottom();
        if (listBottom <= 0) {
            return true;
        }
        return lastChild.getBottom() <= listBottom + dp(24);
    }

    private boolean alignLastItemToBottom() {
        if (chatListView == null || messageAdapter == null) {
            return false;
        }
        int count = messageAdapter.getCount();
        if (count <= 0) {
            return true;
        }
        int lastIdx = count - 1;
        int firstVis = chatListView.getFirstVisiblePosition();
        int lastVis = chatListView.getLastVisiblePosition();
        int childCount = chatListView.getChildCount();
        int listHeight = chatListView.getHeight();
        int listBottom = listHeight - chatListView.getPaddingBottom();
        if (listHeight > 0 && childCount > 0 && lastIdx >= firstVis && lastIdx <= lastVis) {
            View lastChild = chatListView.getChildAt(lastIdx - firstVis);
            if (lastChild != null && lastChild.getHeight() > 0) {
                int desiredTop = listBottom - lastChild.getHeight();
                chatListView.setSelectionFromTop(lastIdx, desiredTop);
                return true;
            }
        }
        return false;
    }

    private void updateScrollToBottomBtn() {
        if (scrollToBottomBtn == null || chatListView == null || messageAdapter == null) {
            return;
        }
        if (chatListView.getVisibility() != View.VISIBLE || messageAdapter.getCount() == 0) {
            scrollBtnTargetVisible = false;
            scrollToBottomBtn.clearAnimation();
            scrollToBottomBtn.setVisibility(View.GONE);
            return;
        }
        boolean show = !isAtListBottom();
        if (show == scrollBtnTargetVisible) {
            return;
        }
        scrollBtnTargetVisible = show;
        scrollToBottomBtn.clearAnimation();
        if (show) {
            scrollToBottomBtn.setVisibility(View.VISIBLE);
            AlphaAnimation fadeIn = new AlphaAnimation(0.0f, 1.0f);
            fadeIn.setDuration(140L);
            fadeIn.setInterpolator(new DecelerateInterpolator());
            scrollToBottomBtn.startAnimation(fadeIn);
        } else if (scrollToBottomBtn.getVisibility() == View.VISIBLE) {
            AlphaAnimation fadeOut = new AlphaAnimation(1.0f, 0.0f);
            fadeOut.setDuration(120L);
            fadeOut.setInterpolator(new DecelerateInterpolator());
            fadeOut.setAnimationListener(new Animation.AnimationListener() {
                @Override
                public void onAnimationStart(Animation animation) {}

                @Override
                public void onAnimationEnd(Animation animation) {
                    if (!scrollBtnTargetVisible && scrollToBottomBtn != null) {
                        scrollToBottomBtn.setVisibility(View.GONE);
                    }
                }

                @Override
                public void onAnimationRepeat(Animation animation) {}
            });
            scrollToBottomBtn.startAnimation(fadeOut);
        }
    }

    private void scrollToBottom() {
        if (chatListView == null) {
            return;
        }
        chatListView.removeCallbacks(scrollToBottomRunnable);
        chatListView.post(scrollToBottomRunnable);
    }

    // ---- Menus & Dialogs ----

    private void openModelPicker() {
        ModelPickerDialog dialog = new ModelPickerDialog(
                this, prefs, theme, activeProviderId, activeModelId, pickerStartProviderId,
                new ModelPickerDialog.OnModelSelectedListener() {
                    @Override
                    public void onModelSelected(ModelInfo model) {
                        if (model != null) {
                            activeModelInfo = model;
                            activeProviderId = model.providerId;
                            pickerStartProviderId = null;
                            activeModelId = model.id;
                            prefs.setActiveProviderId(activeProviderId);
                            prefs.setActiveModelId(activeModelId);
                            prefs.setAutoFreeModelId("");
                            prefs.setAutoGeminiModelId("");
                            if (currentThread != null) {
                                currentThread.providerId = activeProviderId;
                                currentThread.modelId = activeModelId;
                                dbHelper.updateThreadModel(currentThread.id, activeProviderId, activeModelId);
                            }
                            updateHeaderLabels();
                            if (currentThread == null) {
                                rebuildWelcomeCards();
                            }
                            ProviderLabels.maybeShowUntestedNotice(MainActivity.this, prefs,
                                    ProviderType.fromId(activeProviderId));
                        }
                    }
                });
        dialog.show();
    }

    private void openSystemPromptDialog() {
        SystemPromptDialog dialog = new SystemPromptDialog(
                this, dbHelper, theme, activeSystemPromptId,
                new SystemPromptDialog.OnPresetActionListener() {
                    @Override
                    public void onPresetSelected(SystemPromptPreset preset) {
                        activeSystemPromptId = preset != null ? preset.id : 0L;
                        if (currentThread != null) {
                            currentThread.systemPromptId = activeSystemPromptId;
                            dbHelper.updateThreadSystemPrompt(currentThread.id, activeSystemPromptId);
                        }
                        updateHeaderLabels();
                    }

                    @Override
                    public void onPresetsUpdated() {
                        updateHeaderLabels();
                    }
                });
        dialog.show();
    }

    private void openSettingsDialog() {
        SettingsDialog dialog = new SettingsDialog(
                this, prefs, theme, ProviderType.fromId(activeProviderId),
                new SettingsDialog.SettingsListener() {
                    @Override
                    public void onThemeChanged(boolean isDark) {
                        prefs.setDarkTheme(isDark);
                        applyTheme();
                    }

                    @Override
                    public void onProviderChosen(ProviderType provider) {
                        pickerStartProviderId = provider.id.equals(activeProviderId) ? null : provider.id;
                    }

                    @Override
                    public void onSettingsSaved() {
                        applyTheme();
                    }

                    @Override
                    public void onHardKeyboardModeChanged() {
                        onHardKeyboardSettingChanged();
                    }

                    @Override
                    public void onExportJsonRequested() {
                        startExportJson();
                    }

                    @Override
                    public void onImportJsonRequested() {
                        startImportJson();
                    }

                    @Override
                    public void onExportMarkdownRequested() {
                        startExportMarkdown();
                    }

                    @Override
                    public void onCopyErrorReportRequested() {
                        copyErrorReportFromAbout();
                    }
                });
        dialog.show();
    }

    /**
     * "Copy error report" on the About screen: the latest failed reply in the open chat, or,
     * when there is none, the same report without an error. Never includes keys or chat content.
     */
    private void copyErrorReportFromAbout() {
        ChatMessage lastError = null;
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessage m = messages.get(i);
            if (m != null && m.isError) {
                lastError = m;
                break;
            }
        }
        String noError;
        String copied;
        LocalizedText t = LocalizedText.open(this);
        try {
            noError = t.get(R.string.about_report_no_error);
            copied = t.get(R.string.about_report_copied);
        } finally {
            t.close();
        }
        String report;
        if (lastError != null) {
            report = buildErrorReport(lastError);
        } else {
            String providerId = currentThread != null ? currentThread.providerId : activeProviderId;
            ProviderType provider = ProviderType.fromId(providerId);
            report = ErrorReport.build(
                    BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")",
                    Build.VERSION.RELEASE,
                    Build.VERSION.SDK_INT,
                    Build.MANUFACTURER + " " + Build.MODEL,
                    provider.displayName,
                    currentThread != null ? currentThread.modelId : null,
                    ErrorReport.MODE_UNKNOWN,
                    0,
                    noError,
                    prefs.getApiKey(provider.id),
                    prefs.getProxyToken());
        }
        ClipboardHelper.copyText(this, report);
        Toast.makeText(this, copied, Toast.LENGTH_LONG).show();
    }

    private void showAttachMenu() {
        final boolean visionSupported = resolveActiveModelInfo().supportsVision;
        final String imageItem = visionSupported
                ? I18n.tr("Attach Image (Vision)", "画像を添付（Vision）")
                : I18n.tr("Attach Image (Not supported by current model)", "画像を添付（現在のモデルは非対応）");
        final String[] items = new String[]{
                imageItem,
                I18n.tr("Attach Text / Code File", "テキスト / コードファイルを添付"),
                I18n.tr("Change System Prompt", "システム指示を変更")
        };
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Menu", "メニュー"))
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            if (!visionSupported) {
                                Toast.makeText(MainActivity.this,
                                        I18n.tr("The selected model does not support image input. Please choose a Vision-capable model in the Model Picker.",
                                                "選択中のモデルは画像入力に非対応です。モデルピッカーで Vision 対応モデルを選んでください。"),
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            launchImagePicker();
                        } else if (which == 1) {
                            launchTextFilePicker();
                        } else if (which == 2) {
                            openSystemPromptDialog();
                        }
                    }
                })
                .show();
    }

    private void launchImagePicker() {
        Intent intent;
        if (Build.VERSION.SDK_INT >= 33) {
            intent = Api33PhotoPickerWrapper.createPickImageIntent(this);
        } else {
            intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
        }
        try {
            startActivityForResult(Intent.createChooser(intent, I18n.tr("Select Image", "画像を選択")), REQ_PICK_IMAGE);
        } catch (Exception e) {
            Toast.makeText(this, I18n.tr("Could not open image picker", "画像ピッカーを開けませんでした"), Toast.LENGTH_SHORT).show();
        }
    }

    private void launchTextFilePicker() {
        Intent intent;
        if (Build.VERSION.SDK_INT >= 19) {
            intent = Api19SafWrapper.createOpenDocumentIntent("*/*");
        } else {
            intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
        }
        try {
            startActivityForResult(Intent.createChooser(intent, I18n.tr("Select Text File", "テキストファイルを選択")), REQ_PICK_TEXT);
        } catch (Exception e) {
            Toast.makeText(this, I18n.tr("Could not open file picker", "ファイルピッカーを開けませんでした"), Toast.LENGTH_SHORT).show();
        }
    }

    private void launchVoiceInput() {
        Intent intent = VoiceHelper.createSpeechRecognitionIntent(I18n.tr("Speak now", "話してください"));
        try {
            startActivityForResult(intent, REQ_SPEECH);
        } catch (Exception e) {
            Toast.makeText(this, I18n.tr("Voice input is unavailable", "音声入力が利用できません"), Toast.LENGTH_SHORT).show();
        }
    }

    private void showThreadOptionsDialog(final ChatThread thread) {
        final String[] opts = new String[]{
                I18n.tr("Rename Title", "タイトルを変更"),
                I18n.tr("Share / Save as Markdown", "Markdown で共有/保存"),
                I18n.tr("Delete Thread", "スレッドを削除")
        };
        new AlertDialog.Builder(this)
                .setTitle(thread.title)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            showRenameThreadDialog(thread);
                        } else if (which == 1) {
                            exportSingleThreadMarkdown(thread);
                        } else if (which == 2) {
                            dbHelper.deleteThread(thread.id);
                            if (currentThread != null && currentThread.id == thread.id) {
                                startNewChatSession(false);
                            }
                            refreshThreadList(drawerSearchInput.getText().toString());
                        }
                    }
                })
                .show();
    }

    private void showRenameThreadDialog(final ChatThread thread) {
        final EditText input = new EditText(this);
        input.setText(thread.title);
        input.setSingleLine(true);
        ThemeTokens.enableHideKeyboardOnEnter(input, null);
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Rename Title", "タイトルを変更"))
                .setView(input)
                .setPositiveButton(I18n.tr("Save", "保存"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String newTitle = input.getText().toString().trim();
                        if (newTitle.length() > 0) {
                            dbHelper.updateThreadTitle(thread.id, newTitle);
                            if (currentThread != null && currentThread.id == thread.id) {
                                currentThread.title = newTitle;
                            }
                            refreshThreadList(drawerSearchInput.getText().toString());
                        }
                    }
                })
                .setNegativeButton(I18n.tr("Cancel", "キャンセル"), null)
                .show();
    }

    private void showPasscodeUnlockDialog() {
        final EditText pinInput = new EditText(this);
        pinInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pinInput.setSingleLine(true);
        pinInput.setHint(I18n.tr("Enter passcode", "パスコードを入力"));
        ThemeTokens.enableHideKeyboardOnEnter(pinInput, null);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Unlock", "ロック解除"))
                .setMessage(I18n.tr("Enter your passcode to unlock API keys", "API キー保護のためパスコードを入力してください"))
                .setView(pinInput)
                .setCancelable(false)
                .setPositiveButton(I18n.tr("Unlock", "解除"), null)
                .create();
        dlg.show();
        dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String pin = pinInput.getText().toString();
                if (prefs.unlockWithPasscode(pin)) {
                    dlg.dismiss();
                } else {
                    pinInput.setError(I18n.tr("Incorrect passcode", "パスコードが違います"));
                }
            }
        });
    }

    private void showAttachmentPreviewDialog(Attachment attachment) {
        if (attachment == null) {
            return;
        }
        if (attachment.type == Attachment.TYPE_TEXT) {
            String body = attachment.textContent != null ? attachment.textContent : "";
            if (body.length() > 4000) {
                body = body.substring(0, 4000) + I18n.tr("\n...(truncated)", "\n...(省略)");
            }
            new AlertDialog.Builder(this)
                    .setTitle(attachment.displayName)
                    .setMessage(body)
                    .setPositiveButton(I18n.tr("Close", "閉じる"), null)
                    .show();
        } else {
            Toast.makeText(this, attachment.displayName + " (" + attachment.sizeBytes + " bytes)", Toast.LENGTH_SHORT).show();
        }
    }

    // ---- Export / Import ----

    private void startExportJson() {
        final String name = "hauntchat-backup-" + timestampName() + ".json";
        if (Build.VERSION.SDK_INT >= 19) {
            try {
                startActivityForResult(
                        Api19SafWrapper.createCreateDocumentIntent(name, "application/json"),
                        REQ_EXPORT_JSON);
                return;
            } catch (Exception ignored) {
            }
        }
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String json = ExportImportManager.buildJsonExport(dbHelper.getAllThreads(), dbHelper);
                    final File saved = ExportImportManager.writeToLegacyExternal(MainActivity.this, name, json);
                    final Intent share = ExportImportManager.createShareIntent(
                            MainActivity.this, name, json, "application/json");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    I18n.tr("Saved: ", "保存しました: ") + saved.getAbsolutePath(), Toast.LENGTH_LONG).show();
                            startActivity(Intent.createChooser(share, I18n.tr("Share Backup", "バックアップを共有")));
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    I18n.tr("Export failed: ", "エクスポート失敗: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private void startImportJson() {
        Intent intent;
        if (Build.VERSION.SDK_INT >= 19) {
            intent = Api19SafWrapper.createOpenDocumentIntent("application/json");
        } else {
            intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
        }
        try {
            startActivityForResult(Intent.createChooser(intent, I18n.tr("Select JSON Backup", "JSON バックアップを選択")), REQ_IMPORT_JSON);
        } catch (Exception e) {
            Toast.makeText(this, I18n.tr("Could not open file picker", "ファイルピッカーを開けませんでした"), Toast.LENGTH_SHORT).show();
        }
    }

    private void startExportMarkdown() {
        if (currentThread == null || messages.isEmpty()) {
            Toast.makeText(this, I18n.tr("No conversation to export", "エクスポートする会話がありません"), Toast.LENGTH_SHORT).show();
            return;
        }
        exportSingleThreadMarkdown(currentThread);
    }

    private void exportSingleThreadMarkdown(final ChatThread thread) {
        final String name = "chat-" + thread.id + "-" + timestampName() + ".md";
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<ChatMessage> allMsgs = dbHelper.getAllMessages(thread.id);
                    final String md = ExportImportManager.buildMarkdownExport(thread, allMsgs);
                    if (Build.VERSION.SDK_INT >= 19) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                pendingMarkdownExport = md;
                                try {
                                    startActivityForResult(
                                            Api19SafWrapper.createCreateDocumentIntent(name, "text/markdown"),
                                            REQ_EXPORT_MD);
                                } catch (Exception e) {
                                    runLegacyMarkdownExport(name, md);
                                }
                            }
                        });
                    } else {
                        runLegacyMarkdownExport(name, md);
                    }
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    I18n.tr("Export failed: ", "エクスポート失敗: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private void runLegacyMarkdownExport(final String name, final String md) {
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final File saved = ExportImportManager.writeToLegacyExternal(MainActivity.this, name, md);
                    final Intent share = ExportImportManager.createShareIntent(
                            MainActivity.this, name, md, "text/markdown");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    I18n.tr("Saved: ", "保存しました: ") + saved.getAbsolutePath(), Toast.LENGTH_LONG).show();
                            startActivity(Intent.createChooser(share, I18n.tr("Share Markdown", "Markdown を共有")));
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    I18n.tr("Export failed: ", "エクスポート失敗: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private String pendingMarkdownExport;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }

        if (requestCode == REQ_SPEECH) {
            String spoken = VoiceHelper.extractRecognizedText(data);
            if (spoken != null && spoken.length() > 0) {
                String cur = promptInput.getText().toString();
                promptInput.setText(cur.length() > 0 ? (cur + " " + spoken) : spoken);
                promptInput.setSelection(promptInput.getText().length());
            }
            return;
        }

        final Uri uri = data.getData();
        if (uri == null) {
            return;
        }

        if (requestCode == REQ_PICK_IMAGE) {
            final int maxEdge = prefs.getMaxImageEdgePx();
            final long genAtStart = sessionGeneration;
            ioExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        final Attachment att = AttachmentHelper.importImageFromUri(MainActivity.this, uri, maxEdge);
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (genAtStart != sessionGeneration) {
                                    if (att.filePath != null) {
                                        AttachmentHelper.deleteAttachmentFile(att.filePath);
                                    }
                                    return;
                                }
                                pendingAttachments.add(att);
                                renderPendingAttachments();
                            }
                        });
                    } catch (final Exception e) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        I18n.tr("Image load error: ", "画像読込エラー: ") + e.getMessage(), Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                }
            });
        } else if (requestCode == REQ_PICK_TEXT) {
            final long genAtStart = sessionGeneration;
            ioExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        final Attachment att = AttachmentHelper.importTextFromUri(MainActivity.this, uri);
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (genAtStart != sessionGeneration) {
                                    return;
                                }
                                pendingAttachments.add(att);
                                renderPendingAttachments();
                                if (att.truncated) {
                                    Toast.makeText(MainActivity.this,
                                            I18n.tr("Attached first 100KB due to size limit", "100KB 上限のため先頭のみ添付しました"),
                                            Toast.LENGTH_SHORT).show();
                                }
                            }
                        });
                    } catch (final Exception e) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        I18n.tr("File load error: ", "ファイル読込エラー: ") + e.getMessage(), Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                }
            });
        } else if (requestCode == REQ_EXPORT_JSON) {
            ioExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        String json = ExportImportManager.buildJsonExport(dbHelper.getAllThreads(), dbHelper);
                        ExportImportManager.writeToUri(MainActivity.this, uri, json);
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        I18n.tr("JSON backup saved", "JSON バックアップを保存しました"), Toast.LENGTH_SHORT).show();
                            }
                        });
                    } catch (final Exception e) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        I18n.tr("Save failed: ", "保存失敗: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            });
        } else if (requestCode == REQ_IMPORT_JSON) {
            ioExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        String json = ExportImportManager.readFromUri(MainActivity.this, uri);
                        final int count = ExportImportManager.importJson(json, dbHelper);
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                refreshThreadList("");
                                Toast.makeText(MainActivity.this,
                                        I18n.tr("Imported " + count + " thread(s)", count + " 件のスレッドをインポートしました"),
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    } catch (final Exception e) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        I18n.tr("Import failed: ", "インポート失敗: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            });
        } else if (requestCode == REQ_EXPORT_MD) {
            final String md = pendingMarkdownExport;
            pendingMarkdownExport = null;
            if (md != null) {
                ioExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ExportImportManager.writeToUri(MainActivity.this, uri, md);
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    Toast.makeText(MainActivity.this,
                                            I18n.tr("Markdown saved", "Markdown を保存しました"), Toast.LENGTH_SHORT).show();
                                }
                            });
                        } catch (final Exception e) {
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    Toast.makeText(MainActivity.this,
                                            I18n.tr("Save failed: ", "保存失敗: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                                }
                            });
                        }
                    }
                });
            }
        }
    }

    private void clearPendingAttachments() {
        for (int i = 0; i < pendingAttachments.size(); i++) {
            Attachment att = pendingAttachments.get(i);
            if (att.type == Attachment.TYPE_IMAGE && att.filePath != null) {
                AttachmentHelper.deleteAttachmentFile(att.filePath);
            }
        }
        pendingAttachments.clear();
        renderPendingAttachments();
    }

    private void renderPendingAttachments() {
        pendingAttachRow.removeAllViews();
        if (pendingAttachments.isEmpty()) {
            pendingAttachRow.setVisibility(View.GONE);
            return;
        }
        pendingAttachRow.setVisibility(View.VISIBLE);
        for (int i = 0; i < pendingAttachments.size(); i++) {
            final int index = i;
            final Attachment att = pendingAttachments.get(i);

            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(10), dp(5), dp(8), dp(5));
            ThemeTokens.setBg(chip, ThemeTokens.makeRoundedBg(
                    this, theme.surface, theme.border, 12, 1));
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.rightMargin = dp(6);
            chip.setLayoutParams(chipLp);

            ImageView icon = IconFactory.createIconView(
                    this,
                    att.type == Attachment.TYPE_IMAGE ? IconFactory.IconType.IMAGE : IconFactory.IconType.FILE,
                    14,
                    theme.subText);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(14), dp(14));
            iLp.rightMargin = dp(5);
            icon.setLayoutParams(iLp);
            chip.addView(icon);

            TextView name = new TextView(this);
            String label = att.displayName != null ? att.displayName : "file";
            if (label.length() > 18) {
                label = label.substring(0, 15) + "...";
            }
            name.setText(label);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            name.setTextColor(theme.text);
            chip.addView(name);

            ImageView close = IconFactory.createIconView(this, IconFactory.IconType.CLOSE, 14, theme.subText);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(18), dp(18));
            cLp.leftMargin = dp(6);
            close.setLayoutParams(cLp);
            close.setPadding(dp(2), dp(2), dp(2), dp(2));
            close.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Attachment removed = pendingAttachments.remove(index);
                    if (removed.type == Attachment.TYPE_IMAGE && removed.filePath != null) {
                        AttachmentHelper.deleteAttachmentFile(removed.filePath);
                    }
                    renderPendingAttachments();
                }
            });
            chip.addView(close);

            pendingAttachRow.addView(chip);
        }
    }

    private String timestampName() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
    }

    private int dp(int value) {
        return ThemeTokens.dp(this, value);
    }

    // ---- Drawer Thread List Adapter ----

    private final class ThreadListAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return drawerThreads.size();
        }

        @Override
        public Object getItem(int position) {
            return drawerThreads.get(position);
        }

        @Override
        public long getItemId(int position) {
            return drawerThreads.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView titleView;
            TextView subView;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                titleView = (TextView) row.getChildAt(0);
                subView = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));

                titleView = new TextView(MainActivity.this);
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                titleView.setSingleLine(true);
                row.addView(titleView);

                subView = new TextView(MainActivity.this);
                subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                subView.setSingleLine(true);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = dp(2);
                subView.setLayoutParams(sLp);
                row.addView(subView);
            }

            ChatThread thread = drawerThreads.get(position);
            boolean isSelected = (currentThread != null && currentThread.id == thread.id);
            ThemeTokens.setBg(row, ThemeTokens.makeRoundedBg(
                    MainActivity.this,
                    isSelected ? theme.surface : Color.TRANSPARENT,
                    isSelected ? theme.border : Color.TRANSPARENT,
                    10,
                    isSelected ? 1 : 0));

            titleView.setText(thread.title != null ? thread.title : I18n.tr("Untitled Thread", "無題のスレッド"));
            titleView.setTextColor(theme.text);
            titleView.setTypeface(Typeface.create(
                    Typeface.SANS_SERIF, isSelected ? Typeface.BOLD : Typeface.NORMAL));

            if (thread.matchSnippet != null && thread.matchSnippet.length() > 0) {
                subView.setText(thread.matchSnippet);
                subView.setVisibility(View.VISIBLE);
            } else {
                subView.setText(thread.modelId != null ? thread.modelId : "");
                subView.setVisibility(View.VISIBLE);
            }
            subView.setTextColor(theme.subText);

            return row;
        }
    }
}
