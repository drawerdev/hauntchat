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
 * Adapter for Google Gemini Generative Language API.
 * Uses x-goog-api-key header (never ?key= query param) and :streamGenerateContent?alt=sse.
 */
public final class GeminiAdapter extends ProviderAdapter {
    /**
     * Fallback model when none is chosen. gemini-2.5-flash is deprecated (shutdown 2026-12-01
     * per ai.google.dev/gemini-api/docs/deprecations, checked 2026-11-14); gemini-3.8-flash is
     * the newest Flash listed as current with no shutdown date.
     */
    public static final String DEFAULT_MODEL_ID = "gemini-3.8-flash";

    @Override
    public ProviderType getProviderType() {
        return ProviderType.GEMINI;
    }

    private static String resolveApiRoot(String baseUrl) {
        String base = normalizeBaseUrl(baseUrl, ProviderType.GEMINI.defaultBaseUrl);
        if (base.endsWith("/v1beta") || base.endsWith("/v1")) {
            return base;
        }
        return base + "/v1beta";
    }

    private static String normalizeModelId(String modelId) {
        String id = modelId != null ? modelId.trim() : DEFAULT_MODEL_ID;
        if (id.startsWith("models/")) {
            id = id.substring("models/".length());
        }
        return id.length() > 0 ? id : DEFAULT_MODEL_ID;
    }

    @Override
    public String buildChatUrl(String baseUrl, String modelId, boolean stream) {
        String root = resolveApiRoot(baseUrl);
        String id = normalizeModelId(modelId);
        if (stream) {
            return root + "/models/" + id + ":streamGenerateContent?alt=sse";
        }
        return root + "/models/" + id + ":generateContent";
    }

    @Override
    public Map<String, String> buildHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (apiKey != null && apiKey.trim().length() > 0) {
            headers.put("x-goog-api-key", apiKey.trim());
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
        JSONArray contents = new JSONArray();
        for (int i = 0; i < normalized.size(); i++) {
            ChatMessage msg = normalized.get(i);
            String geminiRole = ChatMessage.ROLE_ASSISTANT.equals(msg.role) ? "model" : "user";
            JSONArray parts = new JSONArray();

            String text = msg.content != null ? msg.content : "";
            if (text.length() > 0) {
                JSONObject textPart = new JSONObject();
                textPart.put("text", text);
                parts.put(textPart);
            }

            if ("user".equals(geminiRole)) {
                List<Attachment> images = getImageAttachments(msg);
                for (int j = 0; j < images.size(); j++) {
                    Attachment img = images.get(j);
                    String b64 = encodeImageBase64(img);
                    if (b64 != null) {
                        JSONObject inlineData = new JSONObject();
                        inlineData.put("mimeType", resolveImageMimeType(img));
                        inlineData.put("data", b64);
                        JSONObject imgPart = new JSONObject();
                        imgPart.put("inlineData", inlineData);
                        parts.put(imgPart);
                    }
                }
            }

            if (parts.length() == 0) {
                continue;
            }

            JSONObject contentObj = new JSONObject();
            contentObj.put("role", geminiRole);
            contentObj.put("parts", parts);
            contents.put(contentObj);
        }

        if (sysSb.length() > 0) {
            JSONObject sysPart = new JSONObject();
            sysPart.put("text", sysSb.toString());
            JSONArray sysParts = new JSONArray();
            sysParts.put(sysPart);
            JSONObject sysInstruction = new JSONObject();
            sysInstruction.put("parts", sysParts);
            root.put("systemInstruction", sysInstruction);
        }

        root.put("contents", contents);
        return root.toString();
    }

    @Override
    public ParseResult parseStreamEvent(String event, String data) {
        if (data == null) {
            return ParseResult.empty();
        }
        String trimmed = data.trim();
        if (trimmed.length() == 0 || "[DONE]".equals(trimmed)) {
            return "[DONE]".equals(trimmed) ? ParseResult.done() : ParseResult.empty();
        }
        try {
            JSONObject json = new JSONObject(trimmed);
            String errMsg = extractErrorFromJson(json);
            if (errMsg != null) {
                return ParseResult.error(errMsg, extractErrorStatus(json));
            }

            JSONArray candidates = json.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                // A blocked prompt gets no candidate at all; the block reason is the end.
                JSONObject feedback = json.optJSONObject("promptFeedback");
                String blockReason = optNullableString(feedback, "blockReason");
                boolean blocked = blockReason != null && blockReason.length() > 0;
                return new ParseResult(null, null, blocked, null);
            }
            JSONObject candidate = candidates.optJSONObject(0);
            if (candidate == null) {
                return ParseResult.empty();
            }
            String finishReason = optNullableString(candidate, "finishReason");
            boolean finished = finishReason != null && finishReason.length() > 0
                    && !"FINISH_REASON_UNSPECIFIED".equals(finishReason);

            StringBuilder textSb = new StringBuilder();
            StringBuilder thinkingSb = new StringBuilder();

            JSONObject content = candidate.optJSONObject("content");
            if (content != null) {
                JSONArray parts = content.optJSONArray("parts");
                if (parts != null) {
                    for (int i = 0; i < parts.length(); i++) {
                        JSONObject part = parts.optJSONObject(i);
                        if (part == null) {
                            continue;
                        }
                        String partText = optNullableString(part, "text");
                        if (partText != null && partText.length() > 0) {
                            if (part.optBoolean("thought", false)) {
                                thinkingSb.append(partText);
                            } else {
                                textSb.append(partText);
                            }
                        }
                    }
                }
            }

            String textOut = textSb.length() > 0 ? textSb.toString() : null;
            String thinkingOut = thinkingSb.length() > 0 ? thinkingSb.toString() : null;
            return new ParseResult(textOut, thinkingOut, finished, null);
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
            JSONArray candidates = json.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                return "";
            }
            JSONObject candidate = candidates.optJSONObject(0);
            if (candidate == null) {
                return "";
            }
            JSONObject content = candidate.optJSONObject("content");
            if (content == null) {
                return "";
            }
            JSONArray parts = content.optJSONArray("parts");
            if (parts == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.optJSONObject(i);
                if (part != null && !part.optBoolean("thought", false)) {
                    String text = optNullableString(part, "text");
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
        return resolveApiRoot(baseUrl) + "/models?pageSize=100";
    }

    @Override
    public List<ModelInfo> parseModelsResponse(String responseBody) {
        List<ModelInfo> models = new ArrayList<ModelInfo>();
        if (responseBody == null || responseBody.trim().length() == 0) {
            return models;
        }
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONArray arr = root.optJSONArray("models");
            if (arr == null) {
                return models;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                if (!supportsGenerateContent(item.optJSONArray("supportedGenerationMethods"))) {
                    continue;
                }
                String name = optNullableString(item, "name");
                if (name == null || name.length() == 0) {
                    continue;
                }
                String id = name.startsWith("models/") ? name.substring("models/".length()) : name;
                String displayName = optNullableString(item, "displayName");
                if (displayName == null || displayName.length() == 0) {
                    displayName = id;
                }
                boolean supportsVision = inferVision(id);
                // The models endpoint reports thinking support directly; names are the fallback.
                boolean supportsThinking = item.has("thinking")
                        ? item.optBoolean("thinking", false)
                        : inferThinking(id);
                models.add(new ModelInfo(id, displayName, ProviderType.GEMINI.id,
                        supportsVision, supportsThinking));
            }
        } catch (JSONException ignored) {
        }
        return models;
    }

    @Override
    public ModelInfo inferModelInfo(String modelId) {
        String id = modelId != null ? modelId.trim() : "";
        return new ModelInfo(id, id, ProviderType.GEMINI.id, inferVision(id), inferThinking(id));
    }

    /**
     * Every Gemini chat model since 1.5 takes images, so new versions are assumed to as well.
     * Only the retired text-only 1.0 line and embedding models are excluded.
     */
    static boolean inferVision(String modelId) {
        if (modelId == null) {
            return false;
        }
        String lower = modelId.trim().toLowerCase(Locale.US);
        if (lower.startsWith("models/")) {
            lower = lower.substring("models/".length());
        }
        if (lower.contains("embedding") || lower.startsWith("aqa")) {
            return false;
        }
        if (lower.startsWith("gemini")) {
            return !lower.startsWith("gemini-1.0") && !lower.equals("gemini-pro");
        }
        if (lower.startsWith("gemma")) {
            int major = majorVersionAfter(lower, "gemma-");
            return major >= 3 && !lower.contains("-1b");
        }
        return lower.contains("vision");
    }

    /** Thinking arrived with Gemini 2.5; any later or unversioned Gemini name is assumed to have it. */
    static boolean inferThinking(String modelId) {
        if (modelId == null) {
            return false;
        }
        String lower = modelId.trim().toLowerCase(Locale.US);
        if (lower.startsWith("models/")) {
            lower = lower.substring("models/".length());
        }
        if (lower.contains("thinking")) {
            return true;
        }
        if (!lower.startsWith("gemini") || lower.contains("embedding")) {
            return false;
        }
        int major = majorVersionAfter(lower, "gemini-");
        if (major < 0) {
            return true;
        }
        if (major >= 3) {
            return true;
        }
        return major == 2 && lower.startsWith("gemini-2.5");
    }

    private static boolean supportsGenerateContent(JSONArray methods) {
        if (methods == null) {
            return true;
        }
        for (int i = 0; i < methods.length(); i++) {
            String m = methods.optString(i, "");
            if ("generateContent".equals(m)) {
                return true;
            }
        }
        return false;
    }
}
