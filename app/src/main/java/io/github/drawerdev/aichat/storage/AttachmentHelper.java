package io.github.drawerdev.aichat.storage;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.util.Base64OutputStream;

import io.github.drawerdev.aichat.model.Attachment;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

public final class AttachmentHelper {
    public static final int MAX_TEXT_BYTES = 102400; // 100 KB
    private static final String ATTACHMENTS_DIR_NAME = "attachments";
    private static final int BUFFER_SIZE = 8192;
    private static final int JPEG_QUALITY = 85;

    private AttachmentHelper() {}

    public static Attachment importImageFromUri(Context context, Uri uri, int maxEdgePx) throws IOException {
        if (context == null || uri == null) {
            throw new IllegalArgumentException("context and uri must not be null");
        }
        int targetMaxEdge = maxEdgePx > 0 ? maxEdgePx : 1024;
        File tempFile = File.createTempFile("img_tmp_", ".bin", context.getCacheDir());

        Bitmap decoded = null;
        Bitmap transformed = null;
        try {
            copyUriToFile(context.getContentResolver(), uri, tempFile);

            int orientation = readExifOrientation(tempFile.getAbsolutePath());

            BitmapFactory.Options boundsOpts = new BitmapFactory.Options();
            boundsOpts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tempFile.getAbsolutePath(), boundsOpts);
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                throw new IOException("Unable to decode image bounds");
            }

            int inSampleSize = computeInSampleSize(
                    boundsOpts.outWidth, boundsOpts.outHeight, targetMaxEdge);

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = inSampleSize;
            decodeOpts.inPreferredConfig = Bitmap.Config.RGB_565;
            decodeOpts.inDither = true;
            decoded = BitmapFactory.decodeFile(tempFile.getAbsolutePath(), decodeOpts);
            if (decoded == null) {
                throw new IOException("Failed to decode image");
            }

            int w = decoded.getWidth();
            int h = decoded.getHeight();
            int maxDim = Math.max(w, h);
            Matrix matrix = buildExifMatrix(orientation);
            if (maxDim > targetMaxEdge) {
                float scale = (float) targetMaxEdge / (float) maxDim;
                matrix.postScale(scale, scale);
            }

            if (!matrix.isIdentity()) {
                transformed = Bitmap.createBitmap(decoded, 0, 0, w, h, matrix, true);
                if (transformed != decoded) {
                    decoded.recycle();
                    decoded = transformed;
                    transformed = null;
                }
            }

            File attachmentsDir = getAttachmentsDir(context);
            String outName = "img_" + System.currentTimeMillis() + "_"
                    + UUID.randomUUID().toString().substring(0, 8) + ".jpg";
            File outFile = new File(attachmentsDir, outName);

            FileOutputStream fos = null;
            try {
                fos = new FileOutputStream(outFile);
                if (!decoded.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)) {
                    throw new IOException("Failed to compress JPEG attachment");
                }
                fos.flush();
            } finally {
                if (fos != null) {
                    try {
                        fos.close();
                    } catch (IOException ignored) {}
                }
            }

            String displayName = resolveDisplayName(context, uri, outName);
            Attachment attachment = new Attachment(
                    Attachment.TYPE_IMAGE,
                    displayName,
                    "image/jpeg",
                    outFile.getAbsolutePath(),
                    null,
                    outFile.length()
            );
            attachment.truncated = false;
            return attachment;
        } finally {
            if (transformed != null && !transformed.isRecycled()) {
                transformed.recycle();
            }
            if (decoded != null && !decoded.isRecycled()) {
                decoded.recycle();
            }
            if (tempFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
        }
    }

    public static Attachment importTextFromUri(Context context, Uri uri) throws IOException {
        if (context == null || uri == null) {
            throw new IllegalArgumentException("context and uri must not be null");
        }
        ContentResolver resolver = context.getContentResolver();
        InputStream in = null;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        boolean truncated = false;
        try {
            in = resolver.openInputStream(uri);
            if (in == null) {
                throw new IOException("Unable to open input stream for URI: " + uri);
            }
            byte[] buf = new byte[BUFFER_SIZE];
            int remaining = MAX_TEXT_BYTES + 1;
            int read;
            while (remaining > 0 && (read = in.read(buf, 0, Math.min(buf.length, remaining))) != -1) {
                baos.write(buf, 0, read);
                remaining -= read;
            }
            byte[] raw = baos.toByteArray();
            int usableLen = raw.length;
            if (raw.length > MAX_TEXT_BYTES) {
                truncated = true;
                usableLen = trimIncompleteUtf8Tail(raw, MAX_TEXT_BYTES);
            }

            if (isBinaryData(raw, usableLen)) {
                throw new IOException("Binary file cannot be attached as text");
            }

            String text = new String(raw, 0, usableLen, "UTF-8");
            if (text.length() > 0 && text.charAt(0) == '\uFEFF') {
                text = text.substring(1);
            }

            String displayName = resolveDisplayName(context, uri, "attachment.txt");
            String mimeType = resolveMimeType(resolver, uri, "text/plain");
            Attachment attachment = new Attachment(
                    Attachment.TYPE_TEXT,
                    displayName,
                    mimeType,
                    null,
                    text,
                    usableLen
            );
            attachment.truncated = truncated;
            return attachment;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {}
            }
        }
    }

    public static String encodeFileToBase64(String filePath) throws IOException {
        if (filePath == null || filePath.length() == 0) {
            throw new IllegalArgumentException("filePath must not be empty");
        }
        File file = new File(filePath);
        if (!file.exists() || !file.isFile()) {
            throw new IOException("Attachment file not found: " + filePath);
        }

        FileInputStream fis = null;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Base64OutputStream b64Out = null;
        try {
            fis = new FileInputStream(file);
            b64Out = new Base64OutputStream(baos, Base64.NO_WRAP);
            byte[] buf = new byte[BUFFER_SIZE];
            int read;
            while ((read = fis.read(buf)) != -1) {
                b64Out.write(buf, 0, read);
            }
            b64Out.flush();
            b64Out.close();
            b64Out = null;
            return baos.toString("US-ASCII");
        } finally {
            if (b64Out != null) {
                try {
                    b64Out.close();
                } catch (IOException ignored) {}
            }
            if (fis != null) {
                try {
                    fis.close();
                } catch (IOException ignored) {}
            }
        }
    }

    public static boolean deleteAttachmentFile(String filePath) {
        if (filePath == null || filePath.length() == 0) {
            return false;
        }
        File file = new File(filePath);
        return file.exists() && file.delete();
    }

    private static File getAttachmentsDir(Context context) throws IOException {
        File dir = new File(context.getFilesDir(), ATTACHMENTS_DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Failed to create attachments directory");
        }
        return dir;
    }

    private static void copyUriToFile(ContentResolver resolver, Uri uri, File destFile) throws IOException {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = resolver.openInputStream(uri);
            if (in == null) {
                throw new IOException("Unable to open image stream: " + uri);
            }
            out = new FileOutputStream(destFile);
            byte[] buf = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            out.flush();
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {}
            }
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {}
            }
        }
    }

    private static int readExifOrientation(String filePath) {
        try {
            ExifInterface exif = new ExifInterface(filePath);
            return exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Throwable ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static Matrix buildExifMatrix(int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setRotate(180f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(270f);
                break;
            default:
                break;
        }
        return matrix;
    }

    private static int computeInSampleSize(int width, int height, int maxEdgePx) {
        int inSampleSize = 1;
        int maxDim = Math.max(width, height);
        while ((maxDim / (inSampleSize * 2)) >= maxEdgePx) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    private static int trimIncompleteUtf8Tail(byte[] data, int maxLen) {
        if (maxLen <= 0) {
            return 0;
        }
        int last = data[maxLen - 1] & 0xFF;
        if (last < 0x80) {
            return maxLen;
        }
        // Walk backwards up to 4 bytes to find the leading UTF-8 byte of the trailing char.
        int idx = maxLen - 1;
        int minIdx = Math.max(0, maxLen - 4);
        while (idx > minIdx && (data[idx] & 0xC0) == 0x80) {
            idx--;
        }
        int lead = data[idx] & 0xFF;
        int expectedBytes;
        if ((lead & 0xE0) == 0xC0) {
            expectedBytes = 2;
        } else if ((lead & 0xF0) == 0xE0) {
            expectedBytes = 3;
        } else if ((lead & 0xF8) == 0xF0) {
            expectedBytes = 4;
        } else {
            return maxLen;
        }
        if (idx + expectedBytes > maxLen) {
            return idx;
        }
        return maxLen;
    }

    private static boolean isBinaryData(byte[] data, int len) {
        if (len <= 0) {
            return false;
        }
        int controlCount = 0;
        for (int i = 0; i < len; i++) {
            int b = data[i] & 0xFF;
            if (b == 0) {
                return true;
            }
            if (b < 0x20 && b != '\t' && b != '\n' && b != '\r' && b != '\f' && b != '\b') {
                controlCount++;
            }
        }
        return (controlCount * 20) > len; // > 5% non-whitespace ASCII control bytes
    }

    private static String resolveDisplayName(Context context, Uri uri, String fallback) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String name = cursor.getString(idx);
                    if (name != null && name.trim().length() > 0) {
                        return name.trim();
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to path segment fallback
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        String segment = uri.getLastPathSegment();
        if (segment != null && segment.trim().length() > 0) {
            int slash = segment.lastIndexOf('/');
            return slash >= 0 ? segment.substring(slash + 1) : segment;
        }
        return fallback;
    }

    private static String resolveMimeType(ContentResolver resolver, Uri uri, String fallback) {
        try {
            String mime = resolver.getType(uri);
            if (mime != null && mime.trim().length() > 0) {
                return mime.trim();
            }
        } catch (Exception ignored) {}
        return fallback;
    }
}
