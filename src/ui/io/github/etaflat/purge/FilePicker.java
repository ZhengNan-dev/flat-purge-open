package io.github.etaflat.purge;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 系统文件选择器（SAF）：支持文本导入与技能压缩包导入。
 * 在宿主 Dialog 与独立 MainActivity 下共用，宿主内通过 PlainHook 转发 onActivityResult。
 */
public final class FilePicker {

    public static final int REQ_IMPORT = 0xE7B1;
    public static final int REQ_EXPORT = 0xE7B2;
    private static volatile Callback PENDING;

    public interface Callback {
        void onPicked(Uri uri, String displayName);
        void onCancel();
    }

    private FilePicker() {}

    public static void open(Context ctx, String mime, Callback cb) {
        PENDING = cb;
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime == null || mime.length() == 0 ? "*/*" : mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            if (ctx instanceof Activity) {
                ((Activity) ctx).startActivityForResult(i, REQ_IMPORT);
            } else {
                notifyCancel();
            }
        } catch (Throwable t) {
            notifyCancel();
        }
    }

    public static void create(Context ctx, String mime, String suggestedName, Callback cb) {
        PENDING = cb;
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime == null || mime.length() == 0 ? "*/*" : mime);
            if (suggestedName != null && suggestedName.trim().length() > 0) {
                i.putExtra(Intent.EXTRA_TITLE, suggestedName.trim());
            }
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

            if (ctx instanceof Activity) {
                ((Activity) ctx).startActivityForResult(i, REQ_EXPORT);
            } else {
                notifyCancel();
            }
        } catch (Throwable t) {
            notifyCancel();
        }
    }

    public static boolean handleResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_IMPORT && requestCode != REQ_EXPORT) return false;
        Callback cb = PENDING;
        PENDING = null;
        if (cb == null) return true;
        try {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
                cb.onCancel();
                return true;
            }
            Uri uri = data.getData();
            cb.onPicked(uri, displayName(uri));
        } catch (Throwable t) {
            cb.onCancel();
        }
        return true;
    }

    public static String resolveDisplayName(Context ctx, Uri uri) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String s = c.getString(idx);
                    if (s != null && s.trim().length() > 0) return s.trim();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        return displayName(uri);
    }

    public static String readText(Context ctx, Uri uri) {
        InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 2097152) return null;
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    public static boolean copyToFile(Context ctx, Uri uri, File dest, int maxBytes) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return false;
            out = new FileOutputStream(dest);
            byte[] buf = new byte[16384];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) return false;
                out.write(buf, 0, n);
            }
            out.flush();
            return total > 0;
        } catch (Throwable t) {
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    public static boolean writeBytes(Context ctx, Uri uri, byte[] data) {
        if (ctx == null || uri == null || data == null) return false;
        OutputStream out = null;
        try {
            try {
                out = ctx.getContentResolver().openOutputStream(uri, "wt");
            } catch (Throwable ignored) {
                out = null;
            }
            if (out == null) {
                out = ctx.getContentResolver().openOutputStream(uri);
            }
            if (out == null) return false;
            out.write(data);
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    public static boolean writeText(Context ctx, Uri uri, String text) {
        if (text == null) return false;
        try {
            return writeBytes(ctx, uri, text.getBytes("UTF-8"));
        } catch (Throwable t) {
            return false;
        }
    }

    private static String displayName(Uri uri) {
        try {
            String p = uri.getLastPathSegment();
            if (p == null) return "selected_file";
            int slash = p.lastIndexOf('/');
            return slash >= 0 ? p.substring(slash + 1) : p;
        } catch (Throwable t) {
            return "selected_file";
        }
    }

    private static void notifyCancel() {
        final Callback cb = PENDING;
        PENDING = null;
        if (cb == null) return;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() { cb.onCancel(); }
        });
    }
}
