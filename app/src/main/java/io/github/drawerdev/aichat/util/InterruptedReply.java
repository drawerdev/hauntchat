package io.github.drawerdev.aichat.util;

import io.github.drawerdev.aichat.model.ChatMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * The "[Interrupted: ...]" mark added to the end of a reply that broke off, and the
 * history the AI is sent. The mark is part of the saved text (so old chats are covered
 * too); this class is the one place that makes, finds and removes it.
 * Pure Java so it can be unit tested.
 */
public final class InterruptedReply {
    private static final String START_JA = "\n\n[中断: ";
    private static final String START_EN = "\n\n[Interrupted: ";

    /** Sent as the last (user) turn when a cut-off reply is continued. Never shown or saved. */
    public static final String CONTINUE_INSTRUCTION =
            "Your previous reply was cut off by a connection or server error. "
                    + "Continue exactly from where it stopped, in the same language and format. "
                    + "Do not repeat anything already written and do not add an introduction.";

    private InterruptedReply() {}

    /** Adds the mark, in the language shown now. */
    public static String mark(String content, String message) {
        return (content != null ? content : "")
                + "\n\n[" + I18n.tr("Interrupted", "中断") + ": " + message + "]";
    }

    public static boolean isInterrupted(String content) {
        return markStart(content) >= 0;
    }

    /** The text without the last mark; unchanged when there is none. */
    public static String strip(String content) {
        if (content == null) {
            return "";
        }
        int at = markStart(content);
        return at >= 0 ? content.substring(0, at) : content;
    }

    /** Index where the mark at the end begins, or -1. Both languages are looked for. */
    private static int markStart(String content) {
        if (content == null || !content.endsWith("]")) {
            return -1;
        }
        return Math.max(content.lastIndexOf(START_JA), content.lastIndexOf(START_EN));
    }

    /**
     * Copies of the first {@code count} messages for sending to the AI: error messages left
     * out, the mark removed from every reply, attachments kept. The originals are not changed.
     */
    public static List<ChatMessage> historyForApi(List<ChatMessage> messages, int count) {
        List<ChatMessage> out = new ArrayList<ChatMessage>();
        if (messages == null) {
            return out;
        }
        int end = Math.min(count, messages.size());
        for (int i = 0; i < end; i++) {
            ChatMessage m = messages.get(i);
            if (m == null || m.isError) {
                continue;
            }
            out.add(copyForApi(m));
        }
        return out;
    }

    /**
     * History for continuing {@code messages[targetIndex]}: everything before it, then its
     * text without the mark (assistant), then {@link #CONTINUE_INSTRUCTION} (user).
     */
    public static List<ChatMessage> continuationHistory(List<ChatMessage> messages, int targetIndex) {
        List<ChatMessage> out = historyForApi(messages, targetIndex);
        ChatMessage target = messages.get(targetIndex);
        out.add(copyForApi(target));
        out.add(new ChatMessage(target.threadId, ChatMessage.ROLE_USER, CONTINUE_INSTRUCTION,
                target.modelId, System.currentTimeMillis()));
        return out;
    }

    private static ChatMessage copyForApi(ChatMessage m) {
        ChatMessage c = new ChatMessage(m.threadId, m.role, m.content, m.modelId, m.createdAt);
        c.id = m.id;
        c.thinking = m.thinking;
        c.isError = m.isError;
        if (ChatMessage.ROLE_ASSISTANT.equals(m.role)) {
            c.content = strip(m.content);
        }
        c.attachments.addAll(m.attachments);
        return c;
    }
}
