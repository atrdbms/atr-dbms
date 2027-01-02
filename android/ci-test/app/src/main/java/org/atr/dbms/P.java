package org.atr.dbms;
import android.content.*; import android.database.*; import android.net.Uri; import android.os.*; import java.io.*;
public class P extends ContentProvider {
    static final int SIZE = 30 * 1024 * 1024 + 7;
    static long n = 0;
    synchronized File f() throws IOException {
        File f = new File(getContext().getFilesDir(), "x.zip");
        if (f.length() != SIZE) { byte[] b = new byte[SIZE]; for (int i = 0; i < SIZE; i++) b[i] = (byte) (i ^ (i >> 8) ^ (i >> 16)); try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); } }
        return f;
    }
    public boolean onCreate() { return true; }
    public String getType(Uri u) { return "application/zip"; }
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        String[] all = p != null ? p : new String[]{"_display_name", "_size", "last_modified", "mime_type"};
        MatrixCursor c = new MatrixCursor(all); Object[] r = new Object[all.length];
        for (int i = 0; i < all.length; i++) switch (all[i]) {
            case "_display_name": r[i] = "x.zip"; break;
            case "_size": r[i] = (long) SIZE; break;
            case "mime_type": r[i] = "application/zip"; break;
            case "last_modified": r[i] = u.getPath().contains("changing") ? 1700000000000L + 5000L * (++n) : 1700000000000L; break;
        }
        c.addRow(r); return c;
    }
    public ParcelFileDescriptor openFile(Uri u, String m) throws FileNotFoundException {
        try {
            File f = f(); if (u.getPath().contains("touch")) f.setLastModified(1700000000000L + 5000L * (++n));
            if (!u.getPath().contains("pipe")) return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            ParcelFileDescriptor[] p = ParcelFileDescriptor.createPipe();
            new Thread(() -> { try (InputStream i = new FileInputStream(f); OutputStream o = new ParcelFileDescriptor.AutoCloseOutputStream(p[1])) { byte[] b = new byte[65536]; int k; while ((k = i.read(b)) > 0) o.write(b, 0, k); } catch (IOException ignored) { } }).start();
            return p[0];
        } catch (IOException e) { throw new FileNotFoundException(e.toString()); }
    }
    public Uri insert(Uri u, ContentValues v) { return null; }
    public int delete(Uri u, String s, String[] a) { return 0; }
    public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
