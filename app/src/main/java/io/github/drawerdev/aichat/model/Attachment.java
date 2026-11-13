package io.github.drawerdev.aichat.model;

public final class Attachment {
    public static final int TYPE_IMAGE = 1;
    public static final int TYPE_TEXT = 2;

    public long id;
    public int type;
    public String displayName;
    public String mimeType;
    public String filePath;
    public String textContent;
    public long sizeBytes;
    public boolean truncated;

    public Attachment() {}

    public Attachment(int type, String displayName, String mimeType, String filePath, String textContent, long sizeBytes) {
        this.type = type;
        this.displayName = displayName;
        this.mimeType = mimeType;
        this.filePath = filePath;
        this.textContent = textContent;
        this.sizeBytes = sizeBytes;
    }
}
