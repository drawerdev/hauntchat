package io.github.drawerdev.aichat.model;

public final class SystemPromptPreset {
    public long id;
    public String name;
    public String content;
    public boolean isDefault;

    public SystemPromptPreset() {}

    public SystemPromptPreset(long id, String name, String content, boolean isDefault) {
        this.id = id;
        this.name = name;
        this.content = content;
        this.isDefault = isDefault;
    }
}
