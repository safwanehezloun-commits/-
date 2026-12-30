# PhoneDive (personal edition)

A voice and text assistant that reads your Android screen, taps, types and scrolls for you. Graphite theme, calm white pointer, Android 11 or later.

This is a modified copy of [tamtom/phonedive](https://github.com/tamtom/phonedive). The upstream APK does **not** contain these changes: build from source.

## This edition

- Flat dark "Graphite" theme and a new tap pointer.
- Stricter spoken confirmation, with English, Arabic, Algerian Darija and French words.
- Redaction of card numbers, keys and codes, and prompt-injection warnings. These are pattern checks and can miss things.
- The Claude bridge requires a token.

**Status:** PhoneDive 4.0 (non-scrollable Home + 4-tab navigation, transient-only overlays, honest `DeviceCapabilityRegistry`, verified multi-window split-screen detection, standard ongoing session notification without promoted island requests). Watch sensitive tasks and stop before entering private details.

## Highlights

- **Live voice and screen.** The Live options hear you and see your screen at the same time. PhoneDive waits for each screen to settle before the next tap.
- **Instant commands.** *"Stop"*, *"wait"*, *"continue"*, *"be quiet"*, *"close this app"* and more run on the phone, without an AI call.
- **Talk over a video.** On Android 13 and later, echo cancellation lets PhoneDive hear you while YouTube plays.
- **18+ voice languages.** Pick one, use Auto-detect, or add your own BCP-47 code. The app itself is in English and Arabic.
- **Asks before sensitive steps.** When PhoneDive asks for confirmation, silence means no. Detection depends on the AI and on what the screen shows, so watch sensitive tasks and stop before you enter private details.

The app is open source. Your AI provider may charge for access. [Test and measure phone control](docs/phone-control-checks.md)

---

## Supported AI Providers

| Provider | Mode | Highlights | Auth |
|---|---|---|---|
| **Skydive** | Live screen, voice or typed requests | Experimental OpenAI integration, separate from the ChatGPT planner | Eligible account with Skydive access |
| **Gemini Live** | Full-duplex voice + vision | Real-time `BidiGenerateContent` WebSocket, live screen frames, silent-action mode, session resumption | Free / paid Gemini API key |
| **OpenAI Realtime** | Full-duplex voice + vision | `gpt-realtime` WebSocket GA protocol, Whisper transcription locked to your language, live tool calls | OpenAI API key |
| **OpenRouter** | Streaming multimodal turns | Searchable live model picker (100+ vision models, pricing tags, latency-sorted routing, backup model failover) | OpenRouter API key |
| **ChatGPT** | Streaming multimodal turns | Official OpenAI SIWC PKCE OAuth (`Responses API`) with live model & reasoning pickers | Your ChatGPT subscription |
| **DeepSeek** | Fast streaming turns | Line-by-line execution with prompt-cache-friendly layout & adaptive thinking | DeepSeek API key |
| **Gemini Flash** | Streaming multimodal turns | Fast vision + OCR planning with adaptive thinking | Gemini API key |
| **Claude Code** | Local streaming bridge | Runs your local `claude` CLI over `127.0.0.1:8765` (Termux or USB `adb reverse`) | Your Claude Pro/Max login |

---

## Quick Start

### Android (Android 11–16 / API 30–36)

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then enable phone control, test one tap, and connect an assistant.

#### Where to find PhoneDive in Android Accessibility Settings
The menu name depends on your phone brand:

| Phone Brand | Where PhoneDive is listed in **Settings → Accessibility** |
|---|---|
| **Samsung** | **Installed apps** |
| **Xiaomi, Redmi, POCO** | **Downloaded apps** |
| **OnePlus, Oppo, Realme** | **Downloaded apps** or **Installed services** |
| **Pixel, Motorola, Nothing** | **Downloaded apps** |
| **Vivo, iQOO** | **Installed services** |

> **Switch greyed out or "Restricted setting" (Android 13+)?**
> 1. Open **Settings → Apps → PhoneDive**.
> 2. Tap the **⋮** menu (top right) → **Allow restricted settings** and confirm with your PIN/fingerprint.
> 3. Return to **Accessibility** and turn **PhoneDive Controls** ON.

### Claude bridge (optional)

```bash
PHONEDIVE_BRIDGE_TOKEN="choose-a-long-random-secret" node bridge/claude-bridge.mjs
```

Enter the same token in the app's Claude bridge settings. See [docs/termux.md](docs/termux.md) for Termux setup.

---

## Security & Privacy

- **Encrypted Local Secrets:** API keys and OAuth tokens are stored strictly on-device in **Android Keystore (AES-GCM)**. Optional debug seed keys (`SEED_GEMINI_KEY`, `SEED_DEEPSEEK_KEY`) can be set via `.env` / Secrets panel (see `.env.example`).
- **Screen sharing.** AI services may receive visible notifications, screen content, requests and shared audio. Review the selected assistant, bridge and optional backups before starting. End the session before opening private content.
- **No Unwanted Cloud Audio:** Smart PTT keeps the microphone off at rest; *"Hey Jarvis"* wake word detection and Silero VAD run locally on-device.
- **Local-Only Bridge:** `bridge/claude-bridge.mjs` binds exclusively to `127.0.0.1`, requires a token, rejects browser origins, disables Claude CLI tools/MCP, and strips API billing environment variables.

---

## Repository Structure

```text
phonedive/
├── app/       # Kotlin Android app (AccessibilityService, AEC, Split-Screen, Vision/SoM, 8 AI options)
├── gradle/    # Gradle wrapper
├── bridge/    # Optional localhost bridge for your own Claude Code CLI login
├── docs/      # Parity matrix, Termux guide & brand assets
└── tools/     # Developer CLI scripts
```

See [NOTICE.md](NOTICE.md) for attributions and bundled open-source models.
