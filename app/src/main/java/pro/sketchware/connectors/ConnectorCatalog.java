package pro.sketchware.connectors;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import pro.sketchware.SketchApplication;

/**
 * The built-in Cloud Connectors catalog, shipped in
 * {@code assets/connectors/connectors.json}. Every connector describes its
 * credential fields, auth style, base URL template and default headers so the
 * manager UI, the code generator and the block palette can all be driven from
 * this single source of truth.
 */
public final class ConnectorCatalog {

    public static final String ASSET_PATH = "connectors/connectors.json";

    public static final String CATEGORY_DATABASE = "database";
    public static final String CATEGORY_STORAGE = "storage";
    public static final String CATEGORY_MESSAGING = "messaging";
    public static final String CATEGORY_EMAIL = "email";
    public static final String CATEGORY_PAYMENTS = "payments";
    public static final String CATEGORY_AI = "ai";
    public static final String CATEGORY_AUTOMATION = "automation";
    public static final String CATEGORY_DEVELOPER = "developer";

    private static volatile List<Connector> cached;

    private ConnectorCatalog() {
    }

    @NonNull
    public static List<Connector> getAll() {
        List<Connector> local = cached;
        if (local != null) return local;
        synchronized (ConnectorCatalog.class) {
            if (cached == null) {
                cached = Collections.unmodifiableList(loadFromAssets(SketchApplication.getContext()));
            }
            return cached;
        }
    }

    @Nullable
    public static Connector byId(@Nullable String id) {
        if (id == null) return null;
        for (Connector connector : getAll()) {
            if (connector.id.equals(id)) return connector;
        }
        return null;
    }

    /** @return connectors grouped by category, in catalog order. */
    @NonNull
    public static Map<String, List<Connector>> groupedByCategory() {
        Map<String, List<Connector>> groups = new LinkedHashMap<>();
        for (Connector connector : getAll()) {
            groups.computeIfAbsent(connector.category, key -> new ArrayList<>()).add(connector);
        }
        return groups;
    }

    @NonNull
    private static List<Connector> loadFromAssets(@NonNull Context context) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open(ASSET_PATH), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            CatalogFile file = new Gson().fromJson(sb.toString(), CatalogFile.class);
            if (file == null || file.connectors == null) return new ArrayList<>();
            return file.connectors;
        } catch (IOException | RuntimeException e) {
            return new ArrayList<>();
        }
    }

    /** Raw JSON schema of {@code connectors.json}. */
    private static final class CatalogFile {
        @SerializedName("version")
        int version;
        @SerializedName("connectors")
        List<Connector> connectors;
    }

    /** One connector definition. */
    public static final class Connector {
        @SerializedName("id")
        public String id;
        @SerializedName("name")
        public String name;
        @SerializedName("description")
        public String description;
        @SerializedName("category")
        public String category;
        @SerializedName("docsUrl")
        public String docsUrl;
        @SerializedName("authType")
        public String authType;
        @SerializedName("credentialFields")
        public List<CredentialField> credentialFields = new ArrayList<>();
        @SerializedName("baseUrlTemplate")
        public String baseUrlTemplate;
        @SerializedName("defaultHeaders")
        public Map<String, String> defaultHeaders = new LinkedHashMap<>();
        @SerializedName("sampleEndpoints")
        public List<String> sampleEndpoints = new ArrayList<>();

        public boolean hasSecrets() {
            for (CredentialField field : credentialFields) {
                if (field.secret) return true;
            }
            return false;
        }
    }

    /** One credential field shown in the connector configuration dialog. */
    public static final class CredentialField {
        @SerializedName("id")
        public String id;
        @SerializedName("label")
        public String label;
        @SerializedName("hint")
        public String hint;
        @SerializedName("secret")
        public boolean secret;
        @SerializedName("placeholder")
        public String placeholder;

        public CredentialField() {
        }

        public CredentialField(String id, String label, String hint, boolean secret, String placeholder) {
            this.id = id;
            this.label = label;
            this.hint = hint;
            this.secret = secret;
            this.placeholder = placeholder;
        }
    }
}
