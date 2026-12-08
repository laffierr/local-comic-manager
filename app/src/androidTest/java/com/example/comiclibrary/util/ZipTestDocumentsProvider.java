package com.example.comiclibrary.util;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Test APK providers run outside the instrumented process, without target Kotlin classes. */
public class ZipTestDocumentsProvider extends ContentProvider {
    private static final String AUTHORITY = "com.example.comiclibrary.test.zipfiles";
    private final Set<String> loadingDirectories = ConcurrentHashMap.newKeySet();
    private File root() {
        File root = new File(getContext().getCacheDir(), "zip-fixtures");
        if (!root.exists() && !root.mkdirs()) throw new IllegalStateException("Cannot create fixtures");
        return root;
    }
    private File file(String id) {
        if (id.equals("root")) return root();
        if (!id.startsWith("root/") || id.contains("..")) throw new IllegalArgumentException("Invalid fixture ID");
        return new File(root(), id.substring(5));
    }
    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        String id = DocumentsContract.getDocumentId(uri);
        List<String> ids = new ArrayList<>();
        if ("children".equals(uri.getLastPathSegment())) {
            File[] children = file(id).listFiles();
            if (children != null) for (File child : children) ids.add(id + "/" + child.getName());
        } else ids.add(id);
        String[] columns = projection != null ? projection : new String[] {
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
        };
        MatrixCursor cursor = new MatrixCursor(columns);
        if ("children".equals(uri.getLastPathSegment()) && loadingDirectories.contains(id)) {
            Bundle status = new Bundle();
            status.putBoolean(DocumentsContract.EXTRA_LOADING, true);
            cursor.setExtras(status);
        }
        for (String documentId : ids) {
            File source = file(documentId);
            Object[] values = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                switch (columns[i]) {
                    case Document.COLUMN_DOCUMENT_ID: values[i] = documentId; break;
                    case Document.COLUMN_DISPLAY_NAME: values[i] = source.getName(); break;
                    case Document.COLUMN_MIME_TYPE: values[i] = source.isDirectory() ? Document.MIME_TYPE_DIR : source.getName().endsWith(".zip") ? "application/zip" : "image/png"; break;
                    case Document.COLUMN_SIZE: values[i] = source.length(); break;
                    case Document.COLUMN_LAST_MODIFIED: values[i] = source.lastModified(); break;
                    case Document.COLUMN_FLAGS: values[i] = Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_DIR_SUPPORTS_CREATE; break;
                }
            }
            if (source.exists()) cursor.addRow(values);
        }
        return cursor;
    }
    @Override public String getType(Uri uri) { return file(DocumentsContract.getDocumentId(uri)).isDirectory() ? Document.MIME_TYPE_DIR : "application/zip"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { return erase(file(DocumentsContract.getDocumentId(uri))) ? 1 : 0; }
    private boolean erase(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) if (!erase(child)) return false;
        return file.delete();
    }
    @Override public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        if ("reset".equals(method)) {
            erase(root());
            root();
            loadingDirectories.clear();
            return result;
        }
        if ("loading".equals(method)) {
            loadingDirectories.add(arg);
            return result;
        }
        if ("seed".equals(method)) {
            if (arg == null || arg.contains("/") || arg.contains("\\") || arg.equals("..")) throw new IllegalArgumentException();
            String parent = extras == null ? "root" : extras.getString("parent", "root");
            File target = new File(file(parent), arg);
            byte[] bytes = extras == null ? null : extras.getByteArray("bytes");
            try {
                if (bytes == null) { if (!target.exists() && !target.mkdirs()) throw new IOException(); }
                else try (FileOutputStream output = new FileOutputStream(target)) { output.write(bytes); }
            } catch (IOException error) { throw new IllegalStateException(error); }
            result.putString("id", parent + "/" + arg);
            return result;
        }
        Uri uri = extras.getParcelable("uri");
        String id = DocumentsContract.getDocumentId(uri);
        if ("android:renameDocument".equals(method)) {
            String name = extras.getString(Document.COLUMN_DISPLAY_NAME);
            if (name == null || name.contains("/") || name.contains("\\") || name.equals("..")) throw new IllegalArgumentException();
            File source = file(id);
            File target = new File(source.getParentFile(), name);
            if (target.exists() || !source.renameTo(target)) throw new IllegalStateException("Cannot rename fixture");
            String newId = id.substring(0, id.lastIndexOf('/') + 1) + name;
            result.putParcelable("uri", DocumentsContract.isTreeUri(uri)
                ? DocumentsContract.buildDocumentUriUsingTree(uri, newId)
                : DocumentsContract.buildDocumentUri(AUTHORITY, newId));
            return result;
        }
        if ("android:createDocument".equals(method)) {
            String name = extras.getString(Document.COLUMN_DISPLAY_NAME);
            File target = new File(file(id), name);
            try {
                boolean created = Document.MIME_TYPE_DIR.equals(extras.getString(Document.COLUMN_MIME_TYPE)) ? target.mkdirs() : target.createNewFile();
                if (!created) throw new IOException("Already exists");
            } catch (IOException error) { throw new IllegalStateException(error); }
            result.putParcelable("uri", DocumentsContract.isTreeUri(uri)
                ? DocumentsContract.buildDocumentUriUsingTree(uri, id + "/" + name)
                : DocumentsContract.buildDocumentUri(AUTHORITY, id + "/" + name));
            return result;
        }
        if ("android:deleteDocument".equals(method)) {
            if (!erase(file(id))) throw new IllegalStateException("Cannot delete fixture");
            return result;
        }
        throw new UnsupportedOperationException(method);
    }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        File source = file(DocumentsContract.getDocumentId(uri));
        if (mode.equals("r") && source.getName().startsWith("pipe")) {
            try {
                ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                new Thread(() -> {
                    try (FileInputStream input = new FileInputStream(source);
                         ParcelFileDescriptor.AutoCloseOutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                        byte[] buffer = new byte[8192];
                        int count;
                        while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
                    } catch (IOException error) { android.util.Log.w("ZipTestProvider", "Pipe reader closed", error); }
                }).start();
                return pipe[0];
            } catch (IOException error) { throw new java.io.FileNotFoundException(error.getMessage()); }
        }
        return ParcelFileDescriptor.open(source, ParcelFileDescriptor.parseMode(mode));
    }
}
