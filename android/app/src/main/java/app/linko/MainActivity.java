package app.linko;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.content.ContentValues;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.view.WindowManager;
import java.util.Collections;
import java.util.Locale;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import java.io.OutputStream;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String HOME = "https://" + HOST + "/assets/index.html";
    private WebView wv;
    private FrameLayout root;
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private PermissionRequest pending;
    private boolean pendMic, pendCam;
    private ValueCallback<Uri[]> fileCb;

    @Override
    protected void onCreate(Bundle b) {
        self = this;
        super.onCreate(b);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#EEF2F6"));
        wv = new WebView(this);
        root.addView(wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        wv.addJavascriptInterface(new Bridge(), "LinkoNative");
        publishShortcut();
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                try {
                    // Mise a jour web telechargee (mode developpeur) : meme adresse, donc les donnees restent.
                    if (HOST.equals(r.getUrl().getHost()) && "/assets/index.html".equals(r.getUrl().getPath())) {
                        java.io.File f = new java.io.File(getFilesDir(), "web_override.html");
                        if (f.exists() && getSharedPreferences("dev", 0).getInt("vc", -1) == appVc())
                            return new WebResourceResponse("text/html", "utf-8", new java.io.FileInputStream(f));
                    }
                } catch (Exception ignored) { }
                return loader.shouldInterceptRequest(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                // Lien « tel: » : ouvre l'appli Telephone avec le numero (la personne appuie elle-meme sur Appeler).
                if ("tel".equals(u.getScheme())) { dialNumber(u.getSchemeSpecificPart()); return true; }
                openLink(u);
                return true;
            }
        });

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    String[] acc = params.getAcceptTypes(); i.setType(acc != null && acc.length > 0 && acc[0] != null && acc[0].length() > 0 ? acc[0] : "*/*");
                    startActivityForResult(Intent.createChooser(i, "Linko"), 41);
                } catch (Exception e) { fileCb = null; cb.onReceiveValue(null); return false; }
                return true;
            }

            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        boolean wantsMic = false, wantsCam = false;
                        for (String r : req.getResources()) {
                            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantsMic = true;
                            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsCam = true;
                        }
                        if (!wantsMic && !wantsCam) { req.deny(); return; }
                        java.util.ArrayList<String> need = new java.util.ArrayList<String>();
                        if (Build.VERSION.SDK_INT >= 23) {
                            if (wantsMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
                            if (wantsCam && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.CAMERA);
                        }
                        if (need.isEmpty()) {
                            java.util.ArrayList<String> ok = new java.util.ArrayList<String>();
                            if (wantsMic) ok.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE);
                            if (wantsCam) ok.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE);
                            req.grant(ok.toArray(new String[0]));
                        } else {
                            pending = req;
                            pendMic = wantsMic; pendCam = wantsCam;
                            requestPermissions(need.toArray(new String[0]), 7);
                        }
                    }
                });
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) { cb.onCustomViewHidden(); return; }
                customView = view;
                customCb = cb;
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                wv.setVisibility(View.GONE);
            }

            @Override
            public void onHideCustomView() {
                if (customView == null) return;
                root.removeView(customView);
                customView = null;
                wv.setVisibility(View.VISIBLE);
                if (customCb != null) customCb.onCustomViewHidden();
            }
        });

        if (b != null) wv.restoreState(b); else wv.loadUrl(urlFor(getIntent()));
    }


    /** Lit une page web (sans les blocages CORS du navigateur) et renvoie son code a la page Linko. */
    private void dialNumber(String raw) {
        StringBuilder n = new StringBuilder();
        if (raw != null) for (char ch : raw.toCharArray()) if (Character.isDigit(ch) || ch == '+' || ch == '*' || ch == '#') n.append(ch);
        if (n.length() == 0) return;
        try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(n.toString())))); } catch (Exception ignored) { }
    }

    private class Bridge {
        /** Appel telephonique : ouvre l'appli Telephone avec le numero deja ecrit. */
        @JavascriptInterface
        public void dial(final String number) { runOnUiThread(new Runnable() { public void run() { dialNumber(number); } }); }


        @JavascriptInterface
        public void fetchPost(final String id, final String url, final String body, final String ua) {
            new Thread(new Runnable() {
                public void run() {
                    String out = "";
                    try {
                        if (url.startsWith("https://")) {
                            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                            c.setRequestMethod("POST");
                            c.setDoOutput(true);
                            c.setConnectTimeout(8000);
                            c.setReadTimeout(12000);
                            c.setRequestProperty("Content-Type", "application/json");
                            c.setRequestProperty("User-Agent", (ua != null && ua.length() > 0) ? ua : "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
                            c.setRequestProperty("Accept-Language", "fr,en;q=0.8");
                            byte[] data = body.getBytes("UTF-8");
                            c.getOutputStream().write(data);
                            int code = c.getResponseCode();
                            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                            if (in != null) {
                                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                                byte[] buf = new byte[16384];
                                int n, total = 0;
                                while ((n = in.read(buf)) > 0 && total < 4000000) { bo.write(buf, 0, n); total += n; }
                                out = bo.toString("UTF-8");
                            }
                        }
                    } catch (Exception ignored) { }
                    final String js = "window.__nativeFetched(" + JSONObject.quote(id) + "," + JSONObject.quote(out) + ")";
                    runOnUiThread(new Runnable() { public void run() { wv.evaluateJavascript(js, null); } });
                }
            }).start();
        }

        /** Enregistre un fichier texte dans Telechargements. Renvoie le nom si c'est bon, sinon "". */
        @JavascriptInterface
        public String saveFile(String name, String mime, String text) {
            try {
                if (Build.VERSION.SDK_INT < 29) return "";
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return "";
                OutputStream o = getContentResolver().openOutputStream(u);
                o.write(text.getBytes("UTF-8"));
                o.close();
                return name;
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface
        public void mediaState(final String title, final String artist, final String thumb, final boolean playing) {
            runOnUiThread(new Runnable() {
                public void run() {
                    try {
                        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
                            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 52);
                        Intent i = new Intent(MainActivity.this, PlayerService.class).setAction("app.linko.UPDATE")
                                .putExtra("t", title).putExtra("a", artist).putExtra("i", thumb).putExtra("p", playing);
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
                    } catch (Exception e) { }
                }
            });
        }

        @JavascriptInterface
        public void immersive(final boolean on) {
            runOnUiThread(new Runnable() {
                public void run() {
                    View d = getWindow().getDecorView();
                    d.setSystemUiVisibility(on ? (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN) : View.SYSTEM_UI_FLAG_VISIBLE);
                }
            });
        }

        /** Suit les redirections d'un lien court (vm.tiktok.com...) puis rappelle window.__linkResolved(id, urlFinale). */
        @JavascriptInterface
        public void resolveLink(final String id, final String url) {
            new Thread(new Runnable() { public void run() {
                String fu = "";
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(6000); c.setReadTimeout(6000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                    c.getResponseCode();
                    fu = c.getURL().toString();
                    c.disconnect();
                } catch (Exception ignored) { }
                final String r = fu, i = id;
                runOnUiThread(new Runnable() { public void run() {
                    wv.evaluateJavascript("window.__linkResolved&&window.__linkResolved(" + JSONObject.quote(i) + "," + JSONObject.quote(r) + ")", null);
                } });
            } }).start();
        }

        /** Mode developpeur : telecharge la derniere page web publiee et recharge l'appli (sans reinstaller l'APK). */
        @JavascriptInterface
        public void updateWeb() {
            new Thread(new Runnable() { public void run() {
                boolean ok = false; String ver = "";
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL("https://pirax84.github.io/Linko/index.html?t=" + System.currentTimeMillis()).openConnection();
                    c.setConnectTimeout(10000); c.setReadTimeout(20000); c.setUseCaches(false);
                    java.io.InputStream is = c.getInputStream();
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[8192]; int n;
                    while ((n = is.read(b)) > 0) bo.write(b, 0, n);
                    is.close();
                    String html = bo.toString("UTF-8");
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("APPV=\"([0-9.]+)\"").matcher(html);
                    if (html.length() > 100000 && html.contains("LinkoNative") && m.find()) {
                        ver = m.group(1);
                        java.io.File f = new java.io.File(getFilesDir(), "web_override.html");
                        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
                        fo.write(bo.toByteArray()); fo.close();
                        getSharedPreferences("dev", 0).edit().putInt("vc", appVc()).apply();
                        ok = true;
                    }
                } catch (Exception ignored) { }
                final boolean fok = ok; final String fv = ver;
                runOnUiThread(new Runnable() { public void run() {
                    wv.evaluateJavascript("window.__webUpdated&&window.__webUpdated(" + fok + "," + JSONObject.quote(fv) + ")", null);
                    if (fok) wv.postDelayed(new Runnable() { public void run() { wv.loadUrl(HOME); } }, 1200);
                } });
            } }).start();
        }

        @JavascriptInterface
        public void resetWeb() {
            runOnUiThread(new Runnable() { public void run() {
                new java.io.File(getFilesDir(), "web_override.html").delete();
                wv.loadUrl(HOME);
            } });
        }

        @JavascriptInterface
        public void mediaStop() {
            runOnUiThread(new Runnable() {
                public void run() { try { stopService(new Intent(MainActivity.this, PlayerService.class)); } catch (Exception e) { } }
            });
        }

        @JavascriptInterface
        public void keepOn(final boolean on) {
            runOnUiThread(new Runnable() {
                public void run() {
                    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }

        @JavascriptInterface
        public void openExternal(final String url) {
            runOnUiThread(new Runnable() {
                public void run() {
                    openLink(Uri.parse(url));
                }
            });
        }

        @JavascriptInterface
        public void fetchPage(final String id, final String url) {
            new Thread(new Runnable() {
                public void run() {
                    String out = "";
                    try {
                        String cur = url;
                        for (int hop = 0; hop < 6; hop++) {
                            if (!cur.startsWith("http")) break;
                            HttpURLConnection c = (HttpURLConnection) new URL(cur.startsWith("http://") ? "https://" + cur.substring(7) : cur).openConnection();
                            c.setInstanceFollowRedirects(false);
                            c.setConnectTimeout(8000);
                            c.setReadTimeout(10000);
                            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
                            c.setRequestProperty("Accept-Language", "fr,en;q=0.8");
                            int code = c.getResponseCode();
                            if (code >= 300 && code < 400) {
                                String loc = c.getHeaderField("Location");
                                if (loc == null) break;
                                cur = new URL(new URL(cur), loc).toString();
                                continue;
                            }
                            InputStream in = c.getInputStream();
                            ByteArrayOutputStream bo = new ByteArrayOutputStream();
                            byte[] buf = new byte[16384];
                            int n, total = 0;
                            while ((n = in.read(buf)) > 0 && total < 3000000) { bo.write(buf, 0, n); total += n; }
                            out = bo.toString("UTF-8");
                            break;
                        }
                    } catch (Exception ignored) { }
                    final String js = "window.__nativeFetched(" + JSONObject.quote(id) + "," + JSONObject.quote(out) + ")";
                    runOnUiThread(new Runnable() { public void run() { wv.evaluateJavascript(js, null); } });
                }
            }).start();
        }
    }

    /**
     * Ouvre un lien externe sans empiler d'ecrans parasites : les liens courts (vm.tiktok.com...) sont d'abord
     * resolus ici, puis ouverts directement ; une page de navigateur intermediaire ne reste pas dans l'historique.
     * Resultat : un seul appui sur Retour ramene dans Linko.
     */
    private void openLink(final Uri u) {
        String h = u.getHost() == null ? "" : u.getHost();
        String path = u.getPath() == null ? "" : u.getPath();
        boolean shortLink = h.equals("vm.tiktok.com") || h.equals("vt.tiktok.com") || h.equals("fb.watch") || h.equals("fb.me")
                || (h.endsWith("tiktok.com") && path.startsWith("/t/"));
        if (!shortLink) { launchLink(u); return; }
        new Thread(new Runnable() {
            public void run() {
                Uri f = u;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(u.toString()).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(5000);
                    c.setReadTimeout(5000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                    c.getResponseCode();
                    String fu = c.getURL().toString();
                    c.disconnect();
                    if (fu.startsWith("https://")) f = Uri.parse(fu);
                } catch (Exception ignored) { }
                final Uri ff = f;
                runOnUiThread(new Runnable() { public void run() { launchLink(ff); } });
            }
        }).start();
    }

    private void launchLink(Uri u) {
        try {
            String hh = u.getHost() == null ? "" : u.getHost();
            if (("https".equals(u.getScheme()) || "http".equals(u.getScheme())) && !hh.contains("google.") && !hh.contains("supabase")) {
                // Onglet integre : reste dans la tache Linko, un seul appui sur Retour ramene dans Linko.
                androidx.browser.customtabs.CustomTabsIntent.Builder cb = new androidx.browser.customtabs.CustomTabsIntent.Builder();
                cb.setShowTitle(true);
                androidx.browser.customtabs.CustomTabsIntent cti = cb.build();
                String bp = androidx.browser.customtabs.CustomTabsClient.getPackageName(this, null);
                if (bp != null) cti.intent.setPackage(bp); // force le navigateur : pas de passage par l'appli Facebook / TikTok
                cti.launchUrl(this, u);
                return;
            }
        } catch (Exception ignored) { }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            ResolveInfo ri = getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            String pk = (ri != null && ri.activityInfo != null) ? ri.activityInfo.packageName : "";
            if (pk.matches(".*(chrome|browser|firefox|opera|edge|brave|sbrowser|duckduckgo).*")) i.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY);
            startActivity(i);
        } catch (Exception ignored) { }
    }

    /** Raccourci de partage direct : "Linko > Recettes" dans le menu Partager (Android 10+ le met en tete). */
    private void publishShortcut() {
        try {
            if (Build.VERSION.SDK_INT < 25) return;
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm == null) return;
            Intent in = new Intent(this, MainActivity.class);
            in.setAction(Intent.ACTION_VIEW);
            String label = "fr".equals(Locale.getDefault().getLanguage()) ? "Recettes" : "Recipes";
            ShortcutInfo si = new ShortcutInfo.Builder(this, "recipes")
                    .setShortLabel(label)
                    .setLongLabel("Linko : " + label)
                    .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                    .setCategories(Collections.singleton("app.linko.category.RECIPES"))
                    .setIntent(in)
                    .build();
            sm.setDynamicShortcuts(Collections.singletonList(si));
        } catch (Exception ignored) { }
    }

    private String urlFor(Intent i) {
        if (i != null && Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null && "app.linko".equals(i.getData().getScheme())) {
            String frag = i.getData().getEncodedFragment();
            return HOME + (frag != null ? "#" + frag : "");
        }
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            String text = i.getStringExtra(Intent.EXTRA_TEXT);
            String title = i.getStringExtra(Intent.EXTRA_SUBJECT);
            Uri.Builder u = Uri.parse(HOME).buildUpon();
            if (text != null) u.appendQueryParameter("text", text);
            if (title != null) u.appendQueryParameter("title", title);
            if ("recipes".equals(i.getStringExtra(Intent.EXTRA_SHORTCUT_ID))) u.appendQueryParameter("rec", "1");
            return u.build().toString();
        }
        return HOME;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        wv.loadUrl(urlFor(i));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] g) {
        if (code == 7 && pending != null) {
            java.util.ArrayList<String> ok = new java.util.ArrayList<String>();
            for (int i = 0; i < p.length && i < g.length; i++) {
                if (g[i] != PackageManager.PERMISSION_GRANTED) continue;
                if (Manifest.permission.RECORD_AUDIO.equals(p[i])) ok.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE);
                if (Manifest.permission.CAMERA.equals(p[i])) ok.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            }
            if (pendMic && Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED && !ok.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) ok.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE);
            if (pendCam && Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED && !ok.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) ok.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            if (ok.isEmpty()) pending.deny(); else pending.grant(ok.toArray(new String[0]));
            pending = null;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == 41) {
            if (fileCb != null) {
                Uri[] r = null;
                if (res == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
                fileCb.onReceiveValue(r);
                fileCb = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    protected void onSaveInstanceState(Bundle o) {
        super.onSaveInstanceState(o);
        wv.saveState(o);
    }

    static MainActivity self;

    @SuppressWarnings("deprecation")
    private int appVc() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return -2; }
    }

    /** Envoie une commande (play, pause, next, prev, stop) à la page web. */
    static void sendCmd(final String c) {
        final MainActivity a = self;
        if (a == null || a.wv == null) return;
        a.runOnUiThread(new Runnable() { public void run() {
            a.wv.evaluateJavascript("window.__plCmd&&window.__plCmd('" + c + "')", null);
        } });
    }

    @Override
    public void onBackPressed() {
        if (customView != null) { wv.getWebChromeClient().onHideCustomView(); return; }
        if (wv.canGoBack()) wv.goBack(); else super.onBackPressed();
    }

    @Override
    protected void onPause() { super.onPause(); if (!PlayerService.active) wv.onPause(); }

    @Override
    protected void onDestroy() {
        try { stopService(new Intent(this, PlayerService.class)); } catch (Exception e) { }
        if (self == this) self = null;
        super.onDestroy();
    }

    @Override
    protected void onResume() { super.onResume(); wv.onResume(); }
}
