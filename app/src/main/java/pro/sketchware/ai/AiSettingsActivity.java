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
        binding.systemPromptInput.setText(AiSettings.getSystemPrompt(this));
        binding.agentEnabledSwitch.setChecked(AiSettings.isAgentEnabled(this));
        binding.agentPortInput.setText(String.valueOf(AiSettings.getAgentPort(this)));
        binding.agentTokenInput.setText(AiSettings.getAgentToken(this));
        refreshAgentStatus();

        setupPresetPicker();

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
        AiSettings.setSystemPrompt(this, textOf(binding.systemPromptInput.getText()));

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
            SketchwareUtil.toast(preset.hint);
        });
    }

    private void refreshAgentStatus() {
        AgentBridgeServer server = AgentBridgeServer.get();
        if (server.isRunning()) {
            binding.agentStatusText.setText(String.format(Locale.US,
                    getString(R.string.ai_agent_running), server.getPort()));
        } else {
            binding.agentStatusText.setText(getString(R.string.ai_agent_stopped));
        }
    }

    private static String textOf(CharSequence sequence) {
        return sequence == null ? "" : sequence.toString();
    }
}
