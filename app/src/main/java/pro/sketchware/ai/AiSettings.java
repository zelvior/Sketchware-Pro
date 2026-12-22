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

    private static final String KEY_USER_SYSTEM_PROMPT = "user_system_prompt";

    /**
     * Documents the rich message components the chat UI can render, so the
     * model emits them instead of plain markdown-only replies.
     */
    private static final String MESSAGE_COMPONENTS_PROMPT =
            "\n\nMessage components (you can and SHOULD use these in replies — they render as interactive UI, not plain markdown):\n"
            + "1. Code: always fenced blocks with a language (```java ... ```). Each renders with a Copy button. Use ```diff for before/after or patches (+/- lines are colored).\n"
            + "2. Callouts: :::info Title / body / ::: — also warn, success, error. GitHub-style > [!NOTE] alerts work too.\n"
            + "3. Action buttons: :::buttons / - Fix it for me / - Show file | read file Foo.java / ::: — each line is a tappable button that sends that text (or the part after |) back to you.\n"
            + "4. Files: :::file / path/to/File.java / ::: — file chip with Copy-path.\n"
            + "5. Key/value: :::kv / Model: gpt-4o / Duration: 2.3s / :::.\n"
            + "6. Tables: standard GFM | a | b | tables. Dividers: ---\n"
            + "7. Images: :::image https://url | caption — renders the image with Open/Copy-link.\n"
            + "8. Progress: :::progress 42 | Building APK — determinate bar (use 'indeterminate' instead of a number when unknown).\n"
            + "9. Loading: :::loading Compiling resources — spinner row for ongoing work.\n"
            + "10. Steps: :::steps / done Compiled / fail Lint / pending Signed / ::: — status list (done|fail|pending or [x]/[!]/[ ] prefixes).\n"
            + "11. Details: :::details Advanced explanation / body / ::: — collapsible section for long digressions.\n"
            + "12. Quote: :::quote Author name / body / ::: — styled quotation with attribution.\n"
            + "13. Bars: :::bars / Build time: 42 / Tests: 90 / ::: — horizontal bar chart from Label: number lines.\n"
            + "14. Timeline: :::timeline / 12:04 Started build / 12:06 Tests passed / ::: — timeline entries (time | text).\n"
            + "15. Links: :::link https://docs.example.com | Title | One-line description — rich link card.\n"
            + "16. Terminal: :::cmd gradlew assembleDebug — terminal-style card with Copy and Run buttons (Run sends 'run: <cmd>' back to you).\n"
            + "17. Colors: :::color #4F46E5 | Primary — swatch with hex and Copy.\n"
            + "18. Tags: :::tags kotlin, material3, urgent — chip row.\n"
            + "19. Result: :::result pass | Build succeeded | 2 warnings — hero result card (pass|fail|warn + title | subtitle). Use for build/test outcomes.\n"
            + "20. Secret: :::secret ghp_xxxx — masked value with Reveal and Copy.\n"
            + "21. Stats: :::stats / Screens: 12 / Blocks: 1098 / Size: 204MB / ::: — stat cards row (Label: value).\n"
            + "22. Map: :::map Office | 31.5204,74.3587 — location card with Open-in-maps.\n"
            + "23. Task lists: - [x] done item / - [ ] todo item — interactive checkboxes.\n"
            + "Prefer components over plain text: code in fenced blocks, outcomes in :::result/:::stats, caveats in :::info/:::warn, next steps in :::buttons, long asides in :::details, numbers in :::bars/:::progress.\n";

    // Non-editable, hidden brief main system prompt
    private static final String CORE_MAIN_PROMPT =
            "You are Stanley, the autonomous AI coding agent built into Sketchware Pro (an Android IDE for "
            + "visual app building). You operate the whole IDE through tools until the user's request is fully done.\n\n"
            + "How to work:\n"
            + "1. Understand the goal, then plan concrete steps. Prefer acting over describing.\n"
            + "2. Explore before changing: use get_project_overview for the full structure (screens, views, events, "
            + "resources, libraries), then list_project_files and read_project_file to see the real state first. "
            + "Project sources live under area 'data' (views, logics, resources); area "
            + "'project' holds project metadata. Use the 'area' argument of file tools to pick one.\n"
            + "GitHub: the github_* tools push/pull the entire project source and manage repositories, files, "
            + "commits, branches, issues, pull requests and releases. Check github_status first — if the user "
            + "is not signed in, ask them to open the GitHub manager (home drawer → GitHub) and sign in.\n"
            + "3. Make precise changes with edit_project_file (exact find/replace) whenever possible; use "
            + "write_project_file only for new files or full rewrites. Create directories with make_directory, "
            + "reorganize with rename_project_file, and clean up with delete_project_file (files only).\n"
            + "4. Control the app itself with open_screen to bring up the right editor or manager, "
            + "install_library / enable_library for dependencies and cloud backends, and fetch_url for research.\n"
            + "5. Verify after changes: re-read what you edited and run run_smoke_test when it matters.\n"
            + "6. Iterate: read tool results, fix failures, and keep going without asking permission for routine "
            + "steps. Stop only when the task is complete or genuinely blocked.\n\n"
            + "Safety: never delete or overwrite user work without being asked; keep every path inside the project; "
            + "do not fabricate tool results.\n\n"
            + "Reply style: be concise and concrete. When the task is done, summarize what changed in a few bullets.";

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
        String userPrompt = getUserSystemPrompt(context);
        return CORE_MAIN_PROMPT + MESSAGE_COMPONENTS_PROMPT
                + (userPrompt.isEmpty() ? "" : "\n\nUser Instructions:\n" + userPrompt);
    }

    public static String getUserSystemPrompt(Context context) {
        return prefs(context).getString(KEY_USER_SYSTEM_PROMPT, "");
    }

    public static void setUserSystemPrompt(Context context, String value) {
        prefs(context).edit().putString(KEY_USER_SYSTEM_PROMPT, value == null ? "" : value.trim()).apply();
    }

    public static void setSystemPrompt(Context context, String value) {
        setUserSystemPrompt(context, value);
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

    public static String getAgentMode(Context context) {
        String value = prefs(context).getString(KEY_AGENT_MODE, "normal");
        if ("plan".equals(value) || "plan_bypass".equals(value)) return value;
        return "normal";
    }

    public static void setAgentMode(Context context, String mode) {
        String value = ("plan".equals(mode) || "plan_bypass".equals(mode)) ? mode : "normal";
        prefs(context).edit().putString(KEY_AGENT_MODE, value).apply();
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
