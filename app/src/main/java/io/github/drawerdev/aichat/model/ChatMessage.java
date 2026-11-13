package io.github.drawerdev.aichat.model;

import java.util.ArrayList;
import java.util.List;

public final class ChatMessage {
    public static final String ROLE_USER = "user";
    public static final String ROLE_ASSISTANT = "assistant";
    public static final String ROLE_SYSTEM = "system";

    public long id;
    public long threadId;
    public String role;
    public String content;
    public String thinking;
    public String modelId;
    public long createdAt;
    public boolean isError;
    public boolean thinkingExpanded;
    public final List<Attachment> attachments = new ArrayList<Attachment>();

    public ChatMessage() {}

    public ChatMessage(long threadId, String role, String content, String modelId, long createdAt) {
        this.threadId = threadId;
        this.role = role;
        this.content = content;
        this.modelId = modelId;
        this.createdAt = createdAt;
    }
}
