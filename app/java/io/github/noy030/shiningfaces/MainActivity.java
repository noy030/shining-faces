package io.github.noy030.shiningfaces;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.webkit.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Shows the page from files inside the app and gives it Bluetooth, speech and background running. */
public class MainActivity extends Activity {
  private static final String HOST = "shining-faces.invalid";
  private final Map<Integer, Runnable[]> asking = new HashMap<>();
  private int asks = 0;
  private WebView web;
  private Glasses glasses;
  private Speech speech;

  /** Never tells the page that it is hidden, so its timers go on with the screen locked. */
  private static class AlwaysOnWebView extends WebView {
    AlwaysOnWebView(Context c) { super(c); }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(View.VISIBLE); }
  }

  @Override protected void onCreate(Bundle saved) {
    super.onCreate(saved);
    glasses = new Glasses(this);
    speech = new Speech(this);
    if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
    web = new AlwaysOnWebView(this);
    web.setBackgroundColor(0xff0d0d12);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setMediaPlaybackRequiresUserGesture(false);
    s.setAllowFileAccess(false);
    s.setAllowContentAccess(false);
    web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
    web.addJavascriptInterface(new Object() {
      @JavascriptInterface public void call(int id, String name, String arg) { runOnUiThread(() -> handle(id, name, arg)); }
    }, "NativeApp");
    web.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        if (!HOST.equals(r.getUrl().getHost())) return null;
        String path = r.getUrl().getPath().equals("/") ? "index.html" : r.getUrl().getPath().substring(1);
        String type = path.endsWith(".html") ? "text/html" : path.endsWith("js") ? "text/javascript" : path.endsWith(".wasm") ? "application/wasm" : "application/octet-stream";
        try { return new WebResourceResponse(type, type.startsWith("text") ? "utf-8" : null, getAssets().open("site/" + path)); }
        catch (IOException e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0])); }
      }
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        if (HOST.equals(r.getUrl().getHost())) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (ActivityNotFoundException e) { /* no browser */ }
        return true;
      }
      @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { recreate(); return true; }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onPermissionRequest(PermissionRequest r) {
        boolean mic = Arrays.equals(r.getResources(), new String[] {PermissionRequest.RESOURCE_AUDIO_CAPTURE}) && HOST.equals(r.getOrigin().getHost());
        if (!mic) { r.deny(); return; }
        need(() -> r.grant(r.getResources()), r::deny, Manifest.permission.RECORD_AUDIO);
      }
      @Override public boolean onConsoleMessage(ConsoleMessage m) { Log.i("Shining", m.message() + " (" + m.lineNumber() + ")"); return true; }
    });
    web.setFitsSystemWindows(true);
    setContentView(web);
    web.loadUrl("https://" + HOST + "/");
  }

  private void handle(int id, String name, String text) {
    try {
      JSONObject arg = new JSONObject(text);
      switch (name) {
        case "scan":
          need(() -> glasses.scan(id, arg.optBoolean("all")), () -> done(id, false, "אין הרשאה למכשירים בקרבת מקום. אשרו אותה בהגדרות האפליקציה"),
            Build.VERSION.SDK_INT >= 31 ? new String[] {Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT} : new String[] {Manifest.permission.ACCESS_FINE_LOCATION});
          break;
        case "connect": glasses.connect(id, arg.getString("address")); break;
        case "write": glasses.write(id, arg.getString("uuid"), Base64.decode(arg.getString("data"), Base64.DEFAULT), arg.getBoolean("answer")); break;
        case "notify": glasses.listen(id, arg.getString("uuid")); break;
        case "disconnect": glasses.drop(); break;
        case "listen":
          need(() -> { stay(); speech.start(arg.optString("lang", "he-IL")); }, () -> speech.over("not-allowed"), Manifest.permission.RECORD_AUDIO);
          break;
        case "hush": speech.stop(); break;
        case "stay":
          if (Build.VERSION.SDK_INT >= 33) need(this::stay, this::stay, Manifest.permission.POST_NOTIFICATIONS); else stay();
          done(id, true, null);
          break;
        case "rest": stopService(new Intent(this, KeepAlive.class)); done(id, true, null); break;
        default: done(id, false, "unknown");
      }
    } catch (JSONException | RuntimeException e) {
      Log.w("Shining", name, e);
      done(id, false, String.valueOf(e.getMessage()));
    }
  }

  private void stay() {
    try { startForegroundService(new Intent(this, KeepAlive.class)); }
    catch (RuntimeException e) { Log.w("Shining", "stay", e); }   // refused when the app is not on screen; it already runs then
  }

  private void need(Runnable yes, Runnable no, String... permissions) {
    boolean all = true;
    for (String p : permissions) all &= checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    if (all) { yes.run(); return; }
    asking.put(++asks, new Runnable[] {yes, no});
    requestPermissions(permissions, asks);
  }
  @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
    Runnable[] next = asking.remove(code);
    if (next == null) return;
    boolean all = results.length > 0;
    for (int r : results) all &= r == PackageManager.PERMISSION_GRANTED;
    next[all ? 0 : 1].run();
  }

  void done(int id, boolean ok, Object value) { if (id != 0) js("ShiningApp.done(" + id + "," + ok + "," + json(value) + ")"); }
  void event(String type, Object value) { js("ShiningApp.event('" + type + "'," + json(value) + ")"); }
  private static String json(Object value) { return value == null ? "null" : value instanceof String ? JSONObject.quote((String) value) : value.toString(); }
  private void js(String code) { if (web != null) web.evaluateJavascript(code, null); }

  @Override public void onBackPressed() { moveTaskToBack(true); }

  @Override protected void onDestroy() {
    speech.stop();
    WebView w = web;
    web = null;
    glasses.drop();
    stopService(new Intent(this, KeepAlive.class));
    w.destroy();
    super.onDestroy();
  }
}
