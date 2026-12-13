package io.github.drawerdev.aichat.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.drawerdev.aichat.markdown.NativeMarkdownRenderer;
import io.github.drawerdev.aichat.model.Attachment;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.util.ErrorReport;
import io.github.drawerdev.aichat.util.I18n;
import io.github.drawerdev.aichat.util.InterruptedReply;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Chat message ListView adapter with ViewHolder pattern, low-res sampled thumbnails,
 * collapsible Thinking pill, NativeMarkdownRenderer integration, and history paging trigger.
 */
public class MessageAdapter extends BaseAdapter {
    public interface MessageActionListener {
        void onCopyMessage(ChatMessage message);
        void onSpeakMessage(ChatMessage message);
        void onRegenerateMessage(ChatMessage message);
        void onLoadMoreHistory();
        void onAttachmentClick(Attachment attachment);
        void onToggleThinking(ChatMessage message);

        /** "Copy error report" (openReportPage=false) or "Report" (true, only when a report URL is set). */
        void onErrorReport(ChatMessage message, boolean openReportPage);

        /** "Continue": ask the AI to carry on a reply that was cut off. */
        void onContinueMessage(ChatMessage message);
    }

    private static final int VIEW_TYPE_LOAD_MORE = 0;
    private static final int VIEW_TYPE_USER = 1;
    private static final int VIEW_TYPE_ASSISTANT = 2;
    private static final int THUMB_CACHE_MAX = 12;
    private static final String STREAMING_STATUS_TAG = "streaming_status_tv";

    private final Context context;
    private final List<ChatMessage> messages = new ArrayList<ChatMessage>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService thumbExecutor = Executors.newSingleThreadExecutor();
    private final ThumbnailLruCache thumbCache = new ThumbnailLruCache();

    private ThemeTokens theme;
    private MessageActionListener listener;
    private boolean hasMoreHistory = false;
    private boolean loadingHistory = false;
    private boolean streamingActive = false;
    private long streamingMessageId = -1L;
    private String streamingStatus = "";
    private boolean ttsAvailable = true;
    private final Set<Long> pendingAnimateIds = new HashSet<Long>();
    private long copiedMessageId = -1L;
    private int chatFontSizeSp = SecurePrefManager.DEFAULT_CHAT_FONT_SIZE_SP;

    private final Runnable resetCopyRunnable = new Runnable() {
        @Override
        public void run() {
            copiedMessageId = -1L;
            notifyDataSetChanged();
        }
    };

    public MessageAdapter(Context context, ThemeTokens theme) {
        this.context = context;
        this.theme = theme == null ? ThemeTokens.DARK : theme;
    }

    public void setMessageActionListener(MessageActionListener listener) {
        this.listener = listener;
    }

    public void setTheme(ThemeTokens theme) {
        this.theme = theme == null ? ThemeTokens.DARK : theme;
        notifyDataSetChanged();
    }

    public void setChatFontSizeSp(int sp) {
        int normalized = SecurePrefManager.normalizeChatFontSizeSp(sp);
        if (this.chatFontSizeSp != normalized) {
            this.chatFontSizeSp = normalized;
            notifyDataSetChanged();
        }
    }

    public void setTtsAvailable(boolean available) {
        this.ttsAvailable = available;
        notifyDataSetChanged();
    }

    public void setHasMoreHistory(boolean hasMore) {
        if (this.hasMoreHistory != hasMore) {
            this.hasMoreHistory = hasMore;
            this.loadingHistory = false;
            notifyDataSetChanged();
        }
    }

    public void setLoadingHistory(boolean loading) {
        if (this.loadingHistory != loading) {
            this.loadingHistory = loading;
            notifyDataSetChanged();
        }
    }

    public void setStreamingState(boolean streaming, long messageId) {
        this.streamingActive = streaming;
        this.streamingMessageId = messageId;
        if (!streaming) {
            this.streamingStatus = "";
        }
    }

    public void setStreamingStatus(String status) {
        String normalized = status == null ? "" : status;
        if (!normalized.equals(this.streamingStatus)) {
            this.streamingStatus = normalized;
            notifyDataSetChanged();
        }
    }

    public void setMessages(List<ChatMessage> list) {
        messages.clear();
        if (list != null) {
            messages.addAll(list);
        }
        notifyDataSetChanged();
    }

    public void markAnimateMessage(long messageId) {
        if (messageId > 0) {
            pendingAnimateIds.add(messageId);
        }
    }

    public void shutdown() {
        mainHandler.removeCallbacks(resetCopyRunnable);
        thumbExecutor.shutdownNow();
        thumbCache.clear();
    }

    @Override
    public int getViewTypeCount() {
        return 3;
    }

    @Override
    public int getItemViewType(int position) {
        if (hasMoreHistory && position == 0) {
            return VIEW_TYPE_LOAD_MORE;
        }
        ChatMessage msg = getMessageAt(position);
        if (msg != null && ChatMessage.ROLE_USER.equals(msg.role)) {
            return VIEW_TYPE_USER;
        }
        return VIEW_TYPE_ASSISTANT;
    }

    @Override
    public int getCount() {
        return messages.size() + (hasMoreHistory ? 1 : 0);
    }

    @Override
    public Object getItem(int position) {
        if (hasMoreHistory && position == 0) {
            return null;
        }
        return getMessageAt(position);
    }

    @Override
    public long getItemId(int position) {
        if (hasMoreHistory && position == 0) {
            return -1L;
        }
        ChatMessage msg = getMessageAt(position);
        return msg != null ? msg.id : position;
    }

    private ChatMessage getMessageAt(int position) {
        int idx = hasMoreHistory ? position - 1 : position;
        if (idx < 0 || idx >= messages.size()) {
            return null;
        }
        return messages.get(idx);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        int type = getItemViewType(position);
        if (type == VIEW_TYPE_LOAD_MORE) {
            return getLoadMoreView(convertView);
        }
        ChatMessage msg = getMessageAt(position);
        if (type == VIEW_TYPE_USER) {
            return getUserView(msg, convertView);
        }
        boolean isMsgStreaming = isMessageStreaming(position, msg);
        return getAssistantView(msg, isMsgStreaming, convertView);
    }

    private boolean isMessageStreaming(int position, ChatMessage msg) {
        if (!streamingActive || msg == null) {
            return false;
        }
        if (streamingMessageId > 0) {
            return msg.id == streamingMessageId;
        }
        return position == getCount() - 1;
    }

    private View getLoadMoreView(View convertView) {
        LoadMoreHolder holder;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(context);
            row.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setGravity(Gravity.CENTER);
            row.setPadding(
                    ThemeTokens.dp(context, 16),
                    ThemeTokens.dp(context, 10),
                    ThemeTokens.dp(context, 16),
                    ThemeTokens.dp(context, 10));

            TextView btn = new TextView(context);
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            btn.setPadding(
                    ThemeTokens.dp(context, 14),
                    ThemeTokens.dp(context, 7),
                    ThemeTokens.dp(context, 14),
                    ThemeTokens.dp(context, 7));
            row.addView(btn);

            holder = new LoadMoreHolder(row, btn);
            row.setTag(holder);
            convertView = row;
        } else {
            holder = (LoadMoreHolder) convertView.getTag();
        }

        holder.button.setText(loadingHistory
                ? I18n.tr("Loading...", "読み込み中...")
                : I18n.tr("Load earlier messages", "過去のメッセージを読み込む"));
        holder.button.setTextColor(theme.subText);
        ThemeTokens.setBg(holder.button, ThemeTokens.makeRoundedBg(
                context, theme.surface, theme.border, 16, 1));
        holder.button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!loadingHistory && listener != null) {
                    loadingHistory = true;
                    notifyDataSetChanged();
                    listener.onLoadMoreHistory();
                }
            }
        });
        return convertView;
    }

    private View getUserView(ChatMessage msg, View convertView) {
        UserHolder holder;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(context);
            row.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.RIGHT);
            row.setPadding(
                    ThemeTokens.dp(context, 16),
                    ThemeTokens.dp(context, 8),
                    ThemeTokens.dp(context, 16),
                    ThemeTokens.dp(context, 8));

            LinearLayout bubble = new LinearLayout(context);
            bubble.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(
                    ThemeTokens.dp(context, 14),
                    ThemeTokens.dp(context, 10),
                    ThemeTokens.dp(context, 14),
                    ThemeTokens.dp(context, 10));

            LinearLayout attachmentsBox = new LinearLayout(context);
            attachmentsBox.setOrientation(LinearLayout.VERTICAL);
            attachmentsBox.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            bubble.addView(attachmentsBox);

            TextView textTv = new TextView(context);
            textTv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            textTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            textTv.setLineSpacing(ThemeTokens.dp(context, 2), 1.18f);
            bubble.addView(textTv);

            row.addView(bubble);
            holder = new UserHolder(row, bubble, attachmentsBox, textTv);
            row.setTag(holder);
            convertView = row;
        } else {
            holder = (UserHolder) convertView.getTag();
        }

        int maxBubbleWidth = (int) (context.getResources().getDisplayMetrics().widthPixels * 0.80f);
        holder.textTv.setMaxWidth(maxBubbleWidth);
        holder.textTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, chatFontSizeSp);
        holder.textTv.setTextColor(theme.text);
        ThemeTokens.setBg(holder.bubble, ThemeTokens.makeRoundedBg(
                context, theme.surfaceAlt, theme.border, 18, 1));

        holder.attachmentsBox.removeAllViews();
        if (msg != null && !msg.attachments.isEmpty()) {
            holder.attachmentsBox.setVisibility(View.VISIBLE);
            for (int i = 0; i < msg.attachments.size(); i++) {
                final Attachment att = msg.attachments.get(i);
                View attView = buildUserAttachmentView(att, maxBubbleWidth - ThemeTokens.dp(context, 28));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = ThemeTokens.dp(context, 6);
                attView.setLayoutParams(lp);
                attView.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (listener != null) {
                            listener.onAttachmentClick(att);
                        }
                    }
                });
                holder.attachmentsBox.addView(attView);
            }
        } else {
            holder.attachmentsBox.setVisibility(View.GONE);
        }

        String content = (msg != null && msg.content != null) ? msg.content : "";
        if (content.length() > 0) {
            holder.textTv.setVisibility(View.VISIBLE);
            holder.textTv.setText(content);
        } else {
            holder.textTv.setVisibility(View.GONE);
        }

        applyRowFadeIfNeeded(convertView, msg != null ? msg.id : -1L, holder.boundMsgId);
        holder.boundMsgId = msg != null ? msg.id : -1L;
        return convertView;
    }

    private View buildUserAttachmentView(Attachment att, int maxWidthPx) {
        if (att.type == Attachment.TYPE_IMAGE && att.filePath != null && att.filePath.length() > 0) {
            final ImageView iv = new ImageView(context);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int thumbW = Math.min(maxWidthPx, ThemeTokens.dp(context, 180));
            int thumbH = ThemeTokens.dp(context, 132);
            iv.setLayoutParams(new LinearLayout.LayoutParams(thumbW, thumbH));
            ThemeTokens.setBg(iv, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 10, 1));
            loadThumbnailAsync(iv, att.filePath, thumbW);
            return iv;
        }

        LinearLayout chip = new LinearLayout(context);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 6));
        ThemeTokens.setBg(chip, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 12, 1));

        ImageView icon = IconFactory.createIconView(context, IconFactory.IconType.FILE, 15, theme.subText);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                ThemeTokens.dp(context, 15), ThemeTokens.dp(context, 15));
        iconLp.rightMargin = ThemeTokens.dp(context, 6);
        icon.setLayoutParams(iconLp);
        chip.addView(icon);

        TextView label = new TextView(context);
        String name = att.displayName != null ? att.displayName : I18n.tr("file", "ファイル");
        if (att.sizeBytes > 0) {
            name = name + " (" + formatSize(att.sizeBytes) + ")";
        }
        label.setText(name);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setTextColor(theme.text);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        label.setMaxWidth(Math.max(ThemeTokens.dp(context, 120), maxWidthPx - ThemeTokens.dp(context, 36)));
        chip.addView(label);
        return chip;
    }

    private View getAssistantView(final ChatMessage msg, boolean isMsgStreaming, View convertView) {
        AssistantHolder holder;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(context);
            row.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(
                    ThemeTokens.dp(context, 16),
                    ThemeTokens.dp(context, 10),
                    ThemeTokens.dp(context, 16),
                    ThemeTokens.dp(context, 12));

            TextView thinkingPill = new TextView(context);
            thinkingPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            thinkingPill.setPadding(
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 6),
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 6));
            LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            pillLp.bottomMargin = ThemeTokens.dp(context, 6);
            thinkingPill.setLayoutParams(pillLp);
            row.addView(thinkingPill);

            TextView thinkingBody = new TextView(context);
            thinkingBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            thinkingBody.setLineSpacing(ThemeTokens.dp(context, 2), 1.15f);
            thinkingBody.setPadding(
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 8),
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 8));
            LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tbLp.bottomMargin = ThemeTokens.dp(context, 8);
            thinkingBody.setLayoutParams(tbLp);
            row.addView(thinkingBody);

            LinearLayout bodyContainer = new LinearLayout(context);
            bodyContainer.setOrientation(LinearLayout.VERTICAL);
            bodyContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(bodyContainer);

            LinearLayout continueRow = new LinearLayout(context);
            continueRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams contLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            contLp.topMargin = ThemeTokens.dp(context, 6);
            continueRow.setLayoutParams(contLp);
            continueRow.setVisibility(View.GONE);
            row.addView(continueRow);

            LinearLayout actionsRow = new LinearLayout(context);
            actionsRow.setOrientation(LinearLayout.HORIZONTAL);
            actionsRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            actLp.topMargin = ThemeTokens.dp(context, 8);
            actionsRow.setLayoutParams(actLp);

            LinearLayout copyBtn = createMiniActionChip();
            LinearLayout speakBtn = createMiniActionChip();
            LinearLayout regenBtn = createMiniActionChip();

            LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            copyLp.rightMargin = ThemeTokens.dp(context, 8);
            copyBtn.setLayoutParams(copyLp);

            LinearLayout.LayoutParams speakLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            speakLp.rightMargin = ThemeTokens.dp(context, 8);
            speakBtn.setLayoutParams(speakLp);

            regenBtn.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            actionsRow.addView(copyBtn);
            actionsRow.addView(speakBtn);
            actionsRow.addView(regenBtn);
            row.addView(actionsRow);

            holder = new AssistantHolder(row, thinkingPill, thinkingBody, bodyContainer,
                    continueRow, actionsRow, copyBtn, speakBtn, regenBtn);
            row.setTag(holder);
            convertView = row;
        } else {
            holder = (AssistantHolder) convertView.getTag();
        }

        if (msg == null) {
            holder.thinkingPill.setVisibility(View.GONE);
            holder.thinkingBody.setVisibility(View.GONE);
            clearChildAnimations(holder.bodyContainer);
            holder.bodyContainer.removeAllViews();
            holder.actionsRow.setVisibility(View.GONE);
            clearChildAnimations(holder.continueRow);
            holder.continueRow.removeAllViews();
            holder.continueRow.setVisibility(View.GONE);
            if (holder.boundMsgId != -1L) {
                convertView.clearAnimation();
                holder.boundMsgId = -1L;
            }
            return convertView;
        }

        boolean hasThinking = msg.thinking != null && msg.thinking.length() > 0;
        if (hasThinking) {
            holder.thinkingPill.setVisibility(View.VISIBLE);
            boolean stillThinking = isMsgStreaming && (msg.content == null || msg.content.length() == 0);
            // Android 2.x fonts have no U+25B4/U+25BE (they show an empty box). Below API 19 use
            // U+25B2/U+25BC, which those fonts have, as MataotoLite does.
            String arrow = Build.VERSION.SDK_INT >= 19
                    ? (msg.thinkingExpanded ? " ▴" : " ▾")
                    : (msg.thinkingExpanded ? " ▲" : " ▼");
            String label = stillThinking
                    ? I18n.tr("Thinking...", "思考中...") + arrow
                    : (msg.thinkingExpanded
                            ? I18n.tr("Hide thinking", "思考プロセスを非表示")
                            : I18n.tr("Show thinking", "思考プロセスを表示")) + arrow;
            holder.thinkingPill.setText(label);
            holder.thinkingPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(10, chatFontSizeSp - 3));
            holder.thinkingPill.setTextColor(theme.subText);
            ThemeTokens.setBg(holder.thinkingPill, ThemeTokens.makeRoundedBg(
                    context, theme.surface, theme.border, 14, 1));

            holder.thinkingPill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    msg.thinkingExpanded = !msg.thinkingExpanded;
                    if (listener != null) {
                        listener.onToggleThinking(msg);
                    }
                    notifyDataSetChanged();
                }
            });

            if (msg.thinkingExpanded) {
                holder.thinkingBody.setVisibility(View.VISIBLE);
                holder.thinkingBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(11, chatFontSizeSp - 2));
                holder.thinkingBody.setText(msg.thinking);
                holder.thinkingBody.setTextColor(theme.subText);
                ThemeTokens.setBg(holder.thinkingBody, ThemeTokens.makeRoundedBg(
                        context, theme.surface, theme.border, 10, 1));
            } else {
                holder.thinkingBody.setVisibility(View.GONE);
            }
        } else {
            holder.thinkingPill.setVisibility(View.GONE);
            holder.thinkingBody.setVisibility(View.GONE);
        }

        if (msg.isError) {
            clearChildAnimations(holder.bodyContainer);
            holder.bodyContainer.removeAllViews();
            TextView errTv = new TextView(context);
            errTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(11, chatFontSizeSp - 1));
            errTv.setTextColor(theme.errorText);
            errTv.setLineSpacing(ThemeTokens.dp(context, 2), 1.2f);
            errTv.setPadding(
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 10),
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 10));
            ThemeTokens.setBg(errTv, ThemeTokens.makeRoundedBg(
                    context, theme.surface, theme.errorText, 10, 1));
            errTv.setText(msg.content != null && msg.content.length() > 0
                    ? msg.content
                    : I18n.tr("An error occurred", "エラーが発生しました"));
            holder.bodyContainer.addView(errTv);

            LinearLayout reportRow = new LinearLayout(context);
            reportRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rrLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rrLp.topMargin = ThemeTokens.dp(context, 6);
            reportRow.setLayoutParams(rrLp);
            reportRow.addView(createErrorReportButton(msg,
                    I18n.tr("Copy error report", "エラー報告用の情報をコピー"), false));
            if (ErrorReport.hasReportUrl()) {
                reportRow.addView(createErrorReportButton(msg, I18n.tr("Report", "報告する"), true));
            }
            holder.bodyContainer.addView(reportRow);
        } else if (isMsgStreaming && (msg.content == null || msg.content.length() == 0)) {
            renderStreamingStatusIndicator(holder.bodyContainer);
        } else {
            clearChildAnimations(holder.bodyContainer);
            NativeMarkdownRenderer.renderMessageBody(
                    context,
                    holder.bodyContainer,
                    msg.content,
                    isMsgStreaming,
                    theme,
                    chatFontSizeSp);
        }

        // Under the body: "Continue" for the last reply when it was cut off, or the waiting
        // status while a continuation has not produced text yet. The row is reused, so it is
        // emptied on every bind and only filled for that one message.
        boolean showContinue = !streamingActive && !msg.isError
                && !messages.isEmpty() && messages.get(messages.size() - 1) == msg
                && InterruptedReply.isInterrupted(msg.content);
        boolean showStatus = isMsgStreaming && msg.content != null && msg.content.length() > 0
                && streamingStatus != null && streamingStatus.length() > 0;
        if (showContinue) {
            clearChildAnimations(holder.continueRow);
            holder.continueRow.removeAllViews();
            holder.continueRow.addView(createContinueButton(msg));
            holder.continueRow.setVisibility(View.VISIBLE);
        } else if (showStatus) {
            renderStreamingStatusIndicator(holder.continueRow);
            holder.continueRow.setVisibility(View.VISIBLE);
        } else {
            clearChildAnimations(holder.continueRow);
            holder.continueRow.removeAllViews();
            holder.continueRow.setVisibility(View.GONE);
        }

        if (isMsgStreaming) {
            holder.actionsRow.setVisibility(View.GONE);
        } else {
            holder.actionsRow.setVisibility(View.VISIBLE);
            boolean isCopied = msg.id > 0 && msg.id == copiedMessageId;
            styleMiniActionChip(
                    holder.copyBtn,
                    isCopied ? IconFactory.IconType.CHECK : IconFactory.IconType.COPY,
                    I18n.tr("Copy", "コピー"),
                    isCopied ? (theme.isDark ? 0xFF34D399 : 0xFF059669) : theme.subText);
            styleMiniActionChip(holder.speakBtn, IconFactory.IconType.SPEAKER, I18n.tr("Speak", "読み上げ"), theme.subText);
            styleMiniActionChip(holder.regenBtn, IconFactory.IconType.REFRESH, I18n.tr("Regenerate", "再生成"), theme.subText);

            holder.speakBtn.setVisibility(ttsAvailable && !msg.isError ? View.VISIBLE : View.GONE);

            holder.copyBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    IconFactory.playTapBounce(v);
                    copiedMessageId = msg.id;
                    styleMiniActionChip(
                            holder.copyBtn,
                            IconFactory.IconType.CHECK,
                            I18n.tr("Copy", "コピー"),
                            theme.isDark ? 0xFF34D399 : 0xFF059669);
                    mainHandler.removeCallbacks(resetCopyRunnable);
                    mainHandler.postDelayed(resetCopyRunnable, 1200L);
                    if (listener != null) {
                        listener.onCopyMessage(msg);
                    }
                }
            });
            holder.speakBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    IconFactory.playTapBounce(v);
                    if (listener != null) {
                        listener.onSpeakMessage(msg);
                    }
                }
            });
            holder.regenBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    IconFactory.playTapBounce(v);
                    if (listener != null) {
                        listener.onRegenerateMessage(msg);
                    }
                }
            });
        }

        applyRowFadeIfNeeded(convertView, msg.id, holder.boundMsgId);
        holder.boundMsgId = msg.id;
        return convertView;
    }

    private void renderStreamingStatusIndicator(LinearLayout bodyContainer) {
        String statusText = (streamingStatus != null && streamingStatus.length() > 0)
                ? streamingStatus
                : I18n.tr("Waiting for response...", "応答待機中...");
        TextView statusTv;
        if (bodyContainer.getChildCount() == 1
                && STREAMING_STATUS_TAG.equals(bodyContainer.getChildAt(0).getTag())) {
            statusTv = (TextView) bodyContainer.getChildAt(0);
        } else {
            clearChildAnimations(bodyContainer);
            bodyContainer.removeAllViews();
            statusTv = new TextView(context);
            statusTv.setTag(STREAMING_STATUS_TAG);
            statusTv.setPadding(
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 7),
                    ThemeTokens.dp(context, 12),
                    ThemeTokens.dp(context, 7));
            statusTv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            bodyContainer.addView(statusTv);
        }
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(11, chatFontSizeSp - 2));
        statusTv.setText(statusText);
        statusTv.setTextColor(theme.subText);
        ThemeTokens.setBg(statusTv, ThemeTokens.makeRoundedBg(
                context, theme.surface, theme.border, 14, 1));
        if (statusTv.getAnimation() == null) {
            AlphaAnimation pulse = new AlphaAnimation(0.55f, 1.0f);
            pulse.setDuration(850L);
            pulse.setRepeatCount(Animation.INFINITE);
            pulse.setRepeatMode(Animation.REVERSE);
            pulse.setInterpolator(new AccelerateDecelerateInterpolator());
            statusTv.startAnimation(pulse);
        }
    }

    private static void clearChildAnimations(ViewGroup group) {
        if (group == null) {
            return;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            group.getChildAt(i).clearAnimation();
        }
    }

    private void applyRowFadeIfNeeded(View row, long msgId, long prevBoundId) {
        if (msgId > 0 && pendingAnimateIds.remove(msgId)) {
            row.clearAnimation();
            AlphaAnimation fadeIn = new AlphaAnimation(0.0f, 1.0f);
            fadeIn.setDuration(160L);
            fadeIn.setInterpolator(new DecelerateInterpolator());
            row.startAnimation(fadeIn);
        } else if (prevBoundId != msgId) {
            row.clearAnimation();
        }
    }

    private LinearLayout createMiniActionChip() {
        LinearLayout chip = new LinearLayout(context);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 7),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 7));

        ImageView iv = new ImageView(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ThemeTokens.dp(context, 15), ThemeTokens.dp(context, 15));
        iv.setLayoutParams(lp);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        chip.addView(iv);
        return chip;
    }

    private void styleMiniActionChip(LinearLayout chip, IconFactory.IconType iconType, String contentDescription, int iconColor) {
        ThemeTokens.setBg(chip, ThemeTokens.makeRoundedBg(
                context, theme.surface, theme.border, 10, 1));
        chip.setContentDescription(contentDescription);
        if (iconType != null && chip.getChildCount() > 0) {
            View v = chip.getChildAt(0);
            if (v instanceof ImageView) {
                IconFactory.tintImageView((ImageView) v, context, iconType, 15, iconColor);
            }
        }
    }

    private void loadThumbnailAsync(final ImageView target, final String filePath, final int targetPx) {
        target.setTag(filePath);
        Bitmap cached = thumbCache.get(filePath);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageBitmap(null);
        thumbExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bmp = decodeSampledThumbnail(filePath, targetPx);
                if (bmp != null) {
                    thumbCache.put(filePath, bmp);
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (filePath.equals(target.getTag())) {
                            target.setImageBitmap(bmp);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap decodeSampledThumbnail(String path, int reqSizePx) {
        try {
            File file = new File(path);
            if (!file.exists()) {
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                return null;
            }

            int inSampleSize = 1;
            int maxDim = Math.max(opts.outWidth, opts.outHeight);
            while ((maxDim / inSampleSize) > reqSizePx * 2) {
                inSampleSize *= 2;
            }

            BitmapFactory.Options loadOpts = new BitmapFactory.Options();
            loadOpts.inSampleSize = inSampleSize;
            loadOpts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap raw = BitmapFactory.decodeFile(path, loadOpts);
            if (raw == null) {
                return null;
            }

            int rotation = readExifRotation(path);
            if (rotation == 0) {
                return raw;
            }
            Matrix m = new Matrix();
            m.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            if (rotated != raw) {
                raw.recycle();
            }
            return rotated;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int readExifRotation(String path) {
        try {
            ExifInterface exif = new ExifInterface(path);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
                return 90;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
                return 180;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
                return 270;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + "B";
        }
        long kb = bytes / 1024;
        if (kb < 1024) {
            return kb + "KB";
        }
        return (kb / 1024) + "MB";
    }

    private static final class LoadMoreHolder {
        final TextView button;

        LoadMoreHolder(View root, TextView button) {
            this.button = button;
        }
    }

    private static final class UserHolder {
        final LinearLayout bubble;
        final LinearLayout attachmentsBox;
        final TextView textTv;
        long boundMsgId = -1L;

        UserHolder(View root, LinearLayout bubble, LinearLayout attachmentsBox, TextView textTv) {
            this.bubble = bubble;
            this.attachmentsBox = attachmentsBox;
            this.textTv = textTv;
        }
    }

    private static final class AssistantHolder {
        final TextView thinkingPill;
        final TextView thinkingBody;
        final LinearLayout bodyContainer;
        final LinearLayout continueRow;
        final LinearLayout actionsRow;
        final LinearLayout copyBtn;
        final LinearLayout speakBtn;
        final LinearLayout regenBtn;
        long boundMsgId = -1L;

        AssistantHolder(
                View root,
                TextView thinkingPill,
                TextView thinkingBody,
                LinearLayout bodyContainer,
                LinearLayout continueRow,
                LinearLayout actionsRow,
                LinearLayout copyBtn,
                LinearLayout speakBtn,
                LinearLayout regenBtn) {
            this.thinkingPill = thinkingPill;
            this.thinkingBody = thinkingBody;
            this.bodyContainer = bodyContainer;
            this.continueRow = continueRow;
            this.actionsRow = actionsRow;
            this.copyBtn = copyBtn;
            this.speakBtn = speakBtn;
            this.regenBtn = regenBtn;
        }
    }

    private static final class ThumbnailLruCache {
        private final LinkedHashMap<String, Bitmap> map =
                new LinkedHashMap<String, Bitmap>(16, 0.75f, true);

        synchronized Bitmap get(String key) {
            return map.get(key);
        }

        synchronized void put(String key, Bitmap bmp) {
            if (key == null || bmp == null) {
                return;
            }
            map.put(key, bmp);
            Iterator<Map.Entry<String, Bitmap>> it = map.entrySet().iterator();
            while (map.size() > THUMB_CACHE_MAX && it.hasNext()) {
                it.next();
                it.remove();
            }
        }

        synchronized void clear() {
            map.clear();
        }
    }

    private TextView createContinueButton(final ChatMessage msg) {
        TextView btn = createPillButton(I18n.tr("Continue", "続きから"));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                IconFactory.playTapBounce(v);
                if (listener != null) {
                    listener.onContinueMessage(msg);
                }
            }
        });
        return btn;
    }

    private TextView createErrorReportButton(final ChatMessage msg, String label, final boolean openPage) {
        TextView btn = createPillButton(label);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                IconFactory.playTapBounce(v);
                if (listener != null) {
                    listener.onErrorReport(msg, openPage);
                }
            }
        });
        return btn;
    }

    private TextView createPillButton(String label) {
        TextView btn = new TextView(context);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(11, chatFontSizeSp - 3));
        // Normal text colour (not subText) so it stays readable on dim, low-contrast screens.
        btn.setTextColor(theme.text);
        btn.setPadding(
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 6),
                ThemeTokens.dp(context, 10),
                ThemeTokens.dp(context, 6));
        ThemeTokens.setBg(btn, ThemeTokens.makeRoundedBg(context, theme.surface, theme.border, 12, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = ThemeTokens.dp(context, 6);
        btn.setLayoutParams(lp);
        return btn;
    }
}
