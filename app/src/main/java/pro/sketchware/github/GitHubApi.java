package pro.sketchware.github;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal dependency-free GitHub REST v3 client (api.github.com), used by the
 * in-app GitHub manager, the project packager, and Stanley's github_* tools.
 * Plain HttpsURLConnection + org.json — no bundled SDK.
 */
public class GitHubApi {

    private static final String API = "https://api.github.com";
    private static final String API_VERSION = "2022-11-28";

    /** Non-2xx REST failure carrying the HTTP status and GitHub's message. */
    public static class GitHubException extends IOException {
        public final int status;

        GitHubException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** One file in a git tree push. content = raw bytes (blob created server-side). */
    public static class TreeEntry {
        public final String path;
        public final byte[] content;

        public TreeEntry(String path, byte[] content) {
            this.path = path;
            this.content = content;
        }
    }

    private final String token;

    public GitHubApi(String token) {
        this.token = token;
    }

    public boolean hasToken() {
        return token != null && !token.isEmpty();
    }

    // ------------------------------------------------------------- requests

    private HttpURLConnection open(String path, String method) throws IOException {
        URL url = new URL(path.startsWith("http") ? path : API + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("X-GitHub-Api-Version", API_VERSION);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        conn.setRequestProperty("User-Agent", "Sketchware-Pro-GitHub");
        return conn;
    }

    /** Raw request returning the body text; throws GitHubException on non-2xx. */
    public String request(String method, String path, String jsonBody) throws IOException {
        HttpURLConnection conn = open(path, method);
        try {
            if (jsonBody != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                OutputStream out = conn.getOutputStream();
                out.write(jsonBody.getBytes(StandardCharsets.UTF_8));
                out.close();
            }
            int status = conn.getResponseCode();
            InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) sb.append(line).append('\n');
                reader.close();
            }
            if (status >= 400) {
                String message = sb.toString();
                try {
                    JSONObject err = new JSONObject(message);
                    message = err.optString("message", message);
                } catch (Exception ignored) {
                    // not JSON — keep raw text
                }
                throw new GitHubException(status, "GitHub API " + status + ": " + message);
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    public JSONObject obj(String method, String path, String body) throws IOException {
        String response = request(method, path, body);
        if (response.trim().isEmpty()) return new JSONObject();
        try {
            return new JSONObject(response);
        } catch (JSONException e) {
            throw new IOException("Invalid JSON response: " + response, e);
        }
    }

    public JSONArray arr(String method, String path, String body) throws IOException {
        String response = request(method, path, body);
        if (response.trim().isEmpty()) return new JSONArray();
        try {
            return new JSONArray(response);
        } catch (JSONException e) {
            throw new IOException("Invalid JSON response: " + response, e);
        }
    }

    /** Raw file bytes via the media type (e.g. file contents at a ref). */
    public byte[] raw(String path) throws IOException {
        HttpURLConnection conn = open(path, "GET");
        conn.setRequestProperty("Accept", "application/vnd.github.raw");
        try {
            int status = conn.getResponseCode();
            InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            if (stream != null) {
                byte[] chunk = new byte[8192];
                int read;
                while ((read = stream.read(chunk)) != -1) buffer.write(chunk, 0, read);
                stream.close();
            }
            if (status >= 400) {
                throw new GitHubException(status,
                        "GitHub API " + status + ": " + buffer.toString("UTF-8"));
            }
            return buffer.toByteArray();
        } finally {
            conn.disconnect();
        }
    }

    // ------------------------------------------------------------- account

    public JSONObject getUser() throws IOException {
        JSONObject user = obj("GET", "/user", null);
        return user;
    }

    public JSONArray listRepos(int page, int perPage) throws IOException {
        return arr("GET", "/user/repos?sort=updated&direction=desc&page="
                + page + "&per_page=" + perPage, null);
    }

    public JSONObject getRepo(String repo) throws IOException {
        return obj("GET", "/repos/" + repo, null);
    }

    public JSONObject createRepo(String name, boolean isPrivate, String description,
                                 boolean autoInit) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("name", name);
            body.put("private", isPrivate);
            body.put("description", description == null ? "" : description);
            body.put("auto_init", autoInit);
        } catch (Exception ignored) {
        }
        return obj("POST", "/user/repos", body.toString());
    }

    // ------------------------------------------------------------ branches

    public JSONArray listBranches(String repo) throws IOException {
        return arr("GET", "/repos/" + repo + "/branches?per_page=100", null);
    }

    /** Branch head commit sha, or null when the branch does not exist. */
    public String branchHeadSha(String repo, String branch) throws IOException {
        try {
            JSONObject info = obj("GET", "/repos/" + repo + "/branches/"
                    + java.net.URLEncoder.encode(branch, "UTF-8"), null);
            return info.getJSONObject("commit").getString("sha");
        } catch (GitHubException e) {
            if (e.status == 404) return null;
            throw e;
        } catch (JSONException e) {
            throw new IOException("Invalid branch response", e);
        }
    }

    public void createBranch(String repo, String fromSha, String name) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("ref", "refs/heads/" + name);
            body.put("sha", fromSha);
        } catch (Exception ignored) {
        }
        obj("POST", "/repos/" + repo + "/git/refs", body.toString());
    }

    public void deleteBranch(String repo, String name) throws IOException {
        request("DELETE", "/repos/" + repo + "/git/refs/heads/"
                + java.net.URLEncoder.encode(name, "UTF-8"), null);
    }

    // -------------------------------------------------------------- content

    /** Contents API (single file). Returns {name,path,sha,size,content(base64)} or raw. */
    public JSONObject getFile(String repo, String path, String ref) throws IOException {
        String suffix = "?ref=" + java.net.URLEncoder.encode(ref == null ? "" : ref, "UTF-8");
        return obj("GET", "/repos/" + repo + "/contents/"
                + java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20") + suffix, null);
    }

    public byte[] getFileRaw(String repo, String path, String ref) throws IOException {
        String suffix = "?ref=" + java.net.URLEncoder.encode(ref == null ? "" : ref, "UTF-8");
        return raw("/repos/" + repo + "/contents/"
                + java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20") + suffix);
    }

    /** Create/update a single file via the contents API (sha required for updates). */
    public void putFile(String repo, String path, byte[] content, String message,
                        String branch, String sha) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("message", message == null ? "Update " + path : message);
            body.put("content", android.util.Base64.encodeToString(content,
                    android.util.Base64.NO_WRAP));
            if (sha != null && !sha.isEmpty()) body.put("sha", sha);
            if (branch != null && !branch.isEmpty()) body.put("branch", branch);
        } catch (Exception ignored) {
        }
        obj("PUT", "/repos/" + repo + "/contents/"
                + java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20"),
                body.toString());
    }

    // ------------------------------------------------------- git data / push

    public String createBlob(String repo, byte[] content) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("content", android.util.Base64.encodeToString(content,
                    android.util.Base64.NO_WRAP));
            body.put("encoding", "base64");
        } catch (Exception ignored) {
        }
        try {
            return obj("POST", "/repos/" + repo + "/git/blobs", body.toString())
                    .getString("sha");
        } catch (JSONException e) {
            throw new IOException("Invalid Git blob response", e);
        }
    }

    /**
     * Bulk push: creates blobs for every entry, then one tree + one commit,
     * then fast-forwards (or force-sets) the ref. baseTree may be null for the
     * first commit of a branch. Returns the new commit sha.
     */
    public String pushTree(String repo, String branch, List<TreeEntry> entries,
                           String message, List<String> parentShas, boolean force)
            throws IOException {
        // 1. blobs
        JSONArray tree = new JSONArray();
        for (TreeEntry entry : entries) {
            String sha = createBlob(repo, entry.content);
            JSONObject item = new JSONObject();
            try {
                item.put("path", entry.path);
                item.put("mode", "100644");
                item.put("type", "blob");
                item.put("sha", sha);
            } catch (Exception ignored) {
            }
            tree.put(item);
        }
        // 2. tree
        JSONObject treeBody = new JSONObject();
        try {
            treeBody.put("tree", tree);
            String base = branchHeadSha(repo, branch);
            if (base != null) treeBody.put("base_tree", base);
        } catch (Exception ignored) {
        }
        String treeSha;
        try {
            treeSha = obj("POST", "/repos/" + repo + "/git/trees", treeBody.toString())
                    .getString("sha");
        } catch (JSONException e) {
            throw new IOException("Invalid Git tree response", e);
        }
        // 3. commit
        JSONArray parents = new JSONArray();
        if (parentShas != null) {
            for (String parent : parentShas) parents.put(parent);
        } else {
            String head = branchHeadSha(repo, branch);
            if (head != null) parents.put(head);
        }
        JSONObject commitBody = new JSONObject();
        try {
            commitBody.put("message", message == null ? "Update from Sketchware Pro" : message);
            commitBody.put("tree", treeSha);
            commitBody.put("parents", parents);
        } catch (Exception ignored) {
        }
        String commitSha;
        try {
            commitSha = obj("POST", "/repos/" + repo + "/git/commits",
                    commitBody.toString()).getString("sha");
        } catch (JSONException e) {
            throw new IOException("Invalid Git commit response", e);
        }
        // 4. ref
        String refName = "heads/" + branch;
        try {
            JSONObject refBody = new JSONObject();
            refBody.put("sha", commitSha);
            refBody.put("force", force);
            obj("PATCH", "/repos/" + repo + "/git/refs/"
                    + java.net.URLEncoder.encode(refName, "UTF-8"), refBody.toString());
        } catch (GitHubException e) {
            if (e.status == 422 || e.status == 404) {
                // ref does not exist yet — create it
                try {
                    JSONObject refBody = new JSONObject();
                    refBody.put("ref", "refs/heads/" + branch);
                    refBody.put("sha", commitSha);
                    obj("POST", "/repos/" + repo + "/git/refs", refBody.toString());
                } catch (JSONException jsonException) {
                    throw new IOException("Invalid Git ref response", jsonException);
                }
            } else {
                throw e;
            }
        } catch (JSONException e) {
            throw new IOException("Invalid Git ref response", e);
        }
        return commitSha;
    }

    // -------------------------------------------------------------- history

    public JSONArray listCommits(String repo, String branch, int perPage) throws IOException {
        String suffix = "?per_page=" + perPage;
        if (branch != null && !branch.isEmpty()) {
            suffix += "&sha=" + java.net.URLEncoder.encode(branch, "UTF-8");
        }
        return arr("GET", "/repos/" + repo + "/commits" + suffix, null);
    }

    // -------------------------------------------------------------- releases

    public JSONArray listReleases(String repo) throws IOException {
        return arr("GET", "/repos/" + repo + "/releases?per_page=50", null);
    }

    public JSONObject createRelease(String repo, String tagName, String name, String body,
                                    boolean prerelease, boolean draft) throws IOException {
        JSONObject json = new JSONObject();
        try {
            json.put("tag_name", tagName);
            json.put("name", name == null || name.isEmpty() ? tagName : name);
            json.put("body", body == null ? "" : body);
            json.put("prerelease", prerelease);
            json.put("draft", draft);
        } catch (Exception ignored) {
        }
        return obj("POST", "/repos/" + repo + "/releases", json.toString());
    }

    // ---------------------------------------------------------------- issues

    public JSONArray listIssues(String repo, String state) throws IOException {
        return arr("GET", "/repos/" + repo + "/issues?state="
                + (state == null || state.isEmpty() ? "open" : state) + "&per_page=50", null);
    }

    public JSONObject createIssue(String repo, String title, String body) throws IOException {
        JSONObject json = new JSONObject();
        try {
            json.put("title", title);
            json.put("body", body == null ? "" : body);
        } catch (Exception ignored) {
        }
        return obj("POST", "/repos/" + repo + "/issues", json.toString());
    }

    public void commentIssue(String repo, int number, String body) throws IOException {
        JSONObject json = new JSONObject();
        try {
            json.put("body", body);
        } catch (Exception ignored) {
        }
        obj("POST", "/repos/" + repo + "/issues/" + number + "/comments", json.toString());
    }

    // ------------------------------------------------------------ pull reqs

    public JSONArray listPulls(String repo, String state) throws IOException {
        return arr("GET", "/repos/" + repo + "/pulls?state="
                + (state == null || state.isEmpty() ? "open" : state) + "&per_page=50", null);
    }

    public JSONObject createPull(String repo, String title, String body,
                                 String head, String base) throws IOException {
        JSONObject json = new JSONObject();
        try {
            json.put("title", title);
            json.put("body", body == null ? "" : body);
            json.put("head", head);
            json.put("base", base);
        } catch (Exception ignored) {
        }
        return obj("POST", "/repos/" + repo + "/pulls", json.toString());
    }

    public boolean mergePull(String repo, int number, String commitMessage) throws IOException {
        JSONObject json = new JSONObject();
        try {
            if (commitMessage != null && !commitMessage.isEmpty()) {
                json.put("commit_message", commitMessage);
            }
        } catch (Exception ignored) {
        }
        JSONObject result = obj("PUT", "/repos/" + repo + "/pulls/" + number + "/merge",
                json.toString());
        return result.optBoolean("merged", false);
    }

    // ------------------------------------------------------------ repo tree

    /** Recursive listing of the whole repository at a ref (git trees API). */
    public JSONArray listTree(String repo, String ref) throws IOException {
        String sha = ref == null || ref.isEmpty() ? "" : "/" + java.net.URLEncoder.encode(ref, "UTF-8");
        try {
            return obj("GET", "/repos/" + repo + "/git/trees" + sha + "?recursive=1", null)
                    .getJSONArray("tree");
        } catch (JSONException e) {
            throw new IOException("Invalid repository tree response", e);
        }
    }
}
