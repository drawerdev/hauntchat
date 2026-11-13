package io.github.drawerdev.aichat.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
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
import android.widget.TextView;

import io.github.drawerdev.aichat.model.SystemPromptPreset;
import io.github.drawerdev.aichat.storage.ChatDatabaseHelper;
import io.github.drawerdev.aichat.util.I18n;

import java.util.ArrayList;
import java.util.List;

/**
 * Modal dialog to list, select, add, edit, and delete SystemPromptPreset entries.
 */
public class SystemPromptDialog {
    public interface OnPresetActionListener {
        void onPresetSelected(SystemPromptPreset preset);
        void onPresetsUpdated();
    }

    private final Context context;
    private final ChatDatabaseHelper dbHelper;
    private final ThemeTokens theme;
    private final long currentPresetId;
    private final OnPresetActionListener listener;

    private final List<SystemPromptPreset> presets = new ArrayList<SystemPromptPreset>();
    private Dialog dialog;
    private LinearLayout rootView;
    private View focusHolder;

    private LinearLayout listPanel;
    private LinearLayout editorPanel;
    private TextView headerTitle;
    private TextView addBtn;
    private TextView noneRow;
    private PresetAdapter adapter;

    private EditText nameInput;
    private EditText contentInput;
    private TextView editorError;
    private SystemPromptPreset editingPreset = null;

    public SystemPromptDialog(
            Context context,
            ChatDatabaseHelper dbHelper,
            ThemeTokens theme,
            long currentPresetId,
            OnPresetActionListener listener) {
        this.context = context;
        this.dbHelper = dbHelper;
        this.theme = theme == null ? ThemeTokens.DARK : theme;
        this.currentPresetId = currentPresetId;
        this.listener = listener;
    }

    public void show() {
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        rootView = buildContent();
        dialog.setContentView(rootView);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            int width = Math.min((int) (dm.widthPixels * 0.94f), ThemeTokens.dp(context, 480));
            int height = Math.min((int) (dm.heightPixels * 0.80f), ThemeTokens.dp(context, 580));
            window.setLayout(width, height);
        }

        reloadPresets();
        showListMode();
        dialog.show();
        if (focusHolder != null) {
            focusHolder.requestFocus();
        } else if (rootView != null) {
            rootView.requestFocus();
        }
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
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = ThemeTokens.dp(context, 12);
        header.setLayoutParams(hLp);

        headerTitle = new TextView(context);
        headerTitle.setText(I18n.tr("System Prompts", "システムプロンプト"));
        headerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        headerTitle.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        headerTitle.setTextColor(theme.text);
        headerTitle.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        header.addView(headerTitle);

        addBtn = new TextView(context);
        addBtn.setText(I18n.tr("+ Add", "+ 新規追加"));
        addBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        addBtn.setTextColor(theme.accentFg);
        addBtn.setPadding(
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 6));
        ThemeTokens.setBg(addBtn, ThemeTokens.makeRoundedBg(context, theme.accentBg, theme.accentBg, 14, 0));
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.rightMargin = ThemeTokens.dp(context, 8);
        addBtn.setLayoutParams(addLp);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openEditor(null);
            }
        });
        header.addView(addBtn);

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

        // List panel
        listPanel = new LinearLayout(context);
        listPanel.setOrientation(LinearLayout.VERTICAL);
        listPanel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        noneRow = new TextView(context);
        noneRow.setText(I18n.tr("No system prompt (None)", "システムプロンプトを使用しない（なし）"));
        noneRow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        noneRow.setTextColor(theme.text);
        noneRow.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10));
        boolean noneActive = currentPresetId <= 0;
        ThemeTokens.setBg(noneRow, ThemeTokens.makeRoundedBg(
                context,
                noneActive ? theme.surfaceAlt : theme.surface,
                noneActive ? theme.accentBg : theme.border,
                12,
                1));
        LinearLayout.LayoutParams noneLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noneLp.bottomMargin = ThemeTokens.dp(context, 8);
        noneRow.setLayoutParams(noneLp);
        noneRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onPresetSelected(null);
                }
                dismiss();
            }
        });
        listPanel.addView(noneRow);

        ListView listView = new ListView(context);
        listView.setCacheColorHint(0);
        listView.setDivider(null);
        listView.setDividerHeight(ThemeTokens.dp(context, 8));
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        adapter = new PresetAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < presets.size()) {
                    if (listener != null) {
                        listener.onPresetSelected(presets.get(position));
                    }
                    dismiss();
                }
            }
        });
        listPanel.addView(listView);
        root.addView(listPanel);

        // Editor panel
        editorPanel = buildEditorPanel();
        root.addView(editorPanel);

        return root;
    }

    private LinearLayout buildEditorPanel() {
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        TextView nameLabel = new TextView(context);
        nameLabel.setText(I18n.tr("Preset Name", "プリセット名"));
        nameLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        nameLabel.setTextColor(theme.subText);
        panel.addView(nameLabel);

        nameInput = new EditText(context);
        nameInput.setHint(I18n.tr("e.g. Coding Assistant", "例: 日本語エンジニアアシスタント"));
        nameInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        nameInput.setTextColor(theme.text);
        nameInput.setHintTextColor(theme.subText);
        nameInput.setSingleLine(true);
        nameInput.setSelectAllOnFocus(false);
        ThemeTokens.enableHideKeyboardOnEnter(nameInput, focusHolder);
        nameInput.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10));
        ThemeTokens.setBg(nameInput, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 10, 1));
        LinearLayout.LayoutParams niLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        niLp.topMargin = ThemeTokens.dp(context, 4);
        niLp.bottomMargin = ThemeTokens.dp(context, 12);
        nameInput.setLayoutParams(niLp);
        panel.addView(nameInput);

        TextView contentLabel = new TextView(context);
        contentLabel.setText(I18n.tr("Prompt Content", "プロンプト本文"));
        contentLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        contentLabel.setTextColor(theme.subText);
        panel.addView(contentLabel);

        contentInput = new EditText(context);
        contentInput.setHint(I18n.tr("Enter system instructions and style...", "AIの役割や回答スタイルを入力..."));
        contentInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        contentInput.setTextColor(theme.text);
        contentInput.setHintTextColor(theme.subText);
        contentInput.setGravity(Gravity.TOP | Gravity.LEFT);
        contentInput.setSelectAllOnFocus(false);
        contentInput.setPadding(
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 12),
                ThemeTokens.dp(context, 10));
        ThemeTokens.setBg(contentInput, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 10, 1));
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        ciLp.topMargin = ThemeTokens.dp(context, 4);
        ciLp.bottomMargin = ThemeTokens.dp(context, 10);
        contentInput.setLayoutParams(ciLp);
        panel.addView(contentInput);

        editorError = new TextView(context);
        editorError.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        editorError.setTextColor(theme.errorText);
        editorError.setVisibility(View.GONE);
        LinearLayout.LayoutParams eeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eeLp.bottomMargin = ThemeTokens.dp(context, 8);
        editorError.setLayoutParams(eeLp);
        panel.addView(editorError);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.RIGHT);

        TextView cancelBtn = new TextView(context);
        cancelBtn.setText(I18n.tr("Cancel", "キャンセル"));
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cancelBtn.setTextColor(theme.text);
        cancelBtn.setPadding(
                ThemeTokens.dp(context, 14),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 14),
                ThemeTokens.dp(context, 8));
        ThemeTokens.setBg(cancelBtn, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 12, 1));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.rightMargin = ThemeTokens.dp(context, 8);
        cancelBtn.setLayoutParams(cbLp);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showListMode();
            }
        });
        btnRow.addView(cancelBtn);

        TextView saveBtn = new TextView(context);
        saveBtn.setText(I18n.tr("Save", "保存"));
        saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        saveBtn.setTextColor(theme.accentFg);
        saveBtn.setPadding(
                ThemeTokens.dp(context, 18),
                ThemeTokens.dp(context, 8),
                ThemeTokens.dp(context, 18),
                ThemeTokens.dp(context, 8));
        ThemeTokens.setBg(saveBtn, ThemeTokens.makeRoundedBg(context, theme.accentBg, theme.accentBg, 12, 0));
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePreset();
            }
        });
        btnRow.addView(saveBtn);

        panel.addView(btnRow);
        return panel;
    }

    private void showListMode() {
        editingPreset = null;
        headerTitle.setText(I18n.tr("System Prompts", "システムプロンプト"));
        addBtn.setVisibility(View.VISIBLE);
        listPanel.setVisibility(View.VISIBLE);
        editorPanel.setVisibility(View.GONE);
        if (dialog != null && dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        if (focusHolder != null) {
            focusHolder.requestFocus();
        } else if (rootView != null) {
            rootView.requestFocus();
        }
    }

    private void openEditor(SystemPromptPreset preset) {
        editingPreset = preset;
        editorError.setVisibility(View.GONE);
        if (preset == null) {
            headerTitle.setText(I18n.tr("New Preset", "プリセット新規追加"));
            nameInput.setText("");
            contentInput.setText("");
        } else {
            headerTitle.setText(I18n.tr("Edit Preset", "プリセット編集"));
            nameInput.setText(preset.name != null ? preset.name : "");
            contentInput.setText(preset.content != null ? preset.content : "");
        }
        addBtn.setVisibility(View.GONE);
        listPanel.setVisibility(View.GONE);
        editorPanel.setVisibility(View.VISIBLE);
    }

    private void savePreset() {
        String name = nameInput.getText().toString().trim();
        String content = contentInput.getText().toString().trim();
        if (name.length() == 0) {
            editorError.setText(I18n.tr("Enter a preset name", "プリセット名を入力してください"));
            editorError.setVisibility(View.VISIBLE);
            return;
        }
        if (content.length() == 0) {
            editorError.setText(I18n.tr("Enter prompt content", "プロンプト本文を入力してください"));
            editorError.setVisibility(View.VISIBLE);
            return;
        }
        if (dbHelper != null) {
            if (editingPreset == null) {
                SystemPromptPreset created = new SystemPromptPreset(0L, name, content, false);
                dbHelper.insertSystemPrompt(created);
            } else {
                editingPreset.name = name;
                editingPreset.content = content;
                dbHelper.updateSystemPrompt(editingPreset);
            }
        }
        reloadPresets();
        if (listener != null) {
            listener.onPresetsUpdated();
        }
        showListMode();
    }

    private void deletePreset(SystemPromptPreset preset) {
        if (dbHelper != null && preset != null) {
            dbHelper.deleteSystemPrompt(preset.id);
        }
        reloadPresets();
        if (listener != null) {
            listener.onPresetsUpdated();
            if (preset != null && preset.id == currentPresetId) {
                listener.onPresetSelected(null);
            }
        }
    }

    private void reloadPresets() {
        presets.clear();
        if (dbHelper != null) {
            List<SystemPromptPreset> loaded = dbHelper.getAllSystemPrompts();
            if (loaded != null) {
                presets.addAll(loaded);
            }
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private final class PresetAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return presets.size();
        }

        @Override
        public Object getItem(int position) {
            return presets.get(position);
        }

        @Override
        public long getItemId(int position) {
            return presets.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                LinearLayout card = new LinearLayout(context);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(
                        ThemeTokens.dp(context, 12),
                        ThemeTokens.dp(context, 10),
                        ThemeTokens.dp(context, 12),
                        ThemeTokens.dp(context, 10));

                LinearLayout top = new LinearLayout(context);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                TextView titleTv = new TextView(context);
                titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                titleTv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
                titleTv.setSingleLine(true);
                titleTv.setEllipsize(TextUtils.TruncateAt.END);
                titleTv.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
                top.addView(titleTv);

                TextView activeBadge = new TextView(context);
                activeBadge.setText(I18n.tr("Active", "適用中"));
                activeBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                activeBadge.setPadding(
                        ThemeTokens.dp(context, 6),
                        ThemeTokens.dp(context, 2),
                        ThemeTokens.dp(context, 6),
                        ThemeTokens.dp(context, 2));
                LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                abLp.leftMargin = ThemeTokens.dp(context, 6);
                activeBadge.setLayoutParams(abLp);
                top.addView(activeBadge);

                card.addView(top);

                TextView previewTv = new TextView(context);
                previewTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                previewTv.setMaxLines(2);
                previewTv.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pLp.topMargin = ThemeTokens.dp(context, 4);
                previewTv.setLayoutParams(pLp);
                card.addView(previewTv);

                LinearLayout actionRow = new LinearLayout(context);
                actionRow.setOrientation(LinearLayout.HORIZONTAL);
                actionRow.setGravity(Gravity.RIGHT);
                LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                arLp.topMargin = ThemeTokens.dp(context, 8);
                actionRow.setLayoutParams(arLp);

                TextView editBtn = new TextView(context);
                editBtn.setText(I18n.tr("Edit", "編集"));
                editBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                editBtn.setPadding(
                        ThemeTokens.dp(context, 10),
                        ThemeTokens.dp(context, 4),
                        ThemeTokens.dp(context, 10),
                        ThemeTokens.dp(context, 4));
                LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ebLp.rightMargin = ThemeTokens.dp(context, 8);
                editBtn.setLayoutParams(ebLp);
                actionRow.addView(editBtn);

                TextView deleteBtn = new TextView(context);
                deleteBtn.setText(I18n.tr("Delete", "削除"));
                deleteBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                deleteBtn.setPadding(
                        ThemeTokens.dp(context, 10),
                        ThemeTokens.dp(context, 4),
                        ThemeTokens.dp(context, 10),
                        ThemeTokens.dp(context, 4));
                actionRow.addView(deleteBtn);

                card.addView(actionRow);

                holder = new ViewHolder(card, titleTv, activeBadge, previewTv, editBtn, deleteBtn);
                card.setTag(holder);
                convertView = card;
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            final SystemPromptPreset preset = presets.get(position);
            boolean active = preset.id == currentPresetId;

            ThemeTokens.setBg(holder.root, ThemeTokens.makeRoundedBg(
                    context,
                    active ? theme.surfaceAlt : theme.surface,
                    active ? theme.accentBg : theme.border,
                    12,
                    1));

            holder.titleTv.setText(preset.name);
            holder.titleTv.setTextColor(theme.text);

            holder.activeBadge.setVisibility(active ? View.VISIBLE : View.GONE);
            holder.activeBadge.setText(I18n.tr("Active", "適用中"));
            holder.activeBadge.setTextColor(theme.accentFg);
            ThemeTokens.setBg(holder.activeBadge, ThemeTokens.makeRoundedBg(
                    context, theme.accentBg, theme.accentBg, 8, 0));

            holder.previewTv.setText(preset.content);
            holder.previewTv.setTextColor(theme.subText);

            holder.editBtn.setText(I18n.tr("Edit", "編集"));
            holder.editBtn.setTextColor(theme.text);
            ThemeTokens.setBg(holder.editBtn, ThemeTokens.makeRoundedBg(
                    context, theme.surfaceAlt, theme.border, 8, 1));
            holder.editBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openEditor(preset);
                }
            });

            holder.deleteBtn.setText(I18n.tr("Delete", "削除"));
            holder.deleteBtn.setTextColor(theme.errorText);
            ThemeTokens.setBg(holder.deleteBtn, ThemeTokens.makeRoundedBg(
                    context, theme.surfaceAlt, theme.border, 8, 1));
            holder.deleteBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    deletePreset(preset);
                }
            });

            return convertView;
        }
    }

    private static final class ViewHolder {
        final View root;
        final TextView titleTv;
        final TextView activeBadge;
        final TextView previewTv;
        final TextView editBtn;
        final TextView deleteBtn;

        ViewHolder(
                View root,
                TextView titleTv,
                TextView activeBadge,
                TextView previewTv,
                TextView editBtn,
                TextView deleteBtn) {
            this.root = root;
            this.titleTv = titleTv;
            this.activeBadge = activeBadge;
            this.previewTv = previewTv;
            this.editBtn = editBtn;
            this.deleteBtn = deleteBtn;
        }
    }
}
