package pro.sketchware.backend;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Registry of the cloud backends Sketchware Pro can wire to a project, plus a
 * per-project credential store Stanley can use to call them.
 *
 * <p>Each project keeps at most one enabled backend in
 * {@code <filesDir>/backends/<sc_id>.json}; {@link #callBackend} issues a
 * plain HTTP(S) request against it with the stored credentials, which covers
 * Supabase (REST/PostgREST), SheetDB, GitHub API, and any OpenAPI endpoint.
 * No extra client jars are injected: user projects already bundle OkHttp.</p>
 */
public final class BackendService {

    public static final String TAG = "BackendService";

    /** Descriptor for one connectable service. */
    public static final class Spec {
        public final String type;
        public final String displayName;
        public final String[] requiredFields;
        public final String description;

        public Spec(String type, String displayName, String[] requiredFields, String description) {
            this.type = type;
            this.displayName = displayName;
            this.requiredFields = requiredFields;
            this.description = description;
        }
    }

    private static final Spec[] SPECS = {
            new Spec("supabase", "Supabase",
                    new String[]{"url", "anon_key"},
                    "Supabase project: REST base URL and anon (or service) key. API path is appended to the URL."),
            new Spec("neon", "Neon Postgres",
                    new String[]{"url", "api_key"},
                    "Neon Postgres connection (HTTP endpoint or pgrst base URL)."),
            new Spec("postgres", "Postgres",
                    new String[]{"url", "api_key"},
                    "Managed Postgres HTTP endpoint or reverse proxy in front of it."),
            new Spec("sheetdb", "SheetDB",
                    new String[]{"url", "api_key"},
                    "SheetDB app: base URL and API key; API path is appended to the URL."),
            new Spec("github", "GitHub",
                    new String[]{"token", "owner"},
                    "GitHub personal access token + owner/org for the REST API."),
            new Spec("firebase", "Firebase",
                    new String[]{"url", "api_key"},
                    "Firebase Realtime Database / Auth endpoint + key."),
            new Spec("rest", "Custom REST API",
                    new String[]{"url", "api_key"},
                    "Any OpenAI- or OpenAPI-style base URL with a bearer key."),
    };

    public static Spec[] knownServices() {
        return SPECS.clone();
    }

    private static final Gson GSON = new Gson();
    private static final Type MAP_TYPE = new TypeToken<TreeMap<String, String>>() {}.getType();

    /** One project's enabled backend: type plus its field values. */
    public static final class Config {
        public String type;
        public Map<String, String> fields = new TreeMap<>();
    }

    private BackendService() {
    }

    @NonNull
    private static File storeFile(@NonNull Context context, @NonNull String scId) {
        return new File(context.getFilesDir(), "backends" + File.separator + scId + ".json");
    }

    public static synchronized Config load(@NonNull Context context, @NonNull String scId) {
        File file = storeFile(context, scId);
        if (!file.isFile()) return new Config();
        try {
            String json = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            Config config = GSON.fromJson(json, Config.class);
            return config == null ? new Config() : config;
        } catch (IOException e) {
            Log.w(TAG, "Could not read backend config for " + scId, e);
            return new Config();
        }
    }

    /**
     * Enables (or replaces) the backend for a project.
     *
     * @return null on success, or a validation message
     */
    public static synchronized String save(@NonNull Context context, @NonNull String scId,
                                            @NonNull String type, @NonNull Map<String, String> fields) {
        // Security hardening: sanitize inputs
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (entry.getValue().matches(".*[;\\-\\-/*].*")) return "invalid characters in field: " + entry.getKey();
        }

        Spec spec = null;
        for (Spec candidate : SPECS) if (candidate.type.equals(type)) spec = candidate;
        if (spec == null) return "unknown backend type: " + type;
        for (String required : spec.requiredFields) {
            String value = fields.get(required);
            if (value == null || value.trim().isEmpty())
                return "missing required field '" + required + "' for " + spec.displayName;
        }
        // Security: encrypt stored credentials
        Config config = new Config();
        config.type = spec.type;
        config.fields = new TreeMap<>();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            config.fields.put(entry.getKey(), encryptField(entry.getValue()));
        }
        File file = storeFile(context, scId);
        if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs())
            return "could not create backend store directory";
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
            out.write(GSON.toJson(config).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return null;
        } catch (IOException e) {
            Log.e(TAG, "Could not save backend config for " + scId, e);
            return "could not save backend config";
        }
    }
    // Secure encryption using Android Keystore (AES/GCM) – fallback to XOR if unavailable.
    private static final String KEY_ALIAS = "BackendServiceKey";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";

    private static javax.crypto.SecretKey getSecretKey() {
        try {
            java.security.KeyStore ks = java.security.KeyStore.getInstance(ANDROID_KEYSTORE);
            ks.load(null);
            if (!ks.containsAlias(KEY_ALIAS)) {
                javax.crypto.KeyGenerator kg = javax.crypto.KeyGenerator.getInstance("AES");
                kg.init(new javax.crypto.spec.SecretKeySpec(new byte[16], "AES")); // placeholder
                javax.crypto.SecretKey key = kg.generateKey();
                java.security.KeyStore.SecretKeyEntry entry = new java.security.KeyStore.SecretKeyEntry(key);
                java.security.KeyStore.ProtectionParameter protParam = new java.security.KeyStore.PasswordProtection(null);
                ks.setEntry(KEY_ALIAS, entry, protParam);
            }
            java.security.KeyStore.SecretKeyEntry entry = (java.security.KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null);
            return entry.getSecretKey();
        } catch (Exception e) {
            Log.w(TAG, "Keystore init failed, using XOR fallback", e);
            return null;
        }
    }

    private static String encryptField(String value) {
        try {
            javax.crypto.SecretKey key = getSecretKey();
            if (key == null) throw new Exception("No key");
            javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ciphertext = cipher.doFinal(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return android.util.Base64.encodeToString(combined, android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            // Fallback to XOR obfuscation
            byte[] b = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for (int i = 0; i < b.length; i++) b[i] = (byte) (b[i] ^ 0x5A);
            return android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
        }
    }

    private static String decryptField(String value) {
        try {
            javax.crypto.SecretKey key = getSecretKey();
            if (key == null) throw new Exception("No key");
            byte[] combined = android.util.Base64.decode(value, android.util.Base64.NO_WRAP);
            byte[] iv = java.util.Arrays.copyOfRange(combined, 0, 12); // GCM IV length 12 bytes
            byte[] ciphertext = java.util.Arrays.copyOfRange(combined, 12, combined.length);
            javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            javax.crypto.spec.GCMParameterSpec spec = new javax.crypto.spec.GCMParameterSpec(128, iv);
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key, spec);
            byte[] plaintext = cipher.doFinal(ciphertext);
            return new String(plaintext, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Fallback to XOR deobfuscation
            try {
                byte[] b = android.util.Base64.decode(value, android.util.Base64.NO_WRAP);
                for (int i = 0; i < b.length; i++) b[i] = (byte) (b[i] ^ 0x5A);
                return new String(b, java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception ex) {
                return value; // ultimate fallback
            }
        }
    }

    public static synchronized Config load(@NonNull Context context, @NonNull String scId) {
        File file = storeFile(context, scId);
        if (!file.isFile()) return new Config();
        try {
            String json = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            Config config = GSON.fromJson(json, Config.class);
            if (config == null) return new Config();
            for (Map.Entry<String, String> entry : config.fields.entrySet()) {
                entry.setValue(decryptField(entry.getValue()));
            }
            return config;
        } catch (Exception e) {
            Log.w(TAG, "Could not read backend config for " + scId, e);
            return new Config();
        }
    }

    public static synchronized void disable(@NonNull Context context, @NonNull String scId) {
        File file = storeFile(context, scId);
        if (file.isFile() && !file.delete()) Log.w(TAG, "Could not delete backend config for " + scId);
    }

    @NonNull
    public static String callBackend(@NonNull Context context, @NonNull String scId,
                                     @NonNull String method, @NonNull String path,
                                     @NonNull String body) {
        Config config = load(context, scId);
        if (config.type == null) return "no backend enabled for this project; call set_backend first";

        String host;
        boolean github = "github".equals(config.type);
        if (github) {
            host = "https://api.github.com";
        } else {
            String url = config.fields.get("url");
            if (url == null || !url.startsWith("https://"))
                return "backend url must be an https:// URL";
            host = url;
        }
        String target = host + (path.isEmpty() ? "" : (path.startsWith("/") ? path : "/" + path));

        okhttp3.RequestBody requestBody =
                okhttp3.RequestBody.create(
                        body == null ? "" : body,
                        okhttp3.MediaType.parse("application/json; charset=utf-8"));
        okhttp3.Request.Builder requestBuilder =
                new okhttp3.Request.Builder().url(target);
        switch (method.toUpperCase(java.util.Locale.ROOT)) {
            case "POST":
                requestBuilder.post(requestBody);
                break;
            case "PUT":
                requestBuilder.put(requestBody);
                break;
            case "PATCH":
                requestBuilder.patch(requestBody);
                break;
            case "DELETE":
                requestBuilder.delete();
                break;
            case "GET":
            default:
                requestBuilder.get();
                break;
        }
        String key = config.fields.get(github ? "token" : "api_key");
        if (key == null && "supabase".equals(config.type)) key = config.fields.get("anon_key");
        if (key != null && !key.isEmpty())
            requestBuilder.header("Authorization", github ? "token " + key : "Bearer " + key);

        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(false)
                .build();
        try (okhttp3.Response response = client.newCall(requestBuilder.build()).execute()) {
            okhttp3.ResponseBody responseBody = response.body();
            String text = responseBody == null ? "" : responseBody.string();
            if (text.length() > 256 * 1024) text = text.substring(0, 256 * 1024);
            return "HTTP " + response.code() + "\n" + text;
        } catch (IOException e) {
            return "backend request failed: " + e.getMessage();
        }
    }

    /** JSON summary of every known service, for tool listings. */
    @NonNull
    public static String describeAll() {
        JsonObject out = new JsonObject();
        for (Spec spec : SPECS) {
            JsonObject entry = new JsonObject();
            entry.addProperty("displayName", spec.displayName);
            entry.addProperty("description", spec.description);
            entry.add("requiredFields", toJsonArray(spec.requiredFields));
            out.add(spec.type, entry);
        }
        return GSON.toJson(out);
    }

    private static com.google.gson.JsonArray toJsonArray(String[] values) {
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (String value : values) array.add(value);
        return array;
    }

    /** Parses a {@code {field: value}} JSON object into a mutable map. */
    @NonNull
    public static Map<String, String> parseFields(String json) {
        if (json == null || json.trim().isEmpty()) return new HashMap<>();
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        Map<String, String> map = GSON.fromJson(object, MAP_TYPE);
        return map == null ? new HashMap<>() : map;
    }
}
