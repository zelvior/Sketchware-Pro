package pro.sketchware.studio;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import com.besome.sketch.lib.base.BaseAppCompatActivity;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import pro.sketchware.utility.FileUtil;

/**
 * Hosts the in-app studio web tools (ZUI views editor, DevKit utilities) so
 * users never have to leave their workspace. The pages are bundled assets and
 * run fully offline; a {@code SketchwareBridge} JavaScript interface lets them
 * save results into the working directory or straight into the open project's
 * resource folder.
 */
public class StudioWebActivity extends BaseAppCompatActivity {

    public static final String EXTRA_ASSET = "asset";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_SC_ID = "sc_id";

    private static final String JS_BRIDGE_NAME = "SketchwareBridge";

    /**
     * Bundled pages are served from this synthetic HTTPS origin instead of a
     * {@code file:///android_asset/} URL: WebView blocks ES-module scripts,
     * and heavily restricts storage APIs, on {@code file://} origins (which
     * blank-screened the DevKit). A {@link WebViewClient} intercepts every
     * request and streams the matching asset, so modules, IndexedDB and
     * localStorage all work exactly as they would on the web.
     */
    private static final String ASSET_ORIGIN = "https://studio.internal/";

    private String scId = "";
    private WebView webView;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        enableEdgeToEdgeNoContrast();
        super.onCreate(savedInstanceState);

        String asset = getIntent().getStringExtra(EXTRA_ASSET);
        if (asset == null || asset.isEmpty()) {
            asset = "zui/index.html";
        }
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title == null || title.isEmpty()) {
            title = "Studio";
        }
        scId = getIntent().getStringExtra(EXTRA_SC_ID);
        if (scId == null) {
            scId = "";
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        Toolbar toolbar = new Toolbar(this);
        toolbar.setTitle(title);
        toolbar.setTitleTextColor(Color.WHITE);
        toolbar.setBackgroundColor(Color.BLACK);
        toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        LinearLayout.LayoutParams toolbarParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(toolbar, toolbarParams);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setDatabaseEnabled(true); // DevKit persists tools state in IndexedDB
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return serveAssetRequest(request.getUrl());
            }
        });
        webView.addJavascriptInterface(new StudioBridge(), JS_BRIDGE_NAME);
        root.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout wrapper = new FrameLayout(this);
        wrapper.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView offlineBadge = new TextView(this);
        offlineBadge.setText("offline studio");
        offlineBadge.setTextSize(9f);
        offlineBadge.setTextColor(Color.parseColor("#66FFFFFF"));
        offlineBadge.setGravity(Gravity.CENTER);
        offlineBadge.setPadding(24, 8, 24, 8);
        offlineBadge.setBackgroundColor(Color.parseColor("#22000000"));
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        badgeParams.rightMargin = 16;
        badgeParams.bottomMargin = 16;
        wrapper.addView(offlineBadge, badgeParams);
        setContentView(wrapper);

        webView.loadUrl(ASSET_ORIGIN + asset);
    }

    private WebResourceResponse serveAssetRequest(Uri uri) {
        if (uri == null || !"studio.internal".equals(uri.getHost())) {
            return null; // let WebView handle anything else (should be nothing offline)
        }
        String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) {
            path = "/zui/index.html";
        }
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        // No traversal out of the asset root
        if (path.contains("..")) {
            return emptyResponse();
        }
        try {
            InputStream stream = getAssets().open(path);
            Map<String, String> headers = new HashMap<>();
            headers.put("Access-Control-Allow-Origin", "*");
            headers.put("Cache-Control", "no-store");
            return new WebResourceResponse(mimeTypeFor(path), "UTF-8", 200, "OK", headers, stream);
        } catch (IOException e) {
            return emptyResponse();
        }
    }

    private WebResourceResponse emptyResponse() {
        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not found", new HashMap<>(), null);
    }

    private static String mimeTypeFor(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return "text/javascript";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".json") || lower.endsWith(".map")) return "application/json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".woff")) return "font/woff";
        if (lower.endsWith(".woff2")) return "font/woff2";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".wasm")) return "application/wasm";
        if (lower.endsWith(".txt") || lower.endsWith(".md")) return "text/plain";
        return "application/octet-stream";
    }

    @Override
    public void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private static String sanitizeName(String name) {
        if (name == null) {
            return "";
        }
        return name.replaceAll("[^a-zA-Z0-9._\\-/]", "_");
    }

    /** Exposed to the bundled pages as {@code window.SketchwareBridge}. */
    public final class StudioBridge {

        @JavascriptInterface
        public String currentProject() {
            return scId;
        }

        /** Writes into /.sketchware/studio/ and returns the absolute path. */
        @JavascriptInterface
        public String saveToWorkspace(String name, String content) {
            String safe = sanitizeName(name);
            if (safe.isEmpty() || safe.contains("..")) {
                return "";
            }
            File dir = new File(FileUtil.getExternalStorageDir() + "/.sketchware/studio");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File out = new File(dir, safe);
            File parent = out.getParentFile();
            if (parent != null) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            FileUtil.writeFile(out.getAbsolutePath(), content == null ? "" : content);
            return out.getAbsolutePath();
        }

        @JavascriptInterface
        public String loadFromWorkspace(String name) {
            String safe = sanitizeName(name);
            if (safe.isEmpty() || safe.contains("..")) {
                return "";
            }
            File in = new File(FileUtil.getExternalStorageDir() + "/.sketchware/studio", safe);
            return FileUtil.isExistFile(in.getAbsolutePath())
                    ? FileUtil.readFile(in.getAbsolutePath()) : "";
        }

        /**
         * Writes into the open project's resource folder, e.g.
         * {@code drawable/zui_button.xml} ->
         * {@code .sketchware/data/<sc_id>/files/resource/drawable/zui_button.xml}.
         */
        @JavascriptInterface
        public String saveToProject(String relativePath, String content) {
            if (scId == null || scId.isEmpty()) {
                return "";
            }
            String safe = sanitizeName(relativePath);
            if (safe.isEmpty() || safe.contains("..")) {
                return "";
            }
            String base = pro.sketchware.utility.FileUtil.getExternalStorageDir()
                    + "/.sketchware/data/" + sanitizeName(scId) + "/files/resource/";
            File out = new File(base + safe);
            File parent = out.getParentFile();
            if (parent != null) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            FileUtil.writeFile(out.getAbsolutePath(), content == null ? "" : content);
            return out.getAbsolutePath();
        }

        @JavascriptInterface
        public String loadFromProject(String relativePath) {
            if (scId == null || scId.isEmpty()) {
                return "";
            }
            String safe = sanitizeName(relativePath);
            if (safe.isEmpty() || safe.contains("..")) {
                return "";
            }
            String base = pro.sketchware.utility.FileUtil.getExternalStorageDir()
                    + "/.sketchware/data/" + sanitizeName(scId) + "/files/resource/";
            File in = new File(base + safe);
            return FileUtil.isExistFile(in.getAbsolutePath())
                    ? FileUtil.readFile(in.getAbsolutePath()) : "";
        }

        @JavascriptInterface
        public void toast(final String message) {
            runOnUiThread(() -> android.widget.Toast.makeText(
                    getApplicationContext(), message, android.widget.Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void log(String message) {
            android.util.Log.d("StudioWeb", message == null ? "" : message);
        }
    }
}
