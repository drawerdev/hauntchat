package io.github.drawerdev.aichat.model;

public final class ChatThread {
    public long id;
    public String title;
    public String providerId;
    public String modelId;
    public long systemPromptId;
    public long createdAt;
    public long updatedAt;
    public int messageCount;
    public String matchSnippet;

    public ChatThread() {}

    public ChatThread(long id, String title, String providerId, String modelId, long systemPromptId, long createdAt, long updatedAt) {
        this.id = id;
        this.title = title;
        this.providerId = providerId;
        this.modelId = modelId;
        this.systemPromptId = systemPromptId;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}
