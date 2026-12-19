package pro.sketchware.ai;

import android.content.Context;

import androidx.annotation.NonNull;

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

    /** Builds the standard message objects used by {@link #chat}. */
    @NonNull
    public static JsonObject message(@NonNull String role, @NonNull String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    private static final class AiException extends Exception {
        AiException(String message) {
            super(message);
        }
    }
}
