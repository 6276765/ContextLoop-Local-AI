# ContextLoop 1.1 — Free on-device AI

## What changed
- On-device AI is now selected by default. It does not need an API key, account, subscription, or per-request payment.
- The app downloads the public Apache-2.0 Qwen3 0.6B LiteRT-LM model once (about 328 MiB) into the app's private storage.
- After the model is downloaded, sentence generation runs locally and can work offline.
- Cloud OpenAI-compatible API support remains optional in Settings.
- Android Text-to-Speech remains separate from AI generation. It continues reading saved sentences without API costs.

## First use
1. Install ContextLoop 1.1.
2. Open Settings.
3. Keep "On-device AI" enabled.
4. Tap "Download offline AI" while connected to the Internet, preferably Wi-Fi.
5. Wait for the model download to finish, then tap Test.
6. Generate sentences for a lesson. After the one-time model download, generation itself does not call a cloud API.

## Important limitations
- The model file is not bundled in the APK; it is downloaded separately and uses about 328 MiB of storage.
- The compact 0.6B model is much smaller and less capable than high-end hosted models. Review generated sentences and Persian translations.
- Inference uses the phone's CPU in this first implementation for broad compatibility. It may be slower and consume battery or RAM on older phones.
- If Hugging Face cannot be reached on the current network, download may fail; retry on another network.
- Existing Cloud API mode can still be selected in Settings, but that mode requires the user's own provider credentials.

## Build
The workflow uses JDK 17, Android SDK 35, Gradle 8.13, Kotlin 2.4.0, KSP 2.3.15, and LiteRT-LM Android 0.21.0.


## Installing alongside the first build

This local-AI edition uses application ID `com.contextloop.localai`, so it installs alongside the original `com.contextloop` app and does not delete the original app's lessons or settings. The new app starts with a separate empty database. The GitHub Actions workflow caches its debug signing key so future builds of this edition can be installed as updates.
