package io.github.drawerdev.aichat.storage;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import io.github.drawerdev.aichat.model.Attachment;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.model.ChatThread;
import io.github.drawerdev.aichat.model.SystemPromptPreset;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ExportImportManager {
    private static final int EXPORT_FORMAT_VERSION = 1;
    private static final int BUFFER_SIZE = 8192;
    private static final int MAX_IMPORT_BYTES = 16 * 1024 * 1024;

    /**
     * Identifier written to the "format" field of JSON exports.
     * Imports do not check this field today. If a check is ever added, it must also accept
     * {@link #LEGACY_EXPORT_FORMAT_IDS}, which files written by earlier builds carry.
     */
    public static final String EXPORT_FORMAT_ID = "hauntchat-export";
    /** Older "format" values that an import check (if one is added) must keep accepting. */
    public static final String[] LEGACY_EXPORT_FORMAT_IDS = {"ai-chat-universal-export"};

    private ExportImportManager() {}

    public static String buildMarkdownExport(ChatThread thread, List<ChatMessage> messages) {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

        String title = (thread != null && thread.title != null && thread.title.length() > 0)
                ? thread.title : "HauntChat Export";
        sb.append("# ").append(title).append("\n\n");

        if (thread != null) {
            sb.append("- Provider: `")
                    .append(thread.providerId != null ? thread.providerId : "")
                    .append("`\n");
            sb.append("- Model: `")
                    .append(thread.modelId != null ? thread.modelId : "")
                    .append("`\n");
            if (thread.createdAt > 0) {
                sb.append("- Created: ").append(fmt.format(new Date(thread.createdAt))).append("\n");
            }
            sb.append("\n---\n\n");
        }

        if (messages != null) {
            for (int i = 0; i < messages.size(); i++) {
                ChatMessage msg = messages.get(i);
                String roleLabel;
                if (ChatMessage.ROLE_USER.equals(msg.role)) {
                    roleLabel = "User";
                } else if (ChatMessage.ROLE_SYSTEM.equals(msg.role)) {
                    roleLabel = "System";
                } else {
                    roleLabel = "Assistant";
                }

                sb.append("### ").append(roleLabel);
                if (msg.modelId != null && msg.modelId.length() > 0
                        && ChatMessage.ROLE_ASSISTANT.equals(msg.role)) {
                    sb.append(" (").append(msg.modelId).append(")");
                }
                sb.append("\n");

                if (msg.createdAt > 0) {
                    sb.append("_").append(fmt.format(new Date(msg.createdAt))).append("_\n\n");
                } else {
                    sb.append("\n");
                }

                if (msg.thinking != null && msg.thinking.trim().length() > 0) {
                    sb.append("<details>\n<summary>Thinking</summary>\n\n");
                    sb.append(msg.thinking.trim()).append("\n\n</details>\n\n");
                }

                if (msg.content != null && msg.content.length() > 0) {
                    sb.append(msg.content).append("\n\n");
                }

                if (!msg.attachments.isEmpty()) {
                    for (int j = 0; j < msg.attachments.size(); j++) {
                        Attachment att = msg.attachments.get(j);
                        String attName = att.displayName != null ? att.displayName : "attachment";
                        String attMime = att.mimeType != null ? att.mimeType : "";
                        sb.append("> Attachment: `").append(attName).append("`");
                        if (attMime.length() > 0) {
                            sb.append(" (").append(attMime).append(")");
                        }
                        sb.append("\n");
                        if (att.type == Attachment.TYPE_TEXT && att.textContent != null) {
                            sb.append("\n```\n").append(att.textContent).append("\n```\n");
                        }
                    }
                    sb.append("\n");
                }
            }
        }
        return sb.toString();
    }

    /**
     * Builds a portable JSON export containing only threads, messages, text attachments,
     * and system prompt presets. API keys, proxy tokens, and passcodes are strictly excluded.
     */
    /** Top-level object of a JSON export ("format", "version", "exportedAt"), before any content. */
    public static JSONObject newExportRoot() throws JSONException {
        JSONObject root = new JSONObject();
        root.put("format", EXPORT_FORMAT_ID);
        root.put("version", EXPORT_FORMAT_VERSION);
        root.put("exportedAt", System.currentTimeMillis());
        return root;
    }

    public static String buildJsonExport(List<ChatThread> threads, ChatDatabaseHelper dbHelper)
            throws JSONException {
        if (dbHelper == null) {
            throw new IllegalArgumentException("dbHelper must not be null");
        }
        JSONObject root = newExportRoot();

        JSONArray promptsArr = new JSONArray();
        List<SystemPromptPreset> presets = dbHelper.getAllSystemPrompts();
        for (int i = 0; i < presets.size(); i++) {
            SystemPromptPreset p = presets.get(i);
            JSONObject po = new JSONObject();
            po.put("id", p.id);
            po.put("name", p.name != null ? p.name : "");
            po.put("content", p.content != null ? p.content : "");
            po.put("isDefault", p.isDefault);
            promptsArr.put(po);
        }
        root.put("systemPrompts", promptsArr);

        JSONArray threadsArr = new JSONArray();
        if (threads != null) {
            for (int i = 0; i < threads.size(); i++) {
                ChatThread t = threads.get(i);
                JSONObject to = new JSONObject();
                to.put("id", t.id);
                to.put("title", t.title != null ? t.title : "New Chat");
                to.put("providerId", t.providerId != null ? t.providerId : "gemini");
                to.put("modelId", t.modelId != null ? t.modelId : io.github.drawerdev.aichat.net.GeminiAdapter.DEFAULT_MODEL_ID);
                to.put("systemPromptId", t.systemPromptId);
                to.put("createdAt", t.createdAt);
                to.put("updatedAt", t.updatedAt);

                JSONArray msgsArr = new JSONArray();
                List<ChatMessage> messages = dbHelper.getAllMessages(t.id);
                for (int j = 0; j < messages.size(); j++) {
                    ChatMessage m = messages.get(j);
                    JSONObject mo = new JSONObject();
                    mo.put("role", m.role != null ? m.role : ChatMessage.ROLE_USER);
                    mo.put("content", m.content != null ? m.content : "");
                    if (m.thinking != null) {
                        mo.put("thinking", m.thinking);
                    }
                    if (m.modelId != null) {
                        mo.put("modelId", m.modelId);
                    }
                    mo.put("createdAt", m.createdAt);
                    mo.put("isError", m.isError);
                    mo.put("thinkingExpanded", m.thinkingExpanded);

                    if (!m.attachments.isEmpty()) {
                        JSONArray attArr = new JSONArray();
                        for (int k = 0; k < m.attachments.size(); k++) {
                            Attachment a = m.attachments.get(k);
                            JSONObject ao = new JSONObject();
                            ao.put("type", a.type);
                            ao.put("displayName", a.displayName != null ? a.displayName : "");
                            ao.put("mimeType", a.mimeType != null ? a.mimeType : "");
                            if (a.type == Attachment.TYPE_TEXT && a.textContent != null) {
                                ao.put("textContent", a.textContent);
                            }
                            ao.put("sizeBytes", a.sizeBytes);
                            ao.put("truncated", a.truncated);
                            attArr.put(ao);
                        }
                        mo.put("attachments", attArr);
                    }
                    msgsArr.put(mo);
                }
                to.put("messages", msgsArr);
                threadsArr.put(to);
            }
        }
        root.put("threads", threadsArr);
        return root.toString(2);
    }

    public static int importJson(String jsonString, ChatDatabaseHelper dbHelper) throws JSONException {
        if (jsonString == null || jsonString.trim().length() == 0) {
            throw new JSONException("Empty JSON input");
        }
        if (dbHelper == null) {
            throw new IllegalArgumentException("dbHelper must not be null");
        }

        JSONObject root = new JSONObject(jsonString);
        Map<Long, Long> promptIdMap = new HashMap<Long, Long>();

        JSONArray promptsArr = root.optJSONArray("systemPrompts");
        if (promptsArr != null) {
            List<SystemPromptPreset> existingPrompts = dbHelper.getAllSystemPrompts();
            for (int i = 0; i < promptsArr.length(); i++) {
                JSONObject po = promptsArr.optJSONObject(i);
                if (po == null) {
                    continue;
                }
                long oldId = po.optLong("id", 0L);
                String name = po.optString("name", "Imported Prompt");
                String content = po.optString("content", "");

                long matchedId = 0L;
                for (int j = 0; j < existingPrompts.size(); j++) {
                    SystemPromptPreset ex = existingPrompts.get(j);
                    if (name.equals(ex.name) && content.equals(ex.content)) {
                        matchedId = ex.id;
                        break;
                    }
                }
                if (matchedId > 0L) {
                    if (oldId > 0L) {
                        promptIdMap.put(Long.valueOf(oldId), Long.valueOf(matchedId));
                    }
                } else {
                    SystemPromptPreset newPreset = new SystemPromptPreset(
                            0L, name, content, existingPrompts.isEmpty() && po.optBoolean("isDefault", false));
                    long insertedId = dbHelper.insertSystemPrompt(newPreset);
                    existingPrompts.add(newPreset);
                    if (oldId > 0L) {
                        promptIdMap.put(Long.valueOf(oldId), Long.valueOf(insertedId));
                    }
                }
            }
        }

        JSONArray threadsArr = root.optJSONArray("threads");
        if (threadsArr == null) {
            throw new JSONException("Missing 'threads' array");
        }

        int importedThreads = 0;
        for (int i = 0; i < threadsArr.length(); i++) {
            JSONObject to = threadsArr.optJSONObject(i);
            if (to == null) {
                continue;
            }
            long oldPromptId = to.optLong("systemPromptId", 0L);
            Long mappedPromptId = promptIdMap.get(Long.valueOf(oldPromptId));
            long promptId = mappedPromptId != null ? mappedPromptId.longValue() : 0L;

            long now = System.currentTimeMillis();
            ChatThread thread = new ChatThread(
                    0L,
                    to.optString("title", "Imported Chat"),
                    to.optString("providerId", "gemini"),
                    to.optString("modelId", io.github.drawerdev.aichat.net.GeminiAdapter.DEFAULT_MODEL_ID),
                    promptId,
                    to.optLong("createdAt", now),
                    to.optLong("updatedAt", now)
            );
            long newThreadId = dbHelper.insertThread(thread);

            JSONArray msgsArr = to.optJSONArray("messages");
            if (msgsArr != null) {
                for (int j = 0; j < msgsArr.length(); j++) {
                    JSONObject mo = msgsArr.optJSONObject(j);
                    if (mo == null) {
                        continue;
                    }
                    ChatMessage msg = new ChatMessage(
                            newThreadId,
                            mo.optString("role", ChatMessage.ROLE_USER),
                            mo.optString("content", ""),
                            mo.has("modelId") && !mo.isNull("modelId") ? mo.optString("modelId", null) : null,
                            mo.optLong("createdAt", now)
                    );
                    if (mo.has("thinking") && !mo.isNull("thinking")) {
                        msg.thinking = mo.optString("thinking", null);
                    }
                    msg.isError = mo.optBoolean("isError", false);
                    msg.thinkingExpanded = mo.optBoolean("thinkingExpanded", false);

                    JSONArray attArr = mo.optJSONArray("attachments");
                    if (attArr != null) {
                        for (int k = 0; k < attArr.length(); k++) {
                            JSONObject ao = attArr.optJSONObject(k);
                            if (ao == null) {
                                continue;
                            }
                            int type = ao.optInt("type", Attachment.TYPE_TEXT);
                            String textContent = (type == Attachment.TYPE_TEXT && ao.has("textContent") && !ao.isNull("textContent"))
                                    ? ao.optString("textContent", null) : null;
                            Attachment att = new Attachment(
                                    type,
                                    ao.optString("displayName", "attachment"),
                                    ao.optString("mimeType", ""),
                                    null,
                                    textContent,
                                    ao.optLong("sizeBytes", 0L)
                            );
                            att.truncated = ao.optBoolean("truncated", false);
                            msg.attachments.add(att);
                        }
                    }
                    dbHelper.insertMessage(msg);
                }
            }
            // Restore original thread updatedAt after inserting messages
            if (to.has("updatedAt")) {
                thread.updatedAt = to.optLong("updatedAt", now);
                dbHelper.updateThread(thread);
            }
            importedThreads++;
        }
        return importedThreads;
    }

    public static void writeToUri(Context context, Uri uri, String content) throws IOException {
        if (context == null || uri == null) {
            throw new IllegalArgumentException("context and uri must not be null");
        }
        String data = content != null ? content : "";
        OutputStream out = null;
        try {
            out = context.getContentResolver().openOutputStream(uri);
            if (out == null) {
                throw new IOException("Unable to open output stream for URI: " + uri);
            }
            out.write(data.getBytes("UTF-8"));
            out.flush();
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {}
            }
        }
    }

    public static String readFromUri(Context context, Uri uri) throws IOException {
        if (context == null || uri == null) {
            throw new IllegalArgumentException("context and uri must not be null");
        }
        InputStream in = null;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            in = context.getContentResolver().openInputStream(uri);
            if (in == null) {
                throw new IOException("Unable to open input stream for URI: " + uri);
            }
            byte[] buf = new byte[BUFFER_SIZE];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > MAX_IMPORT_BYTES) {
                    throw new IOException("Import file exceeds maximum allowed size (16 MB)");
                }
                baos.write(buf, 0, read);
            }
            return new String(baos.toByteArray(), "UTF-8");
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {}
            }
        }
    }

    public static File writeToLegacyExternal(Context context, String fileName, String content)
            throws IOException {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        String safeName = sanitizeFileName(fileName);
        String data = content != null ? content : "";

        File targetDir = null;
        if (Build.VERSION.SDK_INT <= 18
                && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
            File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (pub != null && (pub.exists() || pub.mkdirs()) && pub.canWrite()) {
                targetDir = pub;
            }
        }
        if (targetDir == null) {
            File appExt = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (appExt != null && (appExt.exists() || appExt.mkdirs())) {
                targetDir = appExt;
            }
        }
        if (targetDir == null) {
            targetDir = ShareFileProvider.getExportsDir(context);
        }

        File outFile = new File(targetDir, safeName);
        writeUtf8ToFile(outFile, data);
        return outFile;
    }

    public static Intent createShareIntent(
            Context context, String fileName, String content, String mimeType) throws IOException {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        String safeName = sanitizeFileName(fileName);
        String data = content != null ? content : "";
        File exportsDir = ShareFileProvider.getExportsDir(context);
        File exportFile = new File(exportsDir, safeName);
        writeUtf8ToFile(exportFile, data);

        Uri shareUri = ShareFileProvider.getUriForFile(context, exportFile);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType((mimeType != null && mimeType.length() > 0) ? mimeType : "text/plain");
        intent.putExtra(Intent.EXTRA_STREAM, shareUri);
        intent.putExtra(Intent.EXTRA_SUBJECT, safeName);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent;
    }

    private static void writeUtf8ToFile(File file, String content) throws IOException {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(file);
            fos.write(content.getBytes("UTF-8"));
            fos.flush();
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException ignored) {}
            }
        }
    }

    private static String sanitizeFileName(String fileName) {
        if (fileName == null || fileName.trim().length() == 0) {
            return "chat_export.txt";
        }
        String name = fileName.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replace("..", "_").replace("\0", "");
        if (name.length() == 0 || ".".equals(name)) {
            return "chat_export.txt";
        }
        return name;
    }
}
