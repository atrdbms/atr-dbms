package org.atr.dbms;
import android.app.Activity; import android.net.Uri; import android.os.*; import android.util.Log; import android.webkit.*; import java.io.*;
public class T extends Activity {
    PickedZip z; String mode; boolean app;
    public class B {
        @JavascriptInterface public String pickedInfo() { return z.info(); }
        @JavascriptInterface public String pickedRead(double s, int n) { return z.read((long) s, n); }
        @JavascriptInterface public void pickedClose() { z.close(); }
    }
    protected void onCreate(Bundle b) {
        super.onCreate(b); z = new PickedZip(this);
        mode = getIntent().getStringExtra("mode"); app = getIntent().getBooleanExtra("app", false);
        WebView w = new WebView(this); setContentView(w);
        WebSettings s = w.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setAllowContentAccess(true);
        if (app) w.addJavascriptInterface(new B(), "ATRApp");
        Log.i("ZIPT", "webview " + WebView.getCurrentWebViewPackage().versionName);
        w.setWebChromeClient(new WebChromeClient() {
            public boolean onConsoleMessage(ConsoleMessage m) { if (m.message().startsWith("ZIPT") || m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) Log.i("ZIPT", mode + " app=" + app + " " + m.message()); return true; }
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                Log.i("ZIPT", "chooser"); Uri u = Uri.parse("content://org.atr.ziptest.p/" + mode + "/x.zip"); z.set(u); cb.onReceiveValue(new Uri[]{u}); return true; }
        });
        w.setWebViewClient(new WebViewClient() { public void onPageFinished(WebView v, String u) { v.evaluateJavascript(asset("t.js"), null); } });
        w.loadDataWithBaseURL("https://atrdbms.github.io/atr-dbms/", asset("index.html"), "text/html", "utf-8", null);
    }
    String asset(String n) { try (InputStream i = getAssets().open(n)) { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[65536]; int k; while ((k = i.read(b)) > 0) o.write(b, 0, k); return o.toString("UTF-8"); } catch (IOException e) { throw new RuntimeException(e); } }
}
