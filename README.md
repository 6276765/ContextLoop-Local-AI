# ContextLoop

AI-powered English contextual listening app built with **Kotlin**, **Jetpack Compose**, **Room**, **WorkManager**, **Android TextToSpeech**, and **Android Keystore AES-256-GCM**.

## Free AI mode (no API key)

The app now defaults to on-device AI using the public Apache-2.0 Qwen3 0.6B LiteRT-LM model. Open **Settings → AI Sentence Generator → Download offline AI** (about 328 MB, one-time download). After the model is downloaded, sentence generation runs locally on the phone without an API key, subscription, or per-request fee. The downloaded model is stored in the app's private files and is not included in the APK.

The model is compact and less capable than larger cloud models; generated sentences and Persian translations should still be reviewed. Cloud OpenAI-compatible APIs remain optional.

## Get the APK

### Option 1 — Build on GitHub Actions (No Android Studio needed)
1. Create a new GitHub repository and push all files in this folder to `main`.
2. Open the **Actions** tab → **Build ContextLoop APK**.
3. When the workflow finishes (~3-5 minutes), download **ContextLoop-debug-apk** from **Artifacts** and install `app-debug.apk` on your Android phone.

### Option 2 — Build locally with Android Studio
1. Open this folder in Android Studio (Ladybug or newer, JDK 17).
2. Let Gradle sync (or click Sync Project with Gradle Files).
3. Go to **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## Notes
- `usesCleartextTraffic="true"` is enabled so you can connect to a local HTTP Ollama server on your LAN if desired.
- Playback service uses `MediaSessionCompat` + foreground `mediaPlayback` notification behind the `PlaybackController` interface so a future `Media3` / Kokoro engine can be plugged in without modifying the UI.
- Room `exportSchema` is `false` for initial greenfield setup; enable schema export before shipping DB migrations in v2.
