package io.github.drawerdev.aichat.util;

import io.github.drawerdev.aichat.model.ChatMessage;

import java.util.List;

/**
 * Whether a reply being made again is still the answer to the first message of a chat that
 * nobody (user or AI) has titled yet. Pure Java so it can be unit tested.
 */
public final class FirstExchange {
    private FirstExchange() {}

    /**
     * @param beforeReply       loaded messages before the reply
     * @param storedBeforeReply number of stored messages before the reply, loaded or not
     * @param title             the chat's title now
     * @param automaticTitle    the placeholder title made from the first user text
     */
    public static boolean isUntitledFirstExchange(List<ChatMessage> beforeReply,
            int storedBeforeReply, String title, String automaticTitle) {
        if (beforeReply == null || beforeReply.size() != 1 || storedBeforeReply != 1) {
            return false;
        }
        ChatMessage first = beforeReply.get(0);
        return ChatMessage.ROLE_USER.equals(first.role)
                && first.content != null && first.content.length() > 0
                && title != null && title.equals(automaticTitle);
    }
}
