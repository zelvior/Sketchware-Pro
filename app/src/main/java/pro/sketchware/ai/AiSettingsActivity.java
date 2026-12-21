package pro.sketchware.ai;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

import android.view.View;

import com.besome.sketch.lib.base.BaseAppCompatActivity;

import java.util.ArrayList;
import java.util.Locale;

import mod.hey.studios.util.Helper;
import pro.sketchware.R;
import pro.sketchware.databinding.ActivityAiSettingsBinding;
import pro.sketchware.utility.SketchwareUtil;

/**
 * Settings for the Generative AI assistant (provider, credentials, model)
 * and the agent-connectivity bridge (enable, port, bearer token).
 */
public class AiSettingsActivity extends BaseAppCompatActivity {

    private ActivityAiSettingsBinding binding;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        enableEdgeToEdgeNoContrast();
        super.onCreate(savedInstanceState);
        binding = ActivityAiSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.aiSettingsToolbar.setNavigationOnClickListener(
                Helper.getBackPressedClickListener(this));

        binding.providerNameInput.setText(AiSettings.getProviderName(this));
        binding.baseUrlInput.setText(AiSettings.getBaseUrl(this));
        binding.apiKeyInput.setText(AiSettings.getApiKey(this));
        binding.modelInput.setText(AiSettings.getModel(this));
        // Only the user's own instructions belong in this field; the built-in
        // agent brief is added automatically. Storing the combined prompt here
        // used to double it on every save.
        binding.systemPromptInput.setText(AiSettings.getUserSystemPrompt(this));
        binding.agentEnabledSwitch.setChecked(AiSettings.isAgentEnabled(this));
        binding.agentPortInput.setText(String.valueOf(AiSettings.getAgentPort(this)));
        binding.agentTokenInput.setText(AiSettings.getAgentToken(this));
        refreshAgentStatus();

        setupPresetPicker();

        binding.fetchModelsButton.setOnClickListener(v -> fetchModels());

        binding.regenerateTokenButton.setOnClickListener(v -> {
            String token = AiSettings.regenerateAgentToken(this);
            binding.agentTokenInput.setText(token);
            SketchwareUtil.toast(getString(R.string.ai_token_regenerated));
        });

        binding.saveButton.setOnClickListener(v -> save());
    }

    private void save() {
        String baseUrl = textOf(binding.baseUrlInput.getText());
        String model = textOf(binding.modelInput.getText());
        if (TextUtils.isEmpty(baseUrl)) {
            SketchwareUtil.toastError(getString(R.string.ai_base_url_required));
            return;
        }
        if (TextUtils.isEmpty(model)) {
            SketchwareUtil.toastError(getString(R.string.ai_model_required));
            return;
        }

        int port;
        try {
            port = Integer.parseInt(textOf(binding.agentPortInput.getText()).trim());
        } catch (NumberFormatException e) {
            port = AiSettings.DEFAULT_AGENT_PORT;
        }
        if (port < 1024 || port > 65535) {
            SketchwareUtil.toastError(getString(R.string.ai_port_invalid));
            return;
        }

        AiSettings.setProviderName(this, textOf(binding.providerNameInput.getText()));
        AiSettings.setBaseUrl(this, baseUrl);
        AiSettings.setApiKey(this, textOf(binding.apiKeyInput.getText()));
        AiSettings.setModel(this, model);
        AiSettings.setUserSystemPrompt(this, textOf(binding.systemPromptInput.getText()));

        String token = textOf(binding.agentTokenInput.getText()).trim();
        if (!token.isEmpty()) {
            AiSettings.setAgentToken(this, token);
        }
        AiSettings.setAgentPort(this, port);

        boolean enableAgent = binding.agentEnabledSwitch.isChecked();
        AiSettings.setAgentEnabled(this, enableAgent);
        // A foreground service keeps the opt-in bridge alive when the activity is backgrounded.
        new Thread(() -> {
            if (enableAgent) {
                Intent intent = new Intent(getApplicationContext(), AgentBridgeService.class);
                ContextCompat.startForegroundService(getApplicationContext(), intent);
            } else {
                stopService(new Intent(getApplicationContext(), AgentBridgeService.class));
            }
            runOnUiThread(this::refreshAgentStatus);
        }, "AgentBridge-Settings").start();

        SketchwareUtil.toast(getString(R.string.ai_settings_saved));
    }

    private void setupPresetPicker() {
        ArrayList<String> labels = new ArrayList<>();
        for (AiSettings.Preset preset : AiSettings.PRESETS) labels.add(preset.name);
        binding.presetInput.setSimpleItems(labels.toArray(new String[0]));
        binding.presetInput.setText(AiSettings.getProviderName(this), false);
        binding.presetInput.setOnItemClickListener((parent, view, position, id) -> {
            AiSettings.Preset preset = AiSettings.PRESETS[position];
            binding.providerNameInput.setText(preset.name);
            binding.baseUrlInput.setText(preset.baseUrl);
            binding.modelInput.setText(preset.model);
            if (!preset.apiKey.isEmpty()) binding.apiKeyInput.setText(preset.apiKey);
            // Persist immediately so keyless presets take effect even if the
            // user goes straight back to the chat instead of tapping Save.
            AiSettings.setProviderName(this, preset.name);
            AiSettings.setBaseUrl(this, preset.baseUrl);
            AiSettings.setModel(this, preset.model);
            if (!preset.apiKey.isEmpty()) AiSettings.setApiKey(this, preset.apiKey);
            SketchwareUtil.toast(preset.hint);
        });
    }

    /** GET /models on a worker thread, then let the user pick a model id. */
    private void fetchModels() {
        // Use whatever is currently typed in, so un-saved edits still work.
        String baseUrl = textOf(binding.baseUrlInput.getText()).trim();
        String apiKey = textOf(binding.apiKeyInput.getText()).trim();
        SketchwareUtil.toast(getString(R.string.ai_models_fetching));
        new Thread(() -> {
            java.util.List<String> models;
            try {
                models = AiClient.fetchModels(baseUrl, apiKey);
            } catch (Exception e) {
                String message = e.getMessage() == null ? "unknown error" : e.getMessage();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    SketchwareUtil.toastError(getString(R.string.ai_models_error, message));
                });
                return;
            }
            java.util.List<String> result = models;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (result.isEmpty()) {
                    SketchwareUtil.toast(getString(R.string.ai_models_none));
                    return;
                }
                String[] ids = result.toArray(new String[0]);
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.ai_models_pick)
                        .setItems(ids, (dialog, which) -> binding.modelInput.setText(ids[which]))
                        .setNegativeButton(R.string.common_word_cancel, null)
                        .show();
            });
        }, "AiFetchModels").start();
    }

    private void refreshAgentStatus() {
        AgentBridgeServer server = AgentBridgeServer.get();
        String host = deviceIpAddress();
        int port = server.isRunning() ? server.getPort() : AiSettings.getAgentPort(this);
        String endpoint = "http://" + (host.isEmpty() ? "<device-ip>" : host) + ":" + port + "/mcp";
        if (server.isRunning()) {
            binding.agentStatusText.setText(String.format(Locale.US,
                    getString(R.string.ai_agent_running), server.getPort()));
        } else {
            binding.agentStatusText.setText(getString(R.string.ai_agent_stopped));
        }
        // Copyable connection block so external AI agents can be pointed at
        // this device without guessing URLs or auth headers.
        binding.agentConnectText.setText(getString(R.string.ai_agent_connect_info,
                endpoint, AiSettings.getAgentToken(this), endpoint));
    }

    /** First non-loopback IPv4 address; empty when offline. */
    private static String deviceIpAddress() {
        try {
            for (java.util.Enumeration<java.net.NetworkInterface> interfaces =
                 java.net.NetworkInterface.getNetworkInterfaces();
                 interfaces != null && interfaces.hasMoreElements(); ) {
                java.net.NetworkInterface network = interfaces.nextElement();
                for (java.util.Enumeration<java.net.InetAddress> addresses = network.getInetAddresses();
                     addresses.hasMoreElements(); ) {
                    java.net.InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress() && address instanceof java.net.Inet4Address) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to the placeholder.
        }
        return "";
    }

    private static String textOf(CharSequence sequence) {
        return sequence == null ? "" : sequence.toString();
    }
}
