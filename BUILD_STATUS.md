# ContextLoop Local AI 1.1 — Build status

## Implemented in source
- Local on-device AI mode is the default; cloud API mode is optional.
- Qwen3 0.6B LiteRT-LM model can be downloaded once from the public LiteRT Community Hugging Face repository.
- The model is stored outside the APK in the app's private files directory.
- Local generation uses LiteRT-LM on the device CPU; no API key or subscription is used after model download.
- Settings show model download progress and allow testing the local model.
- Existing OpenAI-compatible API support remains available as an optional cloud mode.

## Build verification
- TOML and Android XML files were parsed successfully.
- New Kotlin source files were checked for syntax-level parser errors.
- A full Android/Gradle build was **not run in this environment** because Android SDK and Gradle are unavailable here.
- The repository's GitHub Actions workflow is configured to build the debug APK. Its first run will be the authoritative compile check.

## App identity
- This edition uses application ID `com.contextloop.localai` and display name `ContextLoop Local AI`.
- It installs alongside the original `com.contextloop` app, preserving the original app and its local data.
- GitHub Actions caches the debug signing keystore so subsequent builds of this edition can be installed as updates.

## User steps after installing
1. Open Settings.
2. Keep On-device AI selected.
3. Download the Qwen3 model (about 328 MiB) once over Wi-Fi.
4. Tap Test after download completes.
5. Generate lesson sentences; generation then runs locally without a cloud API.
