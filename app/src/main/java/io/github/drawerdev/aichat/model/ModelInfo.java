package io.github.drawerdev.aichat.model;

public final class ModelInfo {
    public final String id;
    public final String displayName;
    public final String providerId;
    public final boolean supportsVision;
    public final boolean supportsThinking;

    public ModelInfo(String id, String displayName, String providerId, boolean supportsVision, boolean supportsThinking) {
        this.id = id;
        this.displayName = displayName;
        this.providerId = providerId;
        this.supportsVision = supportsVision;
        this.supportsThinking = supportsThinking;
    }
}
