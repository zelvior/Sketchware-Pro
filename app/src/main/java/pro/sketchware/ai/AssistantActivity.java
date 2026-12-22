package pro.sketchware.ai;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import a.a.a.lC;
import a.a.a.MapUtils;
import a.a.a.wq;
import io.noties.markwon.Markwon;
import mod.hey.studios.util.Helper;
import pro.sketchware.R;
import pro.sketchware.ai.tools.AgentTools;
import pro.sketchware.databinding.ActivityAiAssistantBinding;
import pro.sketchware.databinding.ItemAiMessageBinding;
import pro.sketchware.utility.SketchwareUtil;

/**
 * Built-in Generative AI chat assistant. Conversations are persisted locally
 * and sent to the OpenAI-compatible endpoint configured in
 * {@link AiSettingsActivity}.
 */
public class AssistantActivity extends BaseAppCompatActivity {

    private static final String PREFS_HISTORY = "ai_chat_history";
    private static final String KEY_HISTORY = "history";
    private static final int MAX_HISTORY_MESSAGES = 100;

    private ActivityAiAssistantBinding binding;
    private ChatAdapter adapter;
    private Markwon markwon;
    private final List<Message> messages = new ArrayList<>();
    private boolean awaitingReply;
    private boolean agentMode;
    private volatile boolean stopRequested;
    private java.util.concurrent.ExecutorService agentExecutor;
    private String sc_id;
    private String launchOrigin;
    private long runStartTime;
    private final Handler elapsedTicker = new Handler(Looper.getMainLooper());
    private final Runnable elapsedTick = new Runnable() {
        @Override
        public void run() {
            if (!awaitingReply || isFinishing() || isDestroyed()) return;
            long seconds = (System.currentTimeMillis() - runStartTime) / 1000;
            CharSequence base = binding.stepStatus.getText();
            String text = base == null ? "" : base.toString();
            int cut = text.lastIndexOf(" · ");
            if (cut > 0) text = text.substring(0, cut);
            binding.stepStatus.setText(text + " · " + seconds + "s");
            elapsedTicker.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        enableEdgeToEdgeNoContrast();
        super.onCreate(savedInstanceState);
        binding = ActivityAiAssistantBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        agentExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();

        // Support launching from within a project with sc_id and mode
        applyLaunchContext(getIntent());
        String mode = getIntent().getStringExtra("agent_mode");
        if (mode != null && (mode.equals("normal") || mode.equals("plan") || mode.equals("plan_bypass"))) {
            agentMode = "plan_bypass".equals(mode); // toggle accordingly
            // update UI if needed
        }

        binding.aiToolbar.setNavigationOnClickListener(Helper.getBackPressedClickListener(this));
        binding.aiToolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_clear) {
                messages.clear();
                saveHistory();
                adapter.notifyDataSetChanged();
                updateEmptyState();
                SketchwareUtil.toast(getString(R.string.ai_chat_cleared));
                return true;
            } else if (id == R.id.action_share) {
                shareConversation();
                return true;
            } else if (id == R.id.action_settings) {
                startActivity(new Intent(this, AiSettingsActivity.class));
                return true;
            } else if (id == R.id.action_agent_mode) {
                // Cycle through: normal -> plan -> plan_bypass
                String currentMode = getIntent().getStringExtra("agent_mode");
                if (currentMode == null || currentMode.equals("normal")) {
                    getIntent().putExtra("agent_mode", "plan");
                    AiSettings.setAgentMode(this, "plan");
                    agentMode = false;
                    SketchwareUtil.toast("Plan Mode enabled");
                } else if (currentMode.equals("plan")) {
                    getIntent().putExtra("agent_mode", "plan_bypass");
                    AiSettings.setAgentMode(this, "plan_bypass");
                    agentMode = true;
                    SketchwareUtil.toast("Plan + Bypass Permissions Mode enabled");
                } else {
                    getIntent().putExtra("agent_mode", "normal");
                    AiSettings.setAgentMode(this, "normal");
                    agentMode = false;
                    SketchwareUtil.toast("Normal Mode enabled");
                }
                return true;
            }
            return false;
        });

        loadHistory();
        markwon = Markwon.create(this);
        adapter = new ChatAdapter();
        binding.chatList.setLayoutManager(new LinearLayoutManager(this));
        binding.chatList.setAdapter(adapter);
        updateEmptyState();

        binding.sendButton.setOnClickListener(v -> send());

        // Empty-state suggestion chips fill the input and send immediately
        View.OnClickListener suggestion = v -> {
            String text = "";
            int id = v.getId();
            if (id == R.id.suggest_project) {
                text = getString(R.string.ai_suggest_project);
            } else if (id == R.id.suggest_fix) {
                text = getString(R.string.ai_suggest_fix);
            } else if (id == R.id.suggest_explain) {
                text = getString(R.string.ai_suggest_explain);
            }
            if (!text.isEmpty()) {
                binding.chatInput.setText(text);
                send();
            }
        };
        binding.suggestProject.setOnClickListener(suggestion);
        binding.suggestFix.setOnClickListener(suggestion);
        binding.suggestExplain.setOnClickListener(suggestion);
    }

    @Override
    public void onDestroy() {
        saveHistory();
        elapsedTicker.removeCallbacks(elapsedTick);
        if (agentExecutor != null) agentExecutor.shutdownNow();
        super.onDestroy();
    }

    private void send() {
        if (awaitingReply) return;
        String text = binding.chatInput.getText() == null
                ? "" : binding.chatInput.getText().toString().trim();
        if (text.isEmpty()) return;
        if (AiSettings.getApiKey(this).isEmpty()
                && AiSettings.getBaseUrl(this).contains("api.openai.com")) {
            SketchwareUtil.toast(getString(R.string.ai_no_api_key));
            return;
        }

        binding.chatInput.setText("");
        messages.add(new Message("user", text));
        adapter.notifyItemInserted(messages.size() - 1);
        updateEmptyState();
        setAwaiting(true);
        binding.chatList.scrollToPosition(messages.size() - 1);

        // Always run the tool loop: Stanley must act on requests (file CRUD,
        // screens, builds), not just reply. Providers without tool support
        // degrade to a plain text answer inside the loop.
        startAgentLoop(text);
    }

    private void startAgentLoop(String text) {
        stopRequested = false;
        runStartTime = System.currentTimeMillis();
        binding.stepTrail.setVisibility(View.VISIBLE);
        binding.stepStatus.setText(getString(R.string.ai_agent_mode_hint));
        elapsedTicker.removeCallbacks(elapsedTick);
        elapsedTicker.postDelayed(elapsedTick, 1000);
        List<JsonObject> requestMessages = buildRequestMessages();
        AgentTaskManager.get().setListener(new AgentTaskManager.Listener() {
            @Override
            public void onStep(int step, @NonNull String toolName) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    binding.stepStatus.setText(getString(R.string.ai_agent_step, step, toolName));
                });
            }

            @Override
            public void onFinished(@NonNull String reply) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setAwaiting(false);
                    binding.stepTrail.setVisibility(View.GONE);
                    // Never render a blank bubble: blank/whitespace replies get a
                    // fallback sentence instead of an empty message.
                    String content = reply == null ? "" : reply.trim();
                    if (content.isEmpty()) {
                        content = getString(R.string.ai_empty_reply);
                    } else if ("(stopped by user)".equals(content)) {
                        content = getString(R.string.ai_stopped_message);
                    }
                    messages.add(new Message("assistant", content));
                    adapter.notifyItemInserted(messages.size() - 1);
                    updateEmptyState();
                    binding.chatList.scrollToPosition(messages.size() - 1);
                });
            }

            @Override
            public void onError(@NonNull String message) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setAwaiting(false);
                    binding.stepTrail.setVisibility(View.GONE);
                    // Surface the failure as a real message with retry actions
                    // instead of a toast that disappears.
                    String safe = message == null || message.trim().isEmpty()
                            ? getString(R.string.ai_error_prefix) : message.trim();
                    String bubble = ":::error " + getString(R.string.ai_error_prefix) + "\n"
                            + safe + "\n:::\n\n"
                            + ":::buttons\n"
                            + "- Retry | retry\n"
                            + "- Edit my last message | edit_last\n"
                            + ":::";
                    messages.add(new Message("assistant", bubble));
                    adapter.notifyItemInserted(messages.size() - 1);
                    updateEmptyState();
                    binding.chatList.scrollToPosition(messages.size() - 1);
                    SketchwareUtil.toastError(safe, Toast.LENGTH_SHORT);
                });
            }
        });
        AgentTaskManager.get().start(this, requestMessages);
    }

    /** Swaps the send button for a stop button while an agent run is active. */
    private void setAwaiting(boolean awaiting) {
        awaitingReply = awaiting;
        if (!awaiting) elapsedTicker.removeCallbacks(elapsedTick);
        binding.progress.setVisibility(awaiting ? View.VISIBLE : View.GONE);
        if (awaiting) {
            binding.sendButton.setVisibility(View.VISIBLE);
            binding.sendButton.setIconResource(R.drawable.ic_mtrl_stop);
            binding.sendButton.setText(R.string.ai_stop);
            binding.sendButton.setOnClickListener(v -> {
                AgentTaskManager.get().cancel();
                stopRequested = true;
                binding.stepStatus.setText(R.string.ai_stopped);
            });
        } else {
            binding.sendButton.setIconResource(R.drawable.ic_mtrl_arrow_up);
            binding.sendButton.setText(R.string.ai_send);
            binding.sendButton.setVisibility(View.VISIBLE);
            binding.sendButton.setOnClickListener(v -> send());
        }
    }

    /** System prompt first, then the persisted conversation. */
    @NonNull
    private List<JsonObject> buildRequestMessages() {
        List<JsonObject> payload = new ArrayList<>();
        String systemPrompt = buildSystemPrompt();
        if (!systemPrompt.isEmpty()) {
            payload.add(AiClient.message("system", systemPrompt));
        }
        for (Message message : messages) {
            payload.add(AiClient.message(message.role, message.content));
        }
        return payload;
    }

    /**
     * Dynamic system prompt: the configured base prompt plus live session
     * context (permission mode, the active project with full identity, and the
     * screen Stanley was launched from), rebuilt on every send.
     */
    @NonNull
    private String buildSystemPrompt() {
        StringBuilder prompt = new StringBuilder(AiSettings.getSystemPrompt(this));
        String mode = AiSettings.getAgentMode(this);
        prompt.append("\n\nSession context (regenerated each request):\n");
        prompt.append("- Permission mode: ")
                .append(mode == null || mode.isEmpty() ? "normal" : mode)
                .append(" (plan_bypass = act immediately, plan = explain first, normal = act concisely)\n");
        if (launchOrigin != null && !launchOrigin.isEmpty()) {
            prompt.append("- Launched from: ").append(launchOrigin).append('\n');
        }
        if (sc_id != null && !sc_id.isEmpty()) {
            String name = "";
            String packageName = "";
            HashMap<String, Object> project = lC.b(sc_id);
            if (project != null) {
                name = MapUtils.c(project, "my_app_name");
                packageName = MapUtils.c(project, "my_sc_pkg_name");
            }
            prompt.append("- Active project: ")
                    .append(name == null || name.isEmpty() ? "(unnamed project)" : name)
                    .append(" (sc_id: ").append(sc_id);
            if (packageName != null && !packageName.isEmpty()) {
                prompt.append(", package: ").append(packageName);
            }
            prompt.append(")\n");
            prompt.append("- Project working directory: ").append(wq.b(sc_id)).append('\n');
            prompt.append("- File tools default to this project: the sc_id argument is optional")
                    .append(" and falls back to ").append(sc_id).append(".\n");
            prompt.append("- When the user asks for work without naming a target,")
                    .append(" assume they mean this active project.\n");
        } else {
            prompt.append("- No project is currently open (launched from the home screen).\n");
            prompt.append("- Starting point: ask the user which project to work on,")
                    .append(" or call list_projects to show the options before acting.\n");
        }
        prompt.append("- Use your tools to act; never only describe what you would do.\n");
        return prompt.toString();
    }

    /**
     * Applies the launch extras (project id + launch origin) and binds the tool
     * layer to the active project. Called on create and on new intents.
     */
    private void applyLaunchContext(Intent intent) {
        if (intent == null) return;
        // An explicit sc_id extra (even empty) replaces the previous binding, so
        // relaunching from the home screen clears a stale project context.
        if (intent.hasExtra("sc_id")) {
            String scId = intent.getStringExtra("sc_id");
            this.sc_id = (scId == null || scId.isEmpty()) ? null : scId;
        }
        String origin = intent.getStringExtra("origin");
        if (origin != null && !origin.isEmpty()) {
            this.launchOrigin = origin;
        } else if (this.launchOrigin == null) {
            this.launchOrigin = sc_id != null && !sc_id.isEmpty()
                    ? "a project screen" : "the home screen";
        }
        // Let every tool call default to the project this session was opened for
        AgentTools.setActiveProject(this.sc_id == null ? "" : this.sc_id);
        updateToolbarSubtitle();
    }

    /** Shows the active project name under the Stanley title for user context. */
    private void updateToolbarSubtitle() {
        if (sc_id == null || sc_id.isEmpty()) {
            binding.aiToolbar.setSubtitle(getString(R.string.ai_assistant_subtitle));
            return;
        }
        HashMap<String, Object> project = lC.b(sc_id);
        String name = project == null ? "" : MapUtils.c(project, "my_app_name");
        binding.aiToolbar.setSubtitle(name == null || name.isEmpty()
                ? getString(R.string.ai_assistant_subtitle) : name);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Relaunching from another project screen must not keep stale context
        applyLaunchContext(intent);
    }

    private void updateEmptyState() {
        binding.emptyState.setVisibility(messages.isEmpty() ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------- actions & sharing

    /**
     * Dispatches taps on in-message action buttons. Reserved payloads run local
     * actions; anything else is sent to Stanley as a regular user message.
     */
    private void handleAction(@NonNull String label, @NonNull String payload) {
        if (awaitingReply) return;
        switch (payload) {
            case "retry" -> retryLast();
            case "edit_last" -> editLastUserMessage();
            default -> {
                binding.chatInput.setText(payload);
                send();
            }
        }
    }

    /** Re-runs the most recent user request (used by error bubbles and regeneration). */
    private void retryLast() {
        if (awaitingReply) return;
        // Drop trailing assistant error bubbles / failed replies before retrying
        while (!messages.isEmpty() && "assistant".equals(messages.get(messages.size() - 1).role)) {
            messages.remove(messages.size() - 1);
        }
        int lastUser = -1;
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).role)) {
                lastUser = i;
                break;
            }
        }
        if (lastUser < 0) {
            adapter.notifyDataSetChanged();
            return;
        }
        // Keep only the conversation up to and including the last user message
        while (messages.size() - 1 > lastUser) {
            messages.remove(messages.size() - 1);
        }
        adapter.notifyDataSetChanged();
        updateEmptyState();
        setAwaiting(true);
        startAgentLoop(messages.get(lastUser).content);
    }

    /** Prefills the input with the last user message so it can be edited and resent. */
    private void editLastUserMessage() {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).role)) {
                binding.chatInput.setText(messages.get(i).content);
                binding.chatInput.setSelection(binding.chatInput.getText().length());
                binding.chatInput.requestFocus();
                return;
            }
        }
    }

    /** Long-press menu for one message: copy, share, edit, regenerate, delete. */
    private void showMessageActions(int position) {
        if (position < 0 || position >= messages.size()) return;
        Message message = messages.get(position);
        boolean isUser = "user".equals(message.role);
        String[] items = isUser
                ? new String[]{
                        getString(R.string.ai_action_copy),
                        getString(R.string.ai_share_message),
                        getString(R.string.ai_action_edit_resend),
                        getString(R.string.ai_action_delete)}
                : new String[]{
                        getString(R.string.ai_action_copy),
                        getString(R.string.ai_share_message),
                        getString(R.string.ai_action_regenerate),
                        getString(R.string.ai_action_delete)};
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ai_message_actions)
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0 -> MessageRenderer.copyToClipboard(this,
                                message.content, getString(R.string.ai_message_copied));
                        case 1 -> shareText(message.content, getString(R.string.ai_share_message));
                        case 2 -> {
                            if (isUser) {
                                editMessageAt(position);
                            } else {
                                regenerateFrom(position);
                            }
                        }
                        case 3 -> {
                            messages.remove(position);
                            adapter.notifyItemRemoved(position);
                            adapter.notifyItemRangeChanged(position, messages.size());
                            updateEmptyState();
                        }
                    }
                    dialog.dismiss();
                })
                .show();
    }

    /** Replaces a user message with edited text and reruns the agent from there. */
    private void editMessageAt(int position) {
        Message message = messages.get(position);
        EditText input = new EditText(this);
        input.setText(message.content);
        input.setSelection(message.content.length());
        LinearLayout wrap = new LinearLayout(this);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ai_action_edit_resend)
                .setView(wrap)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String edited = input.getText() == null ? "" : input.getText().toString().trim();
                    if (edited.isEmpty()) return;
                    messages.set(position, new Message("user", edited));
                    while (messages.size() - 1 > position) {
                        messages.remove(messages.size() - 1);
                    }
                    adapter.notifyDataSetChanged();
                    updateEmptyState();
                    setAwaiting(true);
                    startAgentLoop(edited);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Deletes an assistant reply and reruns from the preceding user message. */
    private void regenerateFrom(int position) {
        messages.remove(position);
        int lastUser = -1;
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).role)) {
                lastUser = i;
                break;
            }
        }
        while (lastUser >= 0 && messages.size() - 1 > lastUser) {
            messages.remove(messages.size() - 1);
        }
        adapter.notifyDataSetChanged();
        updateEmptyState();
        if (lastUser < 0 || awaitingReply) return;
        setAwaiting(true);
        startAgentLoop(messages.get(lastUser).content);
    }

    /** Shares one message or the whole conversation as plain text. */
    private void shareText(String text, String title) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(intent, title));
        } catch (Exception ignored) {
        }
    }

    private void shareConversation() {
        if (messages.isEmpty()) {
            SketchwareUtil.toast(getString(R.string.ai_nothing_to_share));
            return;
        }
        StringBuilder out = new StringBuilder("Stanley conversation\n\n");
        for (Message message : messages) {
            out.append("user".equals(message.role) ? "**You**" : "**Stanley**")
                    .append(" (").append(message.time).append("):\n")
                    .append(message.content).append("\n\n");
        }
        shareText(out.toString(), getString(R.string.ai_share_conversation));
    }

    private void loadHistory() {
        String raw = getSharedPreferences(PREFS_HISTORY, MODE_PRIVATE).getString(KEY_HISTORY, "");
        if (raw == null || raw.isEmpty()) return;
        try {
            JsonArray array = JsonParser.parseString(raw).getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                JsonObject entry = array.get(i).getAsJsonObject();
                String role = entry.has("role") ? entry.get("role").getAsString() : "";
                String content = entry.has("content") ? entry.get("content").getAsString() : "";
                String time = entry.has("time") ? entry.get("time").getAsString() : "";
                if (!role.isEmpty() && !content.isEmpty()) {
                    messages.add(new Message(role, content, time));
                }
            }
        } catch (JsonSyntaxException | IllegalStateException ignored) {
            // Corrupt history: start fresh rather than crash.
        }
    }

    private void saveHistory() {
        JsonArray array = new JsonArray();
        int start = Math.max(0, messages.size() - MAX_HISTORY_MESSAGES);
        for (int i = start; i < messages.size(); i++) {
            Message message = messages.get(i);
            JsonObject entry = new JsonObject();
            entry.addProperty("role", message.role);
            entry.addProperty("content", message.content);
            entry.addProperty("time", message.time);
            array.add(entry);
        }
        getSharedPreferences(PREFS_HISTORY, MODE_PRIVATE)
                .edit()
                .putString(KEY_HISTORY, array.toString())
                .apply();
    }

    private static final class Message {
        final String role;
        final String content;
        final String time;

        Message(String role, String content) {
            this(role, content, new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date()));
        }

        Message(String role, String content, String time) {
            this.role = role;
            this.content = content;
            this.time = time == null ? "" : time;
        }
    }

    private final class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            ItemAiMessageBinding itemBinding = ItemAiMessageBinding
                    .inflate(getLayoutInflater(), parent, false);
            return new Holder(itemBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Message message = messages.get(position);
            boolean isUser = "user".equals(message.role);

            LinearLayout root = (LinearLayout) holder.itemView;
            root.setGravity(isUser ? Gravity.END : Gravity.START);

            holder.itemBinding.messageRole.setText(isUser
                    ? getString(R.string.ai_role_user)
                    : getString(R.string.ai_assistant_title));
            holder.itemBinding.messageRole.setVisibility(position > 0
                    && !isUser
                    && position + 1 < messages.size()
                    && !"user".equals(messages.get(position + 1).role)
                    ? View.GONE : View.VISIBLE);
            holder.itemBinding.messageTime.setText(message.time);

            holder.itemBinding.messageBubble.setBackgroundResource(isUser
                    ? R.drawable.ai_bubble_user
                    : R.drawable.ai_bubble_assistant);

            if (isUser) {
                // User messages stay compact markdown
                holder.itemBinding.messageText.setVisibility(View.VISIBLE);
                holder.itemBinding.messageComponents.setVisibility(View.GONE);
                holder.itemBinding.messageText.setTextColor(
                        ContextCompat.getColor(AssistantActivity.this, android.R.color.white));
                markwon.setMarkdown(holder.itemBinding.messageText, message.content);
            } else {
                // Assistant messages render rich components: code blocks with
                // copy buttons, callouts, action buttons, file chips, kv cards,
                // tables and dividers — with markdown paragraphs in between.
                holder.itemBinding.messageText.setVisibility(View.GONE);
                holder.itemBinding.messageComponents.setVisibility(View.VISIBLE);
                MessageRenderer.render(markwon, holder.itemBinding.messageComponents,
                        message.content, AssistantActivity.this::handleAction);
            }

            holder.itemBinding.messageCopy.setOnClickListener(v ->
                    MessageRenderer.copyToClipboard(AssistantActivity.this,
                            message.content, getString(R.string.ai_message_copied)));

            holder.itemView.setOnLongClickListener(v -> {
                showMessageActions(position);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return messages.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ItemAiMessageBinding itemBinding;

            Holder(ItemAiMessageBinding itemBinding) {
                super(itemBinding.getRoot());
                this.itemBinding = itemBinding;
            }
        }
    }
}
