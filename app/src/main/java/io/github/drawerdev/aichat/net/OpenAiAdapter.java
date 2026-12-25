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
 * Unified parameterized adapter for OpenAI, OpenRouter, and OpenAI-compatible APIs.
 */
public final class OpenAiAdapter extends ProviderAdapter {
    private final ProviderType providerType;

    public OpenAiAdapter(ProviderType providerType) {
        this.providerType = providerType != null ? providerType : ProviderType.OPENAI;
    }

    @Override
    public ProviderType getProviderType() {
        return providerType;
    }

    private String resolveBaseUrl(String baseUrl) {
        return normalizeBaseUrl(baseUrl, providerType.defaultBaseUrl);
    }

    @Override
    public String buildChatUrl(String baseUrl, String modelId, boolean stream) {
        String base = resolveBaseUrl(baseUrl);
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        return base + "/chat/completions";
    }

    @Override
    public Map<String, String> buildHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (apiKey != null && apiKey.trim().length() > 0) {
            headers.put("Authorization", "Bearer " + apiKey.trim());
        }
        if (providerType == ProviderType.OPENROUTER) {
            headers.put("HTTP-Referer", "https://github.com/drawerdev/hauntchat");
            headers.put("X-Title", "HauntChat");
        }
        headers.put("Content-Type", "application/json; charset=UTF-8");
        return headers;
    }

    @Override
    public String buildChatBody(List<ChatMessage> history,
                                String systemPrompt,
                                String modelId,
                                boolean stream) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("model", modelId != null ? modelId.trim() : "");
        root.put("stream", stream);

        JSONArray messages = new JSONArray();
        if (systemPrompt != null && systemPrompt.trim().length() > 0) {
            JSONObject sysObj = new JSONObject();
            sysObj.put("role", "system");
            sysObj.put("content", systemPrompt.trim());
            messages.put(sysObj);
        }

        if (history != null) {
            for (int i = 0; i < history.size(); i++) {
                ChatMessage msg = history.get(i);
                if (msg == null || msg.isError) {
                    continue;
                }
                String role = msg.role != null ? msg.role : ChatMessage.ROLE_USER;
                String text = combineMessageText(msg);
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
                    JSONArray contentParts = new JSONArray();
                    if (text.length() > 0) {
                        JSONObject textPart = new JSONObject();
                        textPart.put("type", "text");
                        textPart.put("text", text);
                        contentParts.put(textPart);
                    }
                    for (int j = 0; j < images.size(); j++) {
                        Attachment img = images.get(j);
                        String b64 = encodeImageBase64(img);
                        if (b64 != null) {
                            String dataUri = "data:" + resolveImageMimeType(img) + ";base64," + b64;
                            JSONObject imageUrlObj = new JSONObject();
                            imageUrlObj.put("url", dataUri);
                            JSONObject imgPart = new JSONObject();
                            imgPart.put("type", "image_url");
                            imgPart.put("image_url", imageUrlObj);
                            contentParts.put(imgPart);
                        }
                    }
                    if (contentParts.length() > 0) {
                        JSONObject msgObj = new JSONObject();
                        msgObj.put("role", role);
                        msgObj.put("content", contentParts);
                        messages.put(msgObj);
                    }
                }
            }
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
        if ("[DONE]".equals(trimmed)) {
            return ParseResult.done();
        }
        try {
            JSONObject json = new JSONObject(trimmed);
            String errMsg = extractErrorFromJson(json);
            if (errMsg != null) {
                return ParseResult.error(errMsg, extractErrorStatus(json));
            }
            JSONArray choices = json.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return ParseResult.empty();
            }
            JSONObject choice = choices.optJSONObject(0);
            if (choice == null) {
                return ParseResult.empty();
            }
            Object finishReason = choice.opt("finish_reason");
            boolean finished = finishReason instanceof String
                    && ((String) finishReason).length() > 0
                    && !"null".equals(finishReason);
            JSONObject delta = choice.optJSONObject("delta");
            if (delta == null) {
                return new ParseResult(null, null, finished, null);
            }
            String textDelta = optNullableString(delta, "content");
            String thinkingDelta = optNullableString(delta, "reasoning_content");
            if (thinkingDelta == null) {
                thinkingDelta = optNullableString(delta, "reasoning");
            }
            if (thinkingDelta == null) {
                thinkingDelta = optNullableString(delta, "thinking");
            }
            return new ParseResult(textDelta, thinkingDelta, finished, null);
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
            JSONArray choices = json.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return "";
            }
            JSONObject choice = choices.optJSONObject(0);
            if (choice == null) {
                return "";
            }
            JSONObject message = choice.optJSONObject("message");
            if (message == null) {
                return "";
            }
            String content = optNullableString(message, "content");
            return content != null ? content : "";
        } catch (JSONException e) {
            return "";
        }
    }

    @Override
    public String buildModelsUrl(String baseUrl) {
        return resolveBaseUrl(baseUrl) + "/models";
    }

    @Override
    public List<ModelInfo> parseModelsResponse(String responseBody) {
        List<ModelInfo> models = new ArrayList<ModelInfo>();
        if (responseBody == null || responseBody.trim().length() == 0) {
            return models;
        }
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONArray data = root.optJSONArray("data");
            if (data == null) {
                return models;
            }
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String id = optNullableString(item, "id");
                if (id == null || id.length() == 0) {
                    continue;
                }
                if (providerType == ProviderType.OPENAI && isNonChatOpenAiModel(id)) {
                    continue;
                }
                String displayName = optNullableString(item, "name");
                if (displayName == null || displayName.length() == 0) {
                    displayName = id;
                }
                boolean supportsVision = detectVisionSupport(id, item);
                boolean supportsThinking = detectThinkingSupport(id, item);
                models.add(new ModelInfo(id, displayName, providerType.id,
                        supportsVision, supportsThinking));
            }
        } catch (JSONException ignored) {
        }
        return models;
    }

    private static boolean isNonChatOpenAiModel(String id) {
        String lower = id.toLowerCase(Locale.US);
        return lower.startsWith("text-embedding")
                || lower.startsWith("whisper")
                || lower.startsWith("tts-")
                || lower.startsWith("dall-e")
                || lower.startsWith("omni-moderation")
                || lower.startsWith("text-moderation")
                || lower.contains("realtime")
                || lower.contains("transcribe");
    }

    @Override
    public ModelInfo inferModelInfo(String modelId) {
        String id = modelId != null ? modelId.trim() : "";
        return new ModelInfo(id, id, providerType.id, inferVision(id), inferThinking(id));
    }

    static boolean detectVisionSupport(String id, JSONObject item) {
        // OpenRouter lists input modalities per model; when present it is authoritative.
        JSONObject arch = item != null ? item.optJSONObject("architecture") : null;
        if (arch != null) {
            JSONArray modalities = arch.optJSONArray("input_modalities");
            if (modalities != null) {
                for (int i = 0; i < modalities.length(); i++) {
                    if ("image".equalsIgnoreCase(modalities.optString(i, ""))) {
                        return true;
                    }
                }
                return false;
            }
        }
        return inferVision(id);
    }

    static boolean detectThinkingSupport(String id, JSONObject item) {
        // OpenRouter lists supported request parameters; when present it is authoritative.
        JSONArray params = item != null ? item.optJSONArray("supported_parameters") : null;
        if (params != null) {
            for (int i = 0; i < params.length(); i++) {
                String p = params.optString(i, "");
                if ("reasoning".equalsIgnoreCase(p) || "include_reasoning".equalsIgnoreCase(p)) {
                    return true;
                }
            }
            return false;
        }
        return inferThinking(id);
    }

    /** Model name without an OpenRouter-style "vendor/" prefix, lower-cased. */
    private static String baseName(String id) {
        String lower = id != null ? id.trim().toLowerCase(Locale.US) : "";
        int slash = lower.lastIndexOf('/');
        return slash >= 0 ? lower.substring(slash + 1) : lower;
    }

    /**
     * Name-based guess, used when the models endpoint gives no capability data (plain OpenAI
     * and most compatible servers). Version numbers are compared rather than listed so that
     * newer releases (gpt-6, o5, claude-opus-6, gemini-4 ...) are not missed.
     */
    static boolean inferVision(String id) {
        String name = baseName(id);
        if (name.length() == 0) {
            return false;
        }
        if (name.contains("claude")) {
            return ClaudeAdapter.inferVision(name);
        }
        if (name.startsWith("gemini") || name.startsWith("gemma")) {
            return GeminiAdapter.inferVision(name);
        }
        int gpt = majorVersionAfter(name, "gpt-");
        if (gpt >= 5) {
            return true;
        }
        if (gpt == 4) {
            return name.startsWith("gpt-4o")
                    || name.startsWith("gpt-4.1")
                    || name.startsWith("gpt-4.5")
                    || name.startsWith("gpt-4-turbo")
                    || name.contains("vision");
        }
        int o = oSeriesVersion(name);
        if (o >= 0) {
            // o1-mini, o1-preview and o3-mini are text-only; o1, o3, o4-mini and later take images.
            if (o <= 3 && (name.contains("-mini") || name.contains("-preview"))) {
                return false;
            }
            return true;
        }
        return name.contains("vision")
                || name.contains("-vl")
                || name.contains("llava");
    }

    static boolean inferThinking(String id) {
        String name = baseName(id);
        if (name.length() == 0) {
            return false;
        }
        if (name.contains("claude")) {
            return ClaudeAdapter.inferThinking(name);
        }
        if (name.startsWith("gemini")) {
            return GeminiAdapter.inferThinking(name);
        }
        if (majorVersionAfter(name, "gpt-") >= 5 || oSeriesVersion(name) >= 0) {
            return true;
        }
        return name.startsWith("gpt-oss")
                || name.contains("deepseek-r1")
                || name.contains("reasoner")
                || name.contains("thinking")
                || name.contains("qwq");
    }

    /** Returns N for OpenAI reasoning ids "oN", "oN-mini", "oN-pro" ...; -1 otherwise. */
    private static int oSeriesVersion(String name) {
        if (name.length() < 2 || name.charAt(0) != 'o' || !Character.isDigit(name.charAt(1))) {
            return -1;
        }
        return majorVersionAfter(name, "o");
    }
}
