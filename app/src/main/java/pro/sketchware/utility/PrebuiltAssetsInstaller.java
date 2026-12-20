package pro.sketchware.utility;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Installs the bundled Sketchware community resource and local-library packs once. */
public final class PrebuiltAssetsInstaller {
    private static final String TAG = "PrebuiltAssets";
    private static final String PREFS = "prebuilt_assets";
    private static final String VERSION = "installed_version";
    private static final int ASSET_VERSION = 2;
    private static volatile boolean installing;

    private PrebuiltAssetsInstaller() {}

    /** Must only be called after all-files storage access has been granted. */
    public static void installIfNeeded(@NonNull Context context) {
        Context app = context.getApplicationContext();
        if (app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(VERSION, 0) >= ASSET_VERSION
                || installing) return;
        synchronized (PrebuiltAssetsInstaller.class) {
            if (installing || app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getInt(VERSION, 0) >= ASSET_VERSION) return;
            installing = true;
        }
        new Thread(() -> {
            boolean success = false;
            try {
                File root = new File(Environment.getExternalStorageDirectory(), ".sketchware");
                // Do not overwrite user-edited/custom data. Extract only missing files.
                extract(app, "block.zip", new File(root, "resources"));
                extract(app, "system.zip", new File(root, "data"));
                extract(app, "others.zip", new File(root, "data"));
                installBundledFont(root);
                // Categorized font/sound/image collection: the list + data files are what
                // the Np/Op/Qp collection stores read; pre-seed them so the resource
                // managers start populated.
                extract(app, "collection.zip", new File(root, "collection"));
                for (int i = 1; i <= 31; i++) {
                    extract(app, "local_libs" + i + ".zip", new File(root, "libs/local_libs"));
                }
                success = true;
            } catch (IOException e) {
                Log.e(TAG, "Failed to install bundled assets; a later app launch will retry", e);
            } finally {
                if (success) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putInt(VERSION, ASSET_VERSION).apply();
                installing = false;
            }
        }, "PrebuiltAssetsInstaller").start();
    }

    private static void installBundledFont(@NonNull File sketchwareRoot) throws IOException {
        File source = new File(sketchwareRoot, "data/others/jakarta.otf");
        if (!source.isFile()) return;
        File fontDirectory = new File(sketchwareRoot, "resources/fonts");
        if (!fontDirectory.exists() && !fontDirectory.mkdirs()) throw new IOException("Cannot create " + fontDirectory);
        File target = new File(fontDirectory, "Jakarta.otf");
        if (target.exists()) return;
        try (InputStream in = new java.io.FileInputStream(source);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
    }

    private static void extract(@NonNull Context context, @NonNull String asset,
                                @NonNull File destination) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        try (InputStream source = context.getAssets().open(asset);
             ZipInputStream zip = new ZipInputStream(source)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if (name.isEmpty() || name.startsWith("/") || name.contains("../")) {
                    zip.closeEntry();
                    continue;
                }
                File output = new File(destination, name);
                String base = destination.getCanonicalPath() + File.separator;
                if (!output.getCanonicalPath().startsWith(base)) {
                    zip.closeEntry();
                    continue;
                }
                if (entry.isDirectory()) {
                    if (!output.exists() && !output.mkdirs()) throw new IOException("Cannot create " + output);
                } else if (!output.exists()) {
                    File parent = output.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs())
                        throw new IOException("Cannot create " + parent);
                    try (FileOutputStream out = new FileOutputStream(output)) {
                        int count;
                        while ((count = zip.read(buffer)) != -1) out.write(buffer, 0, count);
                    }
                }
                zip.closeEntry();
            }
        }
    }
}
