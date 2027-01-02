package org.atr.dbms;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import org.json.JSONObject;

/**
 * Reads the file the person picked last in a file chooser, part by part, for "Upload patrol backup".
 * Android's web view refuses some picked files ("file changed") when the phone's file app gives another
 * modified time each time it is asked. Read here, with the same permission, the file opens normally.
 */
final class PickedZip {
    private static final int MAX_PART = 8 * 1024 * 1024;
    private final Context ctx;
    private Uri uri;
    private InputStream in;
    private long pos;

    PickedZip(Context c) { ctx = c.getApplicationContext(); }

    /** The file chosen now; null forgets the last one. */
    synchronized void set(Uri u) { close(); uri = u; }

    /** {"name":…, "size":…} (size -1 when not known), or {"error":…}. */
    synchronized String info() {
        JSONObject o = new JSONObject();
        try {
            if (uri == null) return o.put("error", "no file").toString();
            String name = "";
            long size = -1;
            try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    if (!c.isNull(0)) name = c.getString(0);
                    if (!c.isNull(1)) size = c.getLong(1);
                }
            }
            return o.put("name", name).put("size", size).toString();
        } catch (Exception e) {
            return "{\"error\":" + JSONObject.quote(String.valueOf(e)) + "}";
        }
    }

    /** Base64 of exactly len bytes from start, or "!" and the reason. */
    synchronized String read(long start, int len) {
        if (uri == null) return "!no file";
        if (start < 0 || len <= 0 || len > MAX_PART) return "!wrong part";
        try {
            if (in == null || start < pos) {
                close();
                in = ctx.getContentResolver().openInputStream(uri);
                if (in == null) return "!the file app gave nothing";
            }
            byte[] b = new byte[len];
            while (pos < start) {   // only after a part was read another way
                int n = in.read(b, 0, (int) Math.min(len, start - pos));
                if (n < 0) throw new EOFException("ends at " + pos);
                pos += n;
            }
            int got = 0;
            while (got < len) {
                int n = in.read(b, got, len - got);
                if (n < 0) throw new EOFException("ends at " + pos);
                got += n;
                pos += n;
            }
            return Base64.encodeToString(b, Base64.NO_WRAP);
        } catch (Exception | OutOfMemoryError e) {
            close();
            return "!" + e;
        }
    }

    synchronized void close() {
        if (in != null) try { in.close(); } catch (IOException ignored) { }
        in = null;
        pos = 0;
    }
}
