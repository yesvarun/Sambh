package com.sambh.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public class MainActivity extends Activity {
    static final String TAG = "Sambh";
    static final String HOST = "appassets.androidplatform.net";
    static final String START = "https://" + HOST + "/assets/www/index.html";
    static final int REQ_FILES = 41;
    static final String UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private WebView web;
    private FrameLayout root;
    private WebViewAssetLoader assetLoader;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private static final ExecutorService pool = Executors.newFixedThreadPool(4);
    private boolean pageReady = false;
    private final List<String> pendingJs = new ArrayList<>();
    private ValueCallback<Uri[]> fileCallback;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private String shim = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "onCreate");
        shim = readRaw(R.raw.shim);

        File shared = new File(getCacheDir(), "shared");
        shared.mkdirs();
        assetLoader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .addPathHandler("/shared/", new WebViewAssetLoader.InternalStoragePathHandler(this, shared))
                .build();

        web = new WebView(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#FBFAF7"));
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        // Keep the page clear of the status / navigation bars and the keyboard
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    v.setPadding(i.left, i.top, i.right, i.bottom);
                } else {
                    v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                }
                return insets;
            }
        });
        setBarColorNow("#FBFAF7");

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "SambhAndroid");

        boolean atStart = false;
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                Set<String> origins = Collections.singleton("https://" + HOST);
                WebViewCompat.addDocumentStartJavaScript(web, shim, origins);
                atStart = true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "document-start script unavailable", t);
        }
        final boolean lateInject = !atStart;

        try {
            if (Build.VERSION.SDK_INT >= 24) {
                ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
                    @Override
                    public WebResourceResponse shouldInterceptRequest(WebResourceRequest request) {
                        return assetLoader.shouldInterceptRequest(request.getUrl());
                    }
                });
            }
        } catch (Throwable ignored) {
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (HOST.equals(uri.getHost())) return false;
                openExternal(uri.toString());
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageReady = false;
                if (lateInject) view.evaluateJavascript(shim, null);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (lateInject) view.evaluateJavascript(shim, null);
                pageReady = true;
                for (String js : pendingJs) view.evaluateJavascript(js, null);
                pendingJs.clear();
                if (getIntent() != null && getIntent().getBooleanExtra("selftest", false)) runSelfTest();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i("SambhWeb", m.messageLevel() + " " + m.message() + " @" + m.sourceId() + ":" + m.lineNumber());
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                if (params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    startActivityForResult(Intent.createChooser(i, "Choose files"), REQ_FILES);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        try {
            tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    ttsReady = status == TextToSpeech.SUCCESS;
                    if (!ttsReady) return;
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override
                        public void onStart(String id) {
                            js("window.__sambhTts&&__sambhTts(" + JSONObject.quote(id) + ",'start')");
                        }

                        @Override
                        public void onDone(String id) {
                            js("window.__sambhTts&&__sambhTts(" + JSONObject.quote(id) + ",'end')");
                        }

                        @Override
                        public void onError(String id) {
                            js("window.__sambhTts&&__sambhTts(" + JSONObject.quote(id) + ",'error','synthesis-failed')");
                        }

                        @Override
                        public void onStop(String id, boolean interrupted) {
                            js("window.__sambhTts&&__sambhTts(" + JSONObject.quote(id) + ",'error','interrupted')");
                        }
                    });
                    js("window.__sambhVoicesChanged&&__sambhVoicesChanged()");
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "TTS init failed", e);
        }

        web.loadUrl(START);
        handleIntent(getIntent());
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    // ---------- back button: close sheets / reader first, then leave ----------
    @Override
    public void onBackPressed() {
        String url = web.getUrl() == null ? "" : web.getUrl();
        if (url.contains("/kosh/") && web.canGoBack()) {
            web.goBack();
            return;
        }
        web.evaluateJavascript("(function(){try{if(history.state&&history.state.layer>0){history.back();return true}}catch(e){}return false})()",
                new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String v) {
                        if (!"true".equals(v)) moveTaskToBack(true);
                    }
                });
    }

    // ---------- things shared into the app ----------
    private void handleIntent(final Intent intent) {
        if (intent == null) return;
        final String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)
                && !Intent.ACTION_VIEW.equals(action)) return;
        if (intent.getBooleanExtra("sambh_handled", false)) return;
        intent.putExtra("sambh_handled", true);

        final String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        final String subject = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        final ArrayList<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
            uris.add(intent.getData());
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) uris.addAll(list);
        } else {
            Uri u = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        }
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = new JSONObject();
                    o.put("text", text == null ? "" : text);
                    o.put("subject", subject == null ? "" : subject);
                    JSONArray files = new JSONArray();
                    File dir = new File(getCacheDir(), "shared");
                    dir.mkdirs();
                    for (Uri u : uris) {
                        try {
                            String name = displayName(u);
                            String safe = System.currentTimeMillis() + "_" + name.replaceAll("[^A-Za-z0-9._-]", "_");
                            File out = new File(dir, safe);
                            InputStream in = getContentResolver().openInputStream(u);
                            OutputStream os = new FileOutputStream(out);
                            byte[] buf = new byte[65536];
                            int n;
                            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                            in.close();
                            os.close();
                            JSONObject f = new JSONObject();
                            f.put("url", "https://" + HOST + "/shared/" + Uri.encode(safe));
                            f.put("name", name);
                            String type = getContentResolver().getType(u);
                            f.put("type", type == null ? "" : type);
                            files.put(f);
                        } catch (Exception e) {
                            Log.w(TAG, "could not read shared file", e);
                        }
                    }
                    o.put("files", files);
                    final String call = "(function w(n){if(window.sambhShared){sambhShared(" + o.toString()
                            + ")}else if(n<200){setTimeout(function(){w(n+1)},100)}})(0)";
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (pageReady) web.evaluateJavascript(call, null);
                            else pendingJs.add(call);
                        }
                    });
                } catch (Exception e) {
                    Log.w(TAG, "share failed", e);
                }
            }
        });
    }

    private String displayName(Uri u) {
        String name = null;
        try {
            Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                if (c.moveToFirst()) name = c.getString(0);
                c.close();
            }
        } catch (Exception ignored) {
        }
        if (name == null) name = u.getLastPathSegment();
        if (name == null) name = "shared";
        String type = getContentResolver().getType(u);
        if (!name.contains(".") && type != null) {
            if (type.contains("pdf")) name += ".pdf";
            else if (type.contains("epub")) name += ".epub";
            else if (type.contains("html")) name += ".html";
        }
        return name;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILES || fileCallback == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                ClipData cd = data.getClipData();
                result = new Uri[cd.getItemCount()];
                for (int i = 0; i < cd.getItemCount(); i++) result[i] = cd.getItemAt(i).getUri();
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    // ---------- helpers ----------
    private void js(final String code) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (web != null) web.evaluateJavascript(code, null);
            }
        });
    }

    private void callback(String id, boolean ok, String payload) {
        js("window.__sambhCb&&__sambhCb(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(payload == null ? "" : payload) + ")");
    }

    private void openExternal(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }

    private String readRaw(int id) {
        try {
            InputStream in = getResources().openRawResource(id);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private void setBarColorNow(String hex) {
        try {
            int c = Color.parseColor(hex.trim());
            root.setBackgroundColor(c);
            getWindow().setStatusBarColor(c);
            getWindow().setNavigationBarColor(c);
            double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
            boolean lightBg = lum > 0.6;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController wic = getWindow().getInsetsController();
                if (wic != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    wic.setSystemBarsAppearance(lightBg ? mask : 0, mask);
                }
            } else {
                int f = getWindow().getDecorView().getSystemUiVisibility();
                f = lightBg ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                getWindow().getDecorView().setSystemUiVisibility(f);
            }
        } catch (Exception ignored) {
        }
    }

    static String fetchUrl(String url, JSONObject headers) throws Exception {
        String current = url;
        HttpURLConnection con = null;
        int status = 0;
        for (int hop = 0; hop < 8; hop++) {
            con = (HttpURLConnection) new URL(current).openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(20000);
            con.setReadTimeout(30000);
            con.setRequestProperty("User-Agent", UA);
            con.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            con.setRequestProperty("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8,pa;q=0.7");
            con.setRequestProperty("Accept-Encoding", "gzip");
            if (headers != null) {
                Iterator<String> it = headers.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    con.setRequestProperty(k, headers.optString(k));
                }
            }
            status = con.getResponseCode();
            if (status >= 300 && status < 400 && con.getHeaderField("Location") != null) {
                current = new URL(new URL(current), con.getHeaderField("Location")).toString();
                con.disconnect();
                continue;
            }
            break;
        }
        InputStream in = status >= 400 ? con.getErrorStream() : con.getInputStream();
        byte[] bytes = new byte[0];
        if (in != null) {
            if ("gzip".equalsIgnoreCase(con.getContentEncoding())) in = new GZIPInputStream(in);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int n;
            int total = 0;
            while ((n = in.read(b)) > 0 && total < 20 * 1024 * 1024) {
                bo.write(b, 0, n);
                total += n;
            }
            in.close();
            bytes = bo.toByteArray();
        }
        String ct = con.getContentType() == null ? "" : con.getContentType();
        String charset = null;
        Matcher m = Pattern.compile("charset=([\\w-]+)", Pattern.CASE_INSENSITIVE).matcher(ct);
        if (m.find()) charset = m.group(1);
        if (charset == null) {
            String head = new String(bytes, 0, Math.min(bytes.length, 4096), "ISO-8859-1");
            Matcher mm = Pattern.compile("<meta[^>]+charset=[\"']?([\\w-]+)", Pattern.CASE_INSENSITIVE).matcher(head);
            if (mm.find()) charset = mm.group(1);
        }
        String text;
        try {
            text = new String(bytes, Charset.forName(charset == null ? "UTF-8" : charset));
        } catch (Exception e) {
            text = new String(bytes, "UTF-8");
        }
        JSONObject r = new JSONObject();
        r.put("status", status);
        r.put("url", current);
        r.put("contentType", ct);
        r.put("text", text);
        con.disconnect();
        return r.toString();
    }

    // ---------- JavaScript bridge ----------
    class Bridge {
        @JavascriptInterface
        public void fetch(final String id, final String url, final String headersJson) {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!url.startsWith("http://") && !url.startsWith("https://")) throw new Exception("bad url");
                        JSONObject h = null;
                        try {
                            h = new JSONObject(headersJson == null ? "{}" : headersJson);
                        } catch (Exception ignored) {
                        }
                        callback(id, true, fetchUrl(url, h));
                    } catch (Exception e) {
                        callback(id, false, e.getClass().getSimpleName() + ": " + e.getMessage());
                    }
                }
            });
        }

        @JavascriptInterface
        public String ttsVoices() {
            JSONArray a = new JSONArray();
            try {
                if (ttsReady && tts.getVoices() != null) {
                    for (Voice v : tts.getVoices()) {
                        JSONObject o = new JSONObject();
                        o.put("name", v.getName());
                        o.put("lang", v.getLocale().toLanguageTag());
                        o.put("network", v.isNetworkConnectionRequired());
                        a.put(o);
                    }
                }
            } catch (Exception ignored) {
            }
            return a.toString();
        }

        @JavascriptInterface
        public void ttsSpeak(final String id, final String text, final String lang, final double rate, final double pitch, final String voiceName) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (!ttsReady) {
                        js("window.__sambhTts&&__sambhTts(" + JSONObject.quote(id) + ",'error','not-ready')");
                        Toast.makeText(MainActivity.this, "Text-to-speech is not ready on this phone", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        boolean set = false;
                        if (voiceName != null && voiceName.length() > 0 && tts.getVoices() != null) {
                            for (Voice v : tts.getVoices()) {
                                if (v.getName().equals(voiceName)) {
                                    tts.setVoice(v);
                                    set = true;
                                    break;
                                }
                            }
                        }
                        if (!set && lang != null && lang.length() > 0) {
                            Locale loc = Locale.forLanguageTag(lang.replace('_', '-'));
                            int r = tts.setLanguage(loc);
                            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                                tts.setLanguage(new Locale(loc.getLanguage()));
                            }
                        }
                        tts.setSpeechRate((float) Math.max(0.3, Math.min(3.0, rate)));
                        tts.setPitch((float) Math.max(0.5, Math.min(2.0, pitch)));
                        Bundle p = new Bundle();
                        tts.speak(text, TextToSpeech.QUEUE_ADD, p, id);
                    } catch (Exception e) {
                        js("window.__sambhTts&&__sambhTts(" + JSONObject.quote(id) + ",'error','synthesis-failed')");
                    }
                }
            });
        }

        @JavascriptInterface
        public void ttsStop() {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (tts != null) tts.stop();
                    } catch (Exception ignored) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void keepScreenOn(final boolean on) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }

        @JavascriptInterface
        public void share(final String id, final String title, final String text, final String url) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        String body = text == null ? "" : text;
                        if (url != null && url.length() > 0) body = body.length() > 0 ? body + "\n" + url : url;
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("text/plain");
                        if (title != null && title.length() > 0) i.putExtra(Intent.EXTRA_SUBJECT, title);
                        i.putExtra(Intent.EXTRA_TEXT, body);
                        startActivity(Intent.createChooser(i, "Share"));
                        callback(id, true, "");
                    } catch (Exception e) {
                        callback(id, false, "Share failed");
                    }
                }
            });
        }

        @JavascriptInterface
        public void clipWrite(String text) {
            final String t = text;
            ui.post(new Runnable() {
                @Override
                public void run() {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Sambh", t));
                }
            });
        }

        @JavascriptInterface
        public String clipRead() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                    return t == null ? "" : t.toString();
                }
            } catch (Exception ignored) {
            }
            return "";
        }

        @JavascriptInterface
        public void openExternal(String url) {
            MainActivity.this.openExternal(url);
        }

        @JavascriptInterface
        public void setBarColor(final String hex) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    setBarColorNow(hex);
                }
            });
        }

        @JavascriptInterface
        public void saveFile(final String name, final String mime, final String b64) {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    String msg;
                    try {
                        byte[] data = Base64.decode(b64, Base64.DEFAULT);
                        if (Build.VERSION.SDK_INT >= 29) {
                            ContentValues cv = new ContentValues();
                            cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                            cv.put(MediaStore.Downloads.MIME_TYPE, mime);
                            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Sambh");
                            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                            OutputStream os = getContentResolver().openOutputStream(u);
                            os.write(data);
                            os.close();
                            msg = "Saved to Downloads/Sambh/" + name;
                        } else {
                            File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "");
                            dir.mkdirs();
                            File f = new File(dir, name);
                            OutputStream os = new FileOutputStream(f);
                            os.write(data);
                            os.close();
                            msg = "Saved to " + f.getAbsolutePath();
                        }
                    } catch (Exception e) {
                        msg = "Could not save: " + e.getMessage();
                    }
                    final String m = msg;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show();
                        }
                    });
                }
            });
        }
    }

    // ---------- CI self-test (adb: --ez selftest true) ----------
    private boolean selfTestStarted = false;

    private void runSelfTest() {
        if (selfTestStarted) return;
        selfTestStarted = true;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                String t = "(async()=>{const L=(...a)=>console.log('SambhSelfTest: '+a.join(' '));try{"
                        + "L('boot','app='+APP,'docs='+DOCS.length,'tts='+(typeof speechSynthesis),'native='+(typeof window.__nativeFetch));"
                        + "const d=await createLocalDoc({type:'note',title:'Self test',html:'<p>Reading is to the mind what exercise is to the body.</p>'});"
                        + "await openDoc(d.id);await new Promise(r=>setTimeout(r,800));"
                        + "L('reader',$('#body').textContent.includes('exercise')?'ok':'FAIL');"
                        + "try{await loadPdfJs();L('pdfjs',typeof pdfjsLib)}catch(e){L('pdfjs FAIL',e.message)}"
                        + "try{await loadScript(JSZIP);L('jszip',typeof JSZip)}catch(e){L('jszip FAIL',e.message)}"
                        + "try{await loadScript(READABILITY);L('readability',typeof Readability)}catch(e){L('readability FAIL',e.message)}"
                        + "const k=await fetch(koshBase()+'dict/r.json').then(r=>r.ok?r.json():null).catch(()=>null);L('koshdict',k&&k.reading?'ok':'FAIL');"
                        + "const kh=await fetch(koshBase()+'index.html').then(r=>r.ok).catch(()=>false);L('koshpage',kh?'ok':'FAIL');"
                        + "try{const r=await window.__nativeFetch('https://example.com/');L('nativefetch',r.status,(r.text||'').length)}catch(e){L('nativefetch FAIL',e.message)}"
                        + "L('voices',speechSynthesis.getVoices().length);"
                        + "L('DONE')}catch(e){L('ERROR',e.message)}})()";
                web.evaluateJavascript(t, null);
            }
        }, 4000);
    }

    @Override
    protected void onDestroy() {
        Log.i(TAG, "onDestroy");
        try {
            if (tts != null) tts.shutdown();
        } catch (Exception ignored) {
        }
        try {
            if (web != null) {
                root.removeView(web);
                web.destroy();
                web = null;
            }
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}
