package pro.sketchware.connectors;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import pro.sketchware.utility.FileUtil;

/**
 * Per-project state for the public API catalog: which APIs are enabled and
 * optional auth header values (sealed with {@link SecureVault} on disk).
 */
public final class PublicApiManager {

    private static final String RELATIVE_FILE = "/connectors/public_apis.json";

    private final String sc_id;
    private final Config config;

    private PublicApiManager(String sc_id, Config config) {
        this.sc_id = sc_id;
        this.config = config;
    }

    @NonNull
    public static PublicApiManager load(@NonNull String sc_id) {
        File file = configFile(sc_id);
        if (file.isFile()) {
            try {
                Config config = new Gson().fromJson(
                        new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                        Config.class);
                if (config != null) {
                    if (config.enabled == null) config.enabled = new ArrayList<>();
                    if (config.authValues == null) config.authValues = new LinkedHashMap<>();
                    return new PublicApiManager(sc_id, config);
                }
            } catch (Exception ignored) {
                // Fall through to a fresh configuration.
            }
        }
        return new PublicApiManager(sc_id, new Config());
    }

    @NonNull
    private static File configFile(@NonNull String sc_id) {
        return new File(FileUtil.getExternalStorageDir()
                + "/.sketchware/data/" + sc_id + RELATIVE_FILE);
    }

    @NonNull
    public List<String> getEnabledIds() {
        return new ArrayList<>(config.enabled);
    }

    public boolean isEnabled(@Nullable String apiId) {
        return apiId != null && config.enabled.contains(apiId);
    }

    public void setEnabled(@NonNull String apiId, boolean enabled) {
        if (enabled) {
            if (!config.enabled.contains(apiId)) {
                config.enabled.add(apiId);
            }
        } else {
            config.enabled.remove(apiId);
        }
    }

    @NonNull
    public String getAuthValue(@NonNull String apiId) {
        String stored = config.authValues.get(apiId);
        if (stored == null || stored.isEmpty()) return "";
        try {
            return SecureVault.decryptForStorage(stored);
        } catch (Exception e) {
            return "";
        }
    }

    public void setAuthValue(@NonNull String apiId, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            config.authValues.remove(apiId);
        } else {
            config.authValues.put(apiId, SecureVault.encryptForStorage(value));
        }
    }

    public void save() {
        try {
            File file = configFile(sc_id);
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                return;
            }
            java.nio.file.Files.write(file.toPath(),
                    new Gson().toJson(config).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // Saving is best-effort.
        }
    }

    private static final class Config {
        @SerializedName("enabled")
        List<String> enabled = new ArrayList<>();
        @SerializedName("auth")
        Map<String, String> authValues = new LinkedHashMap<>();
    }
}
