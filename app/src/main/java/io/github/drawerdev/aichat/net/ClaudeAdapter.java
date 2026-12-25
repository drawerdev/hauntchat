package io.github.drawerdev.aichat.net;

import io.github.drawerdev.aichat.model.Attachment;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.model.ModelInfo;
import io.github.drawerdev.aichat.model.ProviderType;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Adapter for Anthropic Claude Messages API.
 * Uses x-api-key + anthropic-version: 2023-06-01, separate system field,
 * base64 image source blocks, and content_block_delta (text_delta / thinking_delta).
 */
public final class ClaudeAdapter extends ProviderAdapter {
    private static final String ANTHROPIC_VERSION = "2023-06-01";

    /**
     * Output cap for streamed replies on Claude 3.7 and later. Current models spend part of
     * max_tokens on thinking before the visible answer, so this has to leave room for both.
     * 32000 is accepted by every 3.7+ model (Opus 4 / 4.1 top out at exactly 32000).
     * Text is streamed and flushed to the UI every 64 ms, so even ~130 KB of reply text stays
     * well inside a 24 MB heap.
     */
    static final int MAX_TOKENS_STREAM = 32000;
    /** Non-streamed calls (title generation) stay below the API's long-request guard. */
    static final int MAX_TOKENS_NON_STREAM = 16000;
    /** Claude 3.5 Haiku / Sonnet output limit. */
    static final int MAX_TOKENS_CLAUDE_35 = 8192;
    /** Claude 3 (Haiku / Sonnet / Opus) and older output limit. */
    static final int MAX_TOKENS_CLAUDE_3 = 4096;
    /** Manual thinking budget; only sent to models that predate adaptive thinking. */
    static final int LEGACY_THINKING_BUDGET = 2048;

    static final int THINKING_NONE = 0;
    /** {type:"enabled", budget_tokens:N}: Claude 3.7, Claude 4.0 - 4.5 (incl. Haiku 4.5). */
    static final int THINKING_BUDGET = 1;
    /** {type:"adaptive", display:"summarized"}: Opus/Sonnet 4.6, Opus 4.7+, every 5.x and unknown newer models. */
    static final int THINKING_ADAPTIVE = 2;

    @Override
    public ProviderType getProviderType() {
        return ProviderType.ANTHROPIC;
    }

    private static String resolveApiRoot(String baseUrl) {
        String base = normalizeBaseUrl(baseUrl, ProviderType.ANTHROPIC.defaultBaseUrl);
        if (base.endsWith("/v1")) {
            return base;
        }
        return base + "/v1";
    }

    @Override
    public String buildChatUrl(String baseUrl, String modelId, boolean stream) {
        return resolveApiRoot(baseUrl) + "/messages";
    }

    @Override
    public Map<String, String> buildHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (apiKey != null && apiKey.trim().length() > 0) {
            headers.put("x-api-key", apiKey.trim());
        }
        headers.put("anthropic-version", ANTHROPIC_VERSION);
        headers.put("Content-Type", "application/json; charset=UTF-8");
        return headers;
    }

    @Override
    public String buildChatBody(List<ChatMessage> history,
                                String systemPrompt,
                                String modelId,
                                boolean stream) throws JSONException {
        JSONObject root = new JSONObject();
        String cleanModel = modelId != null ? modelId.trim() : "";
        root.put("model", cleanModel);
        root.put("max_tokens", maxTokensFor(cleanModel, stream));
        root.put("stream", stream);
        JSONObject thinkingObj = buildThinkingConfig(cleanModel);
        if (thinkingObj != null) {
            root.put("thinking", thinkingObj);
        }

        StringBuilder sysSb = new StringBuilder();
        if (systemPrompt != null && systemPrompt.trim().length() > 0) {
            sysSb.append(systemPrompt.trim());
        }
        if (history != null) {
            for (int i = 0; i < history.size(); i++) {
                ChatMessage msg = history.get(i);
                if (msg != null && !msg.isError && ChatMessage.ROLE_SYSTEM.equals(msg.role)) {
                    if (msg.content != null && msg.content.trim().length() > 0) {
                        if (sysSb.length() > 0) {
                            sysSb.append("\n\n");
                        }
                        sysSb.append(msg.content.trim());
                    }
                }
            }
        }

        List<ChatMessage> normalized = normalizeAlternatingTurns(history);
        JSONArray messages = new JSONArray();
        for (int i = 0; i < normalized.size(); i++) {
            ChatMessage msg = normalized.get(i);
            String role = msg.role;
            String text = msg.content != null ? msg.content : "";
            List<Attachment> images = ChatMessage.ROLE_USER.equals(role)
                    ? getImageAttachments(msg)
                    : java.util.Collections.<Attachment>emptyList();

            if (images.isEmpty()) {
                if (text.length() == 0) {
                    continue;
                }
                JSONObject msgObj = new JSONObject();
                msgObj.put("role", role);
                msgObj.put("content", text);
                messages.put(msgObj);
            } else {
                JSONArray contentBlocks = new JSONArray();
                for (int j = 0; j < images.size(); j++) {
                    Attachment img = images.get(j);
                    String b64 = encodeImageBase64(img);
                    if (b64 != null) {
                        JSONObject source = new JSONObject();
                        source.put("type", "base64");
                        source.put("media_type", resolveImageMimeType(img));
                        source.put("data", b64);

                        JSONObject imgBlock = new JSONObject();
                        imgBlock.put("type", "image");
                        imgBlock.put("source", source);
                        contentBlocks.put(imgBlock);
                    }
                }
                if (text.length() > 0) {
                    JSONObject textBlock = new JSONObject();
                    textBlock.put("type", "text");
                    textBlock.put("text", text);
                    contentBlocks.put(textBlock);
                }
                if (contentBlocks.length() > 0) {
                    JSONObject msgObj = new JSONObject();
                    msgObj.put("role", role);
                    msgObj.put("content", contentBlocks);
                    messages.put(msgObj);
                }
            }
        }

        if (sysSb.length() > 0) {
            root.put("system", sysSb.toString());
        }
        root.put("messages", messages);
        return root.toString();
    }

    @Override
    public ParseResult parseStreamEvent(String event, String data) {
        if (data == null) {
            return ParseResult.empty();
        }
        String trimmed = data.trim();
        if (trimmed.length() == 0) {
            return ParseResult.empty();
        }
        try {
            JSONObject json = new JSONObject(trimmed);
            String type = optNullableString(json, "type");
            if (type == null && event != null) {
                type = event;
            }
            if ("error".equals(type) || !json.isNull("error")) {
                String errMsg = extractErrorFromJson(json);
                return ParseResult.error(errMsg != null ? errMsg : "Anthropic stream error",
                        extractErrorStatus(json));
            }
            if ("message_stop".equals(type)) {
                return ParseResult.done();
            }
            if ("message_delta".equals(type)) {
                String stopReason = optNullableString(json.optJSONObject("delta"), "stop_reason");
                if (stopReason != null && stopReason.length() > 0) {
                    return ParseResult.done();
                }
                return ParseResult.empty();
            }
            if ("content_block_delta".equals(type)) {
                JSONObject delta = json.optJSONObject("delta");
                if (delta == null) {
                    return ParseResult.empty();
                }
                String deltaType = optNullableString(delta, "type");
                if ("text_delta".equals(deltaType)) {
                    return ParseResult.text(optNullableString(delta, "text"));
                }
                if ("thinking_delta".equals(deltaType)) {
                    return ParseResult.thinking(optNullableString(delta, "thinking"));
                }
            }
            return ParseResult.empty();
        } catch (JSONException e) {
            return ParseResult.empty();
        }
    }

    @Override
    public String parseNonStreamResponse(String responseBody) {
        if (responseBody == null || responseBody.trim().length() == 0) {
            return "";
        }
        try {
            JSONObject json = new JSONObject(responseBody);
            JSONArray content = json.optJSONArray("content");
            if (content == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < content.length(); i++) {
                JSONObject block = content.optJSONObject(i);
                if (block != null && "text".equals(optNullableString(block, "type"))) {
                    String text = optNullableString(block, "text");
                    if (text != null) {
                        sb.append(text);
                    }
                }
            }
            return sb.toString();
        } catch (JSONException e) {
            return "";
        }
    }

    @Override
    public String buildModelsUrl(String baseUrl) {
        // Default page size is 20; ask for the maximum so newer models are not cut off.
        return resolveApiRoot(baseUrl) + "/models?limit=1000";
    }

    @Override
    public List<ModelInfo> parseModelsResponse(String responseBody) {
        List<ModelInfo> models = new ArrayList<ModelInfo>();
        if (responseBody != null && responseBody.trim().length() > 0) {
            try {
                JSONObject root = new JSONObject(responseBody);
                JSONArray data = root.optJSONArray("data");
                if (data != null) {
                    for (int i = 0; i < data.length(); i++) {
                        JSONObject item = data.optJSONObject(i);
                        if (item == null) {
                            continue;
                        }
                        String id = optNullableString(item, "id");
                        if (id == null || id.length() == 0) {
                            continue;
                        }
                        String displayName = optNullableString(item, "display_name");
                        if (displayName == null || displayName.length() == 0) {
                            displayName = id;
                        }
                        boolean supportsVision = inferVision(id);
                        boolean supportsThinking = inferThinking(id);
                        // capabilities (Models API, since 2026-03) is authoritative when present.
                        JSONObject caps = item.optJSONObject("capabilities");
                        if (caps != null) {
                            supportsVision = readSupported(caps.optJSONObject("image_input"), supportsVision);
                            supportsThinking = readSupported(caps.optJSONObject("thinking"), supportsThinking);
                        }
                        models.add(new ModelInfo(id, displayName, ProviderType.ANTHROPIC.id,
                                supportsVision, supportsThinking));
                    }
                }
            } catch (JSONException ignored) {
            }
        }
        return models;
    }

    @Override
    public ModelInfo inferModelInfo(String modelId) {
        String id = modelId != null ? modelId.trim() : "";
        return new ModelInfo(id, id, ProviderType.ANTHROPIC.id, inferVision(id), inferThinking(id));
    }

    private static boolean readSupported(JSONObject capability, boolean fallback) {
        if (capability == null || !capability.has("supported")) {
            return fallback;
        }
        return capability.optBoolean("supported", fallback);
    }

    /** Builds the "thinking" request object for a model, or null to leave it out. */
    static JSONObject buildThinkingConfig(String modelId) throws JSONException {
        int mode = thinkingMode(modelId);
        if (mode == THINKING_NONE) {
            return null;
        }
        JSONObject obj = new JSONObject();
        if (mode == THINKING_BUDGET) {
            obj.put("type", "enabled");
            obj.put("budget_tokens", LEGACY_THINKING_BUDGET);
        } else {
            // Explicit "adaptive" is required on Opus 4.6 / 4.7 / 4.8 and Sonnet 4.6 (omitting it
            // means no thinking there) and equivalent to the default on 5.x. The display default
            // on 4.7+ is "omitted" (empty thinking blocks), so ask for the summary to show it.
            obj.put("type", "adaptive");
            obj.put("display", "summarized");
        }
        return obj;
    }

    static int maxTokensFor(String modelId, boolean stream) {
        int[] ver = parseClaudeVersion(modelId);
        int cap = stream ? MAX_TOKENS_STREAM : MAX_TOKENS_NON_STREAM;
        if (ver == null || ver[0] >= 4) {
            return cap;
        }
        if (ver[0] == 3 && ver[1] == 7) {
            return cap;
        }
        if (ver[0] == 3 && ver[1] == 5) {
            return MAX_TOKENS_CLAUDE_35;
        }
        return MAX_TOKENS_CLAUDE_3;
    }

    static int thinkingMode(String modelId) {
        if (modelId == null || modelId.trim().length() == 0) {
            return THINKING_NONE;
        }
        int[] ver = parseClaudeVersion(modelId);
        if (ver == null) {
            // Unknown naming: assume a newer model, which takes adaptive thinking.
            return THINKING_ADAPTIVE;
        }
        int major = ver[0];
        int minor = ver[1];
        if (major >= 5) {
            return THINKING_ADAPTIVE;
        }
        if (major == 4) {
            return minor >= 6 ? THINKING_ADAPTIVE : THINKING_BUDGET;
        }
        if (major == 3 && minor == 7) {
            return THINKING_BUDGET;
        }
        return THINKING_NONE;
    }

    /** Name-based fallback: every Claude 3+ model (and any unrecognised newer name) accepts images. */
    static boolean inferVision(String modelId) {
        if (modelId == null || modelId.trim().length() == 0) {
            return false;
        }
        int[] ver = parseClaudeVersion(modelId);
        return ver == null || ver[0] >= 3;
    }

    static boolean inferThinking(String modelId) {
        return thinkingMode(modelId) != THINKING_NONE;
    }

    /**
     * Extracts {major, minor} from Claude model ids in either naming scheme:
     * "claude-3-7-sonnet-20250219", "claude-3-haiku-20240307", "claude-sonnet-4-20250514",
     * "claude-opus-4-1-20250805", "claude-opus-5-5", "claude-fable-5", "anthropic/claude-opus-4.6".
     * Fable / Mythos ids without a number count as 5.0. Returns null when no version is found.
     */
    static int[] parseClaudeVersion(String modelId) {
        if (modelId == null) {
            return null;
        }
        String lower = modelId.trim().toLowerCase(Locale.US);
        int slash = lower.lastIndexOf('/');
        if (slash >= 0) {
            lower = lower.substring(slash + 1);
        }
        int claudeAt = lower.indexOf("claude");
        if (claudeAt < 0) {
            return null;
        }
        String[] tokens = lower.substring(claudeAt + "claude".length()).split("[-._@:]+");
        int major = -1;
        int minor = 0;
        for (int i = 0; i < tokens.length; i++) {
            if (isShortNumber(tokens[i])) {
                major = Integer.parseInt(tokens[i]);
                if (i + 1 < tokens.length && isShortNumber(tokens[i + 1])) {
                    minor = Integer.parseInt(tokens[i + 1]);
                }
                break;
            }
        }
        if (major < 0) {
            if (lower.contains("fable") || lower.contains("mythos")) {
                return new int[]{5, 0};
            }
            return null;
        }
        return new int[]{major, minor};
    }

    /** 1-2 digit token; skips 8-digit date suffixes such as 20250514. */
    private static boolean isShortNumber(String token) {
        if (token == null || token.length() == 0 || token.length() > 2) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
