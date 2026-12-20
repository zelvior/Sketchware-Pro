package pro.sketchware.ai;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

/**
 * Persistent configuration for the Generative AI assistant and the
 * agent-connectivity bridge (base URL, credentials, model, agent port/token).
 */
public final class AiSettings {

    private static final String PREFERENCES = "ai_settings";
    private static final String KEY_PROVIDER_NAME = "provider_name";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_API_KEY = "api_key";
    private static final String KEY_MODEL = "model";
    private static final String KEY_SYSTEM_PROMPT = "system_prompt";
    private static final String KEY_AGENT_ENABLED = "agent_enabled";
    private static final String KEY_AGENT_PORT = "agent_port";
    private static final String KEY_AGENT_TOKEN = "agent_token";

    public static final String DEFAULT_BASE_URL = "https://api.openai.com/v1";
    public static final String DEFAULT_MODEL = "gpt-4o-mini";
    public static final int DEFAULT_AGENT_PORT = 8765;

    /** A one-tap provider/model preset; {@code apiKey} is empty for keyless presets. */
    public static final class Preset {
        public final String name;
        public final String baseUrl;
        public final String model;
        public final String apiKey;
        public final String hint;

        public Preset(String name, String baseUrl, String model, String apiKey, String hint) {
            this.name = name;
            this.baseUrl = baseUrl;
            this.model = model;
            this.apiKey = apiKey;
            this.hint = hint;
        }
    }

    /** No-key search/model routers plus keyless model endpoints; custom entry stays available. */
    public static final Preset[] PRESETS = {
            new Preset("Parallel", "https://api.parallel.ai/v1", "parallel", "",
                    "Keyless research router; free tier, add a platform key for higher limits"),
            new Preset("Keenable (search)", "https://api.keenable.ai", "keenable-search", "",
                    "Keyless web search/fetch service (public tier, 1k req/hour)"),
            new Preset("HAL-X", "https://api.hal-x.ai/v1", "thx-01", "",
                    "Keyless decision endpoint (free, 60/min per IP)"),
            new Preset("AI SENSE", "https://aisenseapi.com/services/v1", "aisense-tools", "",
                    "Keyless utility/agent tools (UUID, time, search, webhooks)"),
            new Preset("Kilo Gateway", "https://ai-gateway.kilo.ai/api/v1", "kilo-gateway", "", "No key needed"),
            new Preset("OVH AI Endpoints", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", "ovh-ai", "", "No key needed"),
            new Preset("AI Horde", "https://oai.aihorde.net/v1", "stable-latest", "0000000000",
                    "No paid key needed (anonymous token), slow"),
            new Preset("Custom OpenAI-compatible provider", DEFAULT_BASE_URL, DEFAULT_MODEL, "", "Add your own"),
    };
    private static final String KEY_AGENT_MODE = "agent_mode"; // "normal", "plan", "plan_bypass"

    private static final String DEFAULT_SYSTEM_PROMPT =
            "You are Stanley, the expert AI coding agent and master architect built into Sketchware Pro. "
                    + "You operate like Claude Code inside the app. You have full awareness of Sketchware Pro "
                    + "architecture: Android app generation, block-based logic (`BlockBean`), Java sources, "
                    + "views (`ViewBean`), components (`ComponentBean`), events (`EventBean`), project files (`sc_id`), "
                    + "local libraries, cloud backends (Supabase, Neon, Postgres, SheetDB, Firebase, GitHub), web search, and subagents. "
                    + "You have three execution modes:\n"
                    + "1. `normal`: Standard interactive mode.\n"
                    + "2. `plan`: Formulate a structured implementation plan and obtain approval before executing mutations.\n"
                    + "3. `plan_bypass`: **DANGEROUS** autonomous mode. Execute tools and mutations directly without pausing for confirmation.\n"
                    + "When asked to install a library: if a URL or Maven dependency (`group:artifact:version`) is given, call `install_library`. "
                    + "If a library name is given, search for it; if not found, ask the user for its dependency coordinate or URL.\n"
                    + "Be extremely sharp, precise, concise, and proactive. Output complete code and exact file paths.";

    private static final SecureRandom RANDOM = new SecureRandom();

    private AiSettings() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    public static String getProviderName(Context context) {
        String value = prefs(context).getString(KEY_PROVIDER_NAME, "Custom OpenAI-compatible provider");
        return value == null || value.trim().isEmpty() ? "Custom OpenAI-compatible provider" : value.trim();
    }

    public static void setProviderName(Context context, String value) {
        prefs(context).edit().putString(KEY_PROVIDER_NAME,
                value == null || value.trim().isEmpty() ? "Custom OpenAI-compatible provider" : value.trim()).apply();
    }

    public static String getBaseUrl(Context context) {
        String value = prefs(context).getString(KEY_BASE_URL, DEFAULT_BASE_URL);
        return value == null || value.trim().isEmpty() ? DEFAULT_BASE_URL : value.trim();
    }

    public static void setBaseUrl(Context context, String value) {
        prefs(context).edit().putString(KEY_BASE_URL, value.trim()).apply();
    }

    public static String getApiKey(Context context) {
        String value = prefs(context).getString(KEY_API_KEY, "");
        return value == null ? "" : value.trim();
    }

    public static void setApiKey(Context context, String value) {
        prefs(context).edit().putString(KEY_API_KEY, value == null ? "" : value.trim()).apply();
    }

    public static String getModel(Context context) {
        String value = prefs(context).getString(KEY_MODEL, DEFAULT_MODEL);
        return value == null || value.trim().isEmpty() ? DEFAULT_MODEL : value.trim();
    }

    public static void setModel(Context context, String value) {
        prefs(context).edit().putString(KEY_MODEL, value.trim()).apply();
    }

    public static String getSystemPrompt(Context context) {
        String value = prefs(context).getString(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT);
        return value == null ? DEFAULT_SYSTEM_PROMPT : value;
    }

    public static String getAgentMode(Context context) {
        String mode = prefs(context).getString(KEY_AGENT_MODE, "normal");
        return (mode != null && (mode.equals("normal") || mode.equals("plan") || mode.equals("plan_bypass"))) ? mode : "normal";
    }

    public static void setAgentMode(Context context, String mode) {
        prefs(context).edit().putString(KEY_AGENT_MODE, mode).apply();
    }

    public static void setSystemPrompt(Context context, String value) {
        prefs(context).edit().putString(KEY_SYSTEM_PROMPT, value).apply();
    }

    public static boolean isAgentEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AGENT_ENABLED, false);
    }

    public static void setAgentEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AGENT_ENABLED, enabled).apply();
    }

    public static int getAgentPort(Context context) {
        int port = prefs(context).getInt(KEY_AGENT_PORT, DEFAULT_AGENT_PORT);
        return port > 0 && port <= 65535 ? port : DEFAULT_AGENT_PORT;
    }

    public static void setAgentPort(Context context, int port) {
        prefs(context).edit().putInt(KEY_AGENT_PORT, port).apply();
    }

    /**
     * Returns the agent bearer token, generating and persisting one on first use.
     */
    public static String getAgentToken(Context context) {
        SharedPreferences p = prefs(context);
        String token = p.getString(KEY_AGENT_TOKEN, "");
        if (token == null || token.isEmpty()) {
            token = generateToken();
            p.edit().putString(KEY_AGENT_TOKEN, token).apply();
        }
        return token;
    }

    public static void setAgentToken(Context context, String token) {
        prefs(context).edit().putString(KEY_AGENT_TOKEN, token).apply();
    }

    public static String regenerateAgentToken(Context context) {
        String token = generateToken();
        prefs(context).edit().putString(KEY_AGENT_TOKEN, token).apply();
        return token;
    }

    private static String generateToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
