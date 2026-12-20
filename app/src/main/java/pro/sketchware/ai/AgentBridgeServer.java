package pro.sketchware.ai;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import a.a.a.lC;
import a.a.a.wq;
import pro.sketchware.BuildConfig;

/**
 * Local HTTP bridge that makes this device's projects and the AI assistant
 * reachable to external AI agents (MCP clients, scripts, custom agents).
 *
 * <p>Plain {@link ServerSocket} + executor; endpoints documented in the
 * README: {@code /health}, {@code /api/projects[/{sc_id}]}, {@code /api/chat},
 * {@code /mcp} (JSON-RPC 2.0). Everything except {@code /health} requires
 * {@code Authorization: Bearer <token>}.</p>
 */
public final class AgentBridgeServer {

    private static final String TAG = "AgentBridge";
    private static final Gson GSON = new Gson();
    private static final int MAX_REQUEST_BYTES = 1024 * 1024;

    private static final AgentBridgeServer INSTANCE = new AgentBridgeServer();

    public static AgentBridgeServer get() {
        return INSTANCE;
    }

    private final AtomicInteger threadId = new AtomicInteger(1);
    private volatile ServerSocket serverSocket;
    private volatile boolean running;
    private volatile int port = AiSettings.DEFAULT_AGENT_PORT;
    private ExecutorService executor;
    private Thread acceptThread;
    private Context appContext;

    private AgentBridgeServer() {
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        return port;
    }

    /** Starts the bridge if enabled in {@link AiSettings}; no-op when disabled. */
    public synchronized void start(@NonNull Context context) {
        if (running) return;
        appContext = context.getApplicationContext();
        if (!AiSettings.isAgentEnabled(appContext)) return;
        int requestedPort = AiSettings.getAgentPort(appContext);
        try {
            ServerSocket socket = new ServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(requestedPort));
            serverSocket = socket;
        } catch (IOException e) {
            Log.e(TAG, "Could not bind port " + requestedPort + ": " + e.getMessage());
            return;
        }
        port = requestedPort;
        running = true;
        executor = Executors.newCachedThreadPool(r -> {
            Thread thread = new Thread(r, "AgentBridge-" + threadId.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
        acceptThread = new Thread(this::acceptLoop, "AgentBridge-Accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        Log.i(TAG, "Agent bridge listening on port " + port);
    }

    public synchronized void stop() {
        if (!running && serverSocket == null) return;
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        Log.i(TAG, "Agent bridge stopped");
    }

    /** Convenience: stop then start (applies port/token changes). */
    public synchronized void restart(@NonNull Context context) {
        stop();
        start(context);
    }

    /** Applies saved settings; called from {@link pro.sketchware.SketchApplication}. */
    public void bootstrap(@NonNull Context context) {
        if (AiSettings.isAgentEnabled(context)) {
            start(context);
        }
    }

    private void acceptLoop() {
        while (running) {
            ServerSocket socket = serverSocket;
            if (socket == null) return;
            try {
                Socket client = socket.accept();
                if (executor != null) {
                    executor.execute(() -> handleClient(client));
                } else {
                    client.close();
                }
            } catch (IOException e) {
                if (running) {
                    Log.e(TAG, "Accept failed: " + e.getMessage());
                }
                return;
            }
        }
    }

    private void handleClient(Socket client) {
        try (Socket socket = client) {
            socket.setSoTimeout(30_000);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            Request request = Request.read(in);
            if (request == null) {
                writeResponse(out, 400, "{\"error\":\"malformed request\"}");
                return;
            }

            // CORS preflight for browser-based agents.
            if ("OPTIONS".equals(request.method)) {
                writeHeaders(out, 204, 0);
                out.flush();
                return;
            }

            // /health is unauthenticated per the README contract.
            if (!"/health".equals(request.path) && !isAuthorized(request)) {
                writeResponse(out, 401,
                        "{\"error\":\"unauthorized\",\"hint\":\"Authorization: Bearer <token>\"}");
                return;
            }

            String path = request.path;
            try {
                route(request.method, path, request, out);
            } catch (Exception e) {
                Log.e(TAG, "Request failed: " + path, e);
                writeResponse(out, 500, "{\"error\":\"internal error\"}");
            }
        } catch (IOException ignored) {
            // Client disconnected mid-request; nothing to recover.
        }
    }

    private void route(String method, String path, Request request, OutputStream out)
            throws IOException {
        if ("GET".equals(method) && "/health".equals(path)) {
            JsonObject body = new JsonObject();
            body.addProperty("app", "Sketchware Pro");
            body.addProperty("version", BuildConfig.VERSION_NAME);
            body.addProperty("bridge", "1");
            writeResponse(out, 200, GSON.toJson(body));
            return;
        }

        if ("GET".equals(method) && path.startsWith("/api/projects")) {
            if (path.equals("/api/projects")) {
                List<HashMap<String, Object>> projects = lC.a();
                writeResponse(out, 200, GSON.toJson(projects));
                return;
            }
            if (path.startsWith("/api/projects/")) {
                String scId = path.substring("/api/projects/".length());
                HashMap<String, Object> project = lC.b(scId);
                if (project == null) {
                    writeResponse(out, 404, "{\"error\":\"project not found\"}");
                } else {
                    writeResponse(out, 200, GSON.toJson(project));
                }
                return;
            }
        }

        if ("POST".equals(method) && "/api/chat".equals(path)) {
            handleChat(request.body, out);
            return;
        }

        if ("POST".equals(method) && "/mcp".equals(path)) {
            handleMcp(request.body, out);
            return;
        }

        writeResponse(out, 404, "{\"error\":\"not found\"}");
    }

    // ---------------------------------------------------------------- chat

    private void handleChat(String body, OutputStream out) throws IOException {
        JsonObject json;
        try {
            json = JsonParser.parseString(body.isEmpty() ? "{}" : body).getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException e) {
            writeResponse(out, 400, "{\"error\":\"invalid JSON body\"}");
            return;
        }

        List<JsonObject> messages = new java.util.ArrayList<>();
        if (json.has("messages") && json.get("messages").isJsonArray()) {
            for (JsonElement element : json.getAsJsonArray("messages")) {
                if (element.isJsonObject()) {
                    messages.add(element.getAsJsonObject());
                }
            }
        } else if (json.has("message") && json.get("message").isJsonPrimitive()) {
            String systemPrompt = AiSettings.getSystemPrompt(appContext);
            if (systemPrompt != null && !systemPrompt.isEmpty()) {
                messages.add(AiClient.message("system", systemPrompt));
            }
            messages.add(AiClient.message("user", json.get("message").getAsString()));
        }
        if (messages.isEmpty()) {
            writeResponse(out, 400, "{\"error\":\"provide 'message' or 'messages'\"}");
            return;
        }

        try {
            String reply = AiClient.chatBlocking(appContext, messages);
            JsonObject response = new JsonObject();
            response.addProperty("reply", reply);
            writeResponse(out, 200, GSON.toJson(response));
        } catch (IOException e) {
            JsonObject response = new JsonObject();
            response.addProperty("error", e.getMessage() == null ? "AI request failed" : e.getMessage());
            writeResponse(out, 502, GSON.toJson(response));
        }
    }

    // ----------------------------------------------------------------- MCP

    private void handleMcp(String body, OutputStream out) throws IOException {
        JsonObject rpc;
        try {
            rpc = JsonParser.parseString(body).getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException e) {
            writeResponse(out, 400, "{\"jsonrpc\":\"2.0\",\"id\":null,"
                    + "\"error\":{\"code\":-32700,\"message\":\"parse error\"}}");
            return;
        }

        String method = rpc.has("method") && rpc.get("method").isJsonPrimitive()
                ? rpc.get("method").getAsString() : "";
        JsonElement id = rpc.has("id") ? rpc.get("id") : null;
        JsonObject params = rpc.has("params") && rpc.get("params").isJsonObject()
                ? rpc.getAsJsonObject("params") : new JsonObject();

        switch (method) {
            case "initialize":
                writeResponse(out, 200, rpcResult(id, initializeResult()));
                break;
            case "tools/list":
                writeResponse(out, 200, rpcResult(id, toolsListResult()));
                break;
            case "tools/call":
                writeResponse(out, 200, rpcResult(id, toolsCallResult(params)));
                break;
            case "ping":
                writeResponse(out, 200, rpcResult(id, new JsonObject()));
                break;
            default:
                writeResponse(out, 200, rpcError(id, -32601, "method not found: " + method));
                break;
        }
    }

    private JsonObject initializeResult() {
        JsonObject result = new JsonObject();
        result.addProperty("protocolVersion", "2024-11-05");
        JsonObject capabilities = new JsonObject();
        capabilities.add("tools", new JsonObject());
        result.add("capabilities", capabilities);
        JsonObject serverInfo = new JsonObject();
        serverInfo.addProperty("name", "Sketchware Pro Agent Bridge");
        serverInfo.addProperty("version", BuildConfig.VERSION_NAME);
        result.add("serverInfo", serverInfo);
        return result;
    }

    private JsonObject toolsListResult() {
        JsonObject result = new JsonObject();
        JsonArray tools = new JsonArray();

        tools.add(tool("list_projects", "List all Sketchware projects on this device",
                objectSchema(new JsonObject(), null)));
        JsonObject projectProps = new JsonObject();
        JsonObject scIdProp = new JsonObject();
        scIdProp.addProperty("type", "string");
        scIdProp.addProperty("description", "Project id (sc_id)");
        projectProps.add("sc_id", scIdProp);
        JsonArray projectRequired = new JsonArray();
        projectRequired.add("sc_id");
        tools.add(tool("get_project", "Get metadata for a single project",
                objectSchema(projectProps, projectRequired)));

        JsonObject filesProps = new JsonObject();
        filesProps.add("sc_id", stringProperty("Project id (sc_id)"));
        filesProps.add("path", stringProperty("Optional directory relative to the project root"));
        JsonArray filesRequired = new JsonArray();
        filesRequired.add("sc_id");
        tools.add(tool("list_project_files", "List files in a Sketchware project directory", objectSchema(filesProps, filesRequired)));

        JsonObject readProps = new JsonObject();
        readProps.add("sc_id", stringProperty("Project id (sc_id)"));
        readProps.add("path", stringProperty("File path relative to the project root"));
        JsonArray readRequired = new JsonArray();
        readRequired.add("sc_id");
        readRequired.add("path");
        tools.add(tool("read_project_file", "Read a UTF-8 text file inside a Sketchware project (256 KB maximum)", objectSchema(readProps, readRequired)));

        JsonObject writeProps = new JsonObject();
        writeProps.add("sc_id", stringProperty("Project id (sc_id)"));
        writeProps.add("path", stringProperty("File path relative to the project root"));
        writeProps.add("content", stringProperty("UTF-8 file content (1 MB maximum)"));
        JsonObject overwriteProp = new JsonObject();
        overwriteProp.addProperty("type", "boolean");
        overwriteProp.addProperty("description", "Must be true to replace an existing file");
        writeProps.add("overwrite", overwriteProp);
        JsonArray writeRequired = new JsonArray();
        writeRequired.add("sc_id");
        writeRequired.add("path");
        writeRequired.add("content");
        tools.add(tool("write_project_file", "Create or replace a UTF-8 text file inside a Sketchware project. Existing files require overwrite=true.", objectSchema(writeProps, writeRequired)));

        JsonObject askProps = new JsonObject();
        JsonObject messageProp = new JsonObject();
        messageProp.addProperty("type", "string");
        messageProp.addProperty("description", "Message to send to the AI assistant");
        askProps.add("message", messageProp);
        JsonArray required = new JsonArray();
        required.add("message");
        tools.add(tool("ask_ai", "Send a message to the built-in AI assistant",
                objectSchema(askProps, required)));

        JsonObject delegateProps = new JsonObject();
        delegateProps.add("role", stringProperty("Subagent focus: planner, coder, reviewer, or researcher"));
        delegateProps.add("task", stringProperty("Task and relevant context for the subagent"));
        JsonArray delegateRequired = new JsonArray();
        delegateRequired.add("role");
        delegateRequired.add("task");
        tools.add(tool("delegate_subagent", "Delegate a focused independent analysis to Stanley's configured model. This is a separate model call and may incur provider usage.", objectSchema(delegateProps, delegateRequired)));

        JsonObject fetchProps = new JsonObject();
        JsonObject urlProp = new JsonObject();
        urlProp.addProperty("type", "string");
        urlProp.addProperty("description", "Public HTTPS page URL to fetch as text");
        fetchProps.add("url", urlProp);
        JsonArray fetchRequired = new JsonArray();
        fetchRequired.add("url");
        tools.add(tool("fetch_url", "Fetch a public HTTPS page for internet research. Private/local hosts and redirects are blocked.",
                objectSchema(fetchProps, fetchRequired)));

        result.add("tools", tools);
        return result;
    }

    private static JsonObject stringProperty(String description) {
        JsonObject property = new JsonObject();
        property.addProperty("type", "string");
        property.addProperty("description", description);
        return property;
    }

    private static JsonObject tool(String name, String description, JsonObject inputSchema) {
        JsonObject tool = new JsonObject();
        tool.addProperty("name", name);
        tool.addProperty("description", description);
        tool.add("inputSchema", inputSchema);
        return tool;
    }

    private static JsonObject objectSchema(JsonObject properties, JsonArray required) {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);
        if (required != null && required.size() > 0) {
            schema.add("required", required);
        }
        return schema;
    }

    private JsonObject toolsCallResult(JsonObject params) {
        String name = params.has("name") && params.get("name").isJsonPrimitive()
                ? params.get("name").getAsString() : "";
        JsonObject arguments = params.has("arguments") && params.get("arguments").isJsonObject()
                ? params.getAsJsonObject("arguments") : new JsonObject();

        String text;
        boolean isError = false;
        switch (name) {
            case "list_projects":
                text = GSON.toJson(lC.a());
                break;
            case "get_project": {
                String scId = arguments.has("sc_id") ? arguments.get("sc_id").getAsString() : "";
                HashMap<String, Object> project = scId.isEmpty() ? null : lC.b(scId);
                if (project == null) {
                    text = "project not found: " + scId;
                    isError = true;
                } else {
                    text = GSON.toJson(project);
                }
                break;
            }
            case "ask_ai": {
                String message = arguments.has("message")
                        ? arguments.get("message").getAsString() : "";
                if (message.isEmpty()) {
                    text = "missing 'message' argument";
                    isError = true;
                } else {
                    try {
                        String systemPrompt = AiSettings.getSystemPrompt(appContext);
                        List<JsonObject> messages = new java.util.ArrayList<>();
                        if (systemPrompt != null && !systemPrompt.isEmpty()) {
                            messages.add(AiClient.message("system", systemPrompt));
                        }
                        messages.add(AiClient.message("user", message));
                        text = AiClient.chatBlocking(appContext, messages);
                    } catch (IOException e) {
                        text = e.getMessage() == null ? "AI request failed" : e.getMessage();
                        isError = true;
                    }
                }
                break;
            }
            case "list_project_files":
            case "read_project_file":
            case "write_project_file": {
                try {
                    String scId = arguments.has("sc_id") ? arguments.get("sc_id").getAsString() : "";
                    if ("list_project_files".equals(name)) {
                        String path = arguments.has("path") ? arguments.get("path").getAsString() : "";
                        text = listProjectFiles(scId, path);
                    } else if ("read_project_file".equals(name)) {
                        String path = arguments.has("path") ? arguments.get("path").getAsString() : "";
                        text = readProjectFile(scId, path);
                    } else {
                        String path = arguments.has("path") ? arguments.get("path").getAsString() : "";
                        String content = arguments.has("content") ? arguments.get("content").getAsString() : "";
                        boolean overwrite = arguments.has("overwrite") && arguments.get("overwrite").getAsBoolean();
                        text = writeProjectFile(scId, path, content, overwrite);
                    }
                } catch (IOException | IllegalArgumentException e) {
                    text = e.getMessage() == null ? "Project file operation failed" : e.getMessage();
                    isError = true;
                }
                break;
            }
            case "delegate_subagent": {
                String role = arguments.has("role") ? arguments.get("role").getAsString().trim().toLowerCase(java.util.Locale.ROOT) : "";
                String task = arguments.has("task") ? arguments.get("task").getAsString().trim() : "";
                if (!("planner".equals(role) || "coder".equals(role) || "reviewer".equals(role) || "researcher".equals(role))) {
                    text = "role must be planner, coder, reviewer, or researcher";
                    isError = true;
                } else if (task.isEmpty() || task.length() > 8000) {
                    text = "task must be between 1 and 8000 characters";
                    isError = true;
                } else {
                    try {
                        text = askSubagent(role, task);
                    } catch (IOException e) {
                        text = e.getMessage() == null ? "subagent call failed" : e.getMessage();
                        isError = true;
                    }
                }
                break;
            }
            case "fetch_url": {
                String url = arguments.has("url") && arguments.get("url").isJsonPrimitive()
                        ? arguments.get("url").getAsString() : "";
                try {
                    text = fetchPublicPage(url);
                } catch (IOException | IllegalArgumentException e) {
                    text = e.getMessage() == null ? "Page fetch failed" : e.getMessage();
                    isError = true;
                }
                break;
            }
            default:
                text = "unknown tool: " + name;
                isError = true;
                break;
        }

        JsonObject contentItem = new JsonObject();
        contentItem.addProperty("type", "text");
        contentItem.addProperty("text", text);
        JsonArray content = new JsonArray();
        content.add(contentItem);

        JsonObject result = new JsonObject();
        result.add("content", content);
        result.addProperty("isError", isError);
        return result;
    }

    private String askSubagent(String role, String task) throws IOException {
        String roleInstruction;
        switch (role) {
            case "planner": roleInstruction = "Break the task into a clear, ordered implementation plan. Identify dependencies and risks."; break;
            case "coder": roleInstruction = "Propose a focused implementation with concrete code or file-level changes. Do not claim changes were applied."; break;
            case "reviewer": roleInstruction = "Independently review the task or proposed changes for defects, security risks, and missing tests."; break;
            default: roleInstruction = "Research the task using only supplied context. Separate verified facts from assumptions."; break;
        }
        List<JsonObject> messages = new java.util.ArrayList<>();
        messages.add(AiClient.message("system", "You are Stanley's " + role + " subagent. " + roleInstruction
                + " You do not have direct tools; never claim to browse the web or modify project files."));
        messages.add(AiClient.message("user", task));
        return AiClient.chatBlocking(appContext, messages);
    }

    private static File projectRoot(String scId) throws IOException {
        if (scId == null || scId.trim().isEmpty() || lC.b(scId) == null)
            throw new IllegalArgumentException("project not found");
        File root = new File(wq.getAbsolutePathOf(wq.b), scId).getCanonicalFile();
        File projects = new File(wq.getAbsolutePathOf(wq.b)).getCanonicalFile();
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

    private static String listProjectFiles(String scId, String relative) throws IOException {
        File root = projectRoot(scId);
        File directory = resolveProjectPath(root, relative, true);
        if (!directory.isDirectory()) throw new IllegalArgumentException("directory not found");
        File[] files = directory.listFiles();
        if (files == null) throw new IOException("could not list directory");
        java.util.Arrays.sort(files, java.util.Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        StringBuilder out = new StringBuilder();
        int count = Math.min(files.length, 200);
        for (int i = 0; i < count; i++) {
            File file = files[i];
            out.append(file.isDirectory() ? "DIR  " : "FILE ")
                    .append(file.getName());
            if (file.isFile()) out.append(" (" ).append(file.length()).append(" bytes)");
            out.append('\n');
        }
        if (files.length > count) out.append("... truncated; 200 of ").append(files.length).append(" entries shown");
        return out.length() == 0 ? "(empty directory)" : out.toString();
    }

    private static String readProjectFile(String scId, String relative) throws IOException {
        File file = resolveProjectPath(projectRoot(scId), relative, false);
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

    private static String writeProjectFile(String scId, String relative, String content, boolean overwrite)
            throws IOException {
        if (content == null) throw new IllegalArgumentException("content is required");
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        if (data.length > 1024 * 1024) throw new IllegalArgumentException("file exceeds 1 MB write limit");
        File root = projectRoot(scId);
        File file = resolveProjectPath(root, relative, false);
        if (file.isDirectory()) throw new IllegalArgumentException("target is a directory");
        if (file.exists() && !overwrite) throw new IllegalArgumentException("file exists; pass overwrite=true to replace it");
        File parent = file.getParentFile();
        if (parent == null || (!parent.exists() && !parent.mkdirs())) throw new IOException("could not create parent directory");
        // Re-check canonical containment after creating directories to guard symlinked parent paths.
        file = resolveProjectPath(root, relative, false);
        if (file.exists() && !overwrite) throw new IllegalArgumentException("file exists; pass overwrite=true to replace it");
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(data);
            out.getFD().sync();
        }
        return "Saved " + relative + " (" + data.length + " bytes)";
    }

    /** Fetches a public HTTPS text page for MCP clients; local/private targets are rejected. */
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
            String type = body.contentType() == null ? "" : body.contentType().toString().toLowerCase(java.util.Locale.ROOT);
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
                return "URL: " + rawUrl.trim() + "\\nHTTP " + response.code() + "\\n\\n"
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
        // IPv6 unique-local, documentation, and IPv4-mapped ranges are not routable public web targets.
        boolean mappedIpv4 = true;
        for (int i = 0; i < 10; i++) mappedIpv4 &= b[i] == 0;
        mappedIpv4 &= (b[10] & 255) == 255 && (b[11] & 255) == 255;
        return !mappedIpv4 && (b[0] & 0xfe) != 0xfc && !((b[0] & 255) == 0x20 && (b[1] & 255) == 0x01
                && (b[2] & 255) == 0x0d && (b[3] & 255) == 0xb8);
    }

    private static String rpcResult(JsonElement id, JsonObject result) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        if (id != null) {
            response.add("id", id);
        }
        response.add("result", result);
        return GSON.toJson(response);
    }

    private static String rpcError(JsonElement id, int code, String message) {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        if (id != null) {
            response.add("id", id);
        }
        response.add("error", error);
        return GSON.toJson(response);
    }

    // ------------------------------------------------------------- helpers

    private boolean isAuthorized(Request request) {
        Context context = appContext;
        if (context == null) return false;
        String expected = AiSettings.getAgentToken(context);

        String header = request.headers.get("authorization");
        String provided = null;
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            provided = header.substring(7).trim();
        }
        if (provided == null) {
            provided = request.headers.get("x-api-key");
        }
        if (provided == null) return false;
        return constantTimeEquals(expected, provided);
    }

    private static boolean constantTimeEquals(String expected, String provided) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeHeaders(OutputStream out, int status, int contentLength)
            throws IOException {
        String reason = status == 200 ? "OK"
                : status == 204 ? "No Content"
                : status == 400 ? "Bad Request"
                : status == 401 ? "Unauthorized"
                : status == 404 ? "Not Found"
                : status == 502 ? "Bad Gateway"
                : status == 500 ? "Internal Server Error" : "";
        String head = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + contentLength + "\r\n"
                + "Connection: close\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Headers: Content-Type, Authorization, X-Api-Key\r\n"
                + "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
                + "\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
    }

    private static void writeResponse(OutputStream out, int status, String json)
            throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        writeHeaders(out, status, bytes.length);
        out.write(bytes);
        out.flush();
    }

    private static final class Request {
        final String method;
        final String path;
        final Map<String, String> headers;
        final String body;

        Request(String method, String path, Map<String, String> headers, String body) {
            this.method = method;
            this.path = path;
            this.headers = headers;
            this.body = body;
        }

        @Nullable
        static Request read(InputStream in) throws IOException {
            ByteArrayOutputStream headBuffer = new ByteArrayOutputStream();
            byte[] tail = new byte[4];
            boolean terminated = false;
            // Read until the CRLFCRLF header terminator.
            while (!terminated) {
                int current = in.read();
                if (current == -1) return null;
                headBuffer.write(current);
                if (headBuffer.size() > 64 * 1024) return null;
                tail[0] = tail[1];
                tail[1] = tail[2];
                tail[2] = tail[3];
                tail[3] = (byte) current;
                terminated = headBuffer.size() >= 4
                        && tail[0] == '\r' && tail[1] == '\n'
                        && tail[2] == '\r' && tail[3] == '\n';
            }
            if (headBuffer.size() == 0) return null;

            String[] lines = headBuffer.toString("US-ASCII").split("\r\n");
            if (lines.length == 0) return null;
            String[] requestLine = lines[0].split(" ");
            if (requestLine.length < 2) return null;
            String method = requestLine[0];
            String target = requestLine[1];
            String path = target;
            int query = path.indexOf('?');
            if (query >= 0) path = path.substring(0, query);

            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon > 0) {
                    headers.put(lines[i].substring(0, colon).trim().toLowerCase(),
                            lines[i].substring(colon + 1).trim());
                }
            }

            int contentLength = 0;
            String lengthHeader = headers.get("content-length");
            if (lengthHeader != null) {
                try {
                    contentLength = Integer.parseInt(lengthHeader);
                } catch (NumberFormatException ignored) {
                }
            }
            if (contentLength < 0 || contentLength > MAX_REQUEST_BYTES) return null;

            byte[] bodyBytes = new byte[contentLength];
            int read = 0;
            while (read < contentLength) {
                int n = in.read(bodyBytes, read, contentLength - read);
                if (n == -1) break;
                read += n;
            }
            String body = new String(bodyBytes, 0, read, StandardCharsets.UTF_8);
            return new Request(method, path, headers, body);
        }
    }
}
