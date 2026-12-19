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
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import a.a.a.lC;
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

        JsonObject askProps = new JsonObject();
        JsonObject messageProp = new JsonObject();
        messageProp.addProperty("type", "string");
        messageProp.addProperty("description", "Message to send to the AI assistant");
        askProps.add("message", messageProp);
        JsonArray required = new JsonArray();
        required.add("message");
        tools.add(tool("ask_ai", "Send a message to the built-in AI assistant",
                objectSchema(askProps, required)));

        result.add("tools", tools);
        return result;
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
