package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.Intent;
import android.provider.MediaStore;

@TargetApi(33)
public final class Api33PhotoPickerWrapper {
    private Api33PhotoPickerWrapper() {}

    public static Intent createPickImageIntent(Context context) {
        Intent pickIntent = new Intent(MediaStore.ACTION_PICK_IMAGES);
        pickIntent.setType("image/*");
        if (context != null && context.getPackageManager() != null
                && pickIntent.resolveActivity(context.getPackageManager()) != null) {
            return pickIntent;
        }

        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
        fallback.addCategory(Intent.CATEGORY_OPENABLE);
        fallback.setType("image/*");
        return fallback;
    }
}
