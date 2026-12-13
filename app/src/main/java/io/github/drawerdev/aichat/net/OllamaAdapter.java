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
 * Adapter for Ollama native /api/chat (NDJSON streaming) and /api/tags model listing.
 */
public final class OllamaAdapter extends ProviderAdapter {

    @Override
    public ProviderType getProviderType() {
        return ProviderType.OLLAMA;
    }

    @Override
    public boolean usesNdjson() {
        return true;
    }

    private static String resolveRootUrl(String baseUrl) {
        String base = normalizeBaseUrl(baseUrl, ProviderType.OLLAMA.defaultBaseUrl);
        if (base.endsWith("/v1")) {
            base = base.substring(0, base.length() - 3);
        }
        return base;
    }

    @Override
    public String buildChatUrl(String baseUrl, String modelId, boolean stream) {
        return resolveRootUrl(baseUrl) + "/api/chat";
    }

    @Override
    public Map<String, String> buildHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (apiKey != null && apiKey.trim().length() > 0) {
            headers.put("Authorization", "Bearer " + apiKey.trim());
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

                if (text.length() == 0 && images.isEmpty()) {
                    continue;
                }

                JSONObject msgObj = new JSONObject();
                msgObj.put("role", role);
                msgObj.put("content", text);
                if (!images.isEmpty()) {
                    JSONArray imgArr = new JSONArray();
                    for (int j = 0; j < images.size(); j++) {
                        String b64 = encodeImageBase64(images.get(j));
                        if (b64 != null) {
                            imgArr.put(b64);
                        }
                    }
                    if (imgArr.length() > 0) {
                        msgObj.put("images", imgArr);
                    }
                }
                messages.put(msgObj);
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
        try {
            JSONObject json = new JSONObject(trimmed);
            String errMsg = extractErrorFromJson(json);
            if (errMsg != null) {
                return ParseResult.error(errMsg, extractErrorStatus(json));
            }
            JSONObject message = json.optJSONObject("message");
            String textDelta = optNullableString(message, "content");
            String thinkingDelta = optNullableString(message, "thinking");
            boolean done = json.optBoolean("done", false);
            return new ParseResult(textDelta, thinkingDelta, done, null);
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
            JSONObject message = json.optJSONObject("message");
            String content = optNullableString(message, "content");
            return content != null ? content : "";
        } catch (JSONException e) {
            return "";
        }
    }

    @Override
    public String buildModelsUrl(String baseUrl) {
        return resolveRootUrl(baseUrl) + "/api/tags";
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
                String name = optNullableString(item, "name");
                if (name == null || name.length() == 0) {
                    name = optNullableString(item, "model");
                }
                if (name == null || name.length() == 0) {
                    continue;
                }
                String lower = name.toLowerCase(Locale.US);
                boolean supportsVision = detectVisionSupport(lower, item.optJSONObject("details"));
                boolean supportsThinking = lower.contains("deepseek-r1")
                        || lower.contains("qwen3")
                        || lower.contains("qwq")
                        || lower.contains("thinking")
                        || lower.contains("gpt-oss");
                models.add(new ModelInfo(name, name, ProviderType.OLLAMA.id,
                        supportsVision, supportsThinking));
            }
        } catch (JSONException ignored) {
        }
        return models;
    }

    private static boolean detectVisionSupport(String lowerName, JSONObject details) {
        if (details != null) {
            JSONArray families = details.optJSONArray("families");
            if (families != null) {
                for (int i = 0; i < families.length(); i++) {
                    String f = families.optString(i, "").toLowerCase(Locale.US);
                    if (f.contains("clip") || f.contains("mllama") || f.contains("vision")) {
                        return true;
                    }
                }
            }
        }
        return lowerName.contains("llava")
                || lowerName.contains("vision")
                || lowerName.contains("-vl")
                || lowerName.contains("gemma3")
                || lowerName.contains("minicpm-v")
                || lowerName.contains("moondream")
                || lowerName.contains("bakllava");
    }
}
