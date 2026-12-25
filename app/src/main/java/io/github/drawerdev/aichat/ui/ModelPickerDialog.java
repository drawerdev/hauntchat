package io.github.drawerdev.aichat.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.drawerdev.aichat.model.ModelInfo;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.model.ProxyMode;
import io.github.drawerdev.aichat.net.LlmDispatcher;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.util.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Searchable model picker modal with persisted model cache per provider,
 * auto-fetch when credentials are ready, custom model ID selection, and Vision/Thinking badges.
 */
public class ModelPickerDialog {
    public interface OnModelSelectedListener {
        void onModelSelected(ModelInfo model);
    }

    private final Context context;
    private final SecurePrefManager prefManager;
    private final ThemeTokens theme;
    private final String currentProviderId;
    private final String currentModelId;
    private final OnModelSelectedListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Dialog dialog;
    private View focusHolder;
    private ProviderType selectedFilterProvider = null; // null == All
    private String searchQuery = "";
    private boolean isFetching = false;

    private final Map<String, List<ModelInfo>> fetchedCache = new HashMap<String, List<ModelInfo>>();
    private final List<ModelInfo> visibleModels = new ArrayList<ModelInfo>();

    private TextView providerLabel;
    private TextView fetchBtn;
    private TextView statusText;
    private ListView listView;
    private TextView customModelBtn;
    private TextView emptyHintText;
    private EditText searchInput;
    private ImageView clearSearchBtn;
    private ModelListAdapter listAdapter;

    public ModelPickerDialog(
            Context context,
            SecurePrefManager prefManager,
            ThemeTokens theme,
            String currentProviderId,
            String currentModelId,
            String startProviderId,
            OnModelSelectedListener listener) {
        this.context = context;
        this.prefManager = prefManager;
        this.theme = theme == null ? ThemeTokens.DARK : theme;
        this.currentProviderId = currentProviderId;
        this.currentModelId = currentModelId;
        this.listener = listener;
        // The provider listed first; null means the one of the current model.
        String shownProviderId = startProviderId != null ? startProviderId : currentProviderId;
        if (shownProviderId != null && shownProviderId.length() > 0) {
            this.selectedFilterProvider = ProviderType.fromId(shownProviderId);
        }
        loadSavedModelsFromPrefs();
    }

    private void loadSavedModelsFromPrefs() {
        fetchedCache.clear();
        if (prefManager == null) {
            return;
        }
        ProviderType[] providers = ProviderType.values();
        for (int i = 0; i < providers.length; i++) {
            ProviderType p = providers[i];
            List<ModelInfo> saved = prefManager.getSavedModels(p.id);
            if (saved != null && !saved.isEmpty()) {
                fetchedCache.put(p.id, saved);
            }
        }
    }

    public void show() {
        loadSavedModelsFromPrefs();

        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = buildContent();
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int width = Math.min((int) (dm.widthPixels * 0.94f), ThemeTokens.dp(context, 480));
        int height = Math.min((int) (dm.heightPixels * 0.86f), ThemeTokens.dp(context, 640));
        DialogFrame.install(dialog, root, width, height,
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);

        refreshProviderLabel();
        refreshFetchButtonLabel();
        rebuildVisibleList();
        dialog.show();
        if (focusHolder != null) {
            focusHolder.requestFocus();
        }
        maybeAutoFetchForActiveProvider();
    }

    public void dismiss() {
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private LinearLayout buildContent() {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);
        root.setPadding(
                ThemeTokens.dp(context, 16),
                ThemeTokens.dp(context, 14),
                ThemeTokens.dp(context, 16),
                ThemeTokens.dp(context, 14));
        ThemeTokens.setBg(root, ThemeTokens.makeRoundedBg(context, theme.bg, theme.border, 16, 1));

        focusHolder = new View(context);
        focusHolder.setFocusable(true);
        focusHolder.setFocusableInTouchMode(true);
        focusHolder.setLayoutParams(new LinearLayout.LayoutParams(0, 0));
        root.addView(focusHolder);

        // Header
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.bottomMargin = ThemeTokens.dp(context, 10);
        header.setLayoutParams(headerLp);

        TextView title = new TextView(context);
        title.setText(I18n.tr("Select Model", "モデル選択"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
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
        root.addView(header);

        // Search / Custom model ID box
        LinearLayout searchBox = new LinearLayout(context);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 6));
        ThemeTokens.setBg(searchBox, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 14, 1));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.bottomMargin = ThemeTokens.dp(context, 10);
        searchBox.setLayoutParams(searchLp);

        ImageView searchIcon = IconFactory.createIconView(context, IconFactory.IconType.SEARCH, 16, theme.subText);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(
                ThemeTokens.dp(context, 16), ThemeTokens.dp(context, 16));
        siLp.rightMargin = ThemeTokens.dp(context, 8);
        searchIcon.setLayoutParams(siLp);
        searchBox.addView(searchIcon);

        searchInput = new EditText(context);
        searchInput.setHint(I18n.tr("Search models or enter custom model ID", "モデル検索 / モデルIDを直接入力"));
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchInput.setTextColor(theme.text);
        searchInput.setHintTextColor(theme.subText);
        searchInput.setSingleLine(true);
        searchInput.setSelectAllOnFocus(false);
        ThemeTokens.enableHideKeyboardOnEnter(searchInput, focusHolder);
        ThemeTokens.setBg(searchInput, null);
        searchInput.setPadding(0, ThemeTokens.dp(context, 4), 0, ThemeTokens.dp(context, 4));
        searchInput.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        searchBox.addView(searchInput);

        clearSearchBtn = IconFactory.createIconView(context, IconFactory.IconType.CLOSE, 16, theme.subText);
        clearSearchBtn.setPadding(
                ThemeTokens.dp(context, 4),
                ThemeTokens.dp(context, 4),
                ThemeTokens.dp(context, 4),
                ThemeTokens.dp(context, 4));
        clearSearchBtn.setVisibility(View.GONE);
        clearSearchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchInput.setText("");
            }
        });
        searchBox.addView(clearSearchBtn);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim();
                clearSearchBtn.setVisibility(searchQuery.length() > 0 ? View.VISIBLE : View.GONE);
                rebuildVisibleList();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
        root.addView(searchBox);

        // Compact 1-row Provider dropdown + Fetch button so the model list keeps maximum vertical space
        LinearLayout controlRow = new LinearLayout(context);
        controlRow.setOrientation(LinearLayout.HORIZONTAL);
        controlRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.bottomMargin = ThemeTokens.dp(context, 8);
        controlRow.setLayoutParams(crLp);

        LinearLayout providerBtn = new LinearLayout(context);
        providerBtn.setOrientation(LinearLayout.HORIZONTAL);
        providerBtn.setGravity(Gravity.CENTER_VERTICAL);
        providerBtn.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 7),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 7));
        ThemeTokens.setBg(providerBtn, ThemeTokens.makeRoundedBg(
                context, theme.surface, theme.border, 12, 1));
        providerBtn.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        providerBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ThemeTokens.dismissInputFocus(searchInput, focusHolder);
                showProviderChooser();
            }
        });

        providerLabel = new TextView(context);
        providerLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        providerLabel.setTextColor(theme.text);
        providerLabel.setSingleLine(true);
        providerLabel.setEllipsize(TextUtils.TruncateAt.END);
        providerLabel.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        providerBtn.addView(providerLabel);

        ImageView providerChevron = IconFactory.createIconView(
                context, IconFactory.IconType.CHEVRON_DOWN, 14, theme.subText);
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                ThemeTokens.dp(context, 14), ThemeTokens.dp(context, 14));
        pcLp.leftMargin = ThemeTokens.dp(context, 6);
        providerChevron.setLayoutParams(pcLp);
        providerBtn.addView(providerChevron);
        controlRow.addView(providerBtn);

        fetchBtn = new TextView(context);
        fetchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        fetchBtn.setTextColor(theme.text);
        fetchBtn.setSingleLine(true);
        fetchBtn.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 7),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 7));
        ThemeTokens.setBg(fetchBtn, ThemeTokens.makeRoundedBg(
                context, theme.surfaceAlt, theme.border, 12, 1));
        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbLp.leftMargin = ThemeTokens.dp(context, 8);
        fetchBtn.setLayoutParams(fbLp);
        fetchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startFetchModels();
            }
        });
        controlRow.addView(fetchBtn);
        root.addView(controlRow);

        statusText = new TextView(context);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statusText.setTextColor(theme.subText);
        // Errors such as "the PC proxy has no key for X; set Y" must be readable in full.
        statusText.setMaxLines(5);
        statusText.setVisibility(View.GONE);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.bottomMargin = ThemeTokens.dp(context, 6);
        statusText.setLayoutParams(stLp);
        root.addView(statusText);

        // Empty hint view
        emptyHintText = new TextView(context);
        emptyHintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        emptyHintText.setTextColor(theme.subText);
        emptyHintText.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        emptyHintText.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 4));
        // Shares the leftover height with the list, so when the keyboard shrinks the dialog
        // this hint gives way and the "Use custom ID" button below stays visible.
        emptyHintText.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        emptyHintText.setVisibility(View.GONE);
        root.addView(emptyHintText);

        // Model ListView
        listView = new ListView(context);
        listView.setCacheColorHint(0);
        listView.setDivider(null);
        listView.setDividerHeight(ThemeTokens.dp(context, 6));
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        listAdapter = new ModelListAdapter();
        listView.setAdapter(listAdapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < visibleModels.size()) {
                    ModelInfo chosen = visibleModels.get(position);
                    if (listener != null) {
                        listener.onModelSelected(chosen);
                    }
                    dismiss();
                }
            }
        });
        root.addView(listView);

        // "Use custom model ID" action tucked below the list so partial search results always take priority
        customModelBtn = new TextView(context);
        customModelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        customModelBtn.setSingleLine(true);
        customModelBtn.setEllipsize(TextUtils.TruncateAt.END);
        customModelBtn.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 8));
        LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cmLp.topMargin = ThemeTokens.dp(context, 8);
        customModelBtn.setLayoutParams(cmLp);
        customModelBtn.setVisibility(View.GONE);
        customModelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (searchQuery.length() == 0) {
                    return;
                }
                ProviderType target = resolveFetchTargetProvider();
                ModelInfo custom = new ModelInfo(searchQuery, searchQuery, target.id, false, false);
                if (listener != null) {
                    listener.onModelSelected(custom);
                }
                dismiss();
            }
        });
        root.addView(customModelBtn);

        return root;
    }

    private void showProviderChooser() {
        final ProviderType[] providers = ProviderType.values();
        String[] labels = new String[providers.length + 1];
        labels[0] = I18n.tr("All Providers", "すべて");
        int checkedIndex = 0;
        for (int i = 0; i < providers.length; i++) {
            labels[i + 1] = ProviderLabels.plainLabel(providers[i]);
            if (providers[i] == selectedFilterProvider) {
                checkedIndex = i + 1;
            }
        }
        // A themed dialog instead of AlertDialog.setSingleChoiceItems: on Android 2.3 the
        // system list is drawn on a bright white panel that clashes with the dark theme.
        final Dialog chooser = new Dialog(context);
        chooser.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeTokens.dp(context, 14);
        box.setPadding(pad, pad, pad, pad);
        ThemeTokens.setBg(box, ThemeTokens.makeRoundedBg(context, theme.bg, theme.border, 16, 1));

        TextView title = new TextView(context);
        title.setText(I18n.tr("Select Provider", "プロバイダを選択"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        title.setTextColor(theme.text);
        title.setPadding(0, 0, 0, ThemeTokens.dp(context, 8));
        box.addView(title);

        for (int i = 0; i < labels.length; i++) {
            final int which = i;
            boolean checked = i == checkedIndex;
            TextView row = new TextView(context);
            row.setText(labels[i]);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            row.setTextColor(checked ? theme.accentFg : theme.text);
            row.setPadding(
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 10),
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 10));
            ThemeTokens.setBg(row, ThemeTokens.makeRoundedBg(
                    context,
                    checked ? theme.accentBg : theme.surfaceAlt,
                    checked ? theme.accentBg : theme.border,
                    10,
                    1));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = ThemeTokens.dp(context, 6);
            row.setLayoutParams(rowLp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedFilterProvider = (which == 0) ? null : providers[which - 1];
                    refreshProviderLabel();
                    refreshFetchButtonLabel();
                    rebuildVisibleList();
                    maybeAutoFetchForActiveProvider();
                    chooser.dismiss();
                }
            });
            box.addView(row);
        }

        TextView cancel = new TextView(context);
        cancel.setText(I18n.tr("Cancel", "キャンセル"));
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cancel.setTextColor(theme.subText);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, ThemeTokens.dp(context, 12), 0, ThemeTokens.dp(context, 4));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooser.dismiss();
            }
        });
        box.addView(cancel);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(box);
        chooser.setContentView(scroll);
        Window window = chooser.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            window.setLayout(Math.min((int) (dm.widthPixels * 0.86f), ThemeTokens.dp(context, 400)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        chooser.show();
    }

    /** "1 model loaded" / "3 models loaded" / "モデル 3 個を取得しました". Public for tests. */
    public static String modelsLoadedText(int count) {
        if (count == 0) {
            return I18n.tr("No models found", "モデルは見つかりませんでした");
        }
        return I18n.tr(
                count + (count == 1 ? " model loaded" : " models loaded"),
                "モデル " + count + " 個を取得しました");
    }

    private void refreshProviderLabel() {
        if (providerLabel == null) {
            return;
        }
        providerLabel.setText(selectedFilterProvider == null
                ? I18n.tr("All Providers", "すべて")
                : ProviderLabels.plainLabel(selectedFilterProvider));
    }

    private void showStatus(String msg, boolean isError) {
        if (statusText == null) {
            return;
        }
        if (msg == null || msg.length() == 0) {
            statusText.setText("");
            statusText.setVisibility(View.GONE);
        } else {
            statusText.setTextColor(isError ? theme.errorText : theme.subText);
            statusText.setText(msg);
            statusText.setVisibility(View.VISIBLE);
        }
    }

    private ProviderType resolveFetchTargetProvider() {
        if (selectedFilterProvider != null) {
            return selectedFilterProvider;
        }
        return ProviderType.fromId(currentProviderId);
    }

    private void refreshFetchButtonLabel() {
        fetchBtn.setText(isFetching
                ? I18n.tr("Fetching...", "取得中...")
                : I18n.tr("Fetch", "モデル取得"));
    }

    private boolean isProviderCredentialsReady(ProviderType target) {
        if (target == null) {
            return false;
        }
        if (!target.requiresKey) {
            return true;
        }
        if (prefManager == null) {
            return false;
        }
        if (!TextUtils.isEmpty(prefManager.getApiKey(target.id))) {
            return true;
        }
        return prefManager.getProxyMode() != ProxyMode.ALWAYS_DIRECT
                && prefManager.isProxyDelegatedAuth()
                && !TextUtils.isEmpty(prefManager.getProxyUrl());
    }

    private void maybeAutoFetchForActiveProvider() {
        if (selectedFilterProvider == null || isFetching) {
            return;
        }
        List<ModelInfo> saved = fetchedCache.get(selectedFilterProvider.id);
        if (saved != null && !saved.isEmpty()) {
            return;
        }
        if (isProviderCredentialsReady(selectedFilterProvider)) {
            startFetchModels();
        }
    }

    private void startFetchModels() {
        if (isFetching) {
            return;
        }
        final ProviderType target = resolveFetchTargetProvider();
        isFetching = true;
        refreshFetchButtonLabel();
        showStatus(I18n.tr("Connecting to ", "接続中: ") + ProviderLabels.name(target) + "...", false);

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<ModelInfo> fetched = LlmDispatcher.fetchModels(context, prefManager, target);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isFetching = false;
                            refreshFetchButtonLabel();
                            if (fetched != null) {
                                fetchedCache.put(target.id, fetched);
                                showStatus(ProviderLabels.name(target) + ": "
                                        + modelsLoadedText(fetched.size()), false);
                            } else {
                                showStatus(ProviderLabels.name(target) + ": "
                                        + modelsLoadedText(0), false);
                            }
                            rebuildVisibleList();
                        }
                    });
                } catch (final Throwable t) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isFetching = false;
                            refreshFetchButtonLabel();
                            String msg = t.getMessage();
                            showStatus(msg != null && msg.length() > 0
                                    ? msg
                                    : I18n.tr("Failed to fetch models", "取得に失敗しました"), true);
                        }
                    });
                }
            }
        }, "fetch-models-thread").start();
    }

    private void rebuildVisibleList() {
        visibleModels.clear();
        List<ModelInfo> combined = new ArrayList<ModelInfo>();
        Map<String, Integer> indexByKey = new HashMap<String, Integer>();

        ProviderType[] providers = selectedFilterProvider != null
                ? new ProviderType[]{selectedFilterProvider}
                : ProviderType.values();

        for (int i = 0; i < providers.length; i++) {
            ProviderType p = providers[i];
            List<ModelInfo> fetched = fetchedCache.get(p.id);
            if (fetched != null) {
                for (int j = 0; j < fetched.size(); j++) {
                    addOrMerge(combined, indexByKey, fetched.get(j));
                }
            }
        }

        String q = searchQuery.toLowerCase(Locale.US);
        boolean exactMatch = false;
        ProviderType target = resolveFetchTargetProvider();
        for (int i = 0; i < combined.size(); i++) {
            ModelInfo m = combined.get(i);
            if (q.length() == 0
                    || containsIgnoreCase(m.displayName, q)
                    || containsIgnoreCase(m.id, q)
                    || containsIgnoreCase(ProviderType.fromId(m.providerId).displayName, q)
                    || containsIgnoreCase(ProviderLabels.name(ProviderType.fromId(m.providerId)), q)) {
                visibleModels.add(m);
                if (q.length() > 0 && m.id != null && m.id.equalsIgnoreCase(searchQuery)
                        && target.id.equals(m.providerId)) {
                    exactMatch = true;
                }
            }
        }

        if (listView != null) {
            listView.setVisibility(visibleModels.isEmpty() ? View.GONE : View.VISIBLE);
        }

        if (emptyHintText != null) {
            if (visibleModels.isEmpty()) {
                emptyHintText.setVisibility(View.VISIBLE);
                if (searchQuery.length() == 0) {
                    emptyHintText.setText(I18n.tr(
                            "Tap Fetch or type a model ID above",
                            "「モデル取得」を押すか上の欄にモデルIDを入力してください"));
                } else {
                    emptyHintText.setText(I18n.tr(
                            "No matching fetched models",
                            "一致する取得済みモデルがありません"));
                }
            } else {
                emptyHintText.setVisibility(View.GONE);
            }
        }

        if (customModelBtn != null) {
            if (searchQuery.length() > 0 && !exactMatch) {
                boolean primary = visibleModels.isEmpty();
                customModelBtn.setVisibility(View.VISIBLE);
                customModelBtn.setTypeface(Typeface.create(
                        Typeface.SANS_SERIF, primary ? Typeface.BOLD : Typeface.NORMAL));
                customModelBtn.setTextColor(primary ? theme.accentFg : theme.subText);
                ThemeTokens.setBg(customModelBtn, ThemeTokens.makeRoundedBg(
                        context,
                        primary ? theme.accentBg : theme.surfaceAlt,
                        primary ? theme.accentBg : theme.border,
                        12,
                        primary ? 0 : 1));
                customModelBtn.setText(I18n.tr("Use custom ID: ", "カスタムIDを使用: ")
                        + searchQuery + " (" + ProviderLabels.name(target) + ")");
            } else {
                customModelBtn.setVisibility(View.GONE);
            }
        }

        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private static void addOrMerge(
            List<ModelInfo> out,
            Map<String, Integer> indexByKey,
            ModelInfo item) {
        if (item == null || item.id == null) {
            return;
        }
        String key = item.providerId + ":" + item.id;
        Integer existingIdx = indexByKey.get(key);
        if (existingIdx == null) {
            indexByKey.put(key, out.size());
            out.add(item);
        }
    }

    private static boolean containsIgnoreCase(String value, String lowerQuery) {
        if (value == null) {
            return false;
        }
        return value.toLowerCase(Locale.US).contains(lowerQuery);
    }

    private final class ModelListAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return visibleModels.size();
        }

        @Override
        public Object getItem(int position) {
            return visibleModels.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(
                        ThemeTokens.dp(context, 12),
                        ThemeTokens.dp(context, 10),
                        ThemeTokens.dp(context, 12),
                        ThemeTokens.dp(context, 10));

                LinearLayout top = new LinearLayout(context);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                TextView nameTv = new TextView(context);
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                nameTv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
                nameTv.setSingleLine(true);
                nameTv.setEllipsize(TextUtils.TruncateAt.END);
                nameTv.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
                top.addView(nameTv);

                TextView visionBadge = createBadge();
                visionBadge.setText("Vision");
                top.addView(visionBadge);

                TextView thinkingBadge = createBadge();
                thinkingBadge.setText("Thinking");
                top.addView(thinkingBadge);

                TextView activeBadge = createBadge();
                activeBadge.setText(I18n.tr("Active", "使用中"));
                top.addView(activeBadge);

                row.addView(top);

                TextView subTv = new TextView(context);
                subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                subTv.setSingleLine(true);
                subTv.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                subLp.topMargin = ThemeTokens.dp(context, 3);
                subTv.setLayoutParams(subLp);
                row.addView(subTv);

                holder = new ViewHolder(row, nameTv, visionBadge, thinkingBadge, activeBadge, subTv);
                row.setTag(holder);
                convertView = row;
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            ModelInfo model = visibleModels.get(position);
            boolean isSelected = model.id.equals(currentModelId)
                    && (currentProviderId == null || currentProviderId.equals(model.providerId));

            ThemeTokens.setBg(holder.root, ThemeTokens.makeRoundedBg(
                    context,
                    isSelected ? theme.surfaceAlt : theme.surface,
                    isSelected ? theme.accentBg : theme.border,
                    12,
                    1));

            holder.nameTv.setText(model.displayName != null && model.displayName.length() > 0
                    ? model.displayName : model.id);
            holder.nameTv.setTextColor(theme.text);

            holder.visionBadge.setVisibility(model.supportsVision ? View.VISIBLE : View.GONE);
            holder.visionBadge.setTextColor(theme.text);
            ThemeTokens.setBg(holder.visionBadge, ThemeTokens.makeRoundedBg(
                    context, theme.surfaceAlt, theme.border, 8, 1));

            holder.thinkingBadge.setVisibility(model.supportsThinking ? View.VISIBLE : View.GONE);
            holder.thinkingBadge.setTextColor(theme.subText);
            ThemeTokens.setBg(holder.thinkingBadge, ThemeTokens.makeRoundedBg(
                    context, theme.surfaceAlt, theme.border, 8, 1));

            holder.activeBadge.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            holder.activeBadge.setText(I18n.tr("Active", "使用中"));
            holder.activeBadge.setTextColor(theme.accentFg);
            ThemeTokens.setBg(holder.activeBadge, ThemeTokens.makeRoundedBg(
                    context, theme.accentBg, theme.accentBg, 8, 0));

            ProviderType p = ProviderType.fromId(model.providerId);
            holder.subTv.setText(ProviderLabels.plainLabel(p) + " · " + model.id);
            holder.subTv.setTextColor(theme.subText);

            return convertView;
        }

        private TextView createBadge() {
            TextView badge = new TextView(context);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            badge.setPadding(
                    ThemeTokens.dp(context, 6),
                    ThemeTokens.dp(context, 2),
                    ThemeTokens.dp(context, 6),
                    ThemeTokens.dp(context, 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = ThemeTokens.dp(context, 5);
            badge.setLayoutParams(lp);
            return badge;
        }
    }

    private static final class ViewHolder {
        final View root;
        final TextView nameTv;
        final TextView visionBadge;
        final TextView thinkingBadge;
        final TextView activeBadge;
        final TextView subTv;

        ViewHolder(
                View root,
                TextView nameTv,
                TextView visionBadge,
                TextView thinkingBadge,
                TextView activeBadge,
                TextView subTv) {
            this.root = root;
            this.nameTv = nameTv;
            this.visionBadge = visionBadge;
            this.thinkingBadge = thinkingBadge;
            this.activeBadge = activeBadge;
            this.subTv = subTv;
        }
    }
}
