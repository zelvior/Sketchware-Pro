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
        Spec spec = null;
        for (Spec candidate : SPECS) if (candidate.type.equals(type)) spec = candidate;
        if (spec == null) return "unknown backend type: " + type;
        for (String required : spec.requiredFields) {
            String value = fields.get(required);
            if (value == null || value.trim().isEmpty())
                return "missing required field '" + required + "' for " + spec.displayName;
        }
        Config config = new Config();
        config.type = spec.type;
        config.fields = new TreeMap<>(fields);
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

    public static synchronized void disable(@NonNull Context context, @NonNull String scId) {
        File file = storeFile(context, scId);
        if (file.isFile() && !file.delete()) Log.w(TAG, "Could not delete backend config for " + scId);
    }

    /**
     * Issues one HTTP(S) request against the project's enabled backend.
     * {@code path} is appended to the configured base URL; {@code api_key} is
     * sent as {@code Authorization: Bearer} (GitHub uses its native token header).
     *
     * @param method GET/POST/PATCH/DELETE
     * @return the response body (capped at 256 KB) or an error description
     */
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
