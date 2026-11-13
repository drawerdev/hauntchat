package io.github.drawerdev.aichat.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import io.github.drawerdev.aichat.model.Attachment;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.model.ChatThread;
import io.github.drawerdev.aichat.model.SystemPromptPreset;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ChatDatabaseHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "aichat_universal.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_THREADS = "threads";
    private static final String TABLE_MESSAGES = "messages";
    private static final String TABLE_ATTACHMENTS = "attachments";
    private static final String TABLE_SYSTEM_PROMPTS = "system_prompts";

    private static volatile ChatDatabaseHelper instance;

    public static ChatDatabaseHelper getInstance(Context context) {
        if (instance == null) {
            synchronized (ChatDatabaseHelper.class) {
                if (instance == null) {
                    instance = new ChatDatabaseHelper(context);
                }
            }
        }
        return instance;
    }

    public ChatDatabaseHelper(Context context) {
        super(context.getApplicationContext() != null ? context.getApplicationContext() : context,
                DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_THREADS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "title TEXT NOT NULL,"
                + "provider_id TEXT NOT NULL,"
                + "model_id TEXT NOT NULL,"
                + "system_prompt_id INTEGER NOT NULL DEFAULT 0,"
                + "created_at INTEGER NOT NULL,"
                + "updated_at INTEGER NOT NULL"
                + ")");

        db.execSQL("CREATE TABLE " + TABLE_MESSAGES + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "thread_id INTEGER NOT NULL,"
                + "role TEXT NOT NULL,"
                + "content TEXT NOT NULL,"
                + "thinking TEXT,"
                + "model_id TEXT,"
                + "created_at INTEGER NOT NULL,"
                + "is_error INTEGER NOT NULL DEFAULT 0,"
                + "thinking_expanded INTEGER NOT NULL DEFAULT 0"
                + ")");
        db.execSQL("CREATE INDEX idx_messages_thread_id ON " + TABLE_MESSAGES + "(thread_id, id)");

        db.execSQL("CREATE TABLE " + TABLE_ATTACHMENTS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "message_id INTEGER NOT NULL,"
                + "type INTEGER NOT NULL,"
                + "display_name TEXT,"
                + "mime_type TEXT,"
                + "file_path TEXT,"
                + "text_content TEXT,"
                + "size_bytes INTEGER NOT NULL DEFAULT 0,"
                + "truncated INTEGER NOT NULL DEFAULT 0"
                + ")");
        db.execSQL("CREATE INDEX idx_attachments_message_id ON " + TABLE_ATTACHMENTS + "(message_id)");

        db.execSQL("CREATE TABLE " + TABLE_SYSTEM_PROMPTS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "name TEXT NOT NULL,"
                + "content TEXT NOT NULL,"
                + "is_default INTEGER NOT NULL DEFAULT 0"
                + ")");

        seedDefaultSystemPrompts(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Reserved for future schema migrations
    }

    private static void seedDefaultSystemPrompts(SQLiteDatabase db) {
        ContentValues p1 = new ContentValues();
        p1.put("name", "Default Assistant");
        p1.put("content", "You are a helpful, accurate, and concise AI assistant.");
        p1.put("is_default", 1);
        db.insert(TABLE_SYSTEM_PROMPTS, null, p1);

        ContentValues p2 = new ContentValues();
        p2.put("name", "Coding Expert");
        p2.put("content", "You are an expert software engineer. Provide clean, well-structured code, explain trade-offs clearly, and catch edge cases.");
        p2.put("is_default", 0);
        db.insert(TABLE_SYSTEM_PROMPTS, null, p2);
    }

    // --- Thread CRUD ---

    public long insertThread(ChatThread thread) {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        if (thread.createdAt <= 0) {
            thread.createdAt = now;
        }
        if (thread.updatedAt <= 0) {
            thread.updatedAt = thread.createdAt;
        }
        ContentValues cv = new ContentValues();
        cv.put("title", thread.title != null ? thread.title : "New Chat");
        cv.put("provider_id", thread.providerId != null ? thread.providerId : "gemini");
        cv.put("model_id", thread.modelId != null ? thread.modelId : "");
        cv.put("system_prompt_id", thread.systemPromptId);
        cv.put("created_at", thread.createdAt);
        cv.put("updated_at", thread.updatedAt);

        long id = db.insertOrThrow(TABLE_THREADS, null, cv);
        thread.id = id;
        return id;
    }

    public ChatThread getThread(long threadId) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT t.id, t.title, t.provider_id, t.model_id, t.system_prompt_id,"
                            + " t.created_at, t.updated_at,"
                            + " (SELECT COUNT(*) FROM " + TABLE_MESSAGES + " m WHERE m.thread_id = t.id) AS msg_count"
                            + " FROM " + TABLE_THREADS + " t WHERE t.id = ?",
                    new String[]{String.valueOf(threadId)});
            if (c.moveToFirst()) {
                return readThreadCursor(c);
            }
            return null;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    public List<ChatThread> getAllThreads() {
        SQLiteDatabase db = getReadableDatabase();
        List<ChatThread> list = new ArrayList<ChatThread>();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT t.id, t.title, t.provider_id, t.model_id, t.system_prompt_id,"
                            + " t.created_at, t.updated_at,"
                            + " (SELECT COUNT(*) FROM " + TABLE_MESSAGES + " m WHERE m.thread_id = t.id) AS msg_count"
                            + " FROM " + TABLE_THREADS + " t"
                            + " ORDER BY t.updated_at DESC, t.id DESC",
                    null);
            while (c.moveToNext()) {
                list.add(readThreadCursor(c));
            }
            return list;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    public int updateThread(ChatThread thread) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("title", thread.title != null ? thread.title : "New Chat");
        cv.put("provider_id", thread.providerId != null ? thread.providerId : "gemini");
        cv.put("model_id", thread.modelId != null ? thread.modelId : "");
        cv.put("system_prompt_id", thread.systemPromptId);
        cv.put("updated_at", thread.updatedAt > 0 ? thread.updatedAt : System.currentTimeMillis());
        return db.update(TABLE_THREADS, cv, "id = ?", new String[]{String.valueOf(thread.id)});
    }

    public void updateThreadTitle(long threadId, String title) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("title", title != null ? title : "New Chat");
        cv.put("updated_at", System.currentTimeMillis());
        db.update(TABLE_THREADS, cv, "id = ?", new String[]{String.valueOf(threadId)});
    }

    public void updateThreadModel(long threadId, String providerId, String modelId) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("provider_id", providerId != null ? providerId : "gemini");
        cv.put("model_id", modelId != null ? modelId : io.github.drawerdev.aichat.net.GeminiAdapter.DEFAULT_MODEL_ID);
        cv.put("updated_at", System.currentTimeMillis());
        db.update(TABLE_THREADS, cv, "id = ?", new String[]{String.valueOf(threadId)});
    }

    public void updateThreadSystemPrompt(long threadId, long systemPromptId) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("system_prompt_id", systemPromptId);
        cv.put("updated_at", System.currentTimeMillis());
        db.update(TABLE_THREADS, cv, "id = ?", new String[]{String.valueOf(threadId)});
    }

    public void deleteThread(long threadId) {
        SQLiteDatabase db = getWritableDatabase();
        List<String> filePaths = collectThreadAttachmentPaths(db, threadId);

        db.beginTransaction();
        try {
            db.execSQL("DELETE FROM " + TABLE_ATTACHMENTS
                            + " WHERE message_id IN (SELECT id FROM " + TABLE_MESSAGES + " WHERE thread_id = ?)",
                    new Object[]{Long.valueOf(threadId)});
            db.delete(TABLE_MESSAGES, "thread_id = ?", new String[]{String.valueOf(threadId)});
            db.delete(TABLE_THREADS, "id = ?", new String[]{String.valueOf(threadId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        for (int i = 0; i < filePaths.size(); i++) {
            AttachmentHelper.deleteAttachmentFile(filePaths.get(i));
        }
    }

    public List<ChatThread> searchThreads(String query) {
        if (query == null || query.trim().length() == 0) {
            return getAllThreads();
        }
        String trimmed = query.trim();
        String likeArg = "%" + escapeLike(trimmed) + "%";
        SQLiteDatabase db = getReadableDatabase();
        List<ChatThread> results = new ArrayList<ChatThread>();

        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT DISTINCT t.id, t.title, t.provider_id, t.model_id, t.system_prompt_id,"
                            + " t.created_at, t.updated_at,"
                            + " (SELECT COUNT(*) FROM " + TABLE_MESSAGES + " mc WHERE mc.thread_id = t.id) AS msg_count,"
                            + " (SELECT m2.content FROM " + TABLE_MESSAGES + " m2"
                            + "  WHERE m2.thread_id = t.id AND m2.content LIKE ? ESCAPE '\\'"
                            + "  ORDER BY m2.id DESC LIMIT 1) AS matched_content"
                            + " FROM " + TABLE_THREADS + " t"
                            + " LEFT JOIN " + TABLE_MESSAGES + " m ON m.thread_id = t.id"
                            + " WHERE t.title LIKE ? ESCAPE '\\' OR m.content LIKE ? ESCAPE '\\'"
                            + " ORDER BY t.updated_at DESC, t.id DESC",
                    new String[]{likeArg, likeArg, likeArg});
            while (c.moveToNext()) {
                ChatThread thread = readThreadCursor(c);
                String matchedContent = c.getString(8);
                if (matchedContent != null && matchedContent.length() > 0) {
                    thread.matchSnippet = buildSnippet(matchedContent, trimmed);
                } else {
                    thread.matchSnippet = thread.title;
                }
                results.add(thread);
            }
            return results;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    // --- Message CRUD & Pagination ---

    public long insertMessage(ChatMessage message) {
        SQLiteDatabase db = getWritableDatabase();
        if (message.createdAt <= 0) {
            message.createdAt = System.currentTimeMillis();
        }

        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("thread_id", message.threadId);
            cv.put("role", message.role != null ? message.role : ChatMessage.ROLE_USER);
            cv.put("content", message.content != null ? message.content : "");
            cv.put("thinking", message.thinking);
            cv.put("model_id", message.modelId);
            cv.put("created_at", message.createdAt);
            cv.put("is_error", message.isError ? 1 : 0);
            cv.put("thinking_expanded", message.thinkingExpanded ? 1 : 0);

            long msgId = db.insertOrThrow(TABLE_MESSAGES, null, cv);
            message.id = msgId;

            for (int i = 0; i < message.attachments.size(); i++) {
                Attachment att = message.attachments.get(i);
                ContentValues acv = new ContentValues();
                acv.put("message_id", msgId);
                acv.put("type", att.type);
                acv.put("display_name", att.displayName);
                acv.put("mime_type", att.mimeType);
                acv.put("file_path", att.filePath);
                acv.put("text_content", att.textContent);
                acv.put("size_bytes", att.sizeBytes);
                acv.put("truncated", att.truncated ? 1 : 0);
                att.id = db.insertOrThrow(TABLE_ATTACHMENTS, null, acv);
            }

            ContentValues tcv = new ContentValues();
            tcv.put("updated_at", Math.max(message.createdAt, System.currentTimeMillis()));
            db.update(TABLE_THREADS, tcv, "id = ?", new String[]{String.valueOf(message.threadId)});

            db.setTransactionSuccessful();
            return msgId;
        } finally {
            db.endTransaction();
        }
    }

    public int updateMessage(ChatMessage message) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("content", message.content != null ? message.content : "");
        cv.put("thinking", message.thinking);
        cv.put("model_id", message.modelId);
        cv.put("is_error", message.isError ? 1 : 0);
        cv.put("thinking_expanded", message.thinkingExpanded ? 1 : 0);
        return db.update(TABLE_MESSAGES, cv, "id = ?", new String[]{String.valueOf(message.id)});
    }

    public void updateMessageThinkingExpanded(long messageId, boolean expanded) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("thinking_expanded", expanded ? 1 : 0);
        db.update(TABLE_MESSAGES, cv, "id = ?", new String[]{String.valueOf(messageId)});
    }

    public void deleteMessage(long messageId) {
        SQLiteDatabase db = getWritableDatabase();
        List<String> filePaths = collectMessageAttachmentPaths(db, messageId);

        db.beginTransaction();
        try {
            db.delete(TABLE_ATTACHMENTS, "message_id = ?", new String[]{String.valueOf(messageId)});
            db.delete(TABLE_MESSAGES, "id = ?", new String[]{String.valueOf(messageId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        for (int i = 0; i < filePaths.size(); i++) {
            AttachmentHelper.deleteAttachmentFile(filePaths.get(i));
        }
    }

    public int getMessageCount(long threadId) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT COUNT(*) FROM " + TABLE_MESSAGES + " WHERE thread_id = ?",
                    new String[]{String.valueOf(threadId)});
            if (c.moveToFirst()) {
                return c.getInt(0);
            }
            return 0;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    public List<ChatMessage> getLatestMessages(long threadId, int limit) {
        return getMessagesPage(threadId, limit, 0);
    }

    public List<ChatMessage> getMessagesPage(long threadId, int limit, int offset) {
        if (limit <= 0) {
            return new ArrayList<ChatMessage>();
        }
        int safeOffset = Math.max(0, offset);
        SQLiteDatabase db = getReadableDatabase();
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT id, thread_id, role, content, thinking, model_id, created_at, is_error, thinking_expanded"
                            + " FROM " + TABLE_MESSAGES
                            + " WHERE thread_id = ?"
                            + " ORDER BY id DESC LIMIT ? OFFSET ?",
                    new String[]{String.valueOf(threadId), String.valueOf(limit), String.valueOf(safeOffset)});
            while (c.moveToNext()) {
                messages.add(readMessageCursor(c));
            }
        } finally {
            if (c != null) {
                c.close();
            }
        }
        Collections.reverse(messages);
        loadAttachmentsForMessages(db, messages);
        return messages;
    }

    public List<ChatMessage> getAllMessages(long threadId) {
        SQLiteDatabase db = getReadableDatabase();
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT id, thread_id, role, content, thinking, model_id, created_at, is_error, thinking_expanded"
                            + " FROM " + TABLE_MESSAGES
                            + " WHERE thread_id = ?"
                            + " ORDER BY id ASC",
                    new String[]{String.valueOf(threadId)});
            while (c.moveToNext()) {
                messages.add(readMessageCursor(c));
            }
        } finally {
            if (c != null) {
                c.close();
            }
        }
        loadAttachmentsForMessages(db, messages);
        return messages;
    }

    // --- System Prompt Presets CRUD ---

    public List<SystemPromptPreset> getAllSystemPrompts() {
        SQLiteDatabase db = getReadableDatabase();
        List<SystemPromptPreset> list = new ArrayList<SystemPromptPreset>();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT id, name, content, is_default FROM " + TABLE_SYSTEM_PROMPTS
                            + " ORDER BY is_default DESC, id ASC",
                    null);
            while (c.moveToNext()) {
                list.add(readSystemPromptCursor(c));
            }
            return list;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    public SystemPromptPreset getSystemPrompt(long id) {
        if (id <= 0) {
            return null;
        }
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT id, name, content, is_default FROM " + TABLE_SYSTEM_PROMPTS + " WHERE id = ?",
                    new String[]{String.valueOf(id)});
            if (c.moveToFirst()) {
                return readSystemPromptCursor(c);
            }
            return null;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    public SystemPromptPreset getDefaultSystemPrompt() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT id, name, content, is_default FROM " + TABLE_SYSTEM_PROMPTS
                            + " ORDER BY is_default DESC, id ASC LIMIT 1",
                    null);
            if (c.moveToFirst()) {
                return readSystemPromptCursor(c);
            }
            return null;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    public long insertSystemPrompt(SystemPromptPreset preset) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (preset.isDefault) {
                ContentValues reset = new ContentValues();
                reset.put("is_default", 0);
                db.update(TABLE_SYSTEM_PROMPTS, reset, null, null);
            }
            ContentValues cv = new ContentValues();
            cv.put("name", preset.name != null ? preset.name : "Custom Prompt");
            cv.put("content", preset.content != null ? preset.content : "");
            cv.put("is_default", preset.isDefault ? 1 : 0);
            long id = db.insertOrThrow(TABLE_SYSTEM_PROMPTS, null, cv);
            preset.id = id;
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    public int updateSystemPrompt(SystemPromptPreset preset) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (preset.isDefault) {
                ContentValues reset = new ContentValues();
                reset.put("is_default", 0);
                db.update(TABLE_SYSTEM_PROMPTS, reset, null, null);
            }
            ContentValues cv = new ContentValues();
            cv.put("name", preset.name != null ? preset.name : "Custom Prompt");
            cv.put("content", preset.content != null ? preset.content : "");
            cv.put("is_default", preset.isDefault ? 1 : 0);
            int rows = db.update(TABLE_SYSTEM_PROMPTS, cv, "id = ?",
                    new String[]{String.valueOf(preset.id)});
            db.setTransactionSuccessful();
            return rows;
        } finally {
            db.endTransaction();
        }
    }

    public void deleteSystemPrompt(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete(TABLE_SYSTEM_PROMPTS, "id = ?", new String[]{String.valueOf(id)});
    }

    // --- Internal helpers ---

    private static ChatThread readThreadCursor(Cursor c) {
        ChatThread t = new ChatThread();
        t.id = c.getLong(0);
        t.title = c.getString(1);
        t.providerId = c.getString(2);
        t.modelId = c.getString(3);
        t.systemPromptId = c.getLong(4);
        t.createdAt = c.getLong(5);
        t.updatedAt = c.getLong(6);
        t.messageCount = c.getInt(7);
        return t;
    }

    private static ChatMessage readMessageCursor(Cursor c) {
        ChatMessage m = new ChatMessage();
        m.id = c.getLong(0);
        m.threadId = c.getLong(1);
        m.role = c.getString(2);
        m.content = c.getString(3);
        m.thinking = c.getString(4);
        m.modelId = c.getString(5);
        m.createdAt = c.getLong(6);
        m.isError = c.getInt(7) != 0;
        m.thinkingExpanded = c.getInt(8) != 0;
        return m;
    }

    private static SystemPromptPreset readSystemPromptCursor(Cursor c) {
        SystemPromptPreset p = new SystemPromptPreset();
        p.id = c.getLong(0);
        p.name = c.getString(1);
        p.content = c.getString(2);
        p.isDefault = c.getInt(3) != 0;
        return p;
    }

    private static void loadAttachmentsForMessages(SQLiteDatabase db, List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        final int chunkSize = 500;
        for (int offset = 0; offset < messages.size(); offset += chunkSize) {
            int end = Math.min(messages.size(), offset + chunkSize);
            loadAttachmentsChunk(db, messages.subList(offset, end));
        }
    }

    private static void loadAttachmentsChunk(SQLiteDatabase db, List<ChatMessage> chunk) {
        Map<Long, ChatMessage> byId = new HashMap<Long, ChatMessage>();
        StringBuilder placeholders = new StringBuilder();
        String[] args = new String[chunk.size()];
        for (int i = 0; i < chunk.size(); i++) {
            ChatMessage msg = chunk.get(i);
            byId.put(Long.valueOf(msg.id), msg);
            if (i > 0) {
                placeholders.append(',');
            }
            placeholders.append('?');
            args[i] = String.valueOf(msg.id);
        }

        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT id, message_id, type, display_name, mime_type, file_path, text_content, size_bytes, truncated"
                            + " FROM " + TABLE_ATTACHMENTS
                            + " WHERE message_id IN (" + placeholders.toString() + ")"
                            + " ORDER BY id ASC",
                    args);
            while (c.moveToNext()) {
                long msgId = c.getLong(1);
                ChatMessage parent = byId.get(Long.valueOf(msgId));
                if (parent != null) {
                    Attachment att = new Attachment();
                    att.id = c.getLong(0);
                    att.type = c.getInt(2);
                    att.displayName = c.getString(3);
                    att.mimeType = c.getString(4);
                    att.filePath = c.getString(5);
                    att.textContent = c.getString(6);
                    att.sizeBytes = c.getLong(7);
                    att.truncated = c.getInt(8) != 0;
                    parent.attachments.add(att);
                }
            }
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private static List<String> collectThreadAttachmentPaths(SQLiteDatabase db, long threadId) {
        List<String> paths = new ArrayList<String>();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT a.file_path FROM " + TABLE_ATTACHMENTS + " a"
                            + " INNER JOIN " + TABLE_MESSAGES + " m ON m.id = a.message_id"
                            + " WHERE m.thread_id = ? AND a.file_path IS NOT NULL",
                    new String[]{String.valueOf(threadId)});
            while (c.moveToNext()) {
                String path = c.getString(0);
                if (path != null && path.length() > 0) {
                    paths.add(path);
                }
            }
            return paths;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private static List<String> collectMessageAttachmentPaths(SQLiteDatabase db, long messageId) {
        List<String> paths = new ArrayList<String>();
        Cursor c = null;
        try {
            c = db.rawQuery(
                    "SELECT file_path FROM " + TABLE_ATTACHMENTS
                            + " WHERE message_id = ? AND file_path IS NOT NULL",
                    new String[]{String.valueOf(messageId)});
            while (c.moveToNext()) {
                String path = c.getString(0);
                if (path != null && path.length() > 0) {
                    paths.add(path);
                }
            }
            return paths;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private static String escapeLike(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch == '\\' || ch == '%' || ch == '_') {
                sb.append('\\');
            }
            sb.append(ch);
        }
        return sb.toString();
    }

    private static String buildSnippet(String content, String query) {
        String normalized = content.replace('\n', ' ').replace('\r', ' ');
        String lowerContent = normalized.toLowerCase(Locale.US);
        String lowerQuery = query.toLowerCase(Locale.US);
        int idx = lowerContent.indexOf(lowerQuery);
        if (idx < 0) {
            return normalized.length() > 80 ? normalized.substring(0, 80) + "..." : normalized;
        }
        int start = Math.max(0, idx - 24);
        int end = Math.min(normalized.length(), idx + query.length() + 56);
        StringBuilder sb = new StringBuilder();
        if (start > 0) {
            sb.append("...");
        }
        sb.append(normalized, start, end);
        if (end < normalized.length()) {
            sb.append("...");
        }
        return sb.toString();
    }
}
