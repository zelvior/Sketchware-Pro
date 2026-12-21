package pro.sketchware.studio;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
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
        settings.setDatabaseEnabled(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        webView.setWebViewClient(new WebViewClient());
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

        webView.loadUrl("file:///android_asset/" + asset);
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
