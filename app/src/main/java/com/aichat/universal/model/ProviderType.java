package com.aichat.universal.model;

public enum ProviderType {
    GEMINI("gemini", "Google Gemini", "https://generativelanguage.googleapis.com", true, true),
    OPENAI("openai", "OpenAI", "https://api.openai.com/v1", true, true),
    ANTHROPIC("anthropic", "Anthropic Claude", "https://api.anthropic.com/v1", true, true),
    OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", true, true),
    OLLAMA("ollama", "Ollama (LAN)", "http://192.168.1.10:11434", false, true),
    OPENAI_COMPAT("openai_compat", "OpenAI Compatible", "https://api.openai.com/v1", false, true);

    public final String id;
    public final String displayName;
    public final String defaultBaseUrl;
    public final boolean requiresKey;
    public final boolean supportsModelList;

    ProviderType(String id, String displayName, String defaultBaseUrl, boolean requiresKey, boolean supportsModelList) {
        this.id = id;
        this.displayName = displayName;
        this.defaultBaseUrl = defaultBaseUrl;
        this.requiresKey = requiresKey;
        this.supportsModelList = supportsModelList;
    }

    public static ProviderType fromId(String id) {
        if (id == null) {
            return GEMINI;
        }
        for (ProviderType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return GEMINI;
    }
}
