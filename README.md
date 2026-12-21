<p align="center">
  <img src="assets/Sketchware-Pro.png" style="width: 30%;" />
</p>

# Sketchware Pro
[![Discord server stats](https://img.shields.io/discord/790686719753846785)](http://discord.gg/kq39yhT4rX)
[![Total downloads](https://img.shields.io/github/downloads/zelvior/Sketchware-Pro/total)](https://github.com/zelvior/Sketchware-Pro/releases)
[![Repository Size](https://img.shields.io/github/repo-size/zelvior/Sketchware-Pro)](https://github.com/zelvior/Sketchware-Pro)

Sketchware Pro is a visual Android app builder with a block-based editor — now evolving with an in-app Generative AI assistant and AI-agent connectivity built right into the app.

## Development Status

> **2026-12-20 — Round 4 block library complete (PR #7).** Earlier waves fixed the upgrade bugs (connector/API dialog crashes, grouped public-API catalog, Stanley tool loop + model picker + MCP bridge in `f80e47c`/`25eedcd`/`2e18bb5`) and added the first 62-block Cloud library with per-service sugar, seeded idempotently into Block Manager as a "Cloud Connectors" palette (old files kept as `.bak`). **Round 4** adds the full user block library: a **BlockKit.java runtime** (~340 static helpers — text/number/list/JSON/regex/validation/encoding/hash+crypto/date/time/files/prefs/device/network/color/sound/notify/geo/image/state, copied into every generated project as `pro.sketchware.cloud.BlockKit` at build time) plus **1,087 seeded block entries — 1,022 unique blocks across 70 palettes** in `assets/blockpacks/*.json` (Text, Numbers, Lists, JSON, Regex, Validation, Encoding, Random, Units, Date & Time, Timers, Files, Preferences, Device, UI/Animations, Color, Sound/Notifications, Intents, Web/URL, CSV/XML, Geo, Phone/SMS, Image/Media, Formatting, Financial, Geometry, Dev tools, Sensors, Connectivity, Accessibility, Dialogs, Permissions, Resources, Activity, Advanced collections/JSON/time/files, Everyday Automation, Quick Blocks) and **maxed cloud coverage**: dedicated Stripe (payments, customers, subscriptions, invoices, refunds, payment links, coupons, payouts, disputes), PayPal (orders, capture, refunds, billing plans, webhooks), Telegram Bot (28 blocks: messages, media, polls, moderation, chat admin), Discord Webhooks (14), Twilio SMS/WhatsApp/calls, Email (SendGrid/Resend/Brevo/Mailgun), OpenAI, Sentry, JWT/auth-token tools (decode, expiry, bearer/basic/oauth exchange/refresh, secure token storage, HMAC signing), GitHub (20), Supabase (20 incl. storage + auth), Appwrite (16), Pocketbase, Firestore, Airtable, Baserow, NocoDB, MongoDB Atlas, Turso/Neon/Xata, Upstash Redis, SheetDB/Google Apps Script, Cloudinary, ImageKit/ImgBB, R2/B2, OneSignal, plus generic REST/HTTP max blocks (auth variants, form posts, polling, retry-style callbacks). Every block template is machine-validated (template-parse + tree-sitter, 0 errors) and every referenced helper is verified present in sources; a `BlockPackSeeder` merges the packs into Block Manager `palette.json`/`block.json` at startup (append-only, per-name idempotent, `position + 9` palette indexing matching the built-in convention). **Round 5** adds a fully maxed **NOWPayments** integration (34th connector: invoices, direct payments, estimates, currencies, JWT auth, balances, payouts incl. batch/schedule/2FA-verify/cancel, payout fees, subscriptions, and HMAC-SHA512 IPN signature verification via BlockKit `nowpaymentsIpnValid`/`hmacSha512Hex`/`jsonCanonical` — 76 blocks in 2 palettes) and **components with events for every connector**: each Cloud component (CloudStripe, CloudTelegramBot, CloudNowpayments, ...) now exposes `onSuccess` (tag, status, body) and `onError` (tag, status, error) events in the Add Event dialog, wired through the generated CloudClient success/error listeners and a global CloudConnectors response dispatcher so the events fire for every service block; a ComponentEventSeeder registers the events/listeners in the Events Manager data files (append-only, user events untouched). Utility blocks intentionally get no components/events (not needed). Every template machine-validated (0 errors). Final: 1,098 unique blocks across 72 palettes + the 62-block Cloud library.

## AI Features

### Generative AI Assistant
Sketchware Pro ships with a built-in AI Assistant you can chat with while you build:

- Open the **AI Assistant** from the navigation drawer and start chatting right away.
- Works with any **OpenAI-compatible** provider — OpenAI, OpenRouter, Groq, Together, Ollama, LM Studio, and more.
- Configure a **provider name**, **base URL**, **API key**, **model**, and **system prompt** in the assistant's settings screen; the endpoint can be any OpenAI-compatible API.
- Assistant replies are rendered as Markdown, and your conversation is saved locally between sessions.

### AI-Agent Connectivity
Sketchware Pro can expose a local **Agent Bridge** so external AI agents (scripts, MCP clients, other tools) can discover and use your projects:

- Toggle **Agent connectivity** in the AI Assistant settings. It generates a bearer token and listens on a local port (default `8765`).
- **REST endpoints** (all except `/health` require `Authorization: Bearer <token>`):

  | Endpoint | Description |
  | -------- | ----------- |
  | `GET /health` | Bridge status and app version |
  | `GET /api/projects` | List all Sketchware projects |
  | `GET /api/projects/{sc_id}` | Metadata for a single project |
  | `POST /api/chat` | Send a message through the assistant's configured AI provider |

  ```bash
  curl http://<device-ip>:8765/api/projects \
    -H "Authorization: Bearer <token>"
  ```
- The opt-in bridge runs as a foreground service with an ongoing notification, so it can remain available while the app is backgrounded. Android may still stop it under battery or system restrictions.
- **MCP endpoint**: `POST /mcp` speaks JSON-RPC 2.0 (MCP protocol) with the tools `list_projects`, `get_project`, `list_project_files`, `read_project_file`, `write_project_file`, `ask_ai`, `delegate_subagent`, and `fetch_url`. The subagent tool runs a separate focused planner/coder/reviewer/researcher call through the configured model and may incur provider usage. Project file operations are sandboxed to the selected project; reads and writes are size-limited, and replacing an existing file requires `overwrite=true`. The fetch tool supports public HTTPS text/JSON/XML pages; local/private destinations and redirects are blocked.

  ```json
  {
    "mcpServers": {
      "sketchware-pro": {
        "url": "http://<device-ip>:8765/mcp",
        "headers": { "Authorization": "Bearer <token>" }
      }
    }
  }
  ```

## Stanley AI Agent & App Builder

Sketchware Pro features **Stanley**, an advanced in-app AI coding agent (Claude-Code-style) capable of building complete apps and executing complex tasks entirely through natural language prompts.

### Key Capabilities
- **Universal In-App Access**: Access Stanley instantly from anywhere in the app, including `DesignActivity` and `LogicEditorActivity` via toolbar and menu options.
- **Three Execution Modes**:
  - `normal`: Standard interactive mode with user confirmation prompts for tool actions.
  - `plan`: Formulates structured implementation plans before executing project modifications.
  - `plan_bypass`: **DANGEROUS** autonomous mode executing tools and mutations swiftly without prompting.
- **Library & App Building Tools**:
  - `install_library`: Installs local libraries/JARs from URLs, Maven coordinates (`g:a:v`), or searches for known library names (Gson, Retrofit, OkHttp, Picasso, Glide, Fastjson).
  - `create_project`: Initializes new Sketchware projects and manifests.
  - `add_component` & `add_block`: Adds UI views, components, and event logic blocks.
  - `enable_library` & `backend_call`: Integrates cloud backends (Supabase, Neon, Postgres, SheetDB, Firebase, GitHub).
  - `run_build`: Triggers build pipelines to compile APKs.
- **Sharp System Prompt**: Fully aware of Sketchware Pro architecture (`BlockBean`, `ViewBean`, `ComponentBean`, `EventBean`, `sc_id`), local libraries, and build workflows.

The bridge is opt-in, displays an ongoing notification while active, and can be turned off at any time from settings.

## Preloaded Resources

The bundled community resource archives are included in the APK. On first launch after storage access is granted, Sketchware Pro installs missing local-library packs and system/block resources without overwriting user files. The Jakarta font is seeded into the existing fonts collection so it appears in the font manager.

## Advanced Features
- Visual block-based logic editor with a custom block manager and collection import
- Full project compiler that builds APKs from your projects
- Resource editor for images, strings, colors, fonts, and drawables
- View editor with XML/code export and a layout preview
- Material3 color scheme library with harmonized palettes
- Remote debugging over Wi-Fi
- Icon creator and release keystore creator
- Project store for sharing projects
- Exclude built-in libraries and code shrinking controls
- Localized UI: English, فارسی, پښتو, Türkçe — plus a dark theme

## Building the App
To build the app, you must use Gradle. It's highly recommended to use Android Studio for the best experience.

```bash
./gradlew assembleDebug
```

Release APKs for Android 7.0+ (armeabi-v7a and arm64-v8a) are published on the [Releases page](https://github.com/zelvior/Sketchware-Pro/releases).

### Source Code Map

| Class           | Role                                        |
| --------------- | ------------------------------------------- |
| `a.a.a.ProjectBuilder`      | Helper for compiling an entire project       |
| `a.a.a.Ix`      | Responsible for generating AndroidManifest.xml |
| `a.a.a.Jx`      | Generates source code of activities          |
| `a.a.a.Lx`      | Generates source code of components, such as listeners, etc. |
| `a.a.a.Ox`      | Responsible for generating XML files of layouts |
| `a.a.a.qq`      | Registry of built-in libraries' dependencies |
| `a.a.a.tq`      | Responsible for the compiling dialog's quizzes |
| `a.a.a.yq`      | Organizes Sketchware projects' file paths    |
| `pro.sketchware.ai`      | Generative AI assistant and agent-connectivity bridge |

## Contributing

If you'd like to contribute to Sketchware Pro, follow these steps:

1. Create a branch for your changes.
2. Make your changes and test them out.
3. Open a pull request in this repository.
4. Your pull request will be reviewed and merged if accepted.

We welcome contributions focused on core stability, modern Android tooling, compiler updates, visual block functionality, and AI features. Please note that all contributions are thoroughly reviewed.

### Commit Message

When you make changes to one or more files, you need to commit those changes with a commit message adhering to [Conventional Commits](https://www.conventionalcommits.org/) (enforced by repository ruleset):

- Use lowercase commit types with an optional scope: `<type>(<scope>): <subject>` or `<type>: <subject>`
  - `feat:` for a feature or enhancement.
  - `fix:` for a bug fix.
  - `build:` for build system, Gradle, or dependency changes.
  - `refactor:` for code refactoring without behavior change.
  - `style:` for formatting, themes, or visual adjustments.
  - `docs:` for documentation changes.
  - `test:` for test changes.
  - `ci:` for CI/CD workflow updates.
  - `chore:` for tooling and maintenance.
- Keep the commit message short, imperative, and descriptive.
- Do not use emojis in the commit prefix, as pushes failing the conventional regex pattern will be rejected.

Examples:
- `feat(editor): speed up compiling with new technique`
- `fix(runtime): fix crash during launch on certain devices`
- `build(deps): bump androidx core dependencies`

> [!IMPORTANT]
> If you want to add new features that don't require editing other packages other than `pro.sketchware`, make your changes in `pro.sketchware` package, and respect the directories and files structure and names.

## Discord

Want to chat with us, discuss changes, or just hang out? We have a Discord server just for that.

[![Join our Discord server!](https://img.shields.io/discord/790686719753846785?label=Discord&logo=discord&logoColor=white&color=5865F2)](https://discord.gg/kq39yhT4rX)

## Disclaimer

Sketchware Pro is a free community project built with love for Sketchware. Please use it at your own discretion.

We do NOT permit publishing Sketchware Pro as it is, or with modifications, on the Play Store or on any other app store.

We are grateful to the original Sketchware developers for creating such an amazing app.
