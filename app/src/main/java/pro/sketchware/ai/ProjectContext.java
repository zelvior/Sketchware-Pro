package pro.sketchware.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.besome.sketch.beans.ComponentBean;
import com.besome.sketch.beans.ProjectFileBean;
import com.besome.sketch.beans.ViewBean;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import a.a.a.jC;
import a.a.a.lC;
import a.a.a.MapUtils;
import a.a.a.wq;
import dev.aldi.sayuti.editor.manage.LocalLibrariesUtil;

/**
 * Builds a structured, live digest of a Sketchware project for Stanley's
 * context: identity, every screen with its views/components/events, resources,
 * and local libraries. Used to (a) seed the system prompt with a compact
 * overview so the agent knows exactly what it is working on, and (b) back the
 * {@code get_project_overview} tool for the full JSON on demand.
 */
public final class ProjectContext {

    private static final int MAX_LIST = 15;

    private ProjectContext() {
    }

    // ------------------------------------------------------------------ digest

    /** Full structured overview of the project as JSON. */
    @NonNull
    public static JsonObject digest(@Nullable String scId) {
        JsonObject root = new JsonObject();
        if (scId == null || scId.isEmpty()) {
            root.addProperty("error", "no project specified (sc_id is empty and no project is active)");
            return root;
        }
        HashMap<String, Object> meta = lC.b(scId);
        if (meta == null) {
            root.addProperty("error", "project not found: " + scId);
            return root;
        }

        JsonObject identity = new JsonObject();
        identity.addProperty("sc_id", scId);
        identity.addProperty("name", str(MapUtils.c(meta, "my_app_name")));
        identity.addProperty("package", str(MapUtils.c(meta, "my_sc_pkg_name")));
        identity.addProperty("workspace", str(MapUtils.c(meta, "my_ws_name")));
        identity.addProperty("version_name", str(MapUtils.c(meta, "sc_ver_name")));
        identity.addProperty("version_code", str(MapUtils.c(meta, "sc_ver_code")));
        identity.addProperty("project_dir", wq.b(scId));
        root.add("identity", identity);

        JsonObject screensBlock = screensDigest(scId);
        root.add("screens", screensBlock.getAsJsonArray("screens"));
        root.add("screens_totals", screensBlock.getAsJsonObject("totals"));
        root.add("custom_views", screensBlock.getAsJsonArray("custom_views"));
        root.add("resources", resourcesDigest(scId));
        root.add("libraries", librariesDigest(scId));
        root.addProperty("data_model",
                "Project dir layout: files/data/ holds one JSON file per screen "
                        + "(fields: view, logic, components, events); files/resource/{image,sound,font,"
                        + "layout,drawable,values,raw}/ holds resources; the 'project' file under "
                        + ".sketchware/mysc/<sc_id>/ holds metadata (this identity block).");
        return root;
    }

    /**
     * Screens with per-screen view/component/event summaries.
     * Returns {@code {screens:[…], totals:{…}, custom_views:[…]}}.
     */
    private static JsonObject screensDigest(String scId) {
        JsonArray screens = new JsonArray();
        int totalViews = 0;
        int totalComponents = 0;
        int totalEvents = 0;
        try {
            for (ProjectFileBean file : jC.b(scId).b()) {
                JsonObject screen = new JsonObject();
                String xmlName = str(file.getXmlName());
                String javaName = str(file.getJavaName());
                screen.addProperty("file", xmlName);
                screen.addProperty("activity", javaName);

                ArrayList<ViewBean> views = jC.a(scId).d(xmlName);
                int viewsHere = views == null ? 0 : views.size();
                totalViews += viewsHere;
                screen.addProperty("views", viewsHere);
                if (views != null && !views.isEmpty()) {
                    // Widget type histogram: wq.b(int) maps type codes to names
                    Map<String, Integer> types = new TreeMap<>();
                    for (ViewBean view : views) {
                        String type = view.customView != null && !view.customView.isEmpty()
                                ? view.customView : str(wq.b(view.type));
                        types.merge(type, 1, Integer::sum);
                    }
                    JsonObject typeJson = new JsonObject();
                    int shown = 0;
                    for (Map.Entry<String, Integer> entry : types.entrySet()) {
                        if (shown++ >= MAX_LIST) break;
                        typeJson.addProperty(entry.getKey(), entry.getValue());
                    }
                    screen.add("widget_types", typeJson);
                }

                ArrayList<ComponentBean> components = jC.a(scId).e(javaName);
                JsonArray componentArr = new JsonArray();
                if (components != null) {
                    for (ComponentBean component : components) {
                        if (componentArr.size() >= MAX_LIST) break;
                        JsonObject c = new JsonObject();
                        c.addProperty("id", str(component.componentId));
                        c.addProperty("type", component.type);
                        componentArr.add(c);
                    }
                    totalComponents += components.size();
                }
                screen.add("components", componentArr);
                screen.addProperty("components_total", components == null ? 0 : components.size());

                JsonArray events = new JsonArray();
                try {
                    ArrayList<android.util.Pair<Integer, String>> eventList = jC.a(scId).j(javaName);
                    if (eventList != null) {
                        totalEvents += eventList.size();
                        for (android.util.Pair<Integer, String> event : eventList) {
                            if (events.size() >= MAX_LIST) break;
                            events.add(event.second == null ? "" : event.second);
                        }
                    }
                } catch (Exception ignored) {
                    // some file types have no event table
                }
                screen.add("events", events);
                screens.add(screen);
            }
        } catch (Exception e) {
            screens.add("(screen listing failed: " + e + ")");
        }
        JsonObject totals = new JsonObject();
        totals.addProperty("screens", screens.size());
        totals.addProperty("views", totalViews);
        totals.addProperty("components", totalComponents);
        totals.addProperty("events", totalEvents);
        JsonArray custom = new JsonArray();
        try {
            ArrayList<ProjectFileBean> customViews = jC.b(scId).c();
            if (customViews != null) {
                for (ProjectFileBean file : customViews) {
                    if (custom.size() >= MAX_LIST) break;
                    custom.add(str(file.getXmlName()));
                }
            }
        } catch (Exception ignored) {
        }
        JsonObject result = new JsonObject();
        result.add("screens", screens);
        result.add("totals", totals);
        result.add("custom_views", custom);
        return result;
    }

    /** Resource file names by type (image, sound, font, drawable, layout, raw, values). */
    private static JsonObject resourcesDigest(String scId) {
        JsonObject resources = new JsonObject();
        String base = wq.b(scId) + "/files/resource/";
        for (String type : new String[]{"image", "sound", "font", "drawable", "layout", "raw", "values"}) {
            File dir = new File(base + type);
            File[] files = dir.listFiles();
            JsonObject entry = new JsonObject();
            entry.addProperty("count", files == null ? 0 : files.length);
            if (files != null && files.length > 0) {
                Arrays.sort(files);
                JsonArray names = new JsonArray();
                for (int i = 0; i < files.length && i < MAX_LIST; i++) {
                    names.add(files[i].getName());
                }
                entry.add("names", names);
            }
            resources.add(type, entry);
        }
        return resources;
    }

    /** Names of local (.jar/.aar) libraries selected for the project. */
    private static JsonArray librariesDigest(String scId) {
        JsonArray libraries = new JsonArray();
        try {
            ArrayList<HashMap<String, Object>> local = LocalLibrariesUtil.getLocalLibraries(scId);
            if (local != null) {
                for (HashMap<String, Object> lib : local) {
                    if (libraries.size() >= MAX_LIST) break;
                    libraries.add(MapUtils.c(lib, "name"));
                }
            }
        } catch (Exception ignored) {
        }
        return libraries;
    }

    // ------------------------------------------------------------------- prompt

    /**
     * Compact human-readable overview for the system prompt (kept small; the
     * {@code get_project_overview} tool returns the full JSON).
     */
    @NonNull
    public static String promptBlock(@Nullable String scId, @Nullable String origin) {
        StringBuilder out = new StringBuilder();
        if (origin != null && !origin.isEmpty()) {
            out.append("- Launched from: ").append(origin).append('\n');
        }
        if (scId == null || scId.isEmpty()) {
            out.append("- No project is currently open (launched from the home screen).\n");
            out.append("- Starting point: ask the user which project to work on,")
                    .append(" or call list_projects to show the options before acting.\n");
            return out.toString();
        }
        HashMap<String, Object> meta = lC.b(scId);
        if (meta == null) {
            out.append("- Active project sc_id: ").append(scId).append(" (metadata unreadable)\n");
            return out.toString();
        }
        String name = str(MapUtils.c(meta, "my_app_name"));
        String packageName = str(MapUtils.c(meta, "my_sc_pkg_name"));
        out.append("- Active project: ").append(name.isEmpty() ? "(unnamed project)" : name)
                .append(" (sc_id: ").append(scId);
        if (!packageName.isEmpty()) out.append(", package: ").append(packageName);
        String version = str(MapUtils.c(meta, "sc_ver_name"));
        if (!version.isEmpty()) out.append(", version: ").append(version);
        out.append(")\n");
        out.append("- Project working directory: ").append(wq.b(scId)).append('\n');

        try {
            JsonObject full = digest(scId);
            JsonObject totals = full.has("screens_totals") ? full.getAsJsonObject("screens_totals") : null;
            if (totals != null && totals.has("screens")) {
                out.append("- Contents: ").append(totals.get("screens").getAsInt()).append(" screens, ")
                        .append(totals.get("views").getAsInt()).append(" views, ")
                        .append(totals.get("components").getAsInt()).append(" components, ")
                        .append(totals.get("events").getAsInt()).append(" events\n");
            }
            // Screen list, compact
            JsonArray screens = full.getAsJsonArray("screens");
            if (screens != null && screens.size() > 0) {
                out.append("- Screens:");
                int shown = 0;
                for (int i = 0; i < screens.size() && shown < 8; i++, shown++) {
                    JsonObject screen = screens.get(i).getAsJsonObject();
                    out.append(i == 0 ? " " : "; ")
                            .append(screen.get("file").getAsString())
                            .append(" (").append(screen.get("activity").getAsString())
                            .append(", ").append(screen.get("views").getAsInt()).append(" views");
                    JsonArray events = screen.getAsJsonArray("events");
                    if (events != null && events.size() > 0) {
                        out.append(", events: ");
                        for (int e = 0; e < events.size() && e < 5; e++) {
                            out.append(e == 0 ? "" : ", ").append(events.get(e).getAsString());
                        }
                        if (events.size() > 5) out.append(", …");
                    }
                    out.append(")");
                }
                if (screens.size() > 8) out.append("; …").append(screens.size() - 8).append(" more");
                out.append('\n');
            }
            JsonArray custom = full.has("custom_views") ? full.getAsJsonArray("custom_views") : null;
            if (custom != null && custom.size() > 0) {
                out.append("- Custom views:");
                for (int i = 0; i < custom.size() && i < 6; i++) {
                    out.append(i == 0 ? " " : ", ").append(custom.get(i).getAsString());
                }
                out.append('\n');
            }
            // Resources summary
            JsonObject resources = full.getAsJsonObject("resources");
            if (resources != null) {
                StringBuilder line = new StringBuilder();
                for (String type : new String[]{"image", "sound", "font", "drawable"}) {
                    JsonObject entry = resources.getAsJsonObject(type);
                    int count = entry.get("count").getAsInt();
                    if (count > 0) {
                        if (line.length() > 0) line.append(", ");
                        line.append(count).append(' ').append(type).append(count == 1 ? "" : "s");
                    }
                }
                if (line.length() > 0) out.append("- Resources: ").append(line).append('\n');
            }
            JsonArray libraries = full.getAsJsonArray("libraries");
            if (libraries != null && libraries.size() > 0) {
                out.append("- Local libraries:");
                for (int i = 0; i < libraries.size() && i < 8; i++) {
                    out.append(i == 0 ? " " : ", ").append(libraries.get(i).getAsString());
                }
                out.append('\n');
            }
        } catch (Exception ignored) {
            out.append("- (project overview unavailable)\n");
        }

        out.append("- File tools default to this project: the sc_id argument is optional")
                .append(" and falls back to ").append(scId).append(".\n");
        out.append("- When the user asks for work without naming a target,")
                .append(" assume they mean this active project.\n");
        out.append("- Data layout: files/data/ holds one JSON file per screen ")
                .append("(view, logic, components, events); files/resource/ holds image/sound/")
                .append("font/layout/drawable/values. Call get_project_overview for the full JSON.\n");
        return out.toString();
    }

    private static String str(@Nullable String value) {
        return value == null ? "" : value;
    }
}
