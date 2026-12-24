package pro.sketchware.github;

import android.util.Base64;

import com.google.gson.JsonObject;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import a.a.a.lC;
import a.a.a.MapUtils;
import a.a.a.wq;
import pro.sketchware.ai.ProjectContext;

/**
 * Packages an entire Sketchware project as re-importable GitHub source.
 *
 * Everything under the project directory (files/data per-screen JSONs with
 * view/logic/components/events, files/resource/*, files/assets/*, manifest …)
 * is pushed verbatim under `sketchware/`, guaranteeing "the entire source
 * code is a must". On top of that the packager generates two conveniences:
 * `sketchware/project.json` — machine-readable project metadata + totals —
 * and `PROJECT.md` — a human-readable overview (the same digest Stanley sees).
 */
public class ProjectPackager {

    /** Largest single file pushed as one blob; larger files are skipped with a note. */
    private static final long MAX_BLOB_BYTES = 8L * 1024 * 1024;

    public static class PushResult {
        public String commitSha;
        public int fileCount;
        public long totalBytes;
        public final List<String> skipped = new ArrayList<>();

        public String summary() {
            return "Pushed " + fileCount + " files ("
                    + (totalBytes / 1024) + " KB)"
                    + (skipped.isEmpty() ? "" : ", skipped " + skipped.size() + " oversized")
                    + " — commit " + (commitSha == null ? "?" : commitSha.substring(0, 7));
        }
    }

    /**
     * Collect every file of the project into git tree entries under sketchware/.
     * The walk covers the whole project directory so nothing is left behind.
     */
    public static List<GitHubApi.TreeEntry> buildSourceTree(String scId,
                                                            List<String> skipped)
            throws IOException {
        File root = new File(wq.b(scId));
        if (!root.isDirectory()) {
            throw new IOException("Project directory not found: " + root.getAbsolutePath());
        }
        List<GitHubApi.TreeEntry> entries = new ArrayList<GitHubApi.TreeEntry>();

        // 1. Generated metadata + human overview
        JSONObject projectJson = buildProjectJson(scId);
        byte[] meta;
        try {
            meta = projectJson.toString(2).getBytes("UTF-8");
        } catch (JSONException e) {
            throw new IOException("Could not format project.json", e);
        }
        entries.add(new GitHubApi.TreeEntry("sketchware/project.json", meta));
        byte[] readme = buildProjectMarkdown(scId).getBytes("UTF-8");
        entries.add(new GitHubApi.TreeEntry("PROJECT.md", readme));

        // 2. Every real source file, verbatim
        collect(root, "sketchware", entries, skipped);
        return entries;
    }

    private static void collect(File dir, String prefix, List<GitHubApi.TreeEntry> entries,
                                List<String> skipped) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                collect(file, prefix + "/" + file.getName(), entries, skipped);
            } else if (file.isFile()) {
                if (file.length() > MAX_BLOB_BYTES) {
                    if (skipped != null) skipped.add(file.getName());
                    continue;
                }
                try {
                    entries.add(new GitHubApi.TreeEntry(prefix + "/" + file.getName(),
                            readAll(file)));
                } catch (IOException e) {
                    if (skipped != null) skipped.add(file.getName());
                }
            }
        }
    }

    private static byte[] readAll(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) file.length());
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) out.write(chunk, 0, read);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** Machine-readable project.json — identity, screen index, totals. */
    public static JSONObject buildProjectJson(String scId) {
        JSONObject json = new JSONObject();
        try {
            HashMap<String, Object> meta = lC.b(scId);
            json.put("generator", "Sketchware Pro ProjectPackager");
            json.put("sc_id", scId);
            json.put("app_name", MapUtils.c(meta, "my_app_name"));
            json.put("package_name", MapUtils.c(meta, "my_sc_pkg_name"));
            json.put("version_name", MapUtils.c(meta, "sc_ver_name"));
            json.put("version_code", MapUtils.c(meta, "sc_ver_code"));
            json.put("sc_version", MapUtils.c(meta, "sc_id")); // app editor version key
            // Screen index + totals from the live digest
            JsonObject digest = ProjectContext.digest(scId);
            JSONArray screens = new JSONArray();
            com.google.gson.JsonArray digestScreens =
                    digest.getAsJsonArray("screens");
            if (digestScreens != null) {
                for (int i = 0; i < digestScreens.size(); i++) {
                    screens.put(new JSONObject(
                            digestScreens.get(i).toString()));
                }
            }
            json.put("screens", screens);
            json.put("totals", new JSONObject(
                    digest.get("screens_totals").toString()));
            json.put("custom_views", new JSONArray(
                    digest.get("custom_views").toString()));
            json.put("libraries", new JSONArray(
                    digest.get("libraries").toString()));
            json.put("resources", new JSONObject(
                    digest.get("resources").toString()));
        } catch (Exception e) {
            try {
                json.put("error", e.getMessage() == null ? "unknown" : e.getMessage());
            } catch (Exception ignored) {
            }
        }
        return json;
    }

    /** Human-readable overview — the project digest in Markdown. */
    public static String buildProjectMarkdown(String scId) {
        StringBuilder md = new StringBuilder();
        try {
            HashMap<String, Object> meta = lC.b(scId);
            md.append("# ").append(MapUtils.c(meta, "my_app_name")).append("\n\n");
            md.append("Sketchware Pro project — full editable source.\n\n");
            md.append("| | |\n|---|---|\n");
            md.append("| Package | `").append(MapUtils.c(meta, "my_sc_pkg_name")).append("` |\n");
            md.append("| Version | ").append(MapUtils.c(meta, "sc_ver_name"))
                    .append(" (").append(MapUtils.c(meta, "sc_ver_code")).append(") |\n");
            md.append("| sc_id | `").append(scId).append("` |\n\n");
            md.append("## Layout\n\n");
            md.append("- `sketchware/project.json` — machine-readable metadata, screen index, totals\n");
            md.append("- `sketchware/files/data/` — per-screen JSONs (view / logic / components / events)\n");
            md.append("- `sketchware/files/resource/` — images, sounds, fonts, drawables, layouts, values\n");
            md.append("- `sketchware/files/assets/` — bundled assets\n");
            md.append("\n## Contents\n\n```\n");
            md.append(ProjectContext.promptBlock(scId, "GitHub repository export"));
            md.append("```\n");
        } catch (Exception e) {
            md.append("(metadata unavailable: ")
                    .append(e.getMessage() == null ? "unknown" : e.getMessage()).append(")\n");
        }
        return md.toString();
    }

    /**
     * Full push: package the entire project and land it on `repo:branch` as one
     * commit (create or update). Returns file count + commit sha.
     */
    public static PushResult pushProject(GitHubApi api, String repo, String branch,
                                         String scId, String message) throws IOException {
        PushResult result = new PushResult();
        List<GitHubApi.TreeEntry> entries = buildSourceTree(scId, result.skipped);
        result.fileCount = entries.size();
        for (GitHubApi.TreeEntry entry : entries) {
            result.totalBytes += entry.content.length;
        }
        if (message == null || message.trim().isEmpty()) {
            HashMap<String, Object> meta = lC.b(scId);
            message = "Push " + MapUtils.c(meta, "my_app_name") + " from Sketchware Pro";
        }
        result.commitSha = api.pushTree(repo, branch, entries, message, null, false);
        return result;
    }

    /**
     * Import: restore a `sketchware/` tree from GitHub into the local project
     * directory (files/data, files/resource, …). Downloads via the git trees +
     * raw contents APIs. Returns the number of files restored.
     */
    public static int pullProject(GitHubApi api, String repo, String branch,
                                  String scId) throws IOException {
        File root = new File(wq.b(scId));
        if (!root.isDirectory() && !root.mkdirs()) {
            throw new IOException("Cannot create project directory: " + root.getAbsolutePath());
        }
        JSONArray tree = api.listTree(repo, branch);
        int restored = 0;
        for (int i = 0; i < tree.length(); i++) {
            JSONObject item = tree.optJSONObject(i);
            if (item == null) continue;
            String path = item.optString("path", "");
            if (!"blob".equals(item.optString("type"))
                    || !path.startsWith("sketchware/")) continue;
            String relative = path.substring("sketchware/".length());
            if (relative.isEmpty()) continue;
            byte[] content = api.getFileRaw(repo, path, branch);
            File target = new File(root, relative);
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) continue;
            java.io.FileOutputStream out = new java.io.FileOutputStream(target);
            try {
                out.write(content);
            } finally {
                out.close();
            }
            restored++;
        }
        return restored;
    }
}
