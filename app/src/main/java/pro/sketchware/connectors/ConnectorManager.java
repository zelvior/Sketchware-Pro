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
 * Per-project Cloud Connector state: which connectors are enabled and what the
 * user configured for each credential field. Values (especially secrets) are
 * sealed with {@link SecureVault} before they touch disk.
 */
public final class ConnectorManager {

    private static final String RELATIVE_DIR = "/connectors/config.json";

    private final String sc_id;
    private final Config config;

    private ConnectorManager(String sc_id, Config config) {
        this.sc_id = sc_id;
        this.config = config;
    }

    @NonNull
    public static ConnectorManager load(@NonNull String sc_id) {
        File file = configFile(sc_id);
        if (file.isFile()) {
            try {
                Config config = new Gson().fromJson(
                        new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                        Config.class);
                if (config != null) {
                    if (config.enabled == null) config.enabled = new ArrayList<>();
                    if (config.values == null) config.values = new LinkedHashMap<>();
                    return new ConnectorManager(sc_id, config);
                }
            } catch (Exception ignored) {
                // Fall through to a fresh configuration.
            }
        }
        Config fresh = new Config();
        return new ConnectorManager(sc_id, fresh);
    }

    @NonNull
    private static File configFile(@NonNull String sc_id) {
        return new File(FileUtil.getExternalStorageDir()
                + "/.sketchware/data/" + sc_id + RELATIVE_DIR);
    }

    // ------------------------------------------------------------------
    // Enabled state
    // ------------------------------------------------------------------

    @NonNull
    public List<String> getEnabledIds() {
        return new ArrayList<>(config.enabled);
    }

    public boolean isEnabled(@Nullable String connectorId) {
        return connectorId != null && config.enabled.contains(connectorId);
    }

    public void setEnabled(@NonNull String connectorId, boolean enabled) {
        if (enabled) {
            if (!config.enabled.contains(connectorId)) {
                config.enabled.add(connectorId);
            }
        } else {
            config.enabled.remove(connectorId);
        }
    }

    // ------------------------------------------------------------------
    // Credential values
    // ------------------------------------------------------------------

    @NonNull
    public String getValue(@NonNull String connectorId, @NonNull String fieldId) {
        String stored = config.values.get(valueKey(connectorId, fieldId));
        if (stored == null || stored.isEmpty()) return "";
        try {
            return SecureVault.decryptForStorage(stored);
        } catch (Exception e) {
            // Value written by an older version (or corrupted): treat as empty
            // instead of crashing the manager UI.
            return "";
        }
    }

    public void setValue(@NonNull String connectorId, @NonNull String fieldId, @Nullable String value) {
        String key = valueKey(connectorId, fieldId);
        if (value == null || value.isEmpty()) {
            config.values.remove(key);
        } else {
            config.values.put(key, SecureVault.encryptForStorage(value));
        }
    }

    /**
     * @return all configured values of a connector with their plaintext content,
     * keyed by field id (used by the code generator).
     */
    @NonNull
    public Map<String, String> getResolvedValues(@NonNull String connectorId) {
        Map<String, String> resolved = new LinkedHashMap<>();
        ConnectorCatalog.Connector connector = ConnectorCatalog.byId(connectorId);
        if (connector == null) return resolved;
        for (ConnectorCatalog.CredentialField field : connector.credentialFields) {
            String value = getValue(connectorId, field.id);
            if (!value.isEmpty()) {
                resolved.put(field.id, value);
            }
        }
        return resolved;
    }

    /**
     * @return whether the connector has at least its first (usually base URL)
     * field configured — enough for the generated runtime to be useful.
     */
    public boolean isConfigured(@NonNull String connectorId) {
        ConnectorCatalog.Connector connector = ConnectorCatalog.byId(connectorId);
        if (connector == null || connector.credentialFields.isEmpty()) return true;
        return !getValue(connectorId, connector.credentialFields.get(0).id).isEmpty();
    }

    // ------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------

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
            // Saving is best-effort; the UI shows current state either way.
        }
    }

    /** The project id this manager is bound to (used by the code generator). */
    @NonNull
    public String getProjectId() {
        return sc_id;
    }

    private static String valueKey(String connectorId, String fieldId) {
        return connectorId + "." + fieldId;
    }

    /** On-disk JSON schema. */
    private static final class Config {
        @SerializedName("enabled")
        List<String> enabled = new ArrayList<>();
        @SerializedName("values")
        Map<String, String> values = new LinkedHashMap<>();
    }
}
