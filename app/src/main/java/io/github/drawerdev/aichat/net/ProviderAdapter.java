package io.github.drawerdev.aichat.net;

import io.github.drawerdev.aichat.model.Attachment;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.model.ModelInfo;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.storage.AttachmentHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Base contract and shared utilities for LLM provider adapters.
 */
public abstract class ProviderAdapter {

    public static final class ParseResult {
        public final String textDelta;
        public final String thinkingDelta;
        public final boolean done;
        public final String errorMessage;
        /** HTTP-like status of an error that arrived inside the reply (0 when unknown). */
        public final int errorStatus;

        public ParseResult(String textDelta, String thinkingDelta, boolean done, String errorMessage) {
            this(textDelta, thinkingDelta, done, errorMessage, 0);
        }

        public ParseResult(String textDelta, String thinkingDelta, boolean done,
                           String errorMessage, int errorStatus) {
            this.textDelta = textDelta;
            this.thinkingDelta = thinkingDelta;
            this.done = done;
            this.errorMessage = errorMessage;
            this.errorStatus = errorStatus;
        }

        public static ParseResult empty() {
            return new ParseResult(null, null, false, null);
        }

        public static ParseResult text(String textDelta) {
            return new ParseResult(textDelta, null, false, null);
        }

        public static ParseResult thinking(String thinkingDelta) {
            return new ParseResult(null, thinkingDelta, false, null);
        }

        public static ParseResult done() {
            return new ParseResult(null, null, true, null);
        }

        public static ParseResult error(String errorMessage) {
            return new ParseResult(null, null, false, errorMessage, 0);
        }

        public static ParseResult error(String errorMessage, int status) {
            return new ParseResult(null, null, false, errorMessage, status);
        }
    }

    public abstract ProviderType getProviderType();

    public abstract String buildChatUrl(String baseUrl, String modelId, boolean stream);

    public abstract Map<String, String> buildHeaders(String apiKey);

    public abstract String buildChatBody(List<ChatMessage> history,
                                         String systemPrompt,
                                         String modelId,
                                         boolean stream) throws JSONException;

    public abstract ParseResult parseStreamEvent(String event, String data);

    public abstract String parseNonStreamResponse(String responseBody);

    public abstract String buildModelsUrl(String baseUrl);

    public abstract List<ModelInfo> parseModelsResponse(String responseBody);

    public boolean usesNdjson() {
        return false;
    }

    /**
     * Best-effort capabilities for a model id that is not in the saved model list
     * (typed by hand, or the list was never fetched). Adapters override this with
     * provider-specific rules; this default keeps the generic name hints.
     */
    public ModelInfo inferModelInfo(String modelId) {
        String id = modelId != null ? modelId.trim() : "";
        String lower = id.toLowerCase(java.util.Locale.US);
        boolean vision = lower.contains("vision")
                || lower.contains("gemini")
                || lower.contains("gpt-4o")
                || lower.contains("gpt-4.1")
                || lower.contains("gpt-4.5")
                || lower.contains("claude-3")
                || lower.contains("claude-4")
                || lower.contains("llava")
                || lower.contains("qwen-vl");
        return new ModelInfo(id, id, getProviderType().id, vision, false);
    }

    /**
     * Returns the first 1-2 digit number that follows {@code prefix} in {@code lowerId}
     * (e.g. prefix "gpt-" in "gpt-5.1-mini" gives 5), or -1 if there is none.
     */
    static int majorVersionAfter(String lowerId, String prefix) {
        if (lowerId == null) {
            return -1;
        }
        int at = lowerId.indexOf(prefix);
        if (at < 0) {
            return -1;
        }
        int i = at + prefix.length();
        int start = i;
        while (i < lowerId.length() && i - start < 3 && Character.isDigit(lowerId.charAt(i))) {
            i++;
        }
        if (i == start || i - start > 2) {
            return -1;
        }
        return Integer.parseInt(lowerId.substring(start, i));
    }

    public static ProviderAdapter forProvider(ProviderType providerType) {
        if (providerType == null) {
            return new GeminiAdapter();
        }
        switch (providerType) {
            case GEMINI:
                return new GeminiAdapter();
            case OPENAI:
            case OPENROUTER:
            case OPENAI_COMPAT:
                return new OpenAiAdapter(providerType);
            case ANTHROPIC:
                return new ClaudeAdapter();
            case OLLAMA:
                return new OllamaAdapter();
            default:
                return new GeminiAdapter();
        }
    }

    public static String normalizeBaseUrl(String baseUrl, String fallback) {
        String raw = (baseUrl != null && baseUrl.trim().length() > 0) ? baseUrl.trim() : fallback;
        if (raw == null) {
            return "";
        }
        while (raw.endsWith("/")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        return raw;
    }

    /**
     * Safely reads a nullable string field from org.json.JSONObject on Android
     * (where optString(key, null) returns the literal "null" when value is JSONObject.NULL).
     */
    public static String optNullableString(JSONObject obj, String key) {
        if (obj == null || key == null || obj.isNull(key)) {
            return null;
        }
        String val = obj.optString(key, null);
        return val;
    }

    /**
     * Excludes error/system/empty messages and merges consecutive messages of the same role
     * so providers enforcing strict alternating turns (e.g. Anthropic, Gemini) never fail with HTTP 400.
     */
    protected static List<ChatMessage> normalizeAlternatingTurns(List<ChatMessage> history) {
        List<ChatMessage> normalized = new ArrayList<ChatMessage>();
        if (history == null) {
            return normalized;
        }
        for (int i = 0; i < history.size(); i++) {
            ChatMessage msg = history.get(i);
            if (msg == null || msg.isError || ChatMessage.ROLE_SYSTEM.equals(msg.role)) {
                continue;
            }
            String role = ChatMessage.ROLE_ASSISTANT.equals(msg.role)
                    ? ChatMessage.ROLE_ASSISTANT
                    : ChatMessage.ROLE_USER;
            String text = combineMessageText(msg);
            List<Attachment> images = ChatMessage.ROLE_USER.equals(role)
                    ? getImageAttachments(msg)
                    : java.util.Collections.<Attachment>emptyList();
            if (text.length() == 0 && images.isEmpty()) {
                continue;
            }
            if (!normalized.isEmpty()) {
                ChatMessage prev = normalized.get(normalized.size() - 1);
                if (role.equals(prev.role)) {
                    if (text.length() > 0) {
                        prev.content = (prev.content != null && prev.content.length() > 0)
                                ? (prev.content + "\n\n" + text)
                                : text;
                    }
                    prev.attachments.addAll(images);
                    continue;
                }
            }
            ChatMessage copy = new ChatMessage(msg.threadId, role, text, msg.modelId, msg.createdAt);
            copy.attachments.addAll(images);
            normalized.add(copy);
        }
        return normalized;
    }

    public static String combineMessageText(ChatMessage msg) {
        StringBuilder sb = new StringBuilder();
        if (msg.content != null && msg.content.length() > 0) {
            sb.append(msg.content);
        }
        if (msg.attachments != null) {
            for (int i = 0; i < msg.attachments.size(); i++) {
                Attachment att = msg.attachments.get(i);
                if (att != null && att.type == Attachment.TYPE_TEXT && att.textContent != null) {
                    if (sb.length() > 0) {
                        sb.append("\n\n");
                    }
                    String name = (att.displayName != null && att.displayName.length() > 0)
                            ? att.displayName
                            : "attachment.txt";
                    sb.append("[File: ").append(name).append("]\n").append(att.textContent);
                }
            }
        }
        return sb.toString();
    }

    public static List<Attachment> getImageAttachments(ChatMessage msg) {
        List<Attachment> images = new ArrayList<Attachment>();
        if (msg == null || msg.attachments == null) {
            return images;
        }
        for (int i = 0; i < msg.attachments.size(); i++) {
            Attachment att = msg.attachments.get(i);
            if (att != null
                    && att.type == Attachment.TYPE_IMAGE
                    && att.filePath != null
                    && att.filePath.length() > 0) {
                images.add(att);
            }
        }
        return images;
    }

    protected static String encodeImageBase64(Attachment att) {
        if (att == null || att.filePath == null || att.filePath.length() == 0) {
            return null;
        }
        try {
            String b64 = AttachmentHelper.encodeFileToBase64(att.filePath);
            if (b64 == null || b64.length() == 0) {
                return null;
            }
            return b64;
        } catch (Exception e) {
            return null;
        }
    }

    protected static String resolveImageMimeType(Attachment att) {
        if (att != null && att.mimeType != null && att.mimeType.trim().length() > 0) {
            return att.mimeType.trim();
        }
        return "image/jpeg";
    }

    public static String extractErrorMessage(int statusCode, String body) {
        if (body != null && body.trim().length() > 0) {
            String trimmed = body.trim();
            if (trimmed.startsWith("{")) {
                try {
                    JSONObject json = new JSONObject(trimmed);
                    String err = extractErrorFromJson(json);
                    if (err != null && err.length() > 0) {
                        return statusCode > 0 ? ("HTTP " + statusCode + ": " + err) : err;
                    }
                } catch (JSONException ignored) {
                }
            } else if (trimmed.startsWith("[")) {
                try {
                    JSONArray arr = new JSONArray(trimmed);
                    if (arr.length() > 0) {
                        JSONObject first = arr.optJSONObject(0);
                        String err = extractErrorFromJson(first);
                        if (err != null && err.length() > 0) {
                            return statusCode > 0 ? ("HTTP " + statusCode + ": " + err) : err;
                        }
                    }
                } catch (JSONException ignored) {
                }
            }
            String snippet = trimmed.length() > 240 ? trimmed.substring(0, 240) + "..." : trimmed;
            return statusCode > 0 ? ("HTTP " + statusCode + ": " + snippet) : snippet;
        }
        if (statusCode > 0) {
            return "HTTP Error " + statusCode;
        }
        return "Network error";
    }

    /**
     * Status of an error object found inside a reply (HTTP 200 stream): from {@code code}
     * (400-599), then {@code status}, then {@code type} / a text {@code code}. 0 when it
     * cannot be told, or when retrying would not help (insufficient_quota).
     */
    static int extractErrorStatus(JSONObject json) {
        if (json == null) {
            return 0;
        }
        JSONObject err = json.optJSONObject("error");
        if (err == null) {
            return 0;
        }
        Object codeObj = err.opt("code");
        String codeText = (codeObj instanceof String) ? ((String) codeObj).trim() : null;
        String type = optNullableString(err, "type");
        if ("insufficient_quota".equals(type) || "insufficient_quota".equals(codeText)) {
            return 0;
        }
        int num = 0;
        if (codeObj instanceof Number) {
            num = ((Number) codeObj).intValue();
        } else if (codeText != null && codeText.length() > 0) {
            try {
                num = Integer.parseInt(codeText);
            } catch (NumberFormatException ignored) {
                num = 0;
            }
        }
        if (num >= 400 && num <= 599) {
            return num;
        }
        String status = optNullableString(err, "status");
        int byStatus = statusFromName(status);
        if (byStatus != 0) {
            return byStatus;
        }
        int byType = statusFromName(type);
        if (byType != 0) {
            return byType;
        }
        return statusFromName(codeText);
    }

    private static int statusFromName(String name) {
        if (name == null) {
            return 0;
        }
        if ("UNAVAILABLE".equals(name)) {
            return 503;
        }
        if ("RESOURCE_EXHAUSTED".equals(name)) {
            return 429;
        }
        if ("INTERNAL".equals(name)) {
            return 500;
        }
        if ("DEADLINE_EXCEEDED".equals(name)) {
            return 504;
        }
        if ("overloaded_error".equals(name)) {
            return 529;
        }
        if ("rate_limit_error".equals(name) || "rate_limit_exceeded".equals(name)) {
            return 429;
        }
        if ("api_error".equals(name) || "server_error".equals(name)) {
            return 500;
        }
        return 0;
    }

    protected static String extractErrorFromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        if (!json.isNull("error")) {
            Object errObj = json.opt("error");
            if (errObj instanceof JSONObject) {
                JSONObject errJson = (JSONObject) errObj;
                String msg = optNullableString(errJson, "message");
                if (msg != null && msg.length() > 0) {
                    return msg;
                }
                String detail = optNullableString(errJson, "detail");
                if (detail != null && detail.length() > 0) {
                    return detail;
                }
            } else if (errObj instanceof String) {
                String msg = (String) errObj;
                if (msg.length() > 0) {
                    return msg;
                }
            }
        }
        // Only a text is an error: in every line of an Ollama reply "message" is an object
        // that holds the reply itself.
        Object msg = json.opt("message");
        if (msg instanceof String && ((String) msg).length() > 0) {
            return (String) msg;
        }
        String detail = optNullableString(json, "detail");
        if (detail != null && detail.length() > 0) {
            return detail;
        }
        return null;
    }
}
