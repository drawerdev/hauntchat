package io.github.drawerdev.aichat.model;

public enum ProviderType {
    // Declaration order is the order shown in Settings and the model picker.
    // Nothing persists ordinal(): prefs, the database and exports all store `id`.
    // The last argument is authorVerified: flip it here once the author has tried that provider.
    GEMINI("gemini", "Google Gemini", "https://generativelanguage.googleapis.com", true, true, true),
    OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", true, true, true),
    OPENAI_COMPAT("openai_compat", "OpenAI Compatible", "https://api.openai.com/v1", false, true, true),
    OPENAI("openai", "OpenAI", "https://api.openai.com/v1", true, true, false),
    ANTHROPIC("anthropic", "Anthropic Claude", "https://api.anthropic.com/v1", true, true, false),
    OLLAMA("ollama", "Ollama (LAN)", "http://192.168.1.10:11434", false, true, false);

    public final String id;
    public final String displayName;
    public final String defaultBaseUrl;
    public final boolean requiresKey;
    public final boolean supportsModelList;
    /** True when the author has tried HauntChat against this provider; false shows an "Untested" label. */
    public final boolean authorVerified;

    ProviderType(String id, String displayName, String defaultBaseUrl, boolean requiresKey, boolean supportsModelList,
                 boolean authorVerified) {
        this.id = id;
        this.displayName = displayName;
        this.defaultBaseUrl = defaultBaseUrl;
        this.requiresKey = requiresKey;
        this.supportsModelList = supportsModelList;
        this.authorVerified = authorVerified;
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
