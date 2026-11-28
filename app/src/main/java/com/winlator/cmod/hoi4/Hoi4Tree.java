package com.winlator.cmod.hoi4;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Recursively copies a folder picked through the Storage Access Framework.
 *
 * <p>The game folder is usually the user's own unpacked 1.20.1 tree, so it is
 * copied file by file instead of being archived first.</p>
 */
public final class Hoi4Tree {
    private static final int BUFFER = 64 * 1024;
    private static final int MAX_DEPTH = 32;

    private Hoi4Tree() {
    }

    public static long copy(Context context, Uri treeUri, File destination,
                            Hoi4Progress progress) throws IOException {
        if (!destination.isDirectory() && !destination.mkdirs()) {
            throw new IOException("Cannot create " + destination);
        }
        String rootId = DocumentsContract.getTreeDocumentId(treeUri);
        long[] written = {0};
        copyDirectory(context, treeUri, rootId, destination, progress, written, 0);
        return written[0];
    }

    private static void copyDirectory(Context context, Uri treeUri, String documentId,
                                      File destination, Hoi4Progress progress,
                                      long[] written, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("Folder is too deep");

        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId);
        String[] columns = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        };

        try (Cursor cursor = context.getContentResolver().query(childrenUri, columns, null, null, null)) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                String childId = cursor.getString(0);
                String displayName = cursor.getString(1);
                String mimeType = cursor.getString(2);
                String safeName = safeName(displayName);
                if (safeName == null) continue;

                File out = new File(destination, safeName);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mimeType)) {
                    if (!out.isDirectory() && !out.mkdirs()) {
                        throw new IOException("Cannot create " + out);
                    }
                    copyDirectory(context, treeUri, childId, out, progress, written, depth + 1);
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                        throw new IOException("Cannot create " + parent);
                    }
                    Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId);
                    copyFile(context, fileUri, out, progress, written);
                }
            }
        } catch (SecurityException e) {
            throw new IOException("Storage permission was revoked", e);
        }
    }

    private static void copyFile(Context context, Uri uri, File out,
                                 Hoi4Progress progress, long[] written) throws IOException {
        InputStream raw = context.getContentResolver().openInputStream(uri);
        if (raw == null) throw new IOException("Cannot open " + uri);
        long size = 0;
        try (InputStream in = new BufferedInputStream(raw, BUFFER);
             OutputStream os = new BufferedOutputStream(new FileOutputStream(out), BUFFER)) {
            byte[] buffer = new byte[BUFFER];
            int read;
            while ((read = in.read(buffer)) > 0) {
                os.write(buffer, 0, read);
                size += read;
                written[0] += read;
            }
        }
        if (progress != null) {
            progress.onProgress(written[0], 0, out.getName());
        }
    }

    private static String safeName(String displayName) {
        if (displayName == null) return null;
        String name = displayName.replace('/', '_').replace('\\', '_').trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) return null;
        return name;
    }
}
