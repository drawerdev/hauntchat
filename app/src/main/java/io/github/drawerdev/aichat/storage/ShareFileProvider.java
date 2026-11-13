package io.github.drawerdev.aichat.storage;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Locale;

public final class ShareFileProvider extends ContentProvider {
    public static final String AUTHORITY = io.github.drawerdev.aichat.BuildConfig.APPLICATION_ID + ".fileprovider";
    public static final String EXPORTS_DIR_NAME = "exports";

    public static File getExportsDir(Context context) throws IOException {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        File cacheDir = context.getCacheDir();
        if (cacheDir == null) {
            throw new IOException("Cache directory unavailable");
        }
        File exportsDir = new File(cacheDir, EXPORTS_DIR_NAME);
        if (!exportsDir.exists() && !exportsDir.mkdirs()) {
            throw new IOException("Failed to create exports directory: " + exportsDir.getAbsolutePath());
        }
        return exportsDir;
    }

    public static Uri getUriForFile(Context context, File file) throws IOException {
        if (context == null || file == null) {
            throw new IllegalArgumentException("context and file must not be null");
        }
        File exportsDir = getExportsDir(context);
        String exportsRoot = exportsDir.getCanonicalPath();
        String fileCanonical = file.getCanonicalPath();
        String rootPrefix = exportsRoot.endsWith(File.separator)
                ? exportsRoot : (exportsRoot + File.separator);
        if (!fileCanonical.startsWith(rootPrefix)) {
            throw new SecurityException("File is outside exports directory");
        }
        String relativePath = fileCanonical.substring(rootPrefix.length());
        if (relativePath.length() == 0) {
            throw new SecurityException("File cannot be the exports directory itself");
        }

        Uri.Builder builder = new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(EXPORTS_DIR_NAME);
        String[] segments = relativePath.split(File.separatorChar == '\\' ? "\\\\" : "/");
        for (int i = 0; i < segments.length; i++) {
            if (segments[i].length() > 0) {
                builder.appendPath(segments[i]);
            }
        }
        return builder.build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        try {
            File file = resolveExportFile(uri);
            String name = file.getName().toLowerCase(Locale.US);
            if (name.endsWith(".md") || name.endsWith(".markdown")) {
                return "text/markdown";
            }
            if (name.endsWith(".json")) {
                return "application/json";
            }
            if (name.endsWith(".txt")) {
                return "text/plain";
            }
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String ext = name.substring(dot + 1);
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (mime != null && mime.length() > 0) {
                    return mime;
                }
            }
            return "application/octet-stream";
        } catch (SecurityException e) {
            throw e;
        } catch (Exception e) {
            return "application/octet-stream";
        }
    }

    @Override
    public Cursor query(
            Uri uri,
            String[] projection,
            String selection,
            String[] selectionArgs,
            String sortOrder) {
        File file = resolveExportFile(uri);
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

        String[] resultCols = new String[cols.length];
        Object[] values = new Object[cols.length];
        int count = 0;
        for (int i = 0; i < cols.length; i++) {
            String col = cols[i];
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                resultCols[count] = OpenableColumns.DISPLAY_NAME;
                values[count] = file.getName();
                count++;
            } else if (OpenableColumns.SIZE.equals(col)) {
                resultCols[count] = OpenableColumns.SIZE;
                values[count] = file.exists() ? Long.valueOf(file.length()) : Long.valueOf(0L);
                count++;
            }
        }

        String[] finalCols = new String[count];
        Object[] finalValues = new Object[count];
        System.arraycopy(resultCols, 0, finalCols, 0, count);
        System.arraycopy(values, 0, finalValues, 0, count);

        MatrixCursor cursor = new MatrixCursor(finalCols, 1);
        cursor.addRow(finalValues);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("Only read-only mode ('r') is permitted");
        }
        File file = resolveExportFile(uri);
        if (!file.exists() || !file.isFile()) {
            throw new FileNotFoundException("Export file not found: " + uri);
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("ShareFileProvider is read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("ShareFileProvider is read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("ShareFileProvider is read-only");
    }

    private File resolveExportFile(Uri uri) {
        Context context = getContext();
        if (context == null || uri == null) {
            throw new SecurityException("Missing context or URI");
        }
        if (!"content".equals(uri.getScheme()) || !AUTHORITY.equals(uri.getAuthority())) {
            throw new SecurityException("Disallowed URI scheme or authority: " + uri);
        }

        String rawPath = uri.getPath();
        if (rawPath == null || rawPath.length() == 0 || rawPath.indexOf('\0') >= 0) {
            throw new SecurityException("Invalid URI path");
        }

        String expectedPrefix = "/" + EXPORTS_DIR_NAME + "/";
        if (!rawPath.startsWith(expectedPrefix)) {
            throw new SecurityException("Access restricted to /" + EXPORTS_DIR_NAME + "/");
        }
        String relative = rawPath.substring(expectedPrefix.length());
        if (relative.length() == 0 || relative.indexOf("..") >= 0 || relative.indexOf('\\') >= 0) {
            throw new SecurityException("Disallowed relative path: " + relative);
        }

        try {
            File exportsDir = getExportsDir(context);
            String exportsRoot = exportsDir.getCanonicalPath();
            String rootPrefix = exportsRoot.endsWith(File.separator)
                    ? exportsRoot : (exportsRoot + File.separator);

            File target = new File(exportsDir, relative);
            String targetCanonical = target.getCanonicalPath();
            if (!targetCanonical.startsWith(rootPrefix)) {
                throw new SecurityException("Path traversal blocked");
            }
            if (target.isDirectory()) {
                throw new SecurityException("Directories cannot be opened");
            }
            return target;
        } catch (IOException e) {
            throw new SecurityException("Failed to resolve export path", e);
        }
    }
}
