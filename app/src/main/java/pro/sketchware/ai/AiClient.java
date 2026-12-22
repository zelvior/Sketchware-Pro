package pro.sketchware.ai;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.List;
import java.util.Map;

import pro.sketchware.utility.Network;

/**
 * Minimal OpenAI-compatible chat client. Works against any provider that
 * implements {@code POST /chat/completions} (OpenAI, OpenRouter, Groq, Ollama, ...).
 *
 * <p>The response body is parsed on the main thread by {@link Network}, which
 * returns the body for any HTTP status and {@code null} only on network failure.</p>
 */
public final class AiClient {

    public interface Callback {
        void onSuccess(@NonNull String content);

        void onError(@NonNull String message);
    }

    private AiClient() {
    }

    /**
     * Sends a chat completion request with the given conversation messages.
     *
     * @param context  used to read {@link AiSettings}
     * @param messages conversation including the leading system message;
     *                 each element must be a {@code {"role": ..., "content": ...}} object
     * @param callback invoked on the main thread
     */
    public static void chat(@NonNull Context context, @NonNull List<JsonObject> messages,
                            @NonNull Callback callback) {
        String baseUrl = AiSettings.getBaseUrl(context);
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        String url = baseUrl + "/chat/completions";

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", AiSettings.getModel(context));
        requestBody.addProperty("stream", false);
        JsonArray messageArray = new JsonArray();
        for (JsonObject message : messages) {
            messageArray.add(message);
        }
        requestBody.add("messages", messageArray);

        // Content-Type comes from the JSON RequestBody built by Network.
        String apiKey = AiSettings.getApiKey(context);
        Map<String, String> headers = new java.util.HashMap<>();
        if (!apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey);
        }

        new Network().post(url, headers, requestBody.toString(), response -> {
            if (response == null) {
                callback.onError("Network request failed. Check your connection and base URL.");
                return;
            }
            try {
                callback.onSuccess(parseReply(response));
            } catch (AiException e) {
                callback.onError(e.getMessage());
            } catch (JsonSyntaxException e) {
                callback.onError("The AI provider returned an unreadable response.");
            }
        });
    }

    /**
     * Extracts {@code choices[0].message.content} from a chat completion body,
     * or throws an {@link AiException} carrying the provider's error message.
     */
    @NonNull
    private static String parseReply(@NonNull String body) throws AiException {
        JsonObject root;
        try {
            root = JsonParser.parseString(body).getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException e) {
            throw new AiException("The AI provider returned an unreadable response.");
        }

        JsonElement error = root.get("error");
        if (error != null) {
            if (error.isJsonObject()) {
                JsonElement message = error.getAsJsonObject().get("message");
                if (message != null && message.isJsonPrimitive()) {
                    throw new AiException(message.getAsString());
                }
            } else if (error.isJsonPrimitive()) {
                throw new AiException(error.getAsString());
            }
            throw new AiException("The AI provider reported an unknown error.");
        }

        JsonElement choices = root.get("choices");
        if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().size() == 0) {
            throw new AiException("The AI provider response contained no choices.");
        }
        JsonObject first = choices.getAsJsonArray().get(0).getAsJsonObject();
        JsonElement message = first.get("message");
        if (message == null || !message.isJsonObject()) {
            throw new AiException("The AI provider response contained no message.");
        }
        JsonElement content = message.getAsJsonObject().get("content");
        if (content == null || !content.isJsonPrimitive()) {
            throw new AiException("The AI provider message had no content.");
        }
        return content.getAsString();
    }

    /**
     * Blocking variant used by the agent bridge (runs on a worker thread).
     *
     * @return the assistant reply content
     * @throws java.io.IOException on network failure or provider error
     *                             (message carries the provider's error text)
     */
    @NonNull
    public static String chatBlocking(@NonNull Context context, @NonNull List<JsonObject> messages)
            throws java.io.IOException {
        String baseUrl = AiSettings.getBaseUrl(context);
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", AiSettings.getModel(context));
        requestBody.addProperty("stream", false);
        JsonArray messageArray = new JsonArray();
        for (JsonObject message : messages) {
            messageArray.add(message);
        }
        requestBody.add("messages", messageArray);

        String apiKey = AiSettings.getApiKey(context);
        okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .url(baseUrl + "/chat/completions")
                .post(okhttp3.RequestBody.create(requestBody.toString(),
                        okhttp3.MediaType.parse("application/json; charset=utf-8")));
        if (!apiKey.isEmpty()) {
            requestBuilder.header("Authorization", "Bearer " + apiKey);
        }

        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build();

        try (okhttp3.Response response = client.newCall(requestBuilder.build()).execute()) {
            String body = response.body() != null ? response.body().string() : "";
            try {
                return parseReply(body);
            } catch (AiException e) {
                throw new java.io.IOException(e.getMessage());
            }
        }
    }

    /**
     * Fetches the provider's model list ({@code GET /models}, OpenAI-compatible).
     * Runs on a worker thread.
     *
     * @return model ids, possibly empty
     * @throws java.io.IOException on network failure or a non-2xx provider reply
     */
    @NonNull
    public static java.util.List<String> fetchModels(@NonNull String baseUrl, @NonNull String apiKey)
            throws java.io.IOException {
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .url(baseUrl + "/models")
                .get();
        if (!apiKey.isEmpty()) {
            requestBuilder.header("Authorization", "Bearer " + apiKey);
        }

        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build();

        try (okhttp3.Response response = client.newCall(requestBuilder.build()).execute()) {
            String body = response.body() != null ? response.body().string() : "";
            if (!response.isSuccessful()) {
                throw new java.io.IOException("HTTP " + response.code());
            }
            java.util.List<String> models = new java.util.ArrayList<>();
            try {
                JsonObject root = JsonParser.parseString(body).getAsJsonObject();
                if (root.has("data") && root.get("data").isJsonArray()) {
                    for (JsonElement element : root.getAsJsonArray("data")) {
                        if (element.isJsonObject()) {
                            JsonObject model = element.getAsJsonObject();
                            if (model.has("id") && model.get("id").isJsonPrimitive()) {
                                models.add(model.get("id").getAsString());
                            }
                        }
                    }
                }
            } catch (JsonSyntaxException | IllegalStateException e) {
                throw new java.io.IOException("unreadable /models response");
            }
            return models;
        }
    }

    /** Builds the standard message objects used by {@link #chat}. */
    @NonNull
    public static JsonObject message(@NonNull String role, @NonNull String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    /** One observed step of the agent loop, surfaced to the UI as a status line. */
    public interface StepListener {
        void onStep(int step, @NonNull String toolName, @NonNull String detail);
    }

    /** Cooperative cancellation hook checked before every model turn and tool call. */
    public interface StopCheck {
        boolean shouldStop();
    }

    /**
     * Runs an in-app agentic loop: send the conversation with the tool schemas, let the
     * model call tools, execute them via {@link AgentTools}, feed the results back, and repeat
     * until the model produces a plain-text answer or the run is cancelled.
     *
     * <p>There is no step limit: {@code maxSteps <= 0} runs until the model finishes.
     * A positive {@code maxSteps} is a legacy safety cap. The only automatic stop is
     * a stuck-loop guard: the exact same tool call repeated three times in a row.
     *
     * <p>Providers without tool support fall back to a single text reply (no {@code tool_calls}).
     * Runs on a worker thread.</p>
     *
     * @return the model's final text answer; never empty
     * @throws java.io.IOException on network/provider failure
     */
    @NonNull
    public static String runAgentLoop(@NonNull Context context, @NonNull List<JsonObject> messages,
                                      int maxSteps, @Nullable StepListener listener,
                                      @Nullable StopCheck stopCheck)
            throws java.io.IOException {
        List<JsonObject> transcript = new java.util.ArrayList<>(messages);
        int cap = maxSteps <= 0 ? Integer.MAX_VALUE : Math.max(1, maxSteps);
        String lastCallKey = null;
        int repeats = 0;
        int step = 0;
        while (step < cap) {
            if (stopCheck != null && stopCheck.shouldStop()) {
                return "(stopped by user)";
            }
            AgentStepResponse response = stepOrFallback(context, transcript);
            if (response.toolCalls.isEmpty()) {
                String content = response.content == null ? "" : response.content.trim();
                return content.isEmpty()
                        ? "(The model returned an empty reply — please try again.)"
                        : content;
            }
            step++; // one model turn = one step

            // Append the assistant message with its tool calls, then one tool result per call.
            JsonObject assistant = new JsonObject();
            assistant.addProperty("role", "assistant");
            if (response.content != null && !response.content.trim().isEmpty()) {
                assistant.addProperty("content", response.content);
            }
            com.google.gson.JsonArray calls = new com.google.gson.JsonArray();
            for (AgentToolCall call : response.toolCalls) calls.add(call.toJson());
            assistant.add("tool_calls", calls);
            transcript.add(assistant);

            for (AgentToolCall call : response.toolCalls) {
                if (stopCheck != null && stopCheck.shouldStop()) {
                    return "(stopped by user)";
                }
                // Stuck-loop guard: identical tool + arguments three times in a row
                // means the run is not making progress; stop instead of spinning.
                String callKey = call.name + " " + call.arguments;
                if (callKey.equals(lastCallKey)) {
                    repeats++;
                } else {
                    lastCallKey = callKey;
                    repeats = 1;
                }
                if (repeats >= 3) {
                    return "(Stopped: the same tool call ("
                            + call.name + ") repeated three times with identical arguments and the "
                            + "run was not making progress. Please retry with a different approach.)";
                }

                pro.sketchware.ai.tools.AgentTools.Result result =
                        pro.sketchware.ai.tools.AgentTools.execute(context, call.name, call.arguments);
                if (listener != null && !call.name.isEmpty()) {
                    listener.onStep(step, call.name, call.arguments.toString());
                }
                JsonObject toolMsg = new JsonObject();
                toolMsg.addProperty("role", "tool");
                toolMsg.addProperty("tool_call_id", call.id);
                toolMsg.addProperty("name", call.name);
                toolMsg.addProperty("content", result.text);
                transcript.add(toolMsg);
            }
        }
        // Legacy cap reached: ask for a final wrap-up without more tools.
        AgentStepResponse wrapUp = stepOrFallback(context, transcript);
        String content = wrapUp.content == null ? "" : wrapUp.content.trim();
        return content.isEmpty() ? "(stopped at step limit)" : content;
    }

    /**
     * One agent step, degrading to a plain text answer when the provider
     * rejects tool calling entirely (instead of returning nothing).
     */
    @NonNull
    private static AgentStepResponse stepOrFallback(@NonNull Context context, @NonNull List<JsonObject> transcript)
            throws java.io.IOException {
        try {
            return agentStep(context, transcript);
        } catch (ToolsUnsupportedException e) {
            AgentStepResponse response = new AgentStepResponse();
            response.content = chatBlocking(context, transcript)
                    + "\n\n_(This provider does not support tool calls — answered without acting.)_";
            return response;
        }
    }

    /** One chat-completion request that also carries the tool schemas. */
    private static AgentStepResponse agentStep(@NonNull Context context, @NonNull List<JsonObject> transcript)
            throws java.io.IOException {
        String baseUrl = AiSettings.getBaseUrl(context);
        if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", AiSettings.getModel(context));
        requestBody.addProperty("stream", false);
        com.google.gson.JsonArray messageArray = new com.google.gson.JsonArray();
        for (JsonObject message : transcript) messageArray.add(message);
        requestBody.add("messages", messageArray);
        requestBody.add("tools", pro.sketchware.ai.tools.AgentTools.openAiTools());

        okhttp3.Request.Builder builder = new okhttp3.Request.Builder()
                .url(baseUrl + "/chat/completions")
                .post(okhttp3.RequestBody.create(requestBody.toString(),
                        okhttp3.MediaType.parse("application/json; charset=utf-8")));
        String apiKey = AiSettings.getApiKey(context);
        if (!apiKey.isEmpty()) builder.header("Authorization", "Bearer " + apiKey);

        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(180, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        try (okhttp3.Response response = client.newCall(builder.build()).execute()) {
            String body = response.body() != null ? response.body().string() : "";
            return parseAgentStep(body, response.code());
        }
    }

    /** Parses a response into either a final {@code content} answer or a set of {@code tool_calls}. */
    private static AgentStepResponse parseAgentStep(@NonNull String body, int httpCode) throws java.io.IOException {
        JsonObject root;
        try {
            root = JsonParser.parseString(body).getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException e) {
            if (httpCode >= 400) throw new java.io.IOException("Provider error: " + body);
            throw new java.io.IOException("The AI provider returned an unreadable response.");
        }
        JsonElement error = root.get("error");
        if (error != null) {
            String message = error.isJsonObject() && error.getAsJsonObject().has("message")
                    ? error.getAsJsonObject().get("message").getAsString() : root.toString();
            // A 4xx that mentions tools/schema means this provider lacks tool
            // support; surface a typed signal so the caller can retry without
            // tools instead of silently returning nothing.
            if (httpCode < 500 && message.toLowerCase(java.util.Locale.ROOT).contains("tool")) {
                throw new ToolsUnsupportedException(message);
            }
            throw new java.io.IOException("Provider error: " + message);
        }
        JsonElement choices = root.get("choices");
        if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().size() == 0)
            throw new java.io.IOException("The AI provider response contained no choices.");
        JsonObject first = choices.getAsJsonArray().get(0).getAsJsonObject();
        JsonObject message = first.has("message") && first.get("message").isJsonObject()
                ? first.getAsJsonObject("message") : new JsonObject();

        AgentStepResponse result = new AgentStepResponse();
        if (message.has("content") && message.get("content").isJsonPrimitive())
            result.content = message.get("content").getAsString();
        if (message.has("tool_calls") && message.get("tool_calls").isJsonArray()) {
            for (JsonElement element : message.getAsJsonArray("tool_calls")) {
                if (!element.isJsonObject()) continue;
                JsonObject call = element.getAsJsonObject();
                String name = call.has("function") && call.get("function").isJsonObject()
                        ? call.getAsJsonObject("function").get("name").getAsString() : "";
                // The OpenAI spec sends `arguments` as a JSON-encoded STRING; some
                // providers send a JSON object. Using toString() on the string form
                // wraps it in extra quotes and silently drops every argument — which
                // made tools run empty over and over (phantom steps). Handle both.
                String argsJson = "{}";
                if (call.has("function") && call.get("function").isJsonObject()) {
                    JsonElement argsElement = call.getAsJsonObject("function").get("arguments");
                    if (argsElement != null && argsElement.isJsonPrimitive()) {
                        argsJson = argsElement.getAsString();
                    } else if (argsElement != null) {
                        argsJson = argsElement.toString();
                    }
                }
                result.toolCalls.add(new AgentToolCall(
                        call.has("id") ? call.get("id").getAsString() : name,
                        name, parseArgs(argsJson)));
            }
        }
        return result;
    }

    /** When the provider rejects the tools parameter, degrade to a plain content-only reply. */
    private static final class ToolsUnsupportedException extends java.io.IOException {
        ToolsUnsupportedException(String message) {
            super(message);
        }
    }

    private static JsonObject parseArgs(String argsJson) {
        if (argsJson == null || argsJson.trim().isEmpty()) return new JsonObject();
        try {
            JsonElement parsed = JsonParser.parseString(argsJson.trim());
            if (parsed != null && parsed.isJsonObject()) return parsed.getAsJsonObject();
            // Some providers double-encode: a JSON string containing JSON.
            if (parsed != null && parsed.isJsonPrimitive() && parsed.getAsJsonPrimitive().isString()) {
                JsonElement inner = JsonParser.parseString(parsed.getAsString());
                if (inner != null && inner.isJsonObject()) return inner.getAsJsonObject();
            }
            return new JsonObject();
        } catch (JsonSyntaxException | IllegalStateException e) {
            return new JsonObject();
        }
    }

    private static final class AgentStepResponse {
        String content;
        final java.util.List<AgentToolCall> toolCalls = new java.util.ArrayList<>();
    }

    private static final class AgentToolCall {
        final String id;
        final String name;
        final JsonObject arguments;

        AgentToolCall(String id, String name, JsonObject arguments) {
            this.id = id;
            this.name = name;
            this.arguments = arguments;
        }

        com.google.gson.JsonObject toJson() {
            JsonObject call = new JsonObject();
            call.addProperty("id", id);
            call.addProperty("type", "function");
            JsonObject function = new JsonObject();
            function.addProperty("name", name);
            function.addProperty("arguments", arguments.toString());
            call.add("function", function);
            return call;
        }
    }

    private static final class AiException extends Exception {
        AiException(String message) {
            super(message);
        }
    }
}
