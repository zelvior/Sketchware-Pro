package pro.sketchware.ai;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs Stanley's agent loop off the UI thread so backgrounding or closing the
 * chat screen does not stop the work. The active transcript is persisted after
 * every step; if the process is killed mid-run, the next launch offers to
 * resume it (see {@link #resumeIfPending}).
 */
public final class AgentTaskManager {

    public interface Listener {
        void onStep(int step, @NonNull String toolName);

        void onFinished(@NonNull String reply);

        void onError(@NonNull String message);
    }

    private static final String TAG = "AgentTask";
    private static final String PREFS = "agent_task";
    private static final String KEY_ACTIVE = "active";
    private static final String KEY_GOAL = "goal";
    private static final String KEY_TRANSCRIPT = "transcript";
    private static final String KEY_REPLY = "reply";
    /** 0 = no step limit: the loop runs until the model finishes or the user stops it. */
    private static final int MAX_STEPS = 0;

    private static final Gson GSON = new Gson();
    private static final AgentTaskManager INSTANCE = new AgentTaskManager();
    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor(r -> {
                Thread thread = new Thread(r, "Stanley-AgentTask");
                thread.setDaemon(true);
                return thread;
            });

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Listener listener;
    private volatile boolean stopRequested;
    private volatile Context appContext;
    private volatile int currentStep;
    private volatile String currentTool;

    private AgentTaskManager() {
    }

    public static AgentTaskManager get() {
        return INSTANCE;
    }

    public boolean isRunning() {
        return running.get();
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    public int getCurrentStep() {
        return currentStep;
    }

    @Nullable
    public String getCurrentTool() {
        return currentTool;
    }

    /**
     * Starts a background agent run. Safe to call from any thread; a run already
     * in progress is left alone.
     */
    public void start(@NonNull Context context, @NonNull List<JsonObject> requestMessages) {
        if (running.get()) return;
        running.set(true);
        stopRequested = false;
        appContext = context.getApplicationContext();
        currentStep = 0;
        currentTool = null;

        String goal = extractGoal(requestMessages);
        saveState(context, goal, requestMessages, null);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ACTIVE, true).apply();

        EXECUTOR.execute(() -> {
            List<JsonObject> messages = requestMessages;
            try {
                String reply = AiClient.runAgentLoop(appContext, messages, MAX_STEPS,
                        (step, tool, detail) -> {
                            currentStep = step;
                            currentTool = tool;
                            Listener current = listener;
                            if (current != null) current.onStep(step, tool);
                        },
                        this::isStopRequested);
                saveState(appContext, goal, messages, reply);
                finish(reply);
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Agent run failed" : e.getMessage();
                saveState(appContext, goal, messages, message);
                Listener current = listener;
                if (current != null) current.onError(message);
                markInactive(context);
            }
        });
    }

    /** Asks the active run to stop before its next model turn or tool call. */
    public void cancel() {
        stopRequested = true;
    }

    /** Cooperative stop flag consumed by the agent loop. */
    public boolean isStopRequested() {
        return stopRequested;
    }

    private void finish(String reply) {
        running.set(false);
        Listener current = listener;
        if (current != null) current.onFinished(reply);
        markInactive(appContext);
    }

    private void markInactive(Context context) {
        running.set(false);
        if (context != null) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_ACTIVE, false).apply();
        }
    }

    // ------------------------------------------------------- persistence

    private static String extractGoal(List<JsonObject> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            JsonObject message = messages.get(i);
            if (message.has("role") && "user".equals(message.get("role").getAsString())
                    && message.has("content") && message.get("content").isJsonPrimitive()) {
                String content = message.get("content").getAsString().trim();
                return content.length() > 80 ? content.substring(0, 80) + "…" : content;
            }
        }
        return "Stanley task";
    }

    /** Persists the transcript (or a final reply) to {@code filesDir/agent/task.json}. */
    private static void saveState(Context context, String goal, List<JsonObject> transcript, String reply) {
        try {
            File dir = new File(context.getFilesDir(), "agent");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            JsonObject state = new JsonObject();
            state.addProperty("goal", goal);
            JsonArray array = new JsonArray();
            for (JsonObject message : transcript) array.add(message);
            state.add("transcript", array);
            if (reply != null) state.addProperty("reply", reply);
            try (FileOutputStream out = new FileOutputStream(new File(dir, "task.json"))) {
                out.write(GSON.toJson(state).getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
        } catch (IOException e) {
            android.util.Log.w(TAG, "Could not persist agent task", e);
        }
    }

    /** True when a persisted task is still marked active (interrupted mid-run). */
    public static boolean hasPending(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ACTIVE, false);
    }

    /** Loads the persisted transcript (null if none or corrupt). */
    @Nullable
    private static List<JsonObject> loadTranscript(Context context) {
        File file = new File(context.getFilesDir(), "agent/task.json");
        if (!file.isFile()) return null;
        try {
            JsonObject state = JsonParser.parseString(
                    new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (!state.has("transcript") || !state.get("transcript").isJsonArray()) return null;
            List<JsonObject> messages = new ArrayList<>();
            for (JsonElement element : state.getAsJsonArray("transcript")) {
                if (element.isJsonObject()) messages.add(element.getAsJsonObject());
            }
            return messages.isEmpty() ? null : messages;
        } catch (Exception e) {
            android.util.Log.w(TAG, "Could not read persisted agent task", e);
            return null;
        }
    }

    /**
     * Resumes a persisted interrupted task. Called at app launch; no-op when there
     * is nothing to resume or the bridge service is not running the task.
     */
    public void resumeIfPending(@NonNull Context context) {
        if (running.get()) return;
        List<JsonObject> messages = loadTranscript(context);
        if (messages == null || !hasPending(context)) return;
        start(context, messages);
    }

    /** Boots the resume path: {@code SketchApplication} and the service both call this. */
    public static void bootstrap(@NonNull Context context) {
        if (!hasPending(context)) return;
        try {
            context.startForegroundService(new Intent(context, AgentBridgeService.class)
                    .setAction("resume"));
        } catch (Exception ignored) {
            get().resumeIfPending(context);
        }
    }
}
