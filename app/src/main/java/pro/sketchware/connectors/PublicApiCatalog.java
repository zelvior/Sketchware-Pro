package pro.sketchware.connectors;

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
 * The public-apis.org catalog (community-maintained list of free public APIs),
 * shipped in {@code assets/public_apis/apis.json} and browsable inside the app.
 * Entries carry auth/HTTPS/CORS info and a documentation link.
 */
public final class PublicApiCatalog {

    public static final String ASSET_PATH = "public_apis/apis.json";

    private static volatile List<PublicApi> cached;

    private PublicApiCatalog() {
    }

    @NonNull
    public static List<PublicApi> getAll() {
        List<PublicApi> local = cached;
        if (local != null) return local;
        synchronized (PublicApiCatalog.class) {
            if (cached == null) {
                cached = Collections.unmodifiableList(loadFromAssets());
            }
            return cached;
        }
    }

    @Nullable
    public static PublicApi byId(@Nullable String id) {
        if (id == null) return null;
        for (PublicApi api : getAll()) {
            if (api.id.equals(id)) return api;
        }
        return null;
    }

    @NonNull
    public static Map<String, List<PublicApi>> groupedByCategory() {
        Map<String, List<PublicApi>> groups = new LinkedHashMap<>();
        for (PublicApi api : getAll()) {
            groups.computeIfAbsent(api.category, key -> new ArrayList<>()).add(api);
        }
        return groups;
    }

    @NonNull
    private static List<PublicApi> loadFromAssets() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                SketchApplication.getContext().getAssets().open(ASSET_PATH), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            CatalogFile file = new Gson().fromJson(sb.toString(), CatalogFile.class);
            if (file == null || file.apis == null) return new ArrayList<>();
            return file.apis;
        } catch (IOException | RuntimeException e) {
            return new ArrayList<>();
        }
    }

    private static final class CatalogFile {
        @SerializedName("version")
        int version;
        @SerializedName("apis")
        List<PublicApi> apis;
    }

    /** One public API catalog entry. */
    public static final class PublicApi {
        @SerializedName("id")
        public String id;
        @SerializedName("name")
        public String name;
        @SerializedName("description")
        public String description;
        @SerializedName("category")
        public String category;
        @SerializedName("auth")
        public String auth;
        @SerializedName("https")
        public boolean https;
        @SerializedName("cors")
        public String cors;
        @SerializedName("link")
        public String link;
        @SerializedName("host")
        public String host;
    }
}
