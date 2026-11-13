package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.content.Intent;

@TargetApi(19)
public final class Api19SafWrapper {
    private Api19SafWrapper() {}

    public static Intent createCreateDocumentIntent(String fileName, String mimeType) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType((mimeType != null && mimeType.length() > 0) ? mimeType : "*/*");
        if (fileName != null && fileName.length() > 0) {
            intent.putExtra(Intent.EXTRA_TITLE, fileName);
        }
        return intent;
    }

    public static Intent createOpenDocumentIntent(String mimeType) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType((mimeType != null && mimeType.length() > 0) ? mimeType : "*/*");
        return intent;
    }
}
