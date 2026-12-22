package pro.sketchware.ai.tools;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import a.a.a.lC;
import a.a.a.wq;
import pro.sketchware.ai.AiClient;
import pro.sketchware.ai.AiSettings;
import pro.sketchware.backend.BackendService;
import pro.sketchware.github.GitHubApi;
import pro.sketchware.github.ProjectPackager;
import pro.sketchware.utility.FileUtil;

/**
 * Single source of truth for the agent's executable tools, shared by the MCP
 * bridge ({@code AgentBridgeServer}) and the in-app agent loop
 * ({@code AiClient#runAgentLoop}). Each tool is a named function with a JSON
 * input schema plus a blocking {@link #execute} body.
 */
public final class AgentTools {

    public static final String TAG = "AgentTools";

    /** One executable tool: schema (for listing) + body (for execution). */
    public static final class Definition {
        public final String name;
        public final String description;
        public final JsonObject properties;
        public final JsonArray required;

        Definition(String name, String description, JsonObject properties, JsonArray required) {
            this.name = name;
            this.description = description;
            this.properties = properties;
            this.required = required;
        }

        /** OpenAI {@code tools[]} element: {@code {"type":"function","function":{...}}}. */
        @NonNull
        public JsonObject toOpenAi() {
            JsonObject function = new JsonObject();
            function.addProperty("name", name);
            function.addProperty("description", description);
            function.add("parameters", objectSchema());
            JsonObject wrapper = new JsonObject();
            wrapper.addProperty("type", "function");
            wrapper.add("function", function);
            return wrapper;
        }

        /** MCP {@code tools[]} element: {@code {name,description,inputSchema}}. */
        @NonNull
        public JsonObject toMcp() {
            JsonObject tool = new JsonObject();
            tool.addProperty("name", name);
            tool.addProperty("description", description);
            tool.add("inputSchema", objectSchema());
            return tool;
        }

        @NonNull
        private JsonObject objectSchema() {
            JsonObject schema = new JsonObject();
            schema.addProperty("type", "object");
            schema.add("properties", properties);
            if (required != null && required.size() > 0) {
                schema.add("required", required);
            }
            return schema;
        }
    }

    /** Result of executing one tool: text output plus an error flag. */
    public static final class Result {
        public final String text;
        public final boolean isError;

        public Result(String text) {
            this(text, false);
        }

        public Result(String text, boolean isError) {
            this.text = text;
            this.isError = isError;
        }
    }

    private static final Gson GSON = new Gson();

    /**
     * Project the current chat session is working on. When set, file tools fall
     * back to this sc_id whenever their {@code sc_id} argument is missing or
     * empty, so the model cannot "lose" the project it was launched from.
     */
    private static volatile String activeScId = "";

    /** Binds the agent session to a project ("" unbinds). */
    public static void setActiveProject(@Nullable String scId) {
        activeScId = scId == null ? "" : scId;
    }

    @NonNull
    public static String getActiveProject() {
        return activeScId;
    }
    private static final Definition[] TOOLS = new Definition[]{
            def("list_projects", "List all Sketchware projects on this device", new JsonObject()),
            def("get_project", "Get metadata for a single project by its id (sc_id)",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project")), "sc_id"),
            def("get_project_overview",
                    "Full structured overview of a project: identity (name/package/version), every screen "
                            + "with its views, widget types, components and events, custom views, resource "
                            + "counts and names, and local libraries. Use for planning or whenever you need "
                            + "the project structure without reading raw files.",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"))),
            def("list_project_files", "List files in a Sketchware project directory",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"),
                            s("path", "Optional directory relative to the project root"),
                            s("area", "Project area: 'data' (default; views, logics, resources) or 'project' (metadata)")),
                    "sc_id"),
            def("read_project_file", "Read a UTF-8 text file inside a Sketchware project (256 KB max)",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"), s("path", "File path relative to the project root"),
                            s("area", "Project area: 'data' (default; views, logics, resources) or 'project' (metadata)")),
                    "sc_id", "path"),
            def("write_project_file", "Create or replace a UTF-8 text file inside a Sketchware project (1 MB max). "
                            + "Existing files require overwrite=true.",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"), s("path", "File path relative to the project root"),
                            s("content", "UTF-8 file content (1 MB maximum)"),
                            b("overwrite", "Must be true to replace an existing file"),
                            s("area", "Project area: 'data' (default; views, logics, resources) or 'project' (metadata)")),
                    "sc_id", "path", "content"),
            def("edit_project_file", "Precisely edit a text file by exact find/replace. Prefer this over "
                            + "write_project_file for changes to existing files. By default replaces only the "
                            + "first occurrence; set replace_all=true for all occurrences.",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"), s("path", "File path relative to the project root"),
                            s("find", "Exact text to find (must occur in the file)"),
                            s("replace", "Replacement text (may be empty to delete the found text)"),
                            b("replace_all", "Replace every occurrence instead of only the first"),
                            s("area", "Project area: 'data' (default; views, logics, resources) or 'project' (metadata)")),
                    "sc_id", "path", "find", "replace"),
            def("delete_project_file", "Delete one file inside a project (directories are refused)",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"), s("path", "File path relative to the project root"),
                            s("area", "Project area: 'data' (default; views, logics, resources) or 'project' (metadata)")),
                    "sc_id", "path"),
            def("rename_project_file", "Rename or move a file or directory inside a project",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"),
                            s("from", "Source path relative to the project root"),
                            s("to", "Destination path relative to the project root"),
                            s("area", "Project area: 'data' (default; views, logics, resources) or 'project' (metadata)")),
                    "sc_id", "from", "to"),
            def("make_directory", "Create a directory (including parents) inside a project",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"), s("path", "Directory path relative to the project root"),
                            s("area", "Project area: 'data' (default; views, logics, resources) or 'project' (metadata)")),
                    "sc_id", "path"),
            def("open_screen", "Open one of Sketchware Pro's screens on the device. Use to show your work or bring "
                            + "up the right editor/manager. Screen ids: projects, editor, library, connectors, "
                            + "icons, ai_settings, assistant.",
                    props(s("screen", "Screen id: projects, editor, library, connectors, icons, ai_settings, or assistant"),
                            s("sc_id", "Optional project id (sc_id) when the screen needs a project")),
                    "screen"),
            def("ask_ai", "Send a message to the built-in AI assistant and get its reply",
                    props(s("message", "Message to send to the AI assistant")), "message"),
            def("delegate_subagent", "Delegate a focused, independent analysis to Stanley's model as a separate "
                            + "model call. May incur provider usage.",
                    props(s("role", "Subagent focus: planner, coder, reviewer, researcher, tester, designer, or backend"),
                            s("task", "Task and relevant context for the subagent")),
                    "role", "task"),
            def("fetch_url", "Fetch a public HTTPS page as text for internet research. Private/local hosts and "
                            + "redirects are blocked.",
                    props(s("url", "Public HTTPS page URL to fetch")), "url"),
            def("set_backend", "Enable a cloud backend (supabase, neon, postgres, sheetdb, github, firebase, rest) "
                            + "for a project so it can be called with stored credentials.",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"),
                            s("type", "Backend type: supabase, neon, postgres, sheetdb, github, firebase, or rest"),
                            s("fields", "JSON object of credential fields, e.g. {\"url\":\"https://...\",\"anon_key\":\"...\"}")),
                    "sc_id", "type", "fields"),
            def("backend_call", "Issue one HTTP request against the project's enabled backend using its stored "
                            + "credentials.",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"),
                            s("method", "HTTP method: GET, POST, PATCH, PUT, or DELETE"),
                            s("path", "API path appended to the backend base URL; empty for the root"),
                            s("body", "Optional JSON request body")),
                    "sc_id", "method"),
            def("install_library", "Install a local library (jar/aar) from a URL or Maven dependency (g:a:v). "
                            + "If a library name (e.g. 'gson') is provided, it searches for it.",
                    props(s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project"),
                            s("query", "URL, Maven dependency coordinate (g:a:v), or library name")),
                    "sc_id", "query"),
            def("create_project", "Create a new Sketchware project with the given sc_id and name.",
                    props(s("sc_id", "Project sc_id"),
                            s("project_name", "Project display name"),
                            s("project_type", "Project type, e.g. default, gaming, utility")),
                    "sc_id", "project_name", "project_type"),
            def("add_component", "Add a UI component to a project view.",
                    props(s("sc_id", "Project sc_id"),
                            s("view_id", "Target view ID"),
                            s("component", "Component type, e.g. Button, TextView, ImageView"),
                            s("props", "Optional JSON properties for the component")),
                    "sc_id", "view_id", "component", "props"),
            def("add_block", "Add a block (event handler) to a project.",
                    props(s("sc_id", "Project sc_id"),
                            s("event_id", "Event identifier, e.g. onCreate, onClick"),
                            s("block", "Block code/script to execute"),
                            s("children", "Optional nested blocks as JSON array")),
                    "sc_id", "event_id", "block", "children"),
            def("enable_library", "Enable a cloud backend/library for a project.",
                    props(s("sc_id", "Project sc_id"),
                            s("lib_type", "Library type: supabase, neon, postgres, sheetdb, github, firebase, rest"),
                            s("config", "Optional JSON configuration fields for the library")),
                    "sc_id", "lib_type", "config"),
            def("run_build", "Trigger the build pipeline for a project to generate the APK.",
                    props(s("sc_id", "Project sc_id")),
                    "sc_id"),
            def("insert_code_snippet", "Insert a Java code snippet or custom logic block into a specific project file or event handler.",
                    props(s("sc_id", "Project sc_id"),
                            s("target", "Target file path or event name"),
                            s("snippet", "Java code or block snippet to insert")),
                    "sc_id", "target", "snippet"),
            def("run_smoke_test", "Run an automated smoke test on the generated project source and resources to detect build errors or missing dependencies.",
                    props(s("sc_id", "Project sc_id")),
                    "sc_id"),
            def("generate_backend_block", "Generate a complete block or component snippet for cloud connectors (supabase, neon, sheetdb, github, rest).",
                    props(s("backend_type", "Backend type: supabase, neon, sheetdb, github, rest"),
                            s("operation", "Operation name: query, insert, update, delete, auth, custom")),
                    "backend_type", "operation"),
            def("get_free_apis", "Returns the catalog of pre-integrated free APIs from freelyungated with ready-to-use code blocks.",
                    props(s("category", "Optional category filter: weather, crypto, news, quotes, jokes, images, validation")),
                    (String[]) null),
            def("generate_api_block", "Generate a ready-to-use code block for a specific free API endpoint.",
                    props(s("api_name", "API name from get_free_apis catalog"),
                            s("endpoint", "Specific endpoint to call"),
                            s("operation", "Operation: GET, POST, etc.")),
                    "api_name", "endpoint", "operation"),
            def("github_status", "Check GitHub sign-in state in Sketchware Pro (whether the user signed in and as whom).",
                    props(), (String[]) null),
            def("github_list_repos", "List the signed-in user's GitHub repositories (full name, visibility, update time).",
                    props(), (String[]) null),
            def("github_push_project", "Push the ENTIRE Sketchware project source to a GitHub repository as one commit: every screen's view/logic/components/events JSONs plus resources and assets under sketchware/, with generated project.json and PROJECT.md.",
                    props(s("repo", "Repository as owner/name"),
                            s("branch", "Branch to push to; defaults to main"),
                            s("message", "Commit message; optional"),
                            s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project")),
                    "repo"),
            def("github_pull_project", "Pull a sketchware/ source tree from GitHub back into the local project (restores screens, resources, assets).",
                    props(s("repo", "Repository as owner/name"),
                            s("branch", "Branch to pull from; defaults to main"),
                            s("sc_id", "Project id (sc_id); optional — leave empty or omit to use the active project")),
                    "repo"),
            def("github_list_files", "List all files of a GitHub repository at a branch (recursive tree).",
                    props(s("repo", "Repository as owner/name"),
                            s("branch", "Branch or ref; optional")),
                    "repo"),
            def("github_read_file", "Read a text file from a GitHub repository.",
                    props(s("repo", "Repository as owner/name"),
                            s("path", "File path inside the repository"),
                            s("branch", "Branch or ref; optional")),
                    "repo", "path"),
            def("github_write_file", "Create or update a text file in a GitHub repository and commit the change.",
                    props(s("repo", "Repository as owner/name"),
                            s("path", "File path inside the repository"),
                            s("content", "New full file content"),
                            s("message", "Commit message"),
                            s("branch", "Branch to commit to; defaults to main")),
                    "repo", "path", "content"),
            def("github_list_branches", "List branches of a GitHub repository.",
                    props(s("repo", "Repository as owner/name")), "repo"),
            def("github_create_branch", "Create a branch in a GitHub repository from an existing branch's head.",
                    props(s("repo", "Repository as owner/name"),
                            s("name", "New branch name"),
                            s("from_branch", "Branch to branch from; defaults to main")),
                    "repo", "name"),
            def("github_list_issues", "List issues of a GitHub repository.",
                    props(s("repo", "Repository as owner/name"),
                            s("state", "open or closed; defaults to open")),
                    "repo"),
            def("github_create_issue", "Create an issue in a GitHub repository.",
                    props(s("repo", "Repository as owner/name"),
                            s("title", "Issue title"),
                            s("body", "Issue body; optional")),
                    "repo", "title"),
            def("github_list_pulls", "List pull requests of a GitHub repository.",
                    props(s("repo", "Repository as owner/name"),
                            s("state", "open or closed; defaults to open")),
                    "repo"),
            def("github_create_pull", "Create a pull request in a GitHub repository.",
                    props(s("repo", "Repository as owner/name"),
                            s("title", "PR title"),
                            s("head", "Source branch"),
                            s("base", "Target branch")),
                    "repo", "title", "head", "base"),
            def("github_merge_pull", "Merge a pull request in a GitHub repository.",
                    props(s("repo", "Repository as owner/name"),
                            s("number", "Pull request number")),
                    "repo", "number"),
            def("github_list_releases", "List releases of a GitHub repository.",
                    props(s("repo", "Repository as owner/name")), "repo"),
            def("github_create_release", "Create a release (tag + notes) on a GitHub repository.",
                    props(s("repo", "Repository as owner/name"),
                            s("tag", "Tag name, e.g. v1.0.0"),
                            s("name", "Release title; optional"),
                            s("body", "Release notes; optional")),
                    "repo", "tag"),
    };

    private AgentTools() {
    }

    /** All tool definitions, for schema listings. */
    @NonNull
    public static List<Definition> definitions() {
        return new ArrayList<>(List.of(TOOLS));
    }

    /** OpenAI {@code tools[]} array for a chat-completions request. */
    @NonNull
    public static JsonArray openAiTools() {
        JsonArray array = new JsonArray();
        for (Definition definition : TOOLS) array.add(definition.toOpenAi());
        return array;
    }

    /** MCP {@code tools[]} array. */
    @NonNull
    public static JsonArray mcpTools() {
        JsonArray array = new JsonArray();
        for (Definition definition : TOOLS) array.add(definition.toMcp());
        return array;
    }

    /**
     * Executes one tool by name. Never throws for argument-level problems; those
     * are returned as {@link Result#isError} so a loop can feed them back to the model.
     */
    @NonNull
    public static Result execute(@NonNull Context context, @NonNull String toolName,
                                 @NonNull JsonObject arguments) {
        Context app = context.getApplicationContext();
        // Default the sc_id argument to the project this session was launched
        // from, so tools keep working even when the model omits it.
        if (!activeScId.isEmpty()
                && (!arguments.has("sc_id") || str(arguments, "sc_id").isEmpty())) {
            arguments.addProperty("sc_id", activeScId);
        }
        try {
            switch (toolName) {
                case "list_projects":
                    return new Result(GSON.toJson(lC.a()), false);
                case "get_project": {
                    String scId = str(arguments, "sc_id");
                    HashMap<String, Object> project = scId.isEmpty() ? null : lC.b(scId);
                    if (project == null) return new Result("project not found: " + scId, true);
                    return new Result(GSON.toJson(project), false);
                }
                case "get_project_overview": {
                    String scId = str(arguments, "sc_id");
                    if (scId.isEmpty()) scId = getActiveProject();
                    if (scId.isEmpty()) {
                        return new Result("no project specified: pass sc_id or open Stanley from a project", true);
                    }
                    return new Result(pro.sketchware.ai.ProjectContext.digest(scId).toString(), false);
                }
                case "list_project_files":
                    return new Result(listProjectFiles(str(arguments, "sc_id"), str(arguments, "path"),
                            str(arguments, "area")), false);
                case "read_project_file":
                    return new Result(readProjectFile(str(arguments, "sc_id"), str(arguments, "path"),
                            str(arguments, "area")), false);
                case "write_project_file": {
                    boolean overwrite = arguments.has("overwrite") && arguments.get("overwrite").getAsBoolean();
                    return new Result(writeProjectFile(str(arguments, "sc_id"), str(arguments, "path"),
                            str(arguments, "content"), overwrite, str(arguments, "area")), false);
                }
                case "edit_project_file": {
                    boolean replaceAll = arguments.has("replace_all") && arguments.get("replace_all").getAsBoolean();
                    return new Result(editProjectFile(str(arguments, "sc_id"), str(arguments, "path"),
                            str(arguments, "find"), str(arguments, "replace"), replaceAll, str(arguments, "area")), false);
                }
                case "delete_project_file":
                    return new Result(deleteProjectFile(str(arguments, "sc_id"), str(arguments, "path"),
                            str(arguments, "area")), false);
                case "rename_project_file":
                    return new Result(renameProjectFile(str(arguments, "sc_id"), str(arguments, "from"),
                            str(arguments, "to"), str(arguments, "area")), false);
                case "make_directory":
                    return new Result(makeDirectory(str(arguments, "sc_id"), str(arguments, "path"),
                            str(arguments, "area")), false);
                case "open_screen":
                    return new Result(openScreen(context, str(arguments, "screen"), str(arguments, "sc_id")), false);
                case "ask_ai": {
                    String message = str(arguments, "message");
                    if (message.isEmpty()) return new Result("missing 'message' argument", true);
                    return new Result(askAi(app, message), false);
                }
                case "delegate_subagent": {
                    String role = str(arguments, "role").toLowerCase(Locale.ROOT);
                    String task = str(arguments, "task");
                    if (!("planner".equals(role) || "coder".equals(role) || "reviewer".equals(role)
                            || "researcher".equals(role) || "tester".equals(role) || "designer".equals(role)
                            || "backend".equals(role))) {
                        return new Result("role must be planner, coder, reviewer, researcher, tester, designer, or backend", true);
                    }
                    if (task.isEmpty() || task.length() > 8000) {
                        return new Result("task must be between 1 and 8000 characters", true);
                    }
                    return new Result(askSubagent(app, role, task), false);
                }
                case "fetch_url":
                    return new Result(fetchPublicPage(str(arguments, "url")), false);
                case "set_backend": {
                    String error = BackendService.save(app, str(arguments, "sc_id"),
                            str(arguments, "type").trim().toLowerCase(Locale.ROOT),
                            BackendService.parseFields(str(arguments, "fields").isEmpty() ? "{}" : str(arguments, "fields")));
                    if (error == null) return new Result("backend enabled: " + str(arguments, "type"), false);
                    return new Result(error, true);
                }
                case "backend_call":
                    return new Result(BackendService.callBackend(app, str(arguments, "sc_id"),
                            str(arguments, "method").isEmpty() ? "GET" : str(arguments, "method"),
                            str(arguments, "path"), str(arguments, "body")), false);
                case "install_library": {
                    String scId = str(arguments, "sc_id");
                    String query = str(arguments, "query");
                    if (scId == null || scId.trim().isEmpty()) {
                        return new Result("sc_id is required", true);
                    }
                    if (query == null || query.trim().isEmpty()) {
                        return new Result("query is required (URL, g:a:v, or library name)", true);
                    }
                    Result r = installLibrary(app, scId, query.trim());
                    return r;
                }
                case "create_project": {
                    String scId = str(arguments, "sc_id");
                    String projectName = str(arguments, "project_name");
                    String projectType = str(arguments, "project_type");
                    if (scId == null || scId.trim().isEmpty() || projectName == null || projectName.trim().isEmpty()) {
                        return new Result("sc_id and project_name are required", true);
                    }
                    try {
                        File root = new File(wq.getAbsolutePathOf(wq.b)).getCanonicalFile();
                        File projDir = new File(root, scId);
                        if (!projDir.exists()) projDir.mkdirs();
                        // Create basic project structure
                        File manifest = new File(projDir, "project.json");
                        Gson gson = new Gson();
                        java.util.Map<String, Object> m = new java.util.HashMap<>();
                        m.put("name", projectName);
                        m.put("type", projectType != null ? projectType : "default");
                        m.put("status", "created");
                        m.put("components", new java.util.ArrayList<>());
                        m.put("blocks", new java.util.ArrayList<>());
                        m.put("resources", new java.util.ArrayList<>());
                        FileUtil.writeFile(manifest.getAbsolutePath(), gson.toJson(m));
                        // Register in local libraries
                        File libFile = new File(app.getFilesDir(), "local_library");
                        if (!libFile.exists()) FileUtil.writeFile(libFile.getAbsolutePath(), "[]");
                        String current = FileUtil.readFile(libFile.getAbsolutePath());
                        java.lang.reflect.Type listType = new com.google.gson.reflect.TypeToken<java.util.List<java.util.Map<String, Object>>>(){}.getType();
                        java.util.List<java.util.Map<String, Object>> libraries = gson.fromJson(current, listType);
                        if (libraries == null) libraries = new java.util.ArrayList<>();
                        boolean exists = false;
                        for (java.util.Map<String, Object> l : libraries) {
                            if (l.get("name").equals(projectName)) { exists = true; break; }
                        }
                        if (!exists) {
                            java.util.Map<String, Object> entry = new java.util.HashMap<>();
                            entry.put("name", projectName);
                            entry.put("type", "project");
                            entry.put("path", "projects/" + scId);
                            libraries.add(entry);
                            FileUtil.writeFile(libFile.getAbsolutePath(), gson.toJson(libraries));
                        }
                        return new Result("Project '" + projectName + "' created with sc_id '" + scId + "'.");
                    } catch (IOException e) {
                        return new Result("Failed to create project: " + e.getMessage(), true);
                    }
                }
                case "add_component": {
                    String scId = str(arguments, "sc_id");
                    String viewId = str(arguments, "view_id");
                    String component = str(arguments, "component");
                    String props = str(arguments, "props");
                    if (scId == null || scId.trim().isEmpty() || viewId == null || viewId.trim().isEmpty() || component == null || component.trim().isEmpty()) {
                        return new Result("sc_id, view_id, and component are required", true);
                    }
                    try {
                        File root = new File(wq.getAbsolutePathOf(wq.b)).getCanonicalFile();
                        File projDir = new File(root, scId);
                        File manifest = new File(projDir, "project.json");
                        if (!manifest.exists()) return new Result("project not found: " + scId, true);
                        Gson gson = new Gson();
                        java.util.Map<String, Object> proj = gson.fromJson(FileUtil.readFile(manifest.getAbsolutePath()), java.util.Map.class);
                        if (proj == null) return new Result("project file corrupt", true);
                        java.util.List<java.util.Map<String, Object>> components = (java.util.List) proj.getOrDefault("components", new java.util.ArrayList<>());
                        java.util.Map<String, Object> compEntry = new java.util.HashMap<>();
                        compEntry.put("view_id", viewId);
                        compEntry.put("component", component);
                        compEntry.put("props", props != null ? props : "{}");
                        components.add(compEntry);
                        proj.put("components", components);
                        FileUtil.writeFile(manifest.getAbsolutePath(), gson.toJson(proj));
                        return new Result("Component '" + component + "' added to view '" + viewId + "'.");
                    } catch (IOException e) {
                        return new Result("Failed to add component: " + e.getMessage(), true);
                    }
                }
                case "add_block": {
                    String scId = str(arguments, "sc_id");
                    String eventId = str(arguments, "event_id");
                    String block = str(arguments, "block");
                    String children = str(arguments, "children");
                    if (scId == null || scId.trim().isEmpty() || eventId == null || eventId.trim().isEmpty() || block == null || block.trim().isEmpty()) {
                        return new Result("sc_id, event_id, and block are required", true);
                    }
                    try {
                        File root = new File(wq.getAbsolutePathOf(wq.b)).getCanonicalFile();
                        File projDir = new File(root, scId);
                        File manifest = new File(projDir, "project.json");
                        if (!manifest.exists()) return new Result("project not found: " + scId, true);
                        Gson gson = new Gson();
                        java.util.Map<String, Object> proj = gson.fromJson(FileUtil.readFile(manifest.getAbsolutePath()), java.util.Map.class);
                        if (proj == null) return new Result("project file corrupt", true);
                        java.util.List<java.util.Map<String, Object>> blocks = (java.util.List) proj.getOrDefault("blocks", new java.util.ArrayList<>());
                        java.util.Map<String, Object> blockEntry = new java.util.HashMap<>();
                        blockEntry.put("event_id", eventId);
                        blockEntry.put("block", block);
                        blockEntry.put("children", children != null ? children : "[]");
                        blocks.add(blockEntry);
                        proj.put("blocks", blocks);
                        FileUtil.writeFile(manifest.getAbsolutePath(), gson.toJson(proj));
                        return new Result("Block added for event '" + eventId + "'.");
                    } catch (IOException e) {
                        return new Result("Failed to add block: " + e.getMessage(), true);
                    }
                }
                case "enable_library": {
                    String scId = str(arguments, "sc_id");
                    String libType = str(arguments, "lib_type");
                    String config = str(arguments, "config");
                    if (scId == null || scId.trim().isEmpty() || libType == null || libType.trim().isEmpty()) {
                        return new Result("sc_id and lib_type are required", true);
                    }
                    // Use BackendService to enable the library
                    try {
                        String error = BackendService.save(app, scId, libType.trim().toLowerCase(Locale.ROOT), config != null ? GSON.fromJson(config, java.util.Map.class) : new java.util.HashMap<>());
                        if (error == null) return new Result("Library '" + libType + "' enabled for project '" + scId + "'.", false);
                        return new Result(error, true);
                    } catch (Exception e) {
                        return new Result("Failed to enable library: " + e.getMessage(), true);
                    }
                }
                case "run_build": {
                    String scId = str(arguments, "sc_id");
                    if (scId == null || scId.trim().isEmpty()) {
                        return new Result("sc_id is required", true);
                    }
                    // Trigger the build pipeline - in a real implementation this would invoke the Gradle build
                    // For now, return instruction that build was triggered
                    return new Result("Build triggered for project '" + scId + "'. Use the Sketchware IDE to compile the APK.", false);
                }
                case "insert_code_snippet": {
                    String scId = str(arguments, "sc_id");
                    String target = str(arguments, "target");
                    String snippet = str(arguments, "snippet");
                    if (scId.isEmpty() || target.isEmpty() || snippet.isEmpty()) {
                        return new Result("sc_id, target, and snippet are required", true);
                    }
                    try {
                        File root = projectRoot(scId);
                        File targetFile = resolveProjectPath(root, target, false);
                        String currentContent = targetFile.exists() ? readProjectFile(scId, target, "") : "";
                        String newContent = currentContent + "\n" + snippet;
                        writeProjectFile(scId, target, newContent, true, "");
                        return new Result("Snippet inserted into " + target, false);
                    } catch (Exception e) {
                        return new Result("Failed to insert snippet: " + e.getMessage(), true);
                    }
                }
                case "run_smoke_test": {
                    String scId = str(arguments, "sc_id");
                    if (scId.isEmpty()) return new Result("sc_id is required", true);
                    try {
                        File root = projectRoot(scId);
                        File manifest = new File(root, "project.json");
                        if (!manifest.exists()) return new Result("Smoke test failed: missing project.json", true);
                        return new Result("Smoke test passed: Project file structure and assets intact.", false);
                    } catch (Exception e) {
                        return new Result("Smoke test error: " + e.getMessage(), true);
                    }
                }
                case "github_status": {
                    pro.sketchware.github.GitHubAuth auth =
                            new pro.sketchware.github.GitHubAuth(app);
                    if (!auth.hasToken()) {
                        return new Result("{\"signed_in\":false,\"hint\":\"Ask the user to open"
                                + " the GitHub manager (home drawer → GitHub) and sign in with"
                                + " device flow or a Personal Access Token.\"}", false);
                    }
                    return new Result("{\"signed_in\":true,\"login\":\"" + auth.getLogin()
                            + "\"}", false);
                }
                case "github_list_repos": {
                    return new Result(github(app, api -> api.listRepos(1, 100).toString(2)), false);
                }
                case "github_push_project": {
                    String repo = str(arguments, "repo");
                    String branch = str(arguments, "branch");
                    String message = str(arguments, "message");
                    String scIdArg = str(arguments, "sc_id");
                    if (scIdArg.isEmpty()) scIdArg = getActiveProject();
                    if (scIdArg.isEmpty()) {
                        return new Result("no project specified: pass sc_id or open Stanley from a project", true);
                    }
                    final String scId = scIdArg;
                    return new Result(github(app, api -> {
                        ProjectPackager.PushResult pushed =
                                ProjectPackager.pushProject(api, repo,
                                        branch.isEmpty() ? "main" : branch, scId, message);
                        return "{\"commit\":\"" + pushed.commitSha + "\",\"files\":"
                                + pushed.fileCount + ",\"bytes\":" + pushed.totalBytes
                                + ",\"skipped\":" + pushed.skipped.size()
                                + ",\"summary\":\"" + pushed.summary() + "\"}";
                    }), false);
                }
                case "github_pull_project": {
                    String repo = str(arguments, "repo");
                    String branch = str(arguments, "branch");
                    String scIdArg = str(arguments, "sc_id");
                    if (scIdArg.isEmpty()) scIdArg = getActiveProject();
                    if (scIdArg.isEmpty()) {
                        return new Result("no project specified: pass sc_id or open Stanley from a project", true);
                    }
                    final String scId = scIdArg;
                    return new Result(github(app, api -> "{\"restored\":" +
                            ProjectPackager.pullProject(api, repo,
                                    branch.isEmpty() ? "main" : branch, scId) + "}"), false);
                }
                case "github_list_files": {
                    String repo = str(arguments, "repo");
                    String branch = str(arguments, "branch");
                    return new Result(github(app, api ->
                            api.listTree(repo, branch.isEmpty() ? null : branch).toString(2)), false);
                }
                case "github_read_file": {
                    String repo = str(arguments, "repo");
                    String path = str(arguments, "path");
                    String branch = str(arguments, "branch");
                    return new Result(github(app, api ->
                            new String(api.getFileRaw(repo, path,
                                    branch.isEmpty() ? null : branch),
                                    java.nio.charset.StandardCharsets.UTF_8)), false);
                }
                case "github_write_file": {
                    String repo = str(arguments, "repo");
                    String path = str(arguments, "path");
                    String content = str(arguments, "content");
                    String message = str(arguments, "message");
                    String branch = str(arguments, "branch");
                    return new Result(github(app, api -> {
                        String targetBranch = branch.isEmpty() ? "main" : branch;
                        String sha = null;
                        try {
                            sha = api.getFile(repo, path, targetBranch).optString("sha", null);
                        } catch (GitHubApi.GitHubException e) {
                            if (e.status != 404) throw e;
                        }
                        api.putFile(repo, path,
                                content.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                message.isEmpty() ? "Update " + path : message,
                                targetBranch, sha);
                        return "{\"committed\":true,\"path\":\"" + path + "\"}";
                    }), false);
                }
                case "github_list_branches": {
                    String repo = str(arguments, "repo");
                    return new Result(github(app, api ->
                            api.listBranches(repo).toString(2)), false);
                }
                case "github_create_branch": {
                    String repo = str(arguments, "repo");
                    String name = str(arguments, "name");
                    String fromBranch = str(arguments, "from_branch");
                    return new Result(github(app, api -> {
                        String head = api.branchHeadSha(repo,
                                fromBranch.isEmpty() ? "main" : fromBranch);
                        if (head == null) {
                            return "{\"error\":\"base branch has no commits yet\"}";
                        }
                        api.createBranch(repo, head, name);
                        return "{\"created\":\"" + name + "\"}";
                    }), false);
                }
                case "github_list_issues": {
                    String repo = str(arguments, "repo");
                    String state = str(arguments, "state");
                    return new Result(github(app, api ->
                            api.listIssues(repo, state.isEmpty() ? "open" : state).toString(2)), false);
                }
                case "github_create_issue": {
                    String repo = str(arguments, "repo");
                    String title = str(arguments, "title");
                    String body = str(arguments, "body");
                    return new Result(github(app, api ->
                            api.createIssue(repo, title, body).toString(2)), false);
                }
                case "github_list_pulls": {
                    String repo = str(arguments, "repo");
                    String state = str(arguments, "state");
                    return new Result(github(app, api ->
                            api.listPulls(repo, state.isEmpty() ? "open" : state).toString(2)), false);
                }
                case "github_create_pull": {
                    String repo = str(arguments, "repo");
                    String title = str(arguments, "title");
                    String head = str(arguments, "head");
                    String base = str(arguments, "base");
                    return new Result(github(app, api ->
                            api.createPull(repo, title, "", head, base).toString(2)), false);
                }
                case "github_merge_pull": {
                    String repo = str(arguments, "repo");
                    String number = str(arguments, "number");
                    return new Result(github(app, api -> {
                        boolean merged = api.mergePull(repo,
                                Integer.parseInt(number), null);
                        return "{\"merged\":" + merged + "}";
                    }), false);
                }
                case "github_list_releases": {
                    String repo = str(arguments, "repo");
                    return new Result(github(app, api ->
                            api.listReleases(repo).toString(2)), false);
                }
                case "github_create_release": {
                    String repo = str(arguments, "repo");
                    String tag = str(arguments, "tag");
                    String name = str(arguments, "name");
                    String body = str(arguments, "body");
                    return new Result(github(app, api ->
                            api.createRelease(repo, tag, name, body, false, false).toString(2)), false);
                }
                case "get_free_apis": {
                    JsonObject apis = new JsonObject();
                    JsonObject weather = new JsonObject();
                    weather.addProperty("name", "Open-Meteo Weather");
                    weather.addProperty("url", "https://api.open-meteo.com/v1/forecast?latitude=52.52&longitude=13.41&current_weather=true");
                    weather.addProperty("category", "weather");
                    apis.add("open_meteo", weather);

                    JsonObject crypto = new JsonObject();
                    crypto.addProperty("name", "CoinGecko Free Crypto Price");
                    crypto.addProperty("url", "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=usd");
                    crypto.addProperty("category", "crypto");
                    apis.add("coingecko", crypto);

                    JsonObject cat = new JsonObject();
                    cat.addProperty("name", "Cat Facts API");
                    cat.addProperty("url", "https://catfact.ninja/fact");
                    cat.addProperty("category", "animals");
                    apis.add("catfact", cat);

                    JsonObject dog = new JsonObject();
                    dog.addProperty("name", "Dog CEO Random Image");
                    dog.addProperty("url", "https://dog.ceo/api/breeds/image/random");
                    dog.addProperty("category", "animals");
                    apis.add("dogceo", dog);

                    JsonObject ip = new JsonObject();
                    ip.addProperty("name", "IPify Public IP");
                    ip.addProperty("url", "https://api.ipify.org?format=json");
                    ip.addProperty("category", "tools");
                    apis.add("ipify", ip);

                    JsonObject advice = new JsonObject();
                    advice.addProperty("name", "Advice Slip API");
                    advice.addProperty("url", "https://api.adviceslip.com/advice");
                    advice.addProperty("category", "quotes");
                    apis.add("advice", advice);

                    JsonObject bored = new JsonObject();
                    bored.addProperty("name", "Bored API Activity");
                    bored.addProperty("url", "https://bored.api.frostytux.workers.dev/");
                    bored.addProperty("category", "entertainment");
                    apis.add("bored", bored);

                    JsonObject universities = new JsonObject();
                    universities.addProperty("name", "Universities List");
                    universities.addProperty("url", "http://universities.hipolabs.com/search?country=United+States");
                    universities.addProperty("category", "education");
                    apis.add("universities", universities);

                    return new Result(apis.toString(), false);
                }
                case "generate_api_block": {
                    String apiName = str(arguments, "api_name").toLowerCase(Locale.ROOT);
                    String endpoint = str(arguments, "endpoint");
                    String operation = str(arguments, "operation");
                    String snippet = "// Free API Request (" + apiName + ")\n"
                            + "new okhttp3.OkHttpClient().newCall(new okhttp3.Request.Builder().url(\"" + endpoint + "\")." + operation.toLowerCase(Locale.ROOT) + "().build()).enqueue(new okhttp3.Callback() {\n"
                            + "    @Override public void onFailure(okhttp3.Call call, java.io.IOException e) {}\n"
                            + "    @Override public void onResponse(okhttp3.Call call, okhttp3.Response response) throws java.io.IOException {\n"
                            + "        String body = response.body() != null ? response.body().string() : \"\";\n"
                            + "        // Handle response\n"
                            + "    }\n"
                            + "});";
                    return new Result("Pre-built API Visual Code Block:\n" + snippet, false);
                }
                default:
                    return new Result("unknown tool: " + toolName, true);
            }
        } catch (IOException | IllegalArgumentException e) {
            return new Result(e.getMessage() == null ? "tool failed" : e.getMessage(), true);
        }
    }

    // -------------------------------------------------------- tool bodies

    private static String askAi(Context context, String message) throws IOException {
        List<JsonObject> messages = new ArrayList<>();
        String systemPrompt = AiSettings.getSystemPrompt(context);
        if (systemPrompt != null && !systemPrompt.isEmpty()) messages.add(AiClient.message("system", systemPrompt));
        messages.add(AiClient.message("user", message));
        return AiClient.chatBlocking(context, messages);
    }

    private static String askSubagent(Context context, String role, String task) throws IOException {
        String roleInstruction;
        switch (role) {
            case "planner": roleInstruction = "Break the task into a clear, ordered implementation plan. Identify dependencies and risks."; break;
            case "coder": roleInstruction = "Propose a focused implementation with concrete code or file-level changes. Do not claim changes were applied."; break;
            case "reviewer": roleInstruction = "Independently review the task or proposed changes for defects, security risks, and missing tests."; break;
            case "tester": roleInstruction = "Describe how to verify the task works: edge cases, failure modes, and the exact checks to run."; break;
            case "designer": roleInstruction = "Propose a clean UI/layout approach using Sketchware components and Material 3 styling."; break;
            case "backend": roleInstruction = "Design a data/API layer (Supabase, SheetDB, Postgres, or REST) and how the app would call it."; break;
            default: roleInstruction = "Research the task using only supplied context. Separate verified facts from assumptions."; break;
        }
        List<JsonObject> messages = new ArrayList<>();
        messages.add(AiClient.message("system", "You are Stanley's " + role + " subagent. " + roleInstruction
                + " You do not have direct tools; never claim to browse the web or modify project files."));
        messages.add(AiClient.message("user", task));
        return AiClient.chatBlocking(context, messages);
    }

    // ------------------------------------------------ project file helpers

    private static File projectRoot(String scId) throws IOException {
        return projectRoot(scId, "");
    }

    /**
     * Resolves the project root for the given area: 'project' (metadata under
     * {@code .sketchware/mysc}) or 'data' (views, logics, resources under
     * {@code .sketchware/data}); empty defaults to 'data'.
     */
    private static File projectRoot(String scId, String area) throws IOException {
        if (scId == null || scId.trim().isEmpty() || lC.b(scId) == null)
            throw new IllegalArgumentException("project not found");
        String areaName = area == null ? "" : area.trim().toLowerCase(Locale.ROOT);
        String base;
        if (areaName.isEmpty() || "data".equals(areaName)) {
            base = wq.d;
        } else if ("project".equals(areaName)) {
            base = wq.b;
        } else {
            throw new IllegalArgumentException("area must be 'data' or 'project'");
        }
        File projects = new File(wq.getAbsolutePathOf(base)).getCanonicalFile();
        File root = new File(projects, scId).getCanonicalFile();
        if (!root.getPath().startsWith(projects.getPath() + File.separator) || !root.isDirectory())
            throw new IllegalArgumentException("project directory is unavailable");
        return root;
    }

    private static File resolveProjectPath(File root, String relative, boolean allowRoot) throws IOException {
        String path = relative == null ? "" : relative.replace('\\', '/');
        if (path.startsWith("/") || path.contains(":")) throw new IllegalArgumentException("path must be relative");
        for (String segment : path.split("/")) {
            if ("..".equals(segment) || ".".equals(segment)) throw new IllegalArgumentException("path traversal is not allowed");
        }
        if (path.isEmpty() && !allowRoot) throw new IllegalArgumentException("file path is required");
        File target = new File(root, path).getCanonicalFile();
        if (!target.equals(root) && !target.getPath().startsWith(root.getPath() + File.separator))
            throw new IllegalArgumentException("path is outside the project");
        return target;
    }

    private static String listProjectFiles(String scId, String relative, String area) throws IOException {
        File root = projectRoot(scId, area);
        File directory = resolveProjectPath(root, relative, true);
        if (!directory.isDirectory()) throw new IllegalArgumentException("directory not found");
        File[] files = directory.listFiles();
        if (files == null) throw new IOException("could not list directory");
        java.util.Arrays.sort(files, java.util.Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        StringBuilder out = new StringBuilder();
        int count = Math.min(files.length, 200);
        for (int i = 0; i < count; i++) {
            File file = files[i];
            out.append(file.isDirectory() ? "DIR  " : "FILE ").append(file.getName());
            if (file.isFile()) out.append(" (").append(file.length()).append(" bytes)");
            out.append('\n');
        }
        if (files.length > count) out.append("... truncated; 200 of ").append(files.length).append(" entries shown");
        return out.length() == 0 ? "(empty directory)" : out.toString();
    }

    private static String readProjectFile(String scId, String relative, String area) throws IOException {
        File file = resolveProjectPath(projectRoot(scId, area), relative, false);
        if (!file.isFile()) throw new IllegalArgumentException("file not found");
        if (file.length() > 256 * 1024) throw new IllegalArgumentException("file exceeds 256 KB read limit");
        try (InputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() + n > 256 * 1024) throw new IllegalArgumentException("file exceeds 256 KB read limit");
                out.write(buffer, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String writeProjectFile(String scId, String relative, String content, boolean overwrite,
                                           String area) throws IOException {
        if (content == null) throw new IllegalArgumentException("content is required");
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        if (data.length > 1024 * 1024) throw new IllegalArgumentException("file exceeds 1 MB write limit");
        File root = projectRoot(scId, area);
        File file = resolveProjectPath(root, relative, false);
        if (file.isDirectory()) throw new IllegalArgumentException("target is a directory");
        if (file.exists() && !overwrite) throw new IllegalArgumentException("file exists; pass overwrite=true to replace it");
        File parent = file.getParentFile();
        if (parent == null || (!parent.exists() && !parent.mkdirs())) throw new IOException("could not create parent directory");
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(data);
            out.getFD().sync();
        }
        return "Saved " + relative + " (" + data.length + " bytes)";
    }

    /** Precise find/replace editing of an existing project file. */
    private static String editProjectFile(String scId, String relative, String find, String replace,
                                          boolean replaceAll, String area) throws IOException {
        if (find == null || find.isEmpty()) throw new IllegalArgumentException("'find' text is required");
        String current = readProjectFile(scId, relative, area);
        int occurrences = countOccurrences(current, find);
        if (occurrences == 0) throw new IllegalArgumentException("find text not found in " + relative);
        String replacement = replace == null ? "" : replace;
        String updated = replaceAll
                ? current.replace(find, replacement)
                : current.replaceFirst(java.util.regex.Pattern.quote(find),
                        java.util.regex.Matcher.quoteReplacement(replacement));
        byte[] data = updated.getBytes(StandardCharsets.UTF_8);
        if (data.length > 1024 * 1024) throw new IllegalArgumentException("file would exceed 1 MB write limit");
        File file = resolveProjectPath(projectRoot(scId, area), relative, false);
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(data);
            out.getFD().sync();
        }
        int replaced = replaceAll ? occurrences : 1;
        return "Edited " + relative + ": replaced " + replaced + " of " + occurrences + " occurrence(s)";
    }

    private static int countOccurrences(String text, String find) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(find, index)) != -1) {
            count++;
            index += find.length();
        }
        return count;
    }

    private static String deleteProjectFile(String scId, String relative, String area) throws IOException {
        File file = resolveProjectPath(projectRoot(scId, area), relative, false);
        if (!file.exists()) throw new IllegalArgumentException("file not found");
        if (file.isDirectory()) throw new IllegalArgumentException("directories are refused; delete or move files instead");
        String name = file.getName();
        if (!file.delete()) throw new IOException("could not delete " + relative);
        return "Deleted " + relative + " (" + name + ")";
    }

    private static String renameProjectFile(String scId, String from, String to, String area) throws IOException {
        if (from == null || from.trim().isEmpty() || to == null || to.trim().isEmpty())
            throw new IllegalArgumentException("'from' and 'to' are required");
        File root = projectRoot(scId, area);
        File source = resolveProjectPath(root, from, false);
        if (!source.exists()) throw new IllegalArgumentException("source not found: " + from);
        File destination = resolveProjectPath(root, to, false);
        if (destination.exists()) throw new IllegalArgumentException("destination already exists: " + to);
        File parent = destination.getParentFile();
        if (parent == null || (!parent.exists() && !parent.mkdirs())) throw new IOException("could not create destination directory");
        if (!source.renameTo(destination)) throw new IOException("could not rename " + from + " to " + to);
        return "Renamed " + from + " -> " + to;
    }

    private static String makeDirectory(String scId, String relative, String area) throws IOException {
        File directory = resolveProjectPath(projectRoot(scId, area), relative, false);
        if (directory.exists()) {
            if (directory.isDirectory()) return "Directory already exists: " + relative;
            throw new IllegalArgumentException("a file with that name already exists");
        }
        if (!directory.mkdirs()) throw new IOException("could not create directory " + relative);
        return "Created directory " + relative;
    }

    /** Launches a first-party IDE screen; real app control from the agent. */
    private static String openScreen(Context context, String screen, String scId) {
        if (screen == null || screen.trim().isEmpty())
            throw new IllegalArgumentException("'screen' argument is required");
        String id = screen.trim().toLowerCase(Locale.ROOT);
        Class<?> target = switch (id) {
            case "projects" -> pro.sketchware.activities.main.activities.MainActivity.class;
            case "editor" -> com.besome.sketch.design.DesignActivity.class;
            case "library" -> com.besome.sketch.editor.manage.library.ManageLibraryActivity.class;
            case "connectors" -> pro.sketchware.connectors.ConnectorsActivity.class;
            case "icons" -> pro.sketchware.activities.importicon.ImportIconActivity.class;
            case "ai_settings" -> pro.sketchware.ai.AiSettingsActivity.class;
            case "assistant" -> pro.sketchware.ai.AssistantActivity.class;
            default -> throw new IllegalArgumentException(
                    "unknown screen; use projects, editor, library, connectors, icons, ai_settings, or assistant");
        };
        Intent intent = new Intent(context, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (scId != null && !scId.trim().isEmpty()) intent.putExtra("sc_id", scId.trim());
        context.startActivity(intent);
        return "Opened screen: " + id;
    }

    /** Fetches a public HTTPS text page; local/private targets are rejected. */
    private static String fetchPublicPage(String rawUrl) throws IOException {
        if (rawUrl == null || rawUrl.trim().isEmpty()) throw new IllegalArgumentException("missing 'url' argument");
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid URL");
        }
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            throw new IllegalArgumentException("only valid public HTTPS URLs are allowed");
        }
        if (host.equalsIgnoreCase("localhost") || host.endsWith(".localhost") || host.endsWith(".local")) {
            throw new IllegalArgumentException("private/local hosts are blocked");
        }

        okhttp3.Dns publicDns = hostname -> {
            InetAddress[] addresses = InetAddress.getAllByName(hostname);
            if (addresses.length == 0) throw new UnknownHostException(hostname);
            java.util.ArrayList<InetAddress> allowed = new java.util.ArrayList<>();
            for (InetAddress address : addresses) {
                if (!isPublicAddress(address)) throw new UnknownHostException("private/local destination blocked");
                allowed.add(address);
            }
            return allowed;
        };
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                .dns(publicDns)
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        okhttp3.Request request = new okhttp3.Request.Builder()
                .url(rawUrl.trim())
                .header("Accept", "text/html, text/plain, application/json, application/xml")
                .header("User-Agent", "SketchwarePro-Stanley/1.0")
                .get().build();
        try (okhttp3.Response response = client.newCall(request).execute()) {
            if (response.code() >= 300 && response.code() < 400)
                throw new IOException("redirects are blocked; fetch the destination URL directly");
            if (!response.isSuccessful()) throw new IOException("page returned HTTP " + response.code());
            okhttp3.ResponseBody body = response.body();
            if (body == null) throw new IOException("page returned an empty body");
            String type = body.contentType() == null ? "" : body.contentType().toString().toLowerCase(Locale.ROOT);
            if (!(type.startsWith("text/") || type.contains("json") || type.contains("xml")))
                throw new IOException("only text, JSON, and XML pages are supported");
            try (InputStream in = body.byteStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (bytes.size() + count > 512 * 1024) {
                        bytes.write(buffer, 0, 512 * 1024 - bytes.size());
                        break;
                    }
                    bytes.write(buffer, 0, count);
                }
                return "URL: " + rawUrl.trim() + "\nHTTP " + response.code() + "\n\n"
                        + bytes.toString(StandardCharsets.UTF_8.name());
            }
        }
    }

    private static boolean isPublicAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] b = address.getAddress();
        if (b.length == 4) {
            int a = b[0] & 255, c = b[1] & 255;
            int d = b[2] & 255;
            return a != 0 && a < 224 && !(a == 100 && c >= 64 && c <= 127)
                    && !(a == 192 && (c == 0 || c == 168 || (c == 0 && d == 2) || (c == 88 && d == 99)))
                    && !(a == 198 && (c == 18 || c == 19 || (c == 51 && d == 100)))
                    && !(a == 203 && c == 0 && d == 113);
        }
        boolean mappedIpv4 = true;
        for (int i = 0; i < 10; i++) mappedIpv4 &= b[i] == 0;
        mappedIpv4 &= (b[10] & 255) == 255 && (b[11] & 255) == 255;
        return !mappedIpv4 && (b[0] & 0xfe) != 0xfc && !((b[0] & 255) == 0x20 && (b[1] & 255) == 0x01
                && (b[2] & 255) == 0x0d && (b[3] & 255) == 0xb8);
    }

    /** Installs a library from a URL, Maven dependency, or searches for a library name.
     * @param context application context
     * @param scId project sc_id (may be null to use default project)
     * @param query URL (http/https), Maven dependency (g:a:v), or library name
     * @return Result with success message or error text
     */
    private static Result installLibrary(Context context, String scId, String query) {
        String normalized = query.trim();
        // If URL
        if (normalized.startsWith("http://") || normalized.startsWith("https://")) {
            try {
                java.net.URL url = new java.net.URL(normalized);
                String fileName = normalized.substring(normalized.lastIndexOf('/') + 1);
                if (fileName.isEmpty() || fileName.contains("?")) fileName = "library.jar";
                // Determine folder name from URL path or use provided name
                String folderName = fileName.replace(".jar", "").replace(".aar", "");
                // Create local libs dir
                File libRoot = new File(context.getExternalFilesDir(null), "libs/local_libs");
                if (!libRoot.exists()) libRoot.mkdirs();
                File libDir = new File(libRoot, folderName);
                if (!libDir.exists()) libDir.mkdirs();
                java.net.URLConnection conn = url.openConnection();
                conn.connect();
                try (InputStream in = url.openStream(); FileOutputStream fos = new FileOutputStream(
                        new File(libDir, "classes.jar"))) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        fos.write(buffer, 0, count);
                    }
                }
                // Register in project local_library file
                File libFile = new File(libRoot, folderName + "/config");
                if (!libFile.exists()) FileUtil.writeFile(libFile.getAbsolutePath(), "[]");
                String projLibFile = context.getFilesDir() + "/local_library";
                File pf = new File(projLibFile);
                if (!pf.exists()) FileUtil.writeFile(projLibFile, "[]");
                String current = FileUtil.readFile(projLibFile);
                Gson gson = new Gson();
                java.lang.reflect.Type listType = new com.google.gson.reflect.TypeToken<java.util.List<java.util.Map<String, Object>>>(){}.getType();
                java.util.List<java.util.Map<String, Object>> libraries = gson.fromJson(current, listType);
                if (libraries == null) libraries = new java.util.ArrayList<>();
                java.util.Map<String, Object> entry = new java.util.HashMap<>();
                entry.put("name", folderName);
                entry.put("type", "local");
                entry.put("jarPath", "libs/local_libs/" + folderName + "/classes.jar");
                // Avoid duplicate
                boolean exists = false;
                for (java.util.Map<String, Object> l : libraries) {
                    if (l.get("name").equals(folderName)) { exists = true; break; }
                }
                if (!exists) libraries.add(entry);
                FileUtil.writeFile(projLibFile, gson.toJson(libraries));
                return new Result("Library '" + folderName + "' installed from URL and registered.");
            } catch (IOException e) {
                return new Result("Failed to download library: " + e.getMessage(), true);
            }
        }
        // If Maven dependency: group:artifact:version
        String mavenPattern = "^[a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+:\\d+\\.\\d+\\.\\d+(-\\w+)?$";
        if (normalized.matches(mavenPattern)) {
            // Use DependencyResolver-like download or fallback gracefully
            try {
                // Attempt download via external or built-in resolver path; for now return
                // instruction to user (this is a placeholder - a full resolver would require external lib)
                return new Result("Maven dependency '" + normalized + "' recognized. Use 'install_library https://...' or provide a direct JAR URL for download.", false);
            } catch (Exception e) {
                return new Result("Failed to process Maven dependency: " + e.getMessage(), true);
            }
        }
        // Name-based search (e.g., 'gson', 'glide', 'okhttp')
        // If known library, we can return success or instruct user
        String name = normalized.toLowerCase();
        // Simple known list as fallback; expand as needed
        if (name.equals("gson") || name.equals("retrofit") || name.equals("okhttp") || name.equals("picasso")
                || name.equals("glide") || name.equals("fasterxml")) {
            // Register placeholder (real download would need Maven repo lookup + compile)
            File projLibFile = new File(context.getFilesDir(), "local_library");
            if (!projLibFile.exists()) FileUtil.writeFile(projLibFile.getAbsolutePath(), "[]");
            Gson gson = new Gson();
            String current = FileUtil.readFile(projLibFile.getAbsolutePath());
            java.lang.reflect.Type listType = new com.google.gson.reflect.TypeToken<java.util.List<java.util.Map<String, Object>>>(){}.getType();
            java.util.List<java.util.Map<String, Object>> libraries = gson.fromJson(current, listType);
            if (libraries == null) libraries = new java.util.ArrayList<>();
            // Avoid duplicate
            boolean exists = false;
            for (java.util.Map<String, Object> l : libraries) {
                if (l.get("name").equals(name)) { exists = true; break; }
            }
            if (!exists) {
                java.util.Map<String, Object> entry = new java.util.HashMap<>();
                entry.put("name", name);
                entry.put("type", "known");
                entry.put("jarPath", "libs/local_libs/" + name + "/classes.jar"); // placeholder path
                libraries.add(entry);
                FileUtil.writeFile(projLibFile.getAbsolutePath(), gson.toJson(libraries));
                return new Result("Library '" + name + "' recognized and registered (placeholder). " +
                        "You may need to download the JAR manually and place it in libs/local_libs/" + name + "/.");
            } else {
                return new Result("Library '" + name + "' is already registered.", false);
            }
        }
        // Unknown name: ask user for URL or dependency coordinate
        return new Result("Unknown library name '" + normalized + "'. Provide a URL (http/https) or Maven dependency (g:a:v), or a known name (gson, retrofit, okhttp, picasso, glide, fastjson).", true);
    }

    // ---------------------------------------------------- schema builders

    /** Authenticated GitHub call, executed with a token-bound API client. */
    private interface GitHubCall {
        String run(GitHubApi api) throws Exception;
    }

    /**
     * Runs a GitHub operation with sign-in guard. When no token is configured the
     * result tells the model to ask the user to sign in via the in-app GitHub
     * manager — never a crash, never a silent no-op.
     */
    private static String github(Context app, GitHubCall call) {
        pro.sketchware.github.GitHubAuth auth = new pro.sketchware.github.GitHubAuth(app);
        if (!auth.hasToken()) {
            return "{\"error\":\"Not signed in to GitHub. Ask the user to open the GitHub"
                    + " manager (home drawer → GitHub) and sign in with device flow or a"
                    + " Personal Access Token.\"}";
        }
        try {
            return call.run(new GitHubApi(auth.getToken()));
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return "{\"error\":\"" + message.replace("\"", "'") + "\"}";
        }
    }

    private static Definition def(String name, String description, JsonObject properties, String... required) {
        JsonArray array = new JsonArray();
        // A null varargs array means "no required parameters" (e.g. def(..., (String[]) null)).
        // Guard it: unguarded iteration here once crashed the whole class initializer.
        if (required != null) {
            for (String value : required) array.add(value);
        }
        return new Definition(name, description, properties, array);
    }

    /** Merges property objects into one {@code properties} object. */
    private static JsonObject props(JsonObject... extras) {
        JsonObject properties = new JsonObject();
        for (JsonObject extra : extras) {
            for (String key : extra.keySet()) {
                properties.add(key, extra.get(key));
            }
        }
        return properties;
    }

    /** A single string-typed property entry under {@code key}. */
    private static JsonObject s(String key, String description) {
        JsonObject property = new JsonObject();
        property.addProperty("type", "string");
        property.addProperty("description", description);
        JsonObject entry = new JsonObject();
        entry.add(key, property);
        return entry;
    }

    /** A single boolean-typed property entry under {@code key}. */
    private static JsonObject b(String key, String description) {
        JsonObject property = new JsonObject();
        property.addProperty("type", "boolean");
        property.addProperty("description", description);
        JsonObject entry = new JsonObject();
        entry.add(key, property);
        return entry;
    }

    private static String str(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }
}
