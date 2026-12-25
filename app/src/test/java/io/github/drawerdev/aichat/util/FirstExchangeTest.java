package io.github.drawerdev.aichat.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.drawerdev.aichat.model.ChatMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class FirstExchangeTest {
    private static List<ChatMessage> history(String... texts) {
        List<ChatMessage> list = new ArrayList<ChatMessage>();
        for (int i = 0; i < texts.length; i++) {
            String role = i % 2 == 0 ? ChatMessage.ROLE_USER : ChatMessage.ROLE_ASSISTANT;
            list.add(new ChatMessage(1L, role, texts[i], "model", 0L));
        }
        return list;
    }

    @Test
    public void retryAfterFailedFirstReply() {
        assertTrue(FirstExchange.isUntitledFirstExchange(history("hello"), 1, "hello", "hello"));
    }

    @Test
    public void changedTitleIsKept() {
        assertFalse(FirstExchange.isUntitledFirstExchange(history("hello"), 1, "My title", "hello"));
    }

    @Test
    public void secondExchange() {
        assertFalse(FirstExchange.isUntitledFirstExchange(
                history("hello", "hi", "more"), 3, "hello", "hello"));
    }

    @Test
    public void olderHistoryNotLoaded() {
        assertFalse(FirstExchange.isUntitledFirstExchange(history("hello"), 41, "hello", "hello"));
    }

    @Test
    public void attachmentOnlyFirstMessage() {
        assertFalse(FirstExchange.isUntitledFirstExchange(history(""), 1, "New Chat", "New Chat"));
    }

    @Test
    public void continueFirstReply() {
        // "Continue": the cut-off reply itself is left out of the history and of the count.
        List<ChatMessage> messages = history("hello", "Hi th\n\n[Interrupted: x]");
        assertTrue(FirstExchange.isUntitledFirstExchange(
                messages.subList(0, 1), messages.size() - 1, "hello", "hello"));
    }
}
